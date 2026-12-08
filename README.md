# Smart NFC Emulator

[Русский](README.ru.md) · [GPL-3.0](LICENSE)

Smart NFC Emulator is a Kotlin app for rooted Android devices. It switches the NFC UID presented by a compatible phone when the phone enters or leaves a geofence. Use it with tags and readers you own or have permission to test.

## What it does

- **Location-based profiles.** Draw circles or freehand polygons on an OpenStreetMap map and choose separate profiles for entering and leaving each zone. The map highlights overlapping zones.
- **Recovery from missed location events.** Google Play services provides geofence events. A WorkManager job checks the location periodically and refreshes registrations. Android controls when background work runs.
- **Manual controls.** Switch profiles or restore the stock NFC configuration from the app. A Quick Settings tile and a home-screen widget also provide shortcuts.
- **Local configuration.** Keep NFC profiles and zones on the device, with JSON export and import. The interface is available in English and Russian and includes six themes.

## Device requirements

| Requirement | Details |
| --- | --- |
| Android | Android 10 (API 29) or later. This version targets Android 15 (API 35). |
| NFC | NFC and Host Card Emulation (HCE). UID switching also needs a controller and ROM that accept the module's configuration changes. |
| Root | Root access and a module manager that can mount the generated overlay, such as Magisk or KernelSU. |
| Geofences | Google Play services, enabled location services, and precise location with background access for switching while the app is closed. |

The app has configuration handlers for ST, NXP and some NCI implementations. Chip family alone cannot establish compatibility. Firmware, ROM and the reader all affect the result. Emulation is limited to the UID. [Android HCE documentation](https://developer.android.com/develop/connectivity/nfc/hce)

## Getting started

1. Install an APK you built from source or a signed APK from the repository's Releases tab when one is available.
2. Open **Module** to check root and NFC configuration detection. Follow the in-app setup on your test phone.
3. Create a test profile in **Cards** and use your own reader to verify it. Use **Stop** to return to the stock NFC configuration.
4. Open **Geofences**, grant location access, and draw a test zone. Assign an entry or exit profile and enable the zone. Background transitions can be delayed by Android.

## Build from source

Install **JDK 17** and the **Android SDK Platform 35**. If using the command line, point `ANDROID_HOME` at your SDK. Android Studio can also configure the SDK when you open the project. [Android Gradle Plugin 8.7 requirements](https://developer.android.com/build/releases/agp-8-7-0-release-notes)

```bash
./gradlew assembleDebug lintDebug testDebugUnitTest
```

In Windows PowerShell:

```powershell
.\gradlew.bat assembleDebug lintDebug testDebugUnitTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. To install it over an existing copy, Android requires the same signing key. GitHub Actions runs the build and lint on pushes to `main` and pull requests.

For distribution, run `assembleRelease` with the same wrapper and sign `app/build/outputs/apk/release/app-release-unsigned.apk` with your release key. Use the same release key for subsequent updates. [Android app signing](https://developer.android.com/studio/publish/app-signing)

## Data and diagnostics

Profiles and zones are saved in private app storage. JSON backups contain profile UIDs and geofence coordinates. The map requests tiles from OpenStreetMap, and automatic switching uses Google Play services for location. [OpenStreetMap attribution and license](https://www.openstreetmap.org/copyright)

For a compatibility report, include the phone model, ROM, Android version, root manager, NFC controller and app version. If you use the in-app diagnostic report, review it and remove private locations, tag identifiers and names before posting.

## License

Smart NFC Emulator is distributed under the [GNU General Public License, version 3](LICENSE).
