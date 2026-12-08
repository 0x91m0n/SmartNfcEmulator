# Smart NFC Emulator

[English](README.md) · [Скачать APK](https://github.com/0x91m0n/SmartNfcEmulator/releases/latest) · [GPLv3](LICENSE)

Smart NFC Emulator меняет NFC UID телефона при входе в геозону и выходе из неё. Профиль можно переключить и вручную: в приложении, с плитки быстрых настроек или с виджета.

<p>
  <img src="docs/screenshots/cards.png" width="250" alt="Экран с NFC-профилями">
  <img src="docs/screenshots/geofences.png" width="250" alt="Карта с двумя геозонами">
</p>

Карта © [участники OpenStreetMap](https://www.openstreetmap.org/copyright).

## Как настроить

1. Открой **Модуль → Собрать и установить**, выдай root-доступ и перезагрузи телефон.
2. Добавь профиль во вкладке **Карты** и проверь его на своём считывателе. Кнопка **Стоп** возвращает штатную конфигурацию NFC.
3. Открой **Геозоны → Новая зона**, нарисуй круг или многоугольник. Назначь профиль на вход, на выход или на оба события.

Нужны **Android 10+**, менеджер root вроде Magisk или KernelSU, а также NFC-контроллер и прошивка с поддержкой смены UID. Для геозон нужны сервисы Google Play и разрешение на точную геолокацию в фоне. Android может доставлять фоновые события с задержкой.

## Как собрать APK

Установи JDK 17 и Android SDK Platform 35, затем запусти:

```sh
./gradlew assembleDebug
```

В Windows используй `.\gradlew.bat assembleDebug`. Готовый APK лежит в `app/build/outputs/apk/debug/app-debug.apk`.
