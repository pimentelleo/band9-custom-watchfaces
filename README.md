# Band 9 Companion (`band9-custom-watchfaces`)

A lightweight, open-source Android companion & on-device **Watchface Studio** for the **Xiaomi Smart Band 9 Active** (`M2435B1` / N69), built for **minimal phone battery drain** with a strictly event-driven BLE V2 engine and a 100% clean-room open-source **ARMv8-M Watchface Engine v3** (`firmware_engine/`).

> **Unofficial community project, not affiliated with Xiaomi.** Use at your own risk.

<p align="left">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.pimentel.band9uploader%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fpimentelleo%2Fband9-custom-watchfaces%22%2C%22author%22%3A%22pimentelleo%22%2C%22name%22%3A%22Band%209%20Companion%22%7D">
    <img src="https://img.shields.io/badge/Obtainium-Load%20App%20(1--Tap)-6A1B9A?style=for-the-badge&logo=android&logoColor=white" alt="Load in Obtainium" />
  </a>
  <a href="https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-companion-v2.15.0.apk">
    <img src="https://img.shields.io/badge/Android%20APK-v2.15.0-2E7D32?style=for-the-badge&logo=android&logoColor=white" alt="Download Android APK" />
  </a>
  <a href="https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe">
    <img src="https://img.shields.io/badge/PC%20Bridge%20(.exe)-Windows%20x64-0078D4?style=for-the-badge&logo=windows&logoColor=white" alt="Download Windows PC Bridge" />
  </a>
  <a href="https://github.com/pimentelleo/band9-custom-watchfaces/releases/latest">
    <img src="https://img.shields.io/badge/GitHub-Latest%20Release-24292F?style=for-the-badge&logo=github&logoColor=white" alt="Latest Release" />
  </a>
</p>

---

## Screenshots

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/01_home_dashboard.png" alt="Home Dashboard" width="260" /><br />
      <b>Dashboard &amp; Telemetry</b>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/02_features_companion.png" alt="Notifications, Weather &amp; Calendar" width="260" /><br />
      <b>Notifications, Music &amp; Weather</b>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/03_native_band_settings.png" alt="Native Band 9 Active Settings" width="260" /><br />
      <b>Native Band Settings &amp; Sensors</b>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/04_studio_gallery.png" alt="Watchface Studio Gallery" width="260" /><br />
      <b>Watchface Studio (39 Themes)</b>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/05_studio_style_fonts.png" alt="18 Native Fonts &amp; TTF/OTF Importer" width="260" /><br />
      <b>18 Fonts + .TTF/.OTF &amp; Outline</b>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/06_studio_gif_editor.png" alt="Animated GIF &amp; Position Sliders Editor" width="260" /><br />
      <b>Animated GIFs &amp; Position Sliders</b>
    </td>
  </tr>
</table>

---

## All 39 Preset Watchface Themes (158 Palettes)

Every watchface below is compiled on-device with our open-source **ARMv8-M Engine v3** (zero proprietary base files required) and supports swapping palettes, mixing any of the **18 digit fonts** (or imported `.ttf`/`.otf`), custom digit colors/outlines, and saving custom presets in the local gallery:

<p align="center">
  <img src="docs/screenshots/preset_themes_all_39.png" alt="All 39 Band 9 Active Preset Watchface Themes" width="100%" />
</p>

---

