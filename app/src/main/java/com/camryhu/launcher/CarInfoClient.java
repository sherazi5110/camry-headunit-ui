package com.camryhu.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Read-only client for the head unit's car data service
 * (com.spd.carinfo, action "com.spd.carinfo.service").
 * It only subscribes to updates; it never sends commands to the car.
 */
final class CarInfoClient {
    interface Listener {
        /** id is the service's data code, value is JSON (number, string or object). */
        void onCarValue(int id, String jsonValue);
    }

    private static final String TAG = "CamryHU.Car";
    private static final String SERVICE_PKG = "com.spd.carinfo";
    private static final String SERVICE_ACTION = "com.spd.carinfo.service";
    private static final String IFACE = "com.spd.carinfo.ICarInfoAidlInterface";
    private static final String CALLBACK_IFACE = "com.spd.carinfo.ICarInfoAidlCallback";
    private static final int TX_REGISTER = 1;
    private static final int TX_UNREGISTER = 2;

    /** Data groups the service sends; we ask for all of them. */
    static final String[] GROUPS = {"General", "Keys", "AirCondition", "Seats", "Doors", "Windows",
            "WheelsAndTires", "Mirrors", "SteeringWheel", "Instruments", "Lighting", "DriverAssistance",
            "DrivingAndOperating", "ReverseAndAVM", "Wipers", "Battery", "Vehicles", "CarPhone", "Other",
            "AmbientLight", "ThirdCan"};

    /** Last events, newest last, shared with the log screen. */
    static final ArrayDeque<String> LOG = new ArrayDeque<>();
    private static final int LOG_MAX = 400;
    static volatile String status = "Not connected";

    private static void setStatus(String st) {
        status = st;
        LiveState.put("canStatus", st);
    }

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private IBinder remote;
    private boolean bound;

    CarInfoClient(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    void connect() {
        Intent i = new Intent(SERVICE_ACTION).setPackage(SERVICE_PKG);
        try {
            bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
            setStatus(bound ? "Connecting..." : "Car data service not found");
        } catch (SecurityException e) {
            setStatus("Not allowed to connect: " + e.getMessage());
            bound = false;
        }
        if (!bound) {
            log(status);
            main.postDelayed(new Runnable() { @Override public void run() { connect(); } }, 10000);
        }
    }

    void disconnect() {
        main.removeCallbacksAndMessages(null);
        pollThread.quitSafely();
        if (remote != null) transactRegister(TX_UNREGISTER);
        if (bound) {
            try { ctx.unbindService(conn); } catch (Exception ignored) { }
        }
        bound = false;
        remote = null;
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            remote = service;
            setStatus("Connected");
            log("Connected to " + name.flattenToShortString());
            transactRegister(TX_REGISTER);
            main.removeCallbacks(poll);
            main.post(poll);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            setStatus("Disconnected, retrying");
            log(status);
        }
    };

