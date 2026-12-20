package com.camryhu.launcher;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Everything the pages show live (speed, GPS, music, directions, car data),
 * collected from the different sources and pushed to the WebView as JSON
 * patches. Keys match what web/runtime/live.js and the pages read.
 */
final class LiveState {
    interface Listener {
        void onPatch(JSONObject patch);
    }

    private static final JSONObject STATE = new JSONObject();
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private LiveState() {}

    static void put(String key, Object value) {
        JSONObject patch = new JSONObject();
        try {
            patch.put(key, value == null ? JSONObject.NULL : value);
        } catch (Exception ignored) {
            return;
        }
        apply(patch);
    }

    static void apply(JSONObject patch) {
        synchronized (STATE) {
            Iterator<String> it = patch.keys();
            while (it.hasNext()) {
                String k = it.next();
                try { STATE.put(k, patch.get(k)); } catch (Exception ignored) { }
            }
        }
        for (Listener l : LISTENERS) l.onPatch(patch);
    }

    static String snapshot() {
        synchronized (STATE) {
            return STATE.toString();
        }
    }

    static void addListener(Listener l) { LISTENERS.add(l); }

    static void removeListener(Listener l) { LISTENERS.remove(l); }
}
