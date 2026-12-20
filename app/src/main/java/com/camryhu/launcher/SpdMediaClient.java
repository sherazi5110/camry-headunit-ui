package com.camryhu.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;

import org.json.JSONObject;

/**
 * Reads the head unit's own music player (the stock Music app plays through
 * the com.spd.media service, which does not publish a media session) and
 * sends it play/pause/next/previous/seek. Protocol taken from the stock
 * MediaUI app: android.spd.IMediaService, getNowPlaying = 6, setCommand = 9.
 */
final class SpdMediaClient implements ServiceConnection {
    private static final String DESCRIPTOR = "com.spd.media.aidl.IMediaService";
    private static final int TX_GET_NOW_PLAYING = 6, TX_SET_COMMAND = 9;
    // setCommand ids used by the stock app
    static final int CMD_TOGGLE = 1, CMD_PLAY = 2, CMD_PAUSE = 3, CMD_NEXT = 5, CMD_PREV = 6, CMD_SEEK = 21;
    private static final int STATUS_PLAYING = 3;

    private static SpdMediaClient instance;
    /** Album cover path of the current song, the only file /spdart may serve. */
    static volatile String artPath;

    private final Context ctx;
    private IBinder binder;
    private HandlerThread thread;
    private Handler h;
    private boolean bound;

    SpdMediaClient(Context c) { ctx = c.getApplicationContext(); }

    void connect() {
        instance = this;
        thread = new HandlerThread("spd-media");
        thread.start();
        h = new Handler(thread.getLooper());
        Intent i = new Intent("android.spd.IMediaService").setPackage("com.spd.media");
        try {
            bound = ctx.bindService(i, this, Context.BIND_AUTO_CREATE);
        } catch (Exception e) {
            bound = false;
        }
        if (!bound) {
            try {
                bound = ctx.bindService(new Intent().setComponent(
                        new ComponentName("com.spd.media", "com.spd.media.service.MediaService")), this, Context.BIND_AUTO_CREATE);
            } catch (Exception ignored) { }
        }
        LiveState.put("spdMediaStatus", bound ? "connecting" : "not available");
    }

    void disconnect() {
        if (bound) try { ctx.unbindService(this); } catch (Exception ignored) { }
        bound = false;
        if (thread != null) thread.quitSafely();
        if (instance == this) instance = null;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        binder = service;
        LiveState.put("spdMediaStatus", "connected");
        h.post(poll);
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        binder = null;
        LiveState.put("spdMediaStatus", "disconnected");
        NowPlaying.fromSpd(null);
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (binder == null) return;
            read();
            h.postDelayed(this, 1000);
        }
    };

    private void read() {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            binder.transact(TX_GET_NOW_PLAYING, data, reply, 0);
            reply.readException();
            if (reply.readInt() == 0) { NowPlaying.fromSpd(null); return; }
            int fileType = reply.readInt();
            reply.readInt(); // list_id
            reply.readInt(); // listType
            reply.readInt(); // playIndex
            reply.readInt(); // playCount
            int status = reply.readInt();
            reply.readInt(); // playSpeed
            int repeat = reply.readInt();
            int shuffle = reply.readInt();
            int pos = reply.readInt();
            int dur = reply.readInt();
            reply.readLong(); reply.readLong(); reply.readLong(); // file, artist, album ids
            reply.readInt(); reply.readInt(); reply.readInt(); reply.readInt(); reply.readInt(); // parent, storage, ability, lyrics, select_parent
            reply.readLong(); reply.readLong(); // select artist/album
            String title = reply.readString();
            String artist = reply.readString();
            String album = reply.readString();
            String art = reply.readString();
            String path = reply.readString();
            if ((title == null || title.isEmpty()) && path != null && path.lastIndexOf('/') >= 0) {
                title = path.substring(path.lastIndexOf('/') + 1).replaceFirst("\\.[A-Za-z0-9]+$", "");
            }
            if (title == null || title.isEmpty()) { NowPlaying.fromSpd(null); return; }
            artPath = art != null && !art.isEmpty() && new java.io.File(art).isFile() ? art : null;
            JSONObject m = new JSONObject();
            m.put("title", title);
            m.put("artist", artist == null || artist.startsWith("<") ? JSONObject.NULL : artist);
            m.put("album", album == null ? JSONObject.NULL : album);
            m.put("pkg", "com.spd.spdmedia");
            m.put("appName", "Music");
            m.put("source", "spd");
            m.put("playing", status == STATUS_PLAYING);
            m.put("pos", pos);
            m.put("posAt", System.currentTimeMillis());
            m.put("dur", dur);
            m.put("rate", 1);
            m.put("shuffle", shuffle != 0);
            m.put("repeat", repeat);
            m.put("art", artPath == null ? JSONObject.NULL
                    : "https://" + MainActivity.HOST + "/spdart?k=" + Math.abs(artPath.hashCode()));
            NowPlaying.fromSpd(m);
        } catch (Exception e) {
            LiveState.put("spdMediaStatus", "error: " + e.getClass().getSimpleName());
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /** Sends a command; false when the service is not connected. */
    static boolean command(int cmd, int p1, int p2) {
        final SpdMediaClient me = instance;
        if (me == null || me.binder == null) return false;
        final int[] a = {cmd, p1, p2};
        me.h.post(new Runnable() {
            @Override public void run() {
                Parcel data = Parcel.obtain(), reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    data.writeInt(a[0]);
                    data.writeInt(a[1]);
                    data.writeInt(a[2]);
                    me.binder.transact(TX_SET_COMMAND, data, reply, 0);
                    reply.readException();
                } catch (Exception ignored) {
                } finally {
                    data.recycle();
                    reply.recycle();
                }
                me.h.postDelayed(new Runnable() { @Override public void run() { me.read(); } }, 250);
            }
        });
        return true;
    }

    /** Page action names to SPD commands. */
    static boolean action(String action) {
        switch (action) {
            case "toggle": return command(CMD_TOGGLE, 0, 0);
            case "play": return command(CMD_PLAY, 0, 0);
            case "pause": return command(CMD_PAUSE, 0, 0);
            case "next": return command(CMD_NEXT, 0, 0);
            case "prev": return command(CMD_PREV, 0, 0);
            default:
                if (action.startsWith("seek:")) {
                    try { return command(CMD_SEEK, 0, Integer.parseInt(action.substring(5))); } catch (NumberFormatException e) { return false; }
                }
                return false;
        }
    }
}
