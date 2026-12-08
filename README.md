# Smart NFC Emulator

[Русский](README.ru.md) · [Download APK](https://github.com/0x91m0n/SmartNfcEmulator/releases/latest) · [GPLv3](LICENSE)

Smart NFC Emulator is a rooted Android app that changes your phone's NFC UID when you enter or leave a geofence. You can also switch profiles from the app, a Quick Settings tile, or a home-screen widget.

<p>
  <img src="docs/screenshots/cards.png" width="250" alt="NFC profiles screen">
  <img src="docs/screenshots/geofences.png" width="250" alt="Map with two geofences">
</p>

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).

## Set it up

1. Open **Module → Build & Install**, grant root access and reboot.
2. Add a profile under **Cards** and test it with your own reader. Tap **Stop** to return to the phone's stock NFC configuration.
3. Under **Geofences → New zone**, draw a circle or a polygon and pick profiles for entering and leaving. You can set either action on its own.

You'll need **Android 10+**, a root manager such as Magisk or KernelSU, and an NFC controller and firmware that support UID switching. For geofences, enable Google Play services and allow precise location in the background. Android can delay background events.

## Build it

With JDK 17 and Android SDK Platform 35 installed, run:

```sh
./gradlew assembleDebug
```

On Windows, run `.\gradlew.bat assembleDebug`. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.
