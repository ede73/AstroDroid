# AstroDroid

AstroDroid is an Android night-sky window. It uses the phone's orientation sensors to point a star map at the sky, with named stars, deep-sky objects, planets, and the Moon.

## Build

Open the project in Android Studio, or build a debug APK with:

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Using the sky view

AstroDroid shows a getting-started guide the first time it opens. Reopen it any time from the overflow menu (**⋮ → How to use**).

On first launch, allow approximate or precise location so the sky can be calculated for your area. If you deny access or the phone has not received a location fix, the view uses Mountain View, California as a fallback. You can grant location permission later in Android Settings; device location services must also be on for a local sky.

Hold the phone so its back points toward the part of the sky you want to explore, then move it to aim. AstroDroid follows the phone's orientation sensors and has no separate in-app calibration control. If the compass heading is inaccurate or drifts, calibrate the phone using its built-in compass procedure (often moving it in a figure eight); the steps depend on the device.

Pinch the sky to zoom. The displayed field of view changes from 120° to 15°. The top panel has toggles for stars, planets, galaxies, and names, plus a magnitude limit. Swipe up on the sky to hide the panel and swipe down to show it again; the panel includes the view controls as well as the heading, pitch, and roll readouts.

## Sky catalog

The bundled JSON catalog is generated with `python3 tools/import_sky_catalog.py`. It contains named stars selected from HYG Database v4.1 and the Messier objects from OpenNGC. Solar-system sprite definitions use the same object schema; current positions are calculated by the app.

Catalog data is licensed under CC BY-SA 4.0. For source attribution and license details, open the in-app **About & data credits** menu or read `app/src/main/assets/sky_catalog_license.txt`. The AstroDroid application source is MIT licensed; see `LICENSE`.

## Local horizon profiles

Create an obstruction profile with a live camera-guided sweep that takes overlapping photos as you turn, stitches them into a rough 360° panorama, and draws the measured horizon over the result for calibration. You can also import an existing panorama or edit individual azimuth/altitude points. The camera view marks which bearings each photo covered and warns if you turn too quickly. The active profile filters objects below your local skyline. Text profiles interoperate with Cartes du Ciel / SkyChart; a Stellarium landscape ZIP can also be exported. See [the horizon profile guide](docs/horizon-profiles.md) for capture and import instructions.

<img width="407" height="909" alt="image" src="https://github.com/user-attachments/assets/dcf774cb-6d4b-4cf1-b102-468f66c274fc" />
