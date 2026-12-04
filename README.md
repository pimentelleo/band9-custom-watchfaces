# Band 9 Companion (`band9-custom-watchfaces`)

A lightweight, open-source Android companion & on-device **Watchface Studio** for the **Xiaomi Smart Band 9 Active** (`M2435B1` / N69), built for **minimal phone battery drain** with a strictly event-driven BLE V2 engine and a hardware-verified native ARMv8-M watchface extension.

> **Unofficial community project, not affiliated with Xiaomi.** Use at your own risk.

---

## Why it saves phone battery
- **Hardware-managed BLE reconnect (`autoConnect = true` + Android Companion Device Manager):** when the band goes out of range, Android's Bluetooth controller chip handles presence & reconnection without waking the CPU out of Doze.
- **Zero WakeLocks, zero continuous BLE scans, zero polling loops.**
- **100% event-driven bridges:** notifications (`NotificationListenerService`), calls, media (`MediaSessionManager`), and calendar observer only activate while BLE is connected.
- **Zero GPS:** weather uses [Open-Meteo](https://open-meteo.com/) with a saved city or opt-in coarse Wi-Fi/cell location (`ACCESS_COARSE_LOCATION` only — never GPS or background location).
- **On-demand health sync:** steps, calories, distance, and heart rate are fetched only on connect or when you tap **Atualizar**.

---

## Features
- **On-Device Watchface Studio (21 Themes · 86 Palettes · 4 Layouts):**
  - Build custom Band 9 Active (`.bin`) watchfaces directly on your phone — from *Retro LCD*, *Nothing Dots*, *Cyber HUD*, *Terminal CRT*, *Flip Clock*, *Apollo DSKY*, *Sol Nascente (Ukiyo-e)*, *Metrô Suíço (Metrô SP / NYC / Tokyo / SBB)* to photo faces.
  - **Hardware-verified native ARMv8-M live widgets (`firmware_hook/`):** live digital seconds, 15-block `0..60` chronograph bar, `D S T Q Q S S` weekday indicator, blinking `:`, and opt-in native animations (*Pocket Bot* blinking eyes, *Virtual Pet* hop & pulsing heart, *Fita K7 80s* spinning reels, *Sonar Radar* pulsing contacts, *Synthwave 80s* twinkling stars).
  - **On-watch carousel support:** syncs unique 2-digit face IDs (`80..99`) across N69 header, filename, and internal `app.so` AMS identity (`dial_XX`).
- **Filtered App Notifications:** searchable app checklist, anti-spam dedup, bounded memory cache, and bi-directional dismiss.
- **Music Control:** live track/artist/state/volume sync and remote next/prev/play/pause/volume from the wrist.
- **Incoming Calls:** caller name/number alert + reject/mute from the band.
- **Weather (Open-Meteo):** current weather, 24h hourly, and 6-day daily forecast in Celsius — with optional zero-GPS coarse auto-location.
- **Calendar Sync:** syncs upcoming 7-day Android Calendar events (`wear_calendar.proto`) on connect, on changes, and at 2 configurable daily inexact windows (default `00:00` and `18:00`).
- **Alarms, Time Sync, Battery & Find Band / Find Phone.**

---

## Installation (Obtainium · GitHub Store · Direct APK)

- **Obtainium:** add `https://github.com/pimentelleo/band9-custom-watchfaces` (automatically tracks signed `.apk` releases)
- **GitHub Store:** search `Band 9 Companion` or `band9-custom-watchfaces`
- **Direct APK:** download the signed `band9-companion-v*.apk` from [Releases](https://github.com/pimentelleo/band9-custom-watchfaces/releases)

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
```

`dependenciesInfo` is explicitly disabled in `app/build.gradle.kts` for clean IzzyOnDroid / F-Droid compatibility.

---

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
