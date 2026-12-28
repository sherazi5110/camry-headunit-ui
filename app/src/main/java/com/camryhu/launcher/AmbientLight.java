package com.camryhu.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Bluetooth LE control of the car's ambient light kit (the one the
 * "AmbientLight" phone app drives). Each command is hex text wrapped in
 * '<' and '>' (e.g. "<0701>" turns the lights on), written to characteristic
 * FFE2 of service FFE0; the kit answers on FFE1.
 *
 * The kit is remembered and reconnected automatically, also after the car
 * has been off (see "connection" below). A kit accepts one connection at a
 * time, so its own app must be closed for this to connect.
 */
final class AmbientLight {
    private static final String TAG = "CamryHU.Ambient";
    private static final UUID SERVICE = UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb");
    private static final UUID RX = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb");
    private static final UUID TX = UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb");
    private static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final String[] SCAN_UUIDS = {
            "0000AF30-0000-1000-8000-00805f9b34fb", "0000FFF0-0000-1000-8000-00805f9b34fb",
            "0000FEE7-0000-1000-8000-00805f9b34fb", "0000FFE0-0000-1000-8000-00805f9b34fb"};
    /** Mode buttons in order: Single, Breathe, Gradient, Strobe, Automatic, Rhythm. */
    private static final String[] MODES = {"0800", "0802", "0803", "0806", "0804", "0801"};

    private static AmbientLight instance;

