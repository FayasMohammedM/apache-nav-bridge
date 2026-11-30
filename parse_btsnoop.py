#!/usr/bin/env python3
"""
Zero-dependency btsnoop v1 (HCI H4) parser for TVS Apache RTR 160 2V BLE reverse engineering.
Parses HCI ACL packets, reassembles L2CAP CID 0x0004 (ATT) frames, maps GATT handles,
and decodes outbound ATT Write Requests (0x12) / Write Commands (0x52) with XOR 0xEB.
"""

import datetime
import glob
import os
import struct
import sys

BTSNOOP_EPOCH_DELTA = 0x00DCDDB30F2F8000  # microseconds between 0000-01-01 and 1970-01-01
IST_TZ = datetime.timezone(datetime.timedelta(hours=5, minutes=30))

ATT_OPCODES = {
    0x01: "ERROR_RSP",
    0x02: "MTU_REQ",
    0x03: "MTU_RSP",
    0x04: "FIND_INFO_REQ",
    0x05: "FIND_INFO_RSP",
    0x08: "READ_BY_TYPE_REQ",
    0x09: "READ_BY_TYPE_RSP",
    0x0A: "READ_REQ",
    0x0B: "READ_RSP",
    0x10: "READ_BY_GRP_TYPE_REQ",
    0x11: "READ_BY_GRP_TYPE_RSP",
    0x12: "WRITE_REQ",
    0x13: "WRITE_RSP",
    0x1B: "HANDLE_VALUE_NTF",
    0x1D: "HANDLE_VALUE_IND",
    0x52: "WRITE_CMD",
}


def btsnoop_ts_to_ist(ts_us: int) -> datetime.datetime:
    # Note: This device's btsnoop_hci / .cfa logger writes local IST wall-clock time
    # into the btsnoop timestamp field (verified against 5B 4A time-sync payload).
    unix_us = ts_us - BTSNOOP_EPOCH_DELTA
    sec, rem_us = divmod(unix_us, 1_000_000)
    return (datetime.datetime.fromtimestamp(sec, tz=datetime.timezone.utc) + datetime.timedelta(microseconds=rem_us)).replace(tzinfo=IST_TZ)


def xor_eb_decode(data: bytes) -> tuple[str, str]:
    """Decode bytes[2:19] with XOR 0xEB if 20-byte 5A/5B frame, else all bytes."""
    if len(data) == 20 and data[0] in (0x5A, 0x5B):
        decoded = bytes([data[0], data[1]]) + bytes(b ^ 0xEB for b in data[2:19]) + bytes([data[19]])
    else:
        decoded = bytes(b ^ 0xEB for b in data)
    hex_str = " ".join(f"{b:02X}" for b in decoded)
    ascii_str = "".join(chr(b) if 32 <= b <= 126 else "." for b in decoded)
    return hex_str, ascii_str


def parse_att_read_by_type_rsp(payload: bytes) -> list[dict]:
    """Parse ATT Read By Type Response (0x09) to extract characteristic declarations."""
    if len(payload) < 2:
        return []
    entry_len = payload[1]
    data = payload[2:]
    results = []
    if entry_len == 0:
        return results
    for i in range(0, len(data), entry_len):
        chunk = data[i : i + entry_len]
        if len(chunk) < entry_len:
            break
        decl_handle = struct.unpack_from("<H", chunk, 0)[0]
        # Characteristic declaration value: 1 byte props + 2 bytes value_handle + 2 or 16 bytes UUID
        if entry_len == 7:
            props = chunk[2]
            val_handle = struct.unpack_from("<H", chunk, 3)[0]
            uuid_16 = struct.unpack_from("<H", chunk, 5)[0]
            results.append({
                "decl_handle": decl_handle,
                "props": props,
                "value_handle": val_handle,
                "uuid": f"0x{uuid_16:04X}",
            })
        elif entry_len == 21:
            props = chunk[2]
            val_handle = struct.unpack_from("<H", chunk, 3)[0]
            uuid_bytes = chunk[5:21][::-1]
            u = uuid_bytes.hex()
            uuid_str = f"{u[0:8]}-{u[8:12]}-{u[12:16]}-{u[16:20]}-{u[20:32]}"
            results.append({
                "decl_handle": decl_handle,
                "props": props,
                "value_handle": val_handle,
                "uuid": uuid_str,
            })
    return results


