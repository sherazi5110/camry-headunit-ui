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
 * The kit is remembered and reconnected automatically. A kit accepts one
 * connection at a time, so its own app must be closed for this to connect.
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
        publish();
        if (prefs.getBoolean("auto", true) && !prefs.getString("mac", "").isEmpty()) connect(prefs.getString("mac", ""));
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
            case "connect": connect(o.optString("mac")); return;
            case "disconnect": e.putString("mac", "").apply(); close(); status = "off"; publish(); return;
            case "auto": e.putBoolean("auto", o.optBoolean("v", true)).apply(); publish(); return;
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
        if (!"connected".equals(status)) status = "searching";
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

    private void connect(String mac) {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null || !a.isEnabled()) { status = "no-bluetooth"; publish(); retryLater(); return; }
        if (mac == null || !BluetoothAdapter.checkBluetoothAddress(mac)) return;
        close();
        JSONObject f = found.get(mac);
        prefs.edit().putString("mac", mac).putString("name", f != null ? f.optString("name") : prefs.getString("name", "Light kit")).apply();
        BluetoothDevice d = a.getRemoteDevice(mac);
        status = "connecting";
        error = null;
        publish();
        try {
            gatt = d.connectGatt(ctx, false, gattCb, BluetoothDevice.TRANSPORT_LE);
        } catch (RuntimeException ex) {
            status = "failed";
            error = ex.getMessage();
            publish();
        }
        // Give up this attempt if the kit doesn't answer (it may be with its own app).
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if ("connecting".equals(status)) {
                    close();
                    status = "failed";
                    error = "No answer. Close the AmbientLight app on your phone or head unit, then try again.";
                    publish();
                    retryLater();
                }
            }
        }, 15000);
    }

    private final Runnable retry = new Runnable() {
        @Override public void run() {
            String mac = prefs.getString("mac", "");
            if (prefs.getBoolean("auto", true) && !mac.isEmpty() && !"connected".equals(status) && !"connecting".equals(status)) connect(mac);
        }
    };

    private void retryLater() {
        main.removeCallbacks(retry);
        main.postDelayed(retry, 20000);
    }

    private void close() {
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (RuntimeException ignored) { }
        }
        gatt = null;
        tx = null;
        queue.clear();
        writing = false;
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(final BluetoothGatt g, final int st, final int state) {
            main.post(new Runnable() {
                @Override public void run() {
                    if (g != gatt) return;
                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        g.discoverServices();
                    } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                        close();
                        status = "failed";
                        error = st == 0 ? "Disconnected" : "Connection lost (" + st + ")";
                        publish();
                        retryLater();
                    }
                }
            });
        }

        @Override
        public void onServicesDiscovered(final BluetoothGatt g, int st) {
            main.post(new Runnable() {
                @Override public void run() {
                    if (g != gatt) return;
                    BluetoothGattService s = g.getService(SERVICE);
                    BluetoothGattCharacteristic w = s == null ? null : s.getCharacteristic(TX);
                    BluetoothGattCharacteristic r = s == null ? null : s.getCharacteristic(RX);
                    if (w == null) {
                        close();
                        status = "failed";
                        error = "This device isn't a supported light kit";
                        publish();
                        return;
                    }
                    tx = w;
                    if (r != null) {
                        g.setCharacteristicNotification(r, true);
                        BluetoothGattDescriptor d = r.getDescriptor(CCC);
                        if (d != null) {
                            d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            writing = true; // wait for the descriptor write before commands
                            g.writeDescriptor(d);
                        }
                    }
                    status = "connected";
                    error = null;
                    publish();
                    // Same greeting the kit's own app sends; the kit replies with its state.
                    main.postDelayed(new Runnable() { @Override public void run() { send("0A01"); } }, 1000);
                }
            });
        }

        @Override
        public void onDescriptorWrite(final BluetoothGatt g, BluetoothGattDescriptor d, int st) {
            main.post(new Runnable() {
                @Override public void run() {
                    try { g.requestMtu(255); } catch (RuntimeException ignored) { }
                    writing = false;
                    pump();
                }
            });
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int st) {
            main.post(new Runnable() { @Override public void run() { writing = false; pump(); } });
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            final byte[] v = c.getValue();
            main.post(new Runnable() { @Override public void run() { onData(v); } });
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
        if (!ok) queue.addFirst(b);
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