## Why it saves phone battery
- **Hardware-managed BLE reconnect (`autoConnect = true` + Android Companion Device Manager):** when the band goes out of range, Android's Bluetooth controller chip handles presence & reconnection without waking the CPU out of Doze.
- **Zero WakeLocks, zero continuous BLE scans, zero polling loops.**
- **100% event-driven bridges:** notifications (`NotificationListenerService`), calls, media (`MediaSessionManager`), DND sync, and calendar observer only activate while BLE is connected.
- **Zero GPS:** weather uses [Open-Meteo](https://open-meteo.com/) with a saved city or opt-in coarse Wi-Fi/cell location (`ACCESS_COARSE_LOCATION` only — never GPS or background location).
- **On-demand health sync:** steps, calories, distance, and heart rate are fetched only on connect or when you tap **Atualizar**.

---

## Features
- **On-Device Watchface Studio (39 Preset Themes · 158 Palettes · Clean-Room ARMv8-M Engine v3):**
  - Build custom Band 9 Active (`.bin`) watchfaces 100% offline with zero proprietary Xiaomi base `.bin` files — featuring dirty-tracked `1 Hz Eco` themes (0 LVGL calls on unchanged minutes), 60s chronographs, and low-power native ARM animations.
  - **Animated GIF & Photo Watchfaces:** pure-Kotlin GIF87a/89a decoder with full alpha transparency preservation, up to **12 animated frames** (with automatic `~535 KB` Band 9 Active safety cap, cropped **Palco 12q** / **Inteiro** viewports, and `60..500 ms` speed slider), free **Zoom (`0.5×–2.5×`) & X/Y Pan**, seamless **Backdrop color picker** (*Auto exact border*, Black, White, Palette, or free RGB/Hex), 4 clock sizes, free widget X/Y sliders, optional progress bar (**60s Seconds**, **Steps Goal**, or **Battery**), custom short caption, and `DD/MM` vs `MM/DD`.
  - **Built-in Online Sticker/GIF Search (BYOK) & Android Share:** search transparent Stickers & GIFs directly inside Studio using your own free **GIPHY** or **KLIPY** API key (stored locally only), paste a direct `.gif` URL without any key, or tap **Share → Band 9 Studio** from any browser/app.
  - **18 Native Digit Fonts + Custom `.TTF`/`.OTF` Importer:** mix any font across all 39 themes, photos, and GIFs, with free RGB/Hex digit colors and crisp pixel **Outline** mode.
  - **Unlimited Local Gallery (`★ Salvos`):** save complete themes, photos, animated GIFs, imported `.ttf`/`.otf` fonts, and layout settings on your phone to swap onto the band's limited flash storage in one tap.
  - **On-watch carousel support:** syncs unique 2-digit face IDs (`80..99`) across N69 header, filename, and internal `app.so` AMS identity (`dial_XX`).
- **Filtered App Notifications with Real App Icons & Xiaomi Emojis:** searchable app checklist, keyword blocklist, active time window, screen-off-only filter, on-demand real Android app icon upload (`MASS type 50`), automatic mapping of 88 native Xiaomi ROM emojis, and bi-directional dismiss.
- **Google Maps Turn-by-Turn Navigation on the Wrist:** intercepts active Google Maps navigation cards (`com.google.android.apps.maps`, zero extra GPS), classifies maneuver arrows from both PT-BR/EN text and Google Maps' 32×32 icon, formats crisp Band 9 alerts with distance/street/ETA, anti-spam milestone throttling (`500 m` / `200 m` / `50 m`), and auto-replaces/clears stale turn cards when you advance or finish the route.
- **Native Band 9 Active Controls & Battery-Max Sensors:** reorder/hide native Band app menu, independent Raise-to-Wake schedule, bidirectional Phone ↔ Band **Do Not Disturb (DND)** sync, Bluetooth HID **Camera Remote Shutter**, configurable **Daily Steps Goal** (synced to Band & Studio), and continuous HR / SpO2 / Stress / Standing sensor toggles with 1-tap Max Battery preset.
- **Music Control, VoIP Call Mute (Teams / Discord) & Windows PC Bridge:**
  - Live track/artist/state/volume sync from the wrist; automatically switches to **Mic Mute controls** during active VoIP calls on the phone (`AudioManager.OnModeChangedListener` + Teams/Discord notifications).
  - **Band 9 PC Bridge for Windows ([Download `.exe` v2.15.0](https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe) · [Latest Release](https://github.com/pimentelleo/band9-custom-watchfaces/releases/latest) · GitHub Store):** lightweight zero-dependency Windows system-tray agent over local Wi-Fi LAN (UDP discovery + PIN auth, zero cloud, zero idle phone battery drain) to mute your Windows microphone (WASAPI for Discord/Meet/Zoom), control **Microsoft Teams Local API** (mute + raise hand), adjust **Windows master volume**, and control **PC media playback** right from your Band 9 Active while staying paired to your phone. Includes built-in SHA-256 verified auto-update and quick download/share links directly inside the Android app.
- **Weather (Open-Meteo) & Calendar Sync:** current weather + 24h hourly + 6-day daily forecast (zero GPS), and 7-day Android Calendar event sync (`wear_calendar.proto`).
- **Alarms, Time Sync, Battery, Find Phone & Settings Backup (JSON).**

---

## Installation (Obtainium · GitHub Store · Direct APK · Windows PC Bridge)

- **Obtainium (1-tap quick load):** [**Load Band 9 Companion in Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.pimentel.band9uploader%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fpimentelleo%2Fband9-custom-watchfaces%22%2C%22author%22%3A%22pimentelleo%22%2C%22name%22%3A%22Band%209%20Companion%22%7D) — or add `https://github.com/pimentelleo/band9-custom-watchfaces` manually in Obtainium (automatically tracks signed `.apk` releases).
- **Windows PC Bridge (`.exe`):** [**Download `band9-pc-bridge-v2.15.0-windows-x64.exe`**](https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe) ([SHA-256](https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-pc-bridge-v2.15.0-windows-x64.exe.sha256) · [Latest Release](https://github.com/pimentelleo/band9-custom-watchfaces/releases/latest)) — also accessible inside the Android app under **Recursos → Controle do PC Windows** and **Config → Downloads & Atualizações**.
- **GitHub Store:** search `Band 9 Companion` or `band9-custom-watchfaces`
- **Direct Android APK:** [**Download `band9-companion-v2.15.0.apk`**](https://github.com/pimentelleo/band9-custom-watchfaces/releases/download/v2.15.0/band9-companion-v2.15.0.apk) or browse [Releases](https://github.com/pimentelleo/band9-custom-watchfaces/releases/latest)

**Release Signing Certificate (SHA-256):**
```text
3F:54:B5:BF:30:29:15:DD:73:20:D1:D8:B4:1F:D9:66:85:95:0E:33:57:D0:84:B5:16:F1:97:15:39:DF:26:F1
```

> **Note for testers upgrading from a local debug build:** because Release APKs are signed with the permanent release keystore (different from the Android debug key), uninstall any prior debug APK once before installing the signed Release APK via Obtainium / GitHub Store.

---

## Building from Source

Requirements: **JDK 17** and **Android SDK (API 36)**.

```bash
./gradlew testDebugUnitTest assembleDebug

# Mutation testing (PITest) on core crypto, BLE protocol, 2FA, navigation & N69 metadata (~25s)
./gradlew :app:pitest           # alias: :app:mutationTest -> app/build/reports/pitest/index.html

# Extended mutation audit across all 18 pure-JVM classes (protobuf, N69 builders, GIF decoder)
./gradlew :app:pitestFull       # -> app/build/reports/pitest-full/index.html
```

`dependenciesInfo` is explicitly disabled in `app/build.gradle.kts` for clean IzzyOnDroid / F-Droid compatibility.

---

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