def parse_btsnoop_file(filepath: str):
    with open(filepath, "rb") as f:
        header = f.read(16)
        if len(header) < 16 or header[:8] != b"btsnoop\x00":
            raise ValueError(f"Invalid btsnoop file: {filepath}")
        version, datalink = struct.unpack(">II", header[8:16])

        # Reassembly buffer per ACL connection handle: {conn_handle: (expected_len, bytearray, direction, ts)}
        reasm = {}
        char_map = {}  # value_handle -> dict
        att_writes = []
        att_notifies = []
        all_att_summary = []

        while True:
            rec_hdr = f.read(24)
            if len(rec_hdr) < 24:
                break
            orig_len, incl_len, flags, drops, ts_us = struct.unpack(">IIIIQ", rec_hdr)
            pkt = f.read(incl_len)
            if len(pkt) < incl_len:
                break

            # flags bit 0: 0 = sent (host -> controller), 1 = received (controller -> host)
            direction = "RX" if (flags & 0x01) else "TX"
            # flags bit 1: 0 = data, 1 = command/event
            if flags & 0x02:
                continue

            if datalink == 1002:  # H4
                if not pkt or pkt[0] != 0x02:  # 0x02 = HCI ACL Data
                    continue
                acl = pkt[1:]
            else:
                continue

            if len(acl) < 4:
                continue
            handle_flags, acl_len = struct.unpack_from("<HH", acl, 0)
            conn_handle = handle_flags & 0x0FFF
            pb_flag = (handle_flags >> 12) & 0x03
            acl_payload = acl[4 : 4 + acl_len]

            dt_ist = btsnoop_ts_to_ist(ts_us)

            # L2CAP reassembly
            if pb_flag in (0x00, 0x02):  # Start of L2CAP PDU
                if len(acl_payload) < 4:
                    continue
                l2cap_len, cid = struct.unpack_from("<HH", acl_payload, 0)
                l2cap_data = bytearray(acl_payload[4:])
                if len(l2cap_data) < l2cap_len:
                    reasm[conn_handle] = (l2cap_len, cid, l2cap_data, direction, dt_ist)
                    continue
                else:
                    l2cap_pdu = bytes(l2cap_data[:l2cap_len])
            elif pb_flag == 0x01:  # Continuation
                if conn_handle not in reasm:
                    continue
                l2cap_len, cid, buf, orig_dir, orig_dt = reasm[conn_handle]
                buf.extend(acl_payload)
                if len(buf) < l2cap_len:
                    continue
                l2cap_pdu = bytes(buf[:l2cap_len])
                direction = orig_dir
                dt_ist = orig_dt
                del reasm[conn_handle]
            else:
                continue

            if cid != 0x0004 or not l2cap_pdu:  # ATT CID = 0x0004
                continue

            opcode = l2cap_pdu[0]
            op_name = ATT_OPCODES.get(opcode, f"OP_0x{opcode:02X}")

            if opcode == 0x09:  # READ_BY_TYPE_RSP
                chars = parse_att_read_by_type_rsp(l2cap_pdu)
                for c in chars:
                    char_map[c["value_handle"]] = c

            if opcode in (0x12, 0x52) and len(l2cap_pdu) >= 3:
                attr_handle = struct.unpack_from("<H", l2cap_pdu, 1)[0]
                value = l2cap_pdu[3:]
                att_writes.append({
                    "dt": dt_ist,
                    "direction": direction,
                    "conn_handle": conn_handle,
                    "opcode": opcode,
                    "op_name": op_name,
                    "handle": attr_handle,
                    "value": value,
                })
            elif opcode in (0x1B, 0x1D) and len(l2cap_pdu) >= 3:
                attr_handle = struct.unpack_from("<H", l2cap_pdu, 1)[0]
                value = l2cap_pdu[3:]
                att_notifies.append({
                    "dt": dt_ist,
                    "direction": direction,
                    "conn_handle": conn_handle,
                    "opcode": opcode,
                    "op_name": op_name,
                    "handle": attr_handle,
                    "value": value,
                })

            all_att_summary.append((dt_ist, direction, conn_handle, op_name, len(l2cap_pdu)))

    return char_map, att_writes, att_notifies, all_att_summary


def main():
    workspace = os.path.dirname(os.path.abspath(__file__))
    cfa_files = sorted(glob.glob(os.path.join(workspace, "bt_hci_*.cfa")))
    if not cfa_files:
        log_file = os.path.join(workspace, "btsnoop_hci.log")
        if os.path.exists(log_file):
            cfa_files = [log_file]
    if not cfa_files:
        print("No btsnoop / .cfa log files found in", workspace)
        sys.exit(1)

    out_lines = []
    out_lines.append("=" * 100)
    out_lines.append("TVS APACHE RTR 160 2V - BTSNOOP ATT DECODE REPORT")
    out_lines.append("=" * 100)

    for fp in cfa_files:
        fname = os.path.basename(fp)
        char_map, att_writes, att_notifies, all_att = parse_btsnoop_file(fp)
        out_lines.append(f"\nFile: {fname}")
        if all_att:
            out_lines.append(f"Time span (IST): {all_att[0][0].strftime('%Y-%m-%d %H:%M:%S.%f')[:-3]} -> {all_att[-1][0].strftime('%Y-%m-%d %H:%M:%S.%f')[:-3]}")
        out_lines.append(f"Total ATT PDUs: {len(all_att)} | Writes (0x12/0x52): {len(att_writes)} | Notifications (0x1B/0x1D): {len(att_notifies)}")

        out_lines.append("\n--- Discovered GATT Characteristics (from ATT 0x09 Read By Type Response) ---")
        if char_map:
            for vh, info in sorted(char_map.items()):
                out_lines.append(
                    f"  Value Handle: 0x{vh:04X} (Decl: 0x{info['decl_handle']:04X}) | Props: 0x{info['props']:02X} | UUID: {info['uuid']}"
                )
        else:
            out_lines.append("  (None in this file - connection may have used cached GATT handles)")

        out_lines.append("\n--- Outbound ATT Writes (0x12 WRITE_REQ / 0x52 WRITE_CMD) [23:08:00 - 23:16:00 IST or all] ---")
        for w in att_writes:
            ts_str = w["dt"].strftime("%Y-%m-%d %H:%M:%S.%f")[:-3]
            raw_hex = " ".join(f"{b:02X}" for b in w["value"])
            dec_hex, dec_ascii = xor_eb_decode(w["value"])
            out_lines.append(
                f"{ts_str} IST | {w['op_name']:9s} (0x{w['opcode']:02X}) | Hdl: 0x{w['handle']:04X} | Len: {len(w['value']):2d} | RAW: {raw_hex}"
            )
            out_lines.append(
                f"{'':28s} | XOR 0xEB HEX: {dec_hex} | ASCII: {dec_ascii}"
            )

    out_path = os.path.join(workspace, "decoded_writes.txt")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(out_lines) + "\n")

    print(f"Wrote {out_path} ({len(out_lines)} lines)")


if __name__ == "__main__":
    main()
