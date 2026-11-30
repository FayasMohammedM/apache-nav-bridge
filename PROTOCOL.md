# TVS Apache RTR 160 2V — Reverse-Engineered BLE Protocol

Derived from `bt_hci_20261129_230837_d.cfa` (extracted from `bugreport-2011i-TP1A.220624.014-2026-11-29-23-30-59.zip`), recorded during a live TVS Connect navigation session on **2026-11-29 23:09:54 – 23:12:48 IST**.

> **Timestamp Note:** This device's `.cfa` btsnoop logger records local IST wall-clock time directly in the btsnoop timestamp field (verified against the `5B 4A` time-sync payload `0B 09 39` = `11:09:57` and `1D 0B 1A` = `2026-11-29`).

---

## 1. GATT Handles & Connection Startup

Because the phone (`2011i`) was already bonded to `TVS2305250458` (`C0:63:80:0A:A9:3A`), Android used cached GATT handles for the custom service `5456534d-5647-5341-5342-454e544f5251`.

| Characteristic / Descriptor | UUID | Observed Handle | Direction / Usage |
| :--- | :--- | :--- | :--- |
| Write Characteristic | `0x5352` | `0x0022` | Phone → Bike (`ATT WRITE_REQ 0x12`, 20-byte frames) |
| Notify Characteristic | `0x5354` | `0x001E` | Bike → Phone (`ATT HANDLE_VALUE_NTF 0x1B`, 20-byte frames) |
| Notify CCCD | `0x2902` | `0x001F` | Phone → Bike (`01 00` written at `23:09:54.845 IST` to enable notifications) |

---

## 2. Frame Format, Obfuscation & Checksum

All application-layer packets written to `0x0022` (`0x5352`) are **fixed 20-byte frames**:

| Byte(s) | Field | Description |
| :--- | :--- | :--- |
| `0` | Header | `0x5A` or `0x5B` (sent in plaintext) |
| `1` | Data ID | Frame type identifier (`0x4A`, `0x4E`, `0x4F`, `0xF1`) (sent in plaintext) |
| `2..17` | Payload | 16 bytes, obfuscated on the wire via **`byte ^ 0xEB`** |
| `18` | Checksum / Pad | `0x00` on `5B 4A` / `5A F1`; **8-bit 1's-complement checksum** on `5A 4E` / `5B 4F`, also XOR'd with `0xEB` on the wire |
| `19` | Footer | `0xFF` (sent in plaintext) |

### Verified Checksum Formula (`5A 4E` and `5B 4F`)
Computed over the **decoded** (pre-XOR) bytes `0..17`:
```python
checksum = (~sum(decoded[0:18])) & 0xFF  # equivalent to 0xFF - (sum(decoded[0:18]) & 0xFF)
```
Verified against all captured `5A 4E` and `5B 4F` frames:
- `5A 4E 00 00 ... 00` → `~((0x5A + 0x4E) & 0xFF) = 0x57` (matches `57`)
- `5A 4E 00 C8 ... 00` → `~((0x5A + 0x4E + 0xC8 + 0xEA + 0x03 + 0x01 + 0xFF + 0x01) & 0xFF) = 0xA1` (matches `A1`)
- `5B 4F "Turn right"...` → `~((0x5B + 0x4F + sum(b"Turn right")) & 0xFF) = 0x6E` (matches `6E`)

---

## 3. Identified Frame Types

### A. Clock & Phone Status Heartbeat (`5B 4A`) — Every ~2.0 s
Example (`23:09:57.317 IST`):
- **Raw:** `5B 4A AA 93 EB EB E0 E2 D2 EA DB EF F6 E0 F1 EB EB EB EB FF`
- **Decoded:** `5B 4A 41 78 00 00 0B 09 39 01 30 04 1D 0B 1A 00 00 00 00 FF`

