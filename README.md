# Band 9 Companion (`band9-custom-watchfaces`)

A lightweight, open-source Android companion app for the **Xiaomi Smart Band 9 Active** built for **minimal phone battery drain** — replacing heavy background apps with a strictly event-driven BLE V2 engine.

> **Unofficial community project, not affiliated with Xiaomi.** Use at your own risk.

---

## Why it saves phone battery
- **Hardware-managed BLE reconnect (`autoConnect = true`):** when the band goes out of range, the Bluetooth controller chip handles reconnection without waking the CPU out of Doze every minute.
- **Zero WakeLocks, zero continuous BLE scans, zero polling loops.**
- **100% event-driven bridges:** notifications (`NotificationListenerService`), calls, and music (`MediaSessionManager`) only wake for milliseconds when an actual event occurs.
- **Zero GPS in background:** weather uses [Open-Meteo](https://open-meteo.com/) with a saved city (no API key, no location tracking).
- **On-demand health sync:** steps, calories, distance, and heart rate are fetched only when you tap **Atualizar** (or once on connect).

---

## Features
- **Filtered App Notifications:** searchable checklist of installed apps, anti-spam/dedup filter, and bi-directional dismiss.
- **Incoming Calls:** caller name/number alert on the band + reject/mute call from the wrist.
- **Music Control:** live track title, artist, play/pause state, volume, and next/prev/play/pause/volume commands from the band.
- **Weather (Open-Meteo):** current weather + 6-day daily forecast in Celsius, without background GPS.
- **Alarms:** list, add, toggle, and delete alarms stored on the band.
- **Time Sync, Battery & Find Band / Find Phone:** automatic time/timezone sync, battery indicator, vibrate band, and ring phone from the band.
- **On-Demand Health Stats:** today's steps, kcal, distance, and heart rate.
- **Custom N69 Watchfaces (`.bin`, `CD AB 34 12`):** upload watchfaces built with [n69face-editor](https://github.com/bernardmotoni/n69face-editor), patch Face ID (`0x74`) to avoid cache collisions, and list/activate/delete faces on the band.

---

## Installation

- **GitHub Store / Obtainium:** add `https://github.com/pimentelleo/band9-custom-watchfaces`
- **Manual:** download the latest `.apk` from [Releases](https://github.com/pimentelleo/band9-custom-watchfaces/releases)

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
