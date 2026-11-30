# Project Context: TVS Apache RTR 160 2V — Google Maps BLE Navigation Bridge

Act as my embedded systems, BLE reverse-engineering, and Android development partner. We are building a lightweight, standalone Android app (Kotlin) from scratch that replaces the unreliable official **TVS Connect / SmartXonnect** app by feeding live **Google Maps** turn-by-turn navigation directly to my **2025 TVS Apache RTR 160 2V** digital LCD instrument cluster over Bluetooth Low Energy (BLE).

---

## 1. Vehicle & Verified BLE Profile (from nRF Connect)
- **Motorcycle:** 2025 TVS Apache RTR 160 2V (Monochrome LCD cluster: turn-arrow icon + short text/ETA + distance; no TFT/map mirroring).
- **BLE Device Name:** `TVS2305250458`
- **BLE MAC Address:** `C0:63:80:0A:A9:3A` (already bonded to phone)
- **Custom Primary Service UUID:** `5456534d-5647-5341-5342-454e544f5251` (ASCII: `TVSMVGSASBENTORQ`)
- **Phone → Bike Write Characteristic:** `0x5352` (`WRITE`)
- **Bike → Phone Notify Characteristic:** `0x5354` (`NOTIFY`, CCCD `0x2902`, observed 20-byte zeroed payload)

---

## 2. Ground-Truth Capture Reference (Inside the Bug Report `.zip`)
I dropped an Android bug report `.zip` into this workspace containing a Bluetooth HCI snoop log (`btsnoop_hci.log`) recorded during a live TVS Connect navigation session on **2026-11-29**.

Use these exact observed screen values to correlate raw hex bytes:
- **Exact Timestamp:** `2026-11-29 23:12:01 IST` (`11:12 PM`)
- **TVS Connect App (Phone):**
  - Instruction: `Turn right`
  - Distance to turn: `206 m`
  - Total remaining / ETA: `234 m | 11:11 PM` (`0 hr 0 m`)
  - Phone status: `15%` battery, 4G signal
- **Apache LCD Cluster (Bike):**
  - Turn arrow icon: **Right turn arrow**
  - Line 1 text: `ETA - 11:12 PM`
  - Line 2 text: `200m` *(note rounding from 206 m to 200m)*
  - Clock: `11:12 PM`, Mode: `URBAN`, BT icon + signal bars + empty battery icon

---

## 3. Known TVS SmartXonnect Protocol Hints (Verify Against My Log — Do Not Assume)
Sibling TVS clusters (Ntorq/iQube) using the same `5456534d-...` service and `0x5352`/`0x5354` characteristics commonly exhibit:
- Fixed **20-byte frames**: `5A` or `5B` (byte 0 header) + 1-byte Data ID (byte 1) + 17-byte payload (bytes 2..18) + `FF` (byte 19 footer).
- **XOR `0xEB` obfuscation** on outbound payload bytes (`bytes 2..18 ^ 0xEB`).
- A repeating **keepalive / time-sync heartbeat** every 1–2 seconds, plus paired navigation packets (one for text/ETA/street and one for distance + turn-arrow opcode).

---

## 4. Roadmap & Step-by-Step Workflow
We are working in small, verified steps:

### Phase 1 — Reverse Engineer the Protocol (START HERE)
1. Unzip the bug report `.zip` in this folder and locate `btsnoop_hci.log` (and `btsnoop_hci.log.last` if present) under `FS/data/misc/bluetooth/logs/`.
2. Write and execute a zero-dependency Python 3 script (`parse_btsnoop.py`) to parse the btsnoop v1 HCI H4 binary format:
   - Convert btsnoop timestamps (microseconds since year 0; subtract `0x00dcddb30f2f8000` for Unix epoch) to **IST (UTC+5:30)**.
   - Reassemble/extract L2CAP CID `0x0004` (ATT) frames.
   - Parse ATT Read By Type Responses (opcode `0x09`) to map exact GATT handles for UUID `0x5352` (Write) and `0x5354` (Notify).
   - Dump all outbound ATT Write Requests (`0x12`) and Write Commands (`0x52`) between `23:08:00` and `23:16:00 IST` (and any initial handshake packets at connection start).
   - Output Timestamp (IST), Opcode, Handle, Length, Raw Hex, and an XOR-`0xEB` decoded view (both hex and printable ASCII) for 20-byte `5A`/`5B` frames.
3. Save the full filtered output to `decoded_writes.txt` and write a concise protocol breakdown (`PROTOCOL.md`) identifying:
   - Initial handshake / session startup packets (if any)
   - Repeating keepalive / clock / phone-status packets
   - Navigation packets around `23:12:01 IST` (exact byte offsets for turn-arrow opcode, distance `200m`, and `ETA - 11:12 PM`)
   - Whether any checksum or sequence counter exists

### Phase 2 — Live Hardware Verification (Before Writing Android Code)
- Once `PROTOCOL.md` is verified, generate a manual test hex payload (e.g., triggering a Right Turn arrow + custom distance/text) that I can write directly to characteristic `0x5352` via **nRF Connect** on my bike to confirm the LCD updates without TVS Connect running.
- If we need more turn-arrow opcodes (Left, U-turn, Straight, Roundabout, Destination), guide me on capturing one quick follow-up session to map the remaining enum values.

### Phase 3 — Build the Android Studio Bridge App (Kotlin)
Once the protocol is proven on hardware, scaffold a clean Android app with:
1. `NotificationListenerService` filtering `com.google.android.apps.maps` to extract live maneuver direction/icon, distance string, ETA, and street text.
2. Pure Kotlin protocol encoder (`TvsPacketEncoder.kt`) with unit tests matching our verified `PROTOCOL.md` byte frames.
3. Foreground BLE service using Android `BluetoothGatt` to connect to `TVS2305250458` (`5456534d-5647-5341-5342-454e544f5251`), maintain any required heartbeat, and write encoded navigation packets to `0x5352`.

---

### Phase 4 — Future Value Additions (Planned — On Hold Until User Manual Upload)
1. **User Manual Integration:** Parse the 2025 TVS Apache RTR 160 2V Owner's / User Manual (once uploaded) for official cluster icons, warnings, specs, and recommended intervals.
2. **KM-Based Maintenance Tips & Reminders:** Track odometer/trip distance (via `0x5354` telemetry or manual entry) and surface timely maintenance tips and service interval reminders based on the official manual.
