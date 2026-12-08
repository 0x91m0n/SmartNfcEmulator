# Smart NFC Emulator

[English](README.md) · [GPLv3](LICENSE)

Приложение само переключает NFC-профиль, когда ты входишь в зону на карте или выходишь из неё. Вручную профиль можно сменить в приложении, с плитки или виджета.

<p>
  <img src="docs/screenshots/cards.png" width="250" alt="Экран с NFC-профилями">
  <img src="docs/screenshots/geofences.png" width="250" alt="Карта с двумя геозонами">
</p>

Карта © [участники OpenStreetMap](https://www.openstreetmap.org/copyright).

**Что нужно** — Android 10+, root и совместимый NFC-контроллер с подходящей прошивкой. Для геозон нужны сервисы Google Play и доступ к геолокации в фоне.

**Как собрать** — Установи JDK 17 и Android SDK 35, затем запусти `./gradlew assembleDebug` или `.\gradlew.bat assembleDebug` на Windows.
