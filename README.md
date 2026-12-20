# Camry HU

A custom home screen for a 2019 Toyota Camry Ascent Hybrid (Australia, right-hand drive) on a 12.3" 1920×720 Android 9 head unit.

It runs the Home, Hybrid energy and Car settings designs offline in a full-screen WebView. The original SPD apps (radio, Bluetooth, camera, A/C, CAN-bus settings) stay installed and keep working; this app only replaces the home screen and can be removed at any time.

## Get the APK

Every push to `main` builds the app on GitHub. Download `CamryHU.apk` from the **latest** release, or from the build's artifacts under **Actions**.

## Install (laptop on the head unit's hotspot)

```
adb connect 192.168.43.1:7575
adb install -r CamryHU.apk
adb shell cmd package set-home-activity com.camryhu.launcher/.MainActivity
```

Press Home to see it.

### Go back to the original home screen

```
adb shell cmd package set-home-activity com.spd.home/.FullscreenActivity
```

To remove the app completely: `adb uninstall com.camryhu.launcher`

## Dock buttons

| Button | Opens |
|---|---|
| Music | SPD Media, then Musify or Metrolist |
| Phone | SPD Bluetooth phone |
| Camera | SPD 360 camera, then DVR |
| Navigation | Google Maps, then Offline Maps |
| All apps | App drawer (first tile: Car data log) |

## Car data (step 2 groundwork)

On start the app subscribes, read-only, to the head unit's car data service (`com.spd.carinfo`). It never sends commands to the car. Every value received is:

- shown on **All apps → Car data log**,
- written to logcat with tag `CamryHU.Car` (`adb logcat -s CamryHU.Car`),
- passed to the pages as `Car.on(function (id, value) { ... })`.

Open doors, switch lights, change gear and note which codes change. That list is what wires live data into the designs.

## Change the designs

The design pages live in `design/*.dc.html`, with their images in `design/img/`. `tools/convert.py` turns them into `app/src/main/assets/www/`, and `web/runtime/dc-lite.js` runs them. GitHub runs the converter on every build. To preview on a computer:

```
python3 tools/convert.py
python3 -m http.server -d app/src/main/assets/www 8000
```

Then open http://localhost:8000/BlueHome.html.
