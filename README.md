# Band 9 Face Uploader (`band9-custom-watchfaces`)

A minimal, open-source Android utility for uploading custom **N69 (`.bin`)** watchfaces directly to the **Xiaomi Smart Band 9 Active** over Bluetooth Low Energy — with **zero background services, zero internet permission, and zero battery drain**.

Built as a clean companion tool for users who run [Gadgetbridge](https://gadgetbridge.org/) (or any other companion app) and want to install custom watchfaces created with [n69face-editor](https://github.com/bernardmotoni/n69face-editor) without needing the official Mi Fitness app.

> **Unofficial community project, not affiliated with Xiaomi.** Use at your own risk.

---

## Features

- **Direct BLE V2 protocol (`0xFE95` / `005e` / `005f`):** implements Xiaomi's `0xA5A5` framing (CRC-16/ARC), HMAC-SHA256 key derivation (`miwear-auth`), RFC 3610 AES-128-CCM confirmation, and AES-128-CTR V2 encryption.
- **Native N69 watchface support (`CD AB 34 12`):** reads embedded name (`0x0C..0x3C`) and Face ID (`0x74`), with a built-in **New ID** patcher to avoid cached-face collisions on the band.
- **On-band watchface manager:** list, activate, and remove user-installed watchfaces (helpful if the band reports `LOW_STORAGE` or `EXCEED_QUANTITY_LIMIT`).
- **Zero background drain:** no `INTERNET` permission, no `FOREGROUND_SERVICE`, no `WAKE_LOCK`, no trackers or proprietary SDKs.
- **Live BLE log:** copyable protocol trace for quick troubleshooting.

---

## Installation

### Via GitHub Store / Obtainium
- **GitHub Store:** search for `band9-custom-watchfaces` (or add `https://github.com/pimentelleo/band9-custom-watchfaces`) and tap **Install**.
- **Obtainium:** add `https://github.com/pimentelleo/band9-custom-watchfaces` to track and auto-update APKs from GitHub Releases.
- **Manual:** download the latest `.apk` from [Releases](https://github.com/pimentelleo/band9-custom-watchfaces/releases).

---

## Quick Start

1. **Disconnect** your Band 9 Active in Gadgetbridge / Notify first (BLE only allows one active GATT client at a time).
2. Open **Band 9 Face Uploader** and tap **Buscar** to pick your band's MAC address (or paste it manually).
3. Paste your band's **32-hex Auth Key** (the same key used by Gadgetbridge / Notify, with or without `0x`).
4. Tap **Conectar** and wait for `Conectado e autenticado ✓`.
5. Pick your `.bin` watchface (for example built with [n69face-editor](https://github.com/bernardmotoni/n69face-editor)), optionally tap **Novo ID** if replacing a previous build, and tap **Enviar para a Band 9 Active**.
6. Close the app and reconnect Gadgetbridge.

---

## Building from Source

Requirements: **JDK 17** and **Android SDK (API 36)**.

```bash
./gradlew testDebugUnitTest assembleDebug
```

### Signed Release Builds (CI / Local)

Configure the following GitHub Actions repository secrets before pushing a release tag (`git tag v1.0.0 && git push origin v1.0.0`):

- `SIGNING_KEYSTORE_BASE64`: base64-encoded `.jks` keystore
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

`dependenciesInfo` is explicitly disabled in `app/build.gradle.kts` for clean IzzyOnDroid / F-Droid compatibility.

---

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