| Byte | Value | Meaning |
| :--- | :--- | :--- |
| `2` | `0x41` → `0x31` → `0x21` | Phone/session status flags (observed decrementing by `0x10` over session) |
| `3` | `0x78` | Constant (`120`) |
| `6` | `0x0B` (`11`) | Hour (12-hour format) |
| `7` | `0x09`..`0x0C` | Minute (`9`..`12`) |
| `8` | `0x39`..`0x3B`.. | Second (`0`..`59`) |
| `9` | `0x01` | AM/PM flag (`0x01` = PM) |
| `10` | `0x30` | Unknown status/battery/timezone byte |
| `11` | `0x04` | Signal / network indicator (`4` bars / 4G) |
| `12` | `0x1D` (`29`) | Day of month |
| `13` | `0x0B` (`11`) | Month (`11` = November) |
| `14` | `0x1A` (`26`) | Year - 2000 (`2026`) |
| `15..18` | `00 00 00 00` | Padding (no checksum) |

### B. Secondary Keepalive (`5A F1`) — Sent ~150 ms after `5B 4A`
Example (`23:09:57.488 IST`):
- **Raw:** `5A F1 EE EE EB E9 EB EB EB F6 E1 01 EB EA EB EB EB EB EB FF`
- **Decoded:** `5A F1 05 05 00 02 00 00 00 1D 0A EA 00 01 00 00 00 00 00 FF`
- Constant throughout the entire capture (86 packets). Likely app/session configuration or keepalive ack.

### C. Navigation Metrics & Turn Arrow (`5A 4E`)
- **Idle / Clear Navigation** (`23:10:56.790` and `23:12:43.729 IST`):
  - **Raw:** `5A 4E EB EB EB EB EB EB EB EB EB EB EB EB EB EB EB EB BC FF`
  - **Decoded:** `5A 4E 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 57 FF`
- **Active Navigation at `23:12:01 IST`** (`Turn right`, `206 m` → `200m`, `234 m` remaining, `ETA - 11:12 PM`):
  - **Raw:** `5A 4E EB 23 EB EB EB EB 01 E8 EA 14 EB EB EA EB EB EB 4A FF`
  - **Decoded:** `5A 4E 00 C8 00 00 00 00 EA 03 01 FF 00 00 01 00 00 00 A1 FF`

| Byte(s) | Value | Meaning |
| :--- | :--- | :--- |
| `2..3` | `00 C8` (`200`) | Distance to next turn in meters (big-endian `uint16`, rounded to `200m` on cluster) |
| `4..7` | `00 00 00 00` | Remaining time / ETA offset (0 hr 0 m → cluster displays `ETA - 11:12 PM` matching clock) |
| `8` | `0xEA` (`234`) | Total remaining distance (`234 m` on phone app) |
| `9` | `0x03` | Turn-arrow / maneuver opcode (`0x03` = **Right turn**; needs Phase 2 mapping for other icons) |
| `10` | `0x01` | Navigation active flag (`1`) |
| `11` | `0xFF` | Sub-field / unit or street flag (`0xFF`) |
| `14` | `0x01` | Navigation state flag (`1`) |
| `18` | `0xA1` | 1's-complement checksum (`(~sum(decoded[0:18])) & 0xFF`) |

### D. Navigation Instruction Text (`5B 4F`)
Sent paired with `5A 4E` during active navigation (`23:11:55.132 – 23:12:43 IST`):
- **Raw:** `5B 4F BF 9E 99 85 CB 99 82 8C 83 9F EB EB EB EB EB EB 85 FF`
- **Decoded:** `5B 4F 54 75 72 6E 20 72 69 67 68 74 00 00 00 00 00 00 6E FF`
- **ASCII (`bytes[2..17]`):** `"Turn right"` (null-padded to 16 bytes)
- **Byte `18`:** `0x6E` (`(~sum(decoded[0:18])) & 0xFF`)

---

## 4. Phase 2 — Ready-to-Test Payloads for nRF Connect

Write these 20-byte hex payloads to characteristic **`0x5352`** (handle `0x0022`) on `TVS2305250458` after enabling notifications on `0x5354` (`0x0100` on CCCD `0x2902`):

1. **Replay exact Right Turn (`200m`):**
   - `5A4EEB23EBEBEBEB01E8EA14EBEBEAEBEBEB4AFF` (`5A 4E` metrics + Right Turn)
   - `5B4FBF9E9985CB99828C839FEBEBEBEBEBEB85FF` (`5B 4F` `"Turn right"`)
2. **Clear Navigation:**
   - `5A4EEBEBEBEBEBEBEBEBEBEBEBEBEBEBEBEBBCFF` (`5A 4E` all-zero clear frame)
