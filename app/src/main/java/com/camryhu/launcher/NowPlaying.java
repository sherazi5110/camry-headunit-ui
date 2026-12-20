package com.camryhu.launcher;

import org.json.JSONObject;

/**
 * Chooses what the music card and Music page show, from three sources:
 *  - local:   this app's own player (MusicService)
 *  - spd:     the head unit's stock music player (SpdMediaClient)
 *  - session: any other app with a media session (Musify, Bluetooth...), needs notification access
 * Whatever is playing wins; when nothing plays, the last used one stays.
 */
final class NowPlaying {
    private static JSONObject local, spd, session;
    private static String last;
    static volatile String source; // "local", "spd", "session" or null

    private NowPlaying() {}

    static synchronized void fromLocal(JSONObject m) { local = m; if (playing(m)) last = "local"; publish(); }

    static synchronized void fromSpd(JSONObject m) { spd = m; if (playing(m)) last = "spd"; publish(); }

    static synchronized void fromSession(JSONObject m) { session = m; if (playing(m)) last = "session"; publish(); }

    private static boolean playing(JSONObject m) { return m != null && m.optBoolean("playing"); }

    private static JSONObject of(String k) {
        return "local".equals(k) ? local : "spd".equals(k) ? spd : "session".equals(k) ? session : null;
    }

    private static void publish() {
        String pick = null;
        if (playing(local)) pick = "local";
        else if (playing(spd)) pick = "spd";
        else if (playing(session)) pick = "session";
        else if (of(last) != null) pick = last;
        else if (local != null) pick = "local";
        else if (session != null) pick = "session";
        else if (spd != null) pick = "spd";
        source = pick;
        LiveState.put("media", of(pick));
    }

    /** Sends a page action (toggle, play, pause, next, prev, seek:ms) to the source shown. */
    static boolean command(android.content.Context c, String action) {
        String s = source;
        if ("local".equals(s)) {
            try {
                JSONObject o = new JSONObject();
                if (action.startsWith("seek:")) o.put("cmd", "seek").put("ms", Long.parseLong(action.substring(5)));
                else o.put("cmd", action);
                MusicService.command(c, o.toString());
                return true;
            } catch (Exception e) { return false; }
        }
        if ("spd".equals(s)) return SpdMediaClient.action(action);
        if ("session".equals(s)) return MediaListener.command(action);
        return false;
    }
}
