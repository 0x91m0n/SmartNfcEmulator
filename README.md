# Smart NFC Emulator

[Русский](README.ru.md) · [GPLv3](LICENSE)

An Android app that switches NFC profiles when you enter or leave a zone on the map. You can also switch by hand from the app, a Quick Settings tile, or a widget.

<p>
  <img src="docs/screenshots/cards.png" width="250" alt="NFC profiles screen">
  <img src="docs/screenshots/geofences.png" width="250" alt="Map with two geofences">
</p>

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).

**Requirements** — Android 10+, root, and compatible NFC hardware and firmware. Geofences need Google Play services and background location access.

**Build** — With JDK 17 and Android SDK 35, run `./gradlew assembleDebug` or `.\gradlew.bat assembleDebug` on Windows.