    private void transactRegister(int code) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(IFACE);
            data.writeString(ctx.getPackageName());
            data.writeStringArray(GROUPS);
            if (code == TX_REGISTER) data.writeStrongBinder(callback);
            remote.transact(code, data, reply, 0);
            reply.readException();
            if (code == TX_REGISTER) log("Subscribed to " + GROUPS.length + " data groups");
        } catch (RemoteException | RuntimeException e) {
            setStatus("Subscribe failed: " + e);
            log(status);
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /* ---------- reading current values ----------
     * The service only calls back when a value changes, so a parked car
     * sends almost nothing. Every 2 s we also ask for the values the pages
     * use, with the type each Toyota CAN box profile stores. */
        private final android.os.HandlerThread pollThread = new android.os.HandlerThread("car-poll");
    private Handler pollHandler;
    private final java.util.HashMap<Long, Boolean> readable = new java.util.HashMap<>();
    private final java.util.HashMap<Long, String> lastPolled = new java.util.HashMap<>();

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (pollHandler == null) {
                pollThread.start();
                pollHandler = new Handler(pollThread.getLooper());
            }
            pollHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (remote == null) return;
                    for (int[] q : CarValues.POLL) readOne(q[0], q[1], q[2]);
                }
            });
            main.postDelayed(this, 2000);
        }
    };

    private void readOne(int id, int arg, int tx) {
        long key = ((long) id << 8) | (arg & 0xff);
        if (Boolean.FALSE.equals(readable.get(key))) return;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(IFACE);
            data.writeInt(id);
            data.writeInt(arg);
            IBinder r = remote;
            if (r == null) return;
            r.transact(tx, data, reply, 0);
            reply.readException();
            String json;
            if (tx == CarValues.T_INT) json = String.valueOf(reply.readInt());
            else if (tx == CarValues.T_FLOAT) {
                float f = reply.readFloat();
                json = Float.isNaN(f) || Float.isInfinite(f) ? "0" : String.valueOf(f);
            } else {
                Bundle b = reply.readInt() != 0 ? Bundle.CREATOR.createFromParcel(reply) : null;
                JSONObject o = new JSONObject();
                if (b != null) {
                    for (String k : b.keySet()) {
                        try { o.put(k, JSONObject.wrap(b.get(k))); } catch (Exception ignored) { }
                    }
                }
                json = o.toString();
            }
            readable.put(key, true);
            String prev = lastPolled.put(key, json);
            if (!json.equals(prev)) {
                log("read " + id + (arg != 0 ? "/" + arg : "") + "  " + CarIds.name(ctx, id) + " = " + json);
                CarValues.onValue(id, json, arg, false);
            }
        } catch (RemoteException | RuntimeException e) {
            // This CAN box profile stores another type (or nothing) for the code: stop asking.
            readable.put(key, false);
            log("read " + id + " not available (" + e.getClass().getSimpleName() + ")");
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static int lastExtra;


    /** Hand-written binder stub matching the service's callback interface. */
    private final Binder callback = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(CALLBACK_IFACE);
                return true;
            }
            if (code < 1 || code > 4) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(CALLBACK_IFACE);
            int id = data.readInt();
            String json;
            String text;
            switch (code) {
                case 1: {
                    int v = data.readInt();
                    int extra = data.readInt();
                    lastExtra = extra;
                    json = String.valueOf(v);
                    text = v + "  (arg " + extra + ")";
                    break;
                }
                case 2: {
                    float v = data.readFloat();
                    int extra = data.readInt();
                    lastExtra = extra;
                    json = Float.isNaN(v) || Float.isInfinite(v) ? "null" : String.valueOf(v);
                    text = v + "  (arg " + extra + ")";
                    break;
                }
                case 3: {
                    String v = data.readString();
                    int extra = data.readInt();
                    lastExtra = extra;
                    json = JSONObject.quote(v == null ? "" : v);
                    text = "\"" + v + "\"  (arg " + extra + ")";
                    break;
                }
                default: {
                    Bundle b = data.readInt() != 0 ? Bundle.CREATOR.createFromParcel(data) : null;
                    int extra = data.readInt();
                    lastExtra = extra;
                    JSONObject o = new JSONObject();
                    if (b != null) {
                        for (String k : b.keySet()) {
                            try { o.put(k, JSONObject.wrap(b.get(k))); } catch (Exception ignored) { }
                        }
                    }
                    json = o.toString();
                    text = json + "  (arg " + extra + ")";
                }
            }
            if (reply != null) reply.writeNoException();
            log(id + "  " + CarIds.name(ctx, id) + " = " + text);
            listener.onCarValue(id, json);
            CanKeys.onCar(ctx, id, json);
            CarValues.onValue(id, json, lastExtra, true);
            return true;
        }
    };

    static void log(String line) {
        Log.i(TAG, line);
        synchronized (LOG) {
            LOG.addLast(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + "  " + line);
            while (LOG.size() > LOG_MAX) LOG.removeFirst();
        }
    }

    static List<String> snapshot() {
        synchronized (LOG) {
            List<String> l = new ArrayList<>(LOG);
            Collections.reverse(l);
            return l;
        }
    }
}
