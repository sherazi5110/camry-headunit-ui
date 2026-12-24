package com.camryhu.launcher;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import org.json.JSONObject;

/** GPS position, heading and speed for the map and as a speed fallback. */
final class GpsSource implements LocationListener {
    private final Context ctx;
    private LocationManager lm;
    private boolean running;

    GpsSource(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    void start() {
        if (running) return;
        if (!hasPermission(ctx)) {
            LiveState.put("gpsStatus", "Location permission needed");
            retry();
            return;
        }
        lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null || !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            LiveState.put("gpsStatus", "GPS is off");
            retry();
            return;
        }
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this, Looper.getMainLooper());
        try {
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000, 0, this, Looper.getMainLooper());
        } catch (Exception ignored) { }
        Location last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (last != null) onLocationChanged(last);
        else LiveState.put("gpsStatus", "Waiting for GPS");
        running = true;
    }

    void stop() {
        stopped = true;
        retryUi.removeCallbacksAndMessages(null);
        if (lm != null && running) lm.removeUpdates(this);
        running = false;
    }

    /** Location may be switched on or allowed later: try again every 30 s until it works. */
    private final android.os.Handler retryUi = new android.os.Handler(Looper.getMainLooper());
    private boolean stopped;
    private void retry() {
        if (stopped) return;
        retryUi.removeCallbacksAndMessages(null);
        retryUi.postDelayed(new Runnable() { @Override public void run() { if (!stopped) start(); } }, 30000);
    }

    private long lastGpsFix;
    private Location prevFix;

    @Override
    public void onLocationChanged(Location l) {
        boolean isGps = LocationManager.GPS_PROVIDER.equals(l.getProvider());
        // Prefer GPS; use network positions only when GPS has been quiet.
        if (!isGps && System.currentTimeMillis() - lastGpsFix < 10000) return;
        if (isGps) lastGpsFix = System.currentTimeMillis();
        Weather.gotFix();
        JSONObject g = new JSONObject();
        try {
            g.put("lat", l.getLatitude());
            g.put("lon", l.getLongitude());
            if (l.hasBearing()) g.put("bearing", l.getBearing());
            if (isGps && l.hasSpeed()) g.put("speed", l.getSpeed() * 3.6);
            else if (isGps && prevFix != null) {
                // Some head unit GPS chips give no speed: use distance over time.
                double sec = (l.getTime() - prevFix.getTime()) / 1000.0;
                if (sec > 0.3 && sec < 10) g.put("speed", Math.min(250, l.distanceTo(prevFix) / sec * 3.6));
            }
            if (isGps) prevFix = l;
            g.put("acc", l.getAccuracy());
            g.put("at", System.currentTimeMillis());
        } catch (Exception ignored) { }
        LiveState.put("gps", g);
        LiveState.put("gpsStatus", null);
        if (g.has("speed")) Odometer.onSpeed(g.optDouble("speed"), false);
        if (isGps || l.getAccuracy() < 50) SpeedLimit.get(ctx).onFix(l.getLatitude(), l.getLongitude(), l.hasBearing() && l.getSpeed() > 2 ? l.getBearing() : Double.NaN);
    }

    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    @Override public void onProviderEnabled(String provider) { }

    @Override
    public void onProviderDisabled(String provider) {
        if (LocationManager.GPS_PROVIDER.equals(provider)) LiveState.put("gpsStatus", "GPS is off");
    }
}