    static synchronized AmbientLight get(Context c) {
        if (instance == null) instance = new AmbientLight(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic tx;
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private boolean writing;
    private boolean started;
    private String status = "off";       // off, searching, connecting, connected, failed, no-bluetooth
    private String error;
    private final Map<String, JSONObject> found = new LinkedHashMap<>();
    private final StringBuilder rxBuf = new StringBuilder();
    private JSONObject kit = new JSONObject();  // last state the kit reported

    private AmbientLight(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("ambient", 0);
    }

    /** App start: reconnect to the remembered kit. */
    void start() {
        if (started) return;
        started = true;
        listen();
        publish();
        main.postDelayed(watch, 15000);
        if (wanted()) reconnectSoon(0);
    }

    // ---- page commands --------------------------------------------------

    /** JSON from the Lights page, e.g. {"cmd":"color","zone":"all","rgb":"ff0000"}. */
    void command(String json) {
        final JSONObject o;
        try { o = new JSONObject(json); } catch (Exception e) { return; }
        main.post(new Runnable() { @Override public void run() { handle(o); } });
    }

    private void handle(JSONObject o) {
        String cmd = o.optString("cmd");
        SharedPreferences.Editor e = prefs.edit();
        switch (cmd) {
            case "scan": scan(); return;
            case "connect": attempt = 0; connect(o.optString("mac")); return;
            case "disconnect": e.putString("mac", "").apply(); cancelTries(); close(); status = "off"; error = null; publish(); return;
            case "auto": {
                boolean on = o.optBoolean("v", true);
                e.putBoolean("auto", on).apply();
                if (on && !"connected".equals(status) && !busy()) { attempt = 0; reconnectSoon(0); }
                if (!on) main.removeCallbacks(retry);
                publish();
                return;
            }
            case "power": {
                int v = clamp(o.optInt("v"), 0, 2);
                send(String.format(Locale.US, "07%02d", v));
                e.putInt("power", v);
                break;
            }
            case "color": {
                String rgb = o.optString("rgb").toLowerCase(Locale.US).replace("#", "");
                if (!rgb.matches("[0-9a-f]{6}")) return;
                send(zoneCode(o.optString("zone")) + rgb);
                if (o.optBoolean("temp")) return; // drive-mode colour: keep the driver's own colour saved
                String zone = o.optString("zone", "all");
                e.putString("rgb_" + zone, rgb);
                if ("all".equals(zone)) e.putString("rgb_1", rgb).putString("rgb_2", rgb);
                break;
            }
            case "bright": {
                int v = clamp(o.optInt("v"), 0, 9);
                String z = o.optString("zone", "all");
                String pre = "1".equals(z) ? "0101" : "2".equals(z) ? "0102" : "0200";
                send(pre + String.format(Locale.US, "%02x", v));
                e.putInt("bright_" + z, v);
                // In "Front and Back" the All slider is the centre (dash) only; in "Up and Down" it sets both zones.
                if ("all".equals(z) && prefs.getInt("split", 0) == 0) e.putInt("bright_1", v).putInt("bright_2", v);
                break;
            }
            case "mode": {
                int v = clamp(o.optInt("v"), 0, MODES.length - 1);
                send(MODES[v]);
                e.putInt("mode", v);
                break;
            }
            case "speed": {
                int v = clamp(o.optInt("v"), 1, 10);
                send("3E" + String.format(Locale.US, "%02x", v));
                e.putInt("speed", v);
                break;
            }
            case "control": { // 0 = original car + phone, 1 = force phone
                int v = clamp(o.optInt("v"), 0, 1);
                send(String.format(Locale.US, "51%02d", v));
                e.putInt("control", v);
                break;
            }
            case "split": { // brightness partitioning: 0 = up and down, 1 = front and back
                int v = clamp(o.optInt("v"), 0, 1);
                send(String.format(Locale.US, "14%02d", v));
                e.putInt("split", v);
                break;
            }
            case "raw": send(o.optString("hex")); return;
            default: return;
        }
        e.apply();
        publish();
    }

    private static String zoneCode(String zone) {
        if ("1".equals(zone)) return "10";
        if ("2".equals(zone)) return "09";
        return "06";
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ---- scanning -------------------------------------------------------

    private final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
            BluetoothDevice d = r.getDevice();
            String name = d.getName();
            if (r.getScanRecord() != null && r.getScanRecord().getDeviceName() != null) name = r.getScanRecord().getDeviceName();
            JSONObject o = new JSONObject();
            try {
                o.put("mac", d.getAddress());
                o.put("name", name == null || name.isEmpty() ? "Light kit " + d.getAddress().substring(12) : name);
                o.put("rssi", r.getRssi());
            } catch (Exception ignored) { }
            found.put(d.getAddress(), o);
            publish();
        }

        @Override
        public void onScanFailed(int code) {
            error = "Bluetooth search failed (" + code + ")";
            status = "failed";
            publish();
        }
    };

    private void scan() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) { status = "no-bluetooth"; publish(); return; }
        final BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s == null) { status = "no-bluetooth"; publish(); return; }
        found.clear();
        List<ScanFilter> filters = new ArrayList<>();
        for (String u : SCAN_UUIDS) filters.add(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(UUID.fromString(u))).build());
        try {
            s.stopScan(scanCb);
            s.startScan(filters, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCb);
        } catch (RuntimeException ex) {
            error = "Bluetooth search not allowed: " + ex.getMessage();
            status = "failed";
            publish();
            return;
        }
        if (!"connected".equals(status) && !busy()) status = "searching";
        error = null;
        publish();
        main.postDelayed(new Runnable() {
            @Override public void run() {
                try { s.stopScan(scanCb); } catch (RuntimeException ignored) { }
                if ("searching".equals(status)) status = found.isEmpty() ? "none-found" : "off";
                publish();
            }
        }, 10000);
    }

    // ---- connection -----------------------------------------------------
    //
    // The kit loses power whenever the car is switched off, and the head unit sleeps at the same time,
    // so the link is usually gone when the car starts again, often without Android saying so. So:
    //  - on waking (or after any sleep longer than a minute) the old link is dropped and a fresh one made;
    //  - a check every 15 s compares what this app thinks with what Bluetooth reports;
    //  - Bluetooth turning off and on is followed;
    //  - after a failed try, the kit is searched for first (it only answers once it's powered and
    //    advertising), then connected the moment it's seen; tries come 2, 4, 8, 15, then every 30 s.

    private static final long[] BACKOFF = {2000, 4000, 8000, 15000, 30000};
    private int attempt;            // failed tries in a row
    private boolean retryPending;
    private boolean finding;        // searching for the remembered kit before connecting
    private int writeFails;         // writes refused in a row
    private long lastWake;
    private long sleptMs = -1;

    private boolean wanted() { return prefs.getBoolean("auto", true) && !prefs.getString("mac", "").isEmpty(); }

    /** A try is under way right now (not just announced on the page). */
    private boolean busy() { return finding || (gatt != null && "connecting".equals(status)); }

    /** The head unit woke up (the car was started): drop the old link and make a fresh one. */
    void wake() {
        main.post(new Runnable() { @Override public void run() {
            if (!started) { start(); return; }
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastWake < 10000) return;
            lastWake = now;
            if (!wanted()) return;
            Log.i(TAG, "wake: fresh connection");
            attempt = 0;
            cancelTries();
            close();
            status = "connecting";
            error = null;
            publish();
            reconnectSoon(1500); // give the kit a moment to power up
        } });
    }

    private void listen() {
        android.content.BroadcastReceiver r = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, android.content.Intent i) {
                if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction())) {
                    int st = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
                    if (st == BluetoothAdapter.STATE_TURNING_OFF || st == BluetoothAdapter.STATE_OFF) {
                        Log.i(TAG, "bluetooth off");
                        cancelTries();
                        close();
                        status = "no-bluetooth";
                        publish();
                    } else if (st == BluetoothAdapter.STATE_ON) {
                        Log.i(TAG, "bluetooth on");
                        attempt = 0;
                        if (wanted()) reconnectSoon(1500);
                        else { status = "off"; publish(); }
                    }
                } else if (android.content.Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                    if (!"connected".equals(status) || !linkAlive()) wake();
                }
            }
        };
        android.content.IntentFilter f = new android.content.IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(android.content.Intent.ACTION_SCREEN_ON);
        try { ctx.registerReceiver(r, f); } catch (RuntimeException ignored) { }
    }

    /** Every 15 s: catch a link that died quietly, a sleep, or tries that stopped. */
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            main.postDelayed(this, 15000);
            long slept = android.os.SystemClock.elapsedRealtime() - android.os.SystemClock.uptimeMillis();
            boolean woke = sleptMs >= 0 && slept - sleptMs > 60000;
            sleptMs = slept;
            if (!wanted()) return;
            if (woke) { wake(); return; }
            if ("connected".equals(status)) {
                if (!linkAlive()) {
                    Log.i(TAG, "link gone without a disconnect message");
                    failed("Connection lost");
                }
            } else if (!busy() && !retryPending) {
                reconnectSoon(0);
            }
        }
    };

    /** What Bluetooth itself says about the link, not just what this app last heard. */
    private boolean linkAlive() {
        if (gatt == null || tx == null) return false;
        try {
            android.bluetooth.BluetoothManager bm = (android.bluetooth.BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            return bm == null || bm.getConnectionState(gatt.getDevice(), BluetoothProfile.GATT) == BluetoothProfile.STATE_CONNECTED;
        } catch (RuntimeException e) {
            return true;
        }
    }

    private final Runnable retry = new Runnable() {
        @Override public void run() {
            retryPending = false;
            if (!wanted() || "connected".equals(status) || busy()) return;
            if (attempt == 0) connect(prefs.getString("mac", ""));
            else findThenConnect(prefs.getString("mac", ""));
        }
    };

    private void reconnectSoon(long ms) {
        main.removeCallbacks(retry);
        retryPending = true;
        main.postDelayed(retry, ms);
    }

    private void retryLater() {
        if (!wanted()) return;
        long ms = BACKOFF[Math.min(attempt, BACKOFF.length - 1)];
        attempt++;
        Log.i(TAG, "next try in " + ms / 1000 + " s");
        reconnectSoon(ms);
    }

    private void cancelTries() {
        main.removeCallbacks(retry);
        main.removeCallbacks(giveUp);
        retryPending = false;
        stopFinding();
    }

    /** This try didn't work: tidy up, say why, and try again a little later. */
    private void failed(String why) {
        main.removeCallbacks(giveUp);
        stopFinding();
        close();
        status = "failed";
        error = why;
        publish();
        retryLater();
    }

    /** A try that hears nothing back ends here. */
    private final Runnable giveUp = new Runnable() {
        @Override public void run() {
            if (finding) failed("Light kit not found yet. It turns on with the car; trying again.");
            else if ("connecting".equals(status)) failed(attempt < 2 ? "Waiting for the light kit to answer"
                    : "No answer. If the AmbientLight app is open on a phone, close it.");
        }
    };

    private void connect(String mac) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (mac == null || !BluetoothAdapter.checkBluetoothAddress(mac)) return;
        main.removeCallbacks(retry);
        retryPending = false;
        if (a == null || !a.isEnabled()) { status = "no-bluetooth"; publish(); return; } // resumes when Bluetooth comes on
        stopFinding();
        close();
        JSONObject f = found.get(mac);
        prefs.edit().putString("mac", mac).putString("name", f != null ? f.optString("name") : prefs.getString("name", "Light kit")).apply();
        status = "connecting";
        error = null;
        publish();
        Log.i(TAG, "connect " + mac + " (try " + (attempt + 1) + ")");
        try {
            gatt = a.getRemoteDevice(mac).connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE);
        } catch (RuntimeException ex) {
            gatt = null;
        }
        if (gatt == null) { failed("Bluetooth couldn't start the connection"); return; }
        main.removeCallbacks(giveUp);
        main.postDelayed(giveUp, 12000);
    }

    /** Look for the remembered kit, and connect as soon as it shows up. */
    private final ScanCallback findCb = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            final String mac = r.getDevice().getAddress();
            main.post(new Runnable() { @Override public void run() {
                if (!finding || !mac.equalsIgnoreCase(prefs.getString("mac", ""))) return;
                Log.i(TAG, "kit seen, connecting");
                stopFinding();
                connect(mac);
            } });
        }
        @Override public void onScanFailed(int code) {
            main.post(new Runnable() { @Override public void run() {
                if (!finding) return;
                Log.i(TAG, "search failed " + code + ", connecting directly");
                stopFinding();
                connect(prefs.getString("mac", ""));
            } });
        }
    };

    private void findThenConnect(String mac) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) { status = "no-bluetooth"; publish(); return; }
        BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s == null || !BluetoothAdapter.checkBluetoothAddress(mac)) { connect(mac); return; }
        close();
        List<ScanFilter> filters = new ArrayList<>();
        filters.add(new ScanFilter.Builder().setDeviceAddress(mac).build());
        try {
            s.startScan(filters, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), findCb);
        } catch (RuntimeException ex) {
            connect(mac);
            return;
        }
        finding = true;
        status = "connecting";
        error = null;
        publish();
        Log.i(TAG, "searching for the kit (try " + (attempt + 1) + ")");
        main.removeCallbacks(giveUp);
        main.postDelayed(giveUp, 12000);
    }

    private void stopFinding() {
        if (!finding) return;
        finding = false;
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        BluetoothLeScanner s = a == null ? null : a.getBluetoothLeScanner();
        try { if (s != null) s.stopScan(findCb); } catch (RuntimeException ignored) { }
    }

    private void close() {
        if (gatt != null) {
            try { gatt.disconnect(); } catch (RuntimeException ignored) { }
            try { gatt.close(); } catch (RuntimeException ignored) { }
        }
        gatt = null;
        tx = null;
        queue.clear();
        writing = false;
        writeFails = 0;
        rxBuf.setLength(0);
    }

    /** Forget Android's saved list of the kit's services, for when they come back wrong. */
    private static void refreshCache(BluetoothGatt g) {
        try { g.getClass().getMethod("refresh").invoke(g); } catch (Exception ignored) { }
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(final BluetoothGatt g, final int st, final int state) {
            main.post(new Runnable() {
                @Override public void run() {
                    if (g != gatt) { try { g.close(); } catch (RuntimeException ignored) { } return; }
                    if (state == BluetoothProfile.STATE_CONNECTED && st == BluetoothGatt.GATT_SUCCESS) {
                        Log.i(TAG, "linked, reading services");
                        // A short pause first: some Bluetooth chips miss the request if it comes straight away.
                        main.postDelayed(new Runnable() { @Override public void run() {
                            if (g == gatt && !g.discoverServices()) failed("Couldn't read the light kit");
                        } }, 400);
                    } else {
                        Log.i(TAG, "disconnected, status " + st);
                        failed(st == 0 || st == 8 || st == 19 ? "Light kit disconnected" : "Connection failed (" + st + ")");
                    }
                }
            });
        }

        @Override
        public void onServicesDiscovered(final BluetoothGatt g, final int st) {
            main.post(new Runnable() {
                @Override public void run() {
                    if (g != gatt) return;
                    BluetoothGattService s = st == BluetoothGatt.GATT_SUCCESS ? g.getService(SERVICE) : null;
                    BluetoothGattCharacteristic w = s == null ? null : s.getCharacteristic(TX);
                    BluetoothGattCharacteristic r = s == null ? null : s.getCharacteristic(RX);
                    if (w == null) {
                        refreshCache(g);
                        if (st == BluetoothGatt.GATT_SUCCESS && s == null && attempt >= 2) {
                            // Asked several times and it really has no light-kit service.
                            main.removeCallbacks(giveUp);
                            cancelTries();
                            close();
                            status = "failed";
                            error = "This device isn't a supported light kit";
                            publish();
                        } else {
                            failed("Couldn't read the light kit");
                        }
                        return;
                    }
                    tx = w;
                    if (r != null) {
                        g.setCharacteristicNotification(r, true);
                        BluetoothGattDescriptor d = r.getDescriptor(CCC);
                        if (d != null) {
                            d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            writing = true; // wait for the descriptor write before commands
                            if (!g.writeDescriptor(d)) writing = false;
                            main.removeCallbacks(unstick);
                            main.postDelayed(unstick, 1000);
                        }
                    }
                    main.removeCallbacks(giveUp);
                    attempt = 0;
                    status = "connected";
                    error = null;
                    Log.i(TAG, "connected");
                    publish();
                    // Same greeting the kit's own app sends; the kit replies with its state.
                    main.postDelayed(new Runnable() { @Override public void run() { if (g == gatt) send("0A01"); } }, 600);
                }
            });
        }

        @Override
        public void onDescriptorWrite(final BluetoothGatt g, BluetoothGattDescriptor d, int st) {
            main.post(new Runnable() {
                @Override public void run() {
                    if (g != gatt) return;
                    writing = false;
                    pump();
                }
            });
        }

        @Override
        public void onCharacteristicWrite(final BluetoothGatt g, BluetoothGattCharacteristic c, int st) {
            main.post(new Runnable() { @Override public void run() { if (g == gatt) { writing = false; pump(); } } });
        }

        @Override
        public void onCharacteristicChanged(final BluetoothGatt g, BluetoothGattCharacteristic c) {
            final byte[] v = c.getValue();
            main.post(new Runnable() { @Override public void run() { if (g == gatt) onData(v); } });
        }
    };

    private void send(String hex) {
        if (hex == null || hex.isEmpty()) return;
        String frame = "<" + hex + ">";
        Log.i(TAG, "send " + frame);
        queue.add(frame.getBytes(StandardCharsets.US_ASCII));
        pump();
    }

    private final Runnable unstick = new Runnable() { @Override public void run() { writing = false; pump(); } };

    private void pump() {
        if (writing || tx == null || gatt == null || queue.isEmpty()) return;
        byte[] b = queue.poll();
        tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
        tx.setValue(b);
        writing = true;
        boolean ok;
        try { ok = gatt.writeCharacteristic(tx); } catch (RuntimeException e) { ok = false; }
        if (ok) writeFails = 0;
        else {
            queue.addFirst(b);
            if (++writeFails >= 10) { Log.i(TAG, "writes refused, reconnecting"); failed("Connection lost"); return; }
        }
        main.removeCallbacks(unstick);
        main.postDelayed(unstick, ok ? 150 : 300);
    }

    // ---- replies --------------------------------------------------------

    private void onData(byte[] v) {
        if (v == null) return;
        rxBuf.append(new String(v, StandardCharsets.US_ASCII));
        int end;
        while ((end = rxBuf.indexOf(">")) >= 0) {
            int start = rxBuf.lastIndexOf("<", end);
            String frame = start >= 0 ? rxBuf.substring(start + 1, end) : "";
            rxBuf.delete(0, end + 1);
            parse(frame);
        }
        if (rxBuf.length() > 512) rxBuf.setLength(0);
    }

    private void parse(String hex) {
        if (!hex.matches("[0-9A-Fa-f]+") || hex.length() % 2 != 0) return;
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        try {
            if (b[0] == 0x12 && b.length >= 15) {
                // Status: [3] power, [4..6] zone 1 colour, [7..9] zone 2 colour, [10] / [11] brightness.
                kit.put("power", b[3] & 0xFF);
                kit.put("rgb1", String.format(Locale.US, "%02x%02x%02x", b[4] & 0xFF, b[5] & 0xFF, b[6] & 0xFF));
                kit.put("rgb2", String.format(Locale.US, "%02x%02x%02x", b[7] & 0xFF, b[8] & 0xFF, b[9] & 0xFF));
                kit.put("bright1", b[10] & 0xFF);
                kit.put("bright2", b[11] & 0xFF);
                publish();
            } else if (b[0] == 0x13) {
                kit.put("version", hex.substring(2));
                publish();
            }
        } catch (Exception ignored) { }
    }

    // ---- state for the page ---------------------------------------------

    private void publish() {
        JSONObject o = new JSONObject();
        try {
            o.put("status", status);
            o.put("error", error == null ? JSONObject.NULL : error);
            o.put("name", prefs.getString("name", ""));
            o.put("mac", prefs.getString("mac", ""));
            o.put("auto", prefs.getBoolean("auto", true));
            o.put("power", prefs.getInt("power", 1));
            o.put("mode", prefs.getInt("mode", 0));
            o.put("speed", prefs.getInt("speed", 5));
            o.put("control", prefs.getInt("control", 0));
            o.put("split", prefs.getInt("split", 0));
            o.put("bright", prefs.getInt("bright_all", 9));
            o.put("bright1", prefs.getInt("bright_1", 9));
            o.put("bright2", prefs.getInt("bright_2", 9));
            o.put("rgb", prefs.getString("rgb_all", "e0182d"));
            o.put("rgb1", prefs.getString("rgb_1", "e0182d"));
            o.put("rgb2", prefs.getString("rgb_2", "e0182d"));
            o.put("kit", kit);
            JSONArray list = new JSONArray();
            for (JSONObject f : found.values()) list.put(f);
            o.put("found", list);
        } catch (Exception ignored) { }
        LiveState.put("ambient", o);
    }
}
