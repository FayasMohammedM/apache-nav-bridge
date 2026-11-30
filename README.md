# Apache Nav Bridge

Lightweight, open-source Android companion app (pure Java) that mirrors live **Google Maps** turn-by-turn navigation to the **2025 TVS Apache RTR 160 2V** digital LCD instrument cluster over Bluetooth Low Energy (BLE) — replacing the official TVS Connect app with zero cloud sync, no account, and no `INTERNET` permission.

---

## Features

- **Google Maps Turn-by-Turn Mirroring:** Parses ongoing Google Maps notifications (with a 32×32 large-icon bitmap arrow classifier fallback when only the street name is shown) and encodes 20-byte V2 BLE navigation frames (`5A 4E` + `5B 4F`).
- **2-Second Cluster Heartbeat:** Keeps the bike's clock, date, signal, and phone battery bars synced via `5B 4A` + `5A F1`.
- **Live Bike Telemetry (`0x5354`):** Decodes Speed, RPM, Gear, Fuel Bars, Battery Voltage, and Engine Temperature from the cluster.
- **Riding-Focused UI (Light & Dark Themes):**
  - 10-segment RPM **Shift-Light Bar** (`ShiftLightView`)
  - Animated `0–120 km/h` **Speed Gauge** (`SpeedGaugeView`) + Gear badge & RPM readout
  - **Route Progress Bar** (`RouteProgressView`) + racing-stripe navigation card
  - **Arrival Summary** (`CheckeredFlagView` + Distance, Time, Avg/Top Speed)
  - In-app **System / Light / Dark** theme toggle + bonded bike MAC picker in Settings
- **Bike Care & Offline Owner's Manual (`MaintenanceActivity`):**
  - Exact 40-item Periodic Maintenance Schedule & Recommended Lubricants loaded from the 2025 Apache RTR 160 2V Owner's Manual (`assets/maintenance_schedule.json`), with odometer-based service stage detection and interval **Done** tracking.
  - 100% offline BM25 search across all 123 content pages (`assets/manual_chunks.json`) with synonym support, expandable full-page text, and keyword highlighting.
- **Background Reliability:** Foreground `connectedDevice` service, 3-second auto-reconnect, BLE write watchdog, telemetry throttling, and `PARTIAL_WAKE_LOCK` renewal.

---

## Verified BLE Protocol (2025 Apache RTR 160 2V)

Full reverse-engineering notes are documented in [PROTOCOL.md](PROTOCOL.md).

- **Primary Service UUID:** `5456534d-5647-5341-5342-454e544f5251`
- **Write Characteristic (`Phone → Bike`):** `0x5352`
- **Notify Characteristic (`Bike → Phone`):** `0x5354` (CCCD `0x2902`)
- **Frame Format:** 20 bytes (`[5A|5B] [DataID] [bytes 2..18 ^ 0xEB] [FF]`), with an 8-bit 1's-complement checksum at `byte[18]` on `5A 4E` and `5B 4F`.

---

## Project Structure

```text
apache-nav-bridge/
├── .github/workflows/build-apk.yml   # GitHub Actions CI (Gradle test + assembleDebug)
├── PROTOCOL.md                       # Reverse-engineered V2 BLE protocol specification
├── PROJECT_CONTEXT.md                # Project roadmap & hardware reference
├── parse_btsnoop.py                  # Zero-dependency Python 3 btsnoop HCI parser
└── android/
    ├── pom.xml                       # Maven build for pure-Java protocol/parser unit tests
    ├── build.gradle / settings.gradle
    └── app/src/
        ├── main/
        │   ├── assets/               # manual_chunks.json, maintenance_schedule.json
        │   └── java/com/apache/navbridge/
        │       ├── MainActivity.java
        │       ├── MaintenanceActivity.java
        │       ├── SettingsActivity.java
        │       ├── NavBridgeApp.java
        │       ├── ble/BleNavigationService.java
        │       ├── manual/           # ManualChunk, ManualSearchEngine (BM25)
        │       ├── nav/              # MapsNotificationListener, Parser, IconClassifier
        │       ├── protocol/         # TvsPacketEncoder, TvsTelemetryDecoder, ManeuverType
        │       └── ui/               # ShiftLightView, SpeedGaugeView, RouteProgressView, CheckeredFlagView, ThemeManager
        └── test/java/com/apache/navbridge/TvsPacketEncoderTest.java
```

---

## Build & Test

### 1. Run Pure-Java Unit Tests (Maven)
```bash
cd android
mvn test
```

### 2. Build Android APK (Android Studio / Gradle)
Open `android/` in **Android Studio** and run **Build → Build APK(s)**, or download the latest `app-debug.apk` artifact from the **Actions** tab on GitHub.

---

## Phone Setup (Android 13/14 & iQOO / Funtouch OS)

1. Install `app-debug.apk` (if Play Protect prompts on sideload, tap **More details → Install anyway**).
2. Enable **Notification Access** for *Apache Nav Maps Listener* (if greyed out on Android 13/14: **Settings → Apps → Apache Nav Bridge → ⋮ → Allow restricted settings**).
3. Disable battery restrictions (on iQOO / Funtouch OS: **Settings → Battery → Background power consumption management → High background power usage**).
4. Force-stop **TVS Connect** before connecting so it does not compete for the BLE link.

---

## Disclaimer

Unofficial, non-commercial open-source project. Not affiliated with TVS Motor Company. Always prioritize road safety and keep your eyes on the road.
