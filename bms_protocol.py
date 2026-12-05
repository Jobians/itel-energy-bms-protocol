#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Unofficial reference codec for the itel Energy BMS BLE protocol.

See PROTOCOL.md for the protocol notes and docs/ for test vectors.
"""

from __future__ import annotations

import json
import struct
import sys
from datetime import datetime, timedelta
from typing import Any

HEADER = b"\xAA\x55"
FOOTER = b"\x55\xAA"


def crc16_ccitt(data: bytes) -> int:
    crc = 0xFFFF
    for b in data:
        crc ^= b << 8
        for _ in range(8):
            crc = ((crc << 1) ^ 0x1021) & 0xFFFF if crc & 0x8000 else (crc << 1) & 0xFFFF
    return crc


def build_read_frame(
    cmd: int,
    version: int = 0x0201,
    parallel: int = 2,
    session: int = 1,
    flags: tuple[int, int] = (1, 1),
) -> bytes:
    payload = struct.pack(">HH", cmd, 0)
    frame = bytearray()
    frame += HEADER
    frame += struct.pack(">H", version)
    frame += bytes([3, parallel & 0xFF])
    frame += struct.pack(">H", session & 0xFFFF)
    frame += bytes([flags[0] & 0xFF, flags[1] & 0xFF])
    frame += struct.pack(">H", len(payload))
    frame += payload
    frame += struct.pack(">H", crc16_ccitt(bytes(frame)))
    frame += FOOTER
    return bytes(frame)


def parse_frame(data: bytes) -> dict[str, Any]:
    if len(data) < 16:
        raise ValueError(f"frame too short: {len(data)}")
    if data[:2] != HEADER:
        raise ValueError(f"bad header: {data[:2].hex()}")
    version, = struct.unpack_from(">H", data, 2)
    frame_type = data[4]
    parallel = data[5]
    session, = struct.unpack_from(">H", data, 6)
    flag1, flag2 = data[8], data[9]
    payload_len, = struct.unpack_from(">H", data, 10)
    total = 16 + payload_len
    if len(data) < total:
        raise ValueError(f"frame truncated: need {total}, got {len(data)}")
    payload = data[12 : 12 + payload_len]
    crc_rx, = struct.unpack_from(">H", data, 12 + payload_len)
    crc_calc = crc16_ccitt(data[: 12 + payload_len])
    footer = data[14 + payload_len : 16 + payload_len]
    if footer != FOOTER:
        raise ValueError(f"bad footer: {footer.hex()}")
    if crc_rx != crc_calc:
        raise ValueError(f"crc mismatch: rx={crc_rx:04x} calc={crc_calc:04x}")
    return {
        "version": version,
        "type": frame_type,
        "parallel": parallel,
        "session": session,
        "flags": [flag1, flag2],
        "payload_len": payload_len,
        "payload": payload,
        "crc": crc_rx,
        "total_len": total,
    }


def parse_tlv(payload: bytes) -> list[tuple[int, bytes]]:
    out: list[tuple[int, bytes]] = []
    off = 0
    while off + 4 <= len(payload):
        cmd, length = struct.unpack_from(">HH", payload, off)
        off += 4
        if off + length > len(payload):
            break
        out.append((cmd, payload[off : off + length]))
        off += length
    return out


def _u16(v: bytes, off: int) -> int:
    return struct.unpack_from(">H", v, off)[0]


def _i16(v: bytes, off: int) -> int:
    return struct.unpack_from(">h", v, off)[0]


def _u32(v: bytes, off: int) -> int:
    return struct.unpack_from(">I", v, off)[0]


def _cstring(value: bytes, start: int, end: int) -> str | None:
    if start >= len(value):
        return None
    stop = min(end, len(value))
    raw = value[start:stop]
    nul = raw.find(b"\x00")
    if nul >= 0:
        raw = raw[:nul]
    text = raw.decode("utf-8", errors="replace").strip()
    return text or None


def _version(value: bytes, major: int, minor: int) -> str | None:
    if minor >= len(value):
        return None
    high = value[major]
    low = value[minor]
    if high == 0 and low == 0:
        return None
    return f"{high}.{low}"


def parse_battery_status(value: bytes, voltage_divisor: float = 100.0) -> dict[str, Any]:
    if len(value) < 34:
        raise ValueError(f"battery status too short: {len(value)}")
    div = voltage_divisor
    out: dict[str, Any] = {
        "soc_pct": _u16(value, 0) / 10.0,
        "voltage_divisor": div,
        "total_voltage_v": _u16(value, 2) / div,
        "total_current_a": _i16(value, 4) / div,
        "remaining_capacity_ah": _u16(value, 6) / 100.0,
        "full_capacity_ah": _u16(value, 8) / 100.0,
        "soh_pct": _u16(value, 10) / 10.0,
        "cycle_count": _u16(value, 12),
        "design_capacity_ah": _u16(value, 14) / 10.0,
        "balance_flags": _u16(value, 16),
        "max_cell_voltage_mv": _u16(value, 18),
        "min_cell_voltage_mv": _u16(value, 20),
        "max_cell_voltage_position": value[22],
        "min_cell_voltage_position": value[23],
        "max_cell_temperature_c": _u16(value, 24) / 10.0,
        "max_cell_temperature_position": value[26],
        "min_cell_temperature_c": _u16(value, 27) / 10.0,
        "min_cell_temperature_position": value[29],
        "max_cell_voltage_diff_mv": _u16(value, 30),
        "max_cell_temperature_diff_c": _u16(value, 32) / 10.0,
    }
    if len(value) >= 77:
        out.update(
            {
                "cumulative_charge_capacity": _u32(value, 49),
                "cumulative_discharge_capacity": _u32(value, 53),
                "cumulative_charge_energy": _u32(value, 57) / 100.0,
                "cumulative_discharge_energy": _u32(value, 61) / 100.0,
                "effective_current_a": _u16(value, 65) / 100.0,
                "work_mode": value[67],
                "master_slave_flag": value[70],
                "communication_address": value[71],
                "production_date": (
                    datetime(2000, 1, 1) + timedelta(seconds=_u32(value, 72))
                ).isoformat(),
                "battery_life_status": value[76],
            }
        )
    return out


def parse_cell_voltages(value: bytes) -> dict[str, Any]:
    if not value:
        raise ValueError("empty cell voltage payload")
    count = value[0]
    need = 1 + 2 * count
    if len(value) < need:
        raise ValueError(f"cell voltages truncated: need {need}, got {len(value)}")
    cells = [_u16(value, 1 + 2 * i) for i in range(count)]
    return {"cell_count": count, "cell_voltages_mv": cells}


def parse_temperature_info(value: bytes) -> dict[str, Any]:
    if not value:
        raise ValueError("empty temperature payload")
    count = value[0]
    off = 1
    temps = []
    for _ in range(count):
        if off + 2 > len(value):
            raise ValueError("temperature list truncated")
        temps.append(_i16(value, off) / 10.0)
        off += 2
    names = [
        "mos_temperature_c",
        "ambient_temperature_c",
        "balance_temperature_c",
        "busbar1_temperature_c",
        "busbar2_temperature_c",
        "busbar3_temperature_c",
        "precharge_temperature_c",
    ]
    out: dict[str, Any] = {"sensor_count": count, "temperatures_c": temps}
    for name in names:
        if off + 2 > len(value):
            break
        out[name] = _i16(value, off) / 10.0
        off += 2
    return out


def parse_device_info(value: bytes) -> dict[str, Any]:
    return {
        "product_id": _cstring(value, 0, 32),
        "serial_number": _cstring(value, 16, 72),
        "brand": _cstring(value, 36, 104),
        "hardware_version": _version(value, 52, 53),
        "software_version": _version(value, 54, 55),
        "protocol_version": _version(value, 56, 57),
        "battery_code": _cstring(value, 58, 196),
        "manufacturer": _cstring(value, 98, 228),
    }


def decode_notification(
    data: bytes, voltage_divisor: float = 100.0
) -> list[dict[str, Any]]:
    frames = []
    off = 0
    while off + 16 <= len(data):
        if data[off : off + 2] != HEADER:
            off += 1
            continue
        if off + 12 > len(data):
            break
        payload_len, = struct.unpack_from(">H", data, off + 10)
        total = 16 + payload_len
        if off + total > len(data):
            break
        frame = parse_frame(data[off : off + total])
        tlvs = []
        for cmd, value in parse_tlv(frame["payload"]):
            entry: dict[str, Any] = {"cmd": cmd, "value_hex": value.hex()}
            try:
                if cmd == 0x10:
                    entry["device_info"] = parse_device_info(value)
                elif cmd == 0x11:
                    entry["battery_status"] = parse_battery_status(value, voltage_divisor)
                elif cmd == 0x12:
                    entry["cell_voltages"] = parse_cell_voltages(value)
                elif cmd == 0x14:
                    entry["temperatures"] = parse_temperature_info(value)
            except ValueError as exc:
                entry["error"] = str(exc)
            tlvs.append(entry)
        frame["tlvs"] = tlvs
        frame.pop("payload")
        frames.append(frame)
        off += total
    return frames


def _selftest() -> None:
    expected = bytes.fromhex("aa550201030200010101000400110000db0755aa")
    built = build_read_frame(0x11)
    assert built == expected, built.hex(" ")
    frame = parse_frame(built)
    assert frame["type"] == 3 and frame["version"] == 0x0201
    tlvs = parse_tlv(frame["payload"])
    assert tlvs == [(0x11, b"")]

    value = bytes.fromhex(
        "0357 12F2 00FA 09F6 0BB8 03B6 0064 012C "
        "0000 1068 0ED8 00 01 0163 02 00FA 03 0190 0069".replace(" ", "")
    )
    status = parse_battery_status(value)
    assert status["soc_pct"] == 85.5
    assert status["total_voltage_v"] == 48.5
    assert status["total_current_a"] == 2.5
    assert status["remaining_capacity_ah"] == 25.5
    assert status["full_capacity_ah"] == 30.0
    assert status["soh_pct"] == 95.0
    assert status["max_cell_voltage_mv"] == 4200
    assert status["min_cell_voltage_mv"] == 3800
    assert status["max_cell_temperature_c"] == 35.5
    assert status["min_cell_temperature_c"] == 25.0

    cells = parse_cell_voltages(bytes([3]) + struct.pack(">HHH", 3650, 3700, 3660))
    assert cells["cell_voltages_mv"] == [3650, 3700, 3660]

    temps = parse_temperature_info(bytes([2]) + struct.pack(">hh", 250, 260))
    assert temps["temperatures_c"] == [25.0, 26.0]

    device = bytearray(114)
    device[0:10] = b"TEST-MODEL"
    device[16:26] = b"SN00000001"
    device[36:48] = b"ExampleBrand"
    device[52:58] = bytes([1, 2, 3, 4, 5, 6])
    device[58:66] = b"BATT0001"
    device[98:108] = b"Example Co"
    info = parse_device_info(bytes(device))
    assert info["product_id"] == "TEST-MODEL"
    assert info["serial_number"] == "SN00000001"
    assert info["brand"] == "ExampleBrand"
    assert info["hardware_version"] == "1.2"
    assert info["software_version"] == "3.4"
    assert info["protocol_version"] == "5.6"
    assert info["battery_code"] == "BATT0001"
    assert info["manufacturer"] == "Example Co"
    assert parse_device_info(bytes(device) + b"\xff" * 114) == info
    assert not any(parse_device_info(bytes(114)).values())
    short = parse_device_info(bytes(device[:20]))
    assert short["serial_number"] == "SN00"
    assert short["brand"] is None
    assert short["hardware_version"] is None

    payload = struct.pack(">HH", 0x10, len(device)) + bytes(device)
    notification = bytearray(HEADER)
    notification += struct.pack(">H", 0x0201)
    notification += bytes([3, 2])
    notification += struct.pack(">H", 1)
    notification += bytes([1, 1])
    notification += struct.pack(">H", len(payload))
    notification += payload
    notification += struct.pack(">H", crc16_ccitt(bytes(notification)))
    notification += FOOTER
    decoded = decode_notification(bytes(notification))
    assert decoded[0]["tlvs"][0]["device_info"]["brand"] == "ExampleBrand"

    print("selftest ok")


def main(argv: list[str]) -> int:
    if not argv or argv[0] == "--selftest":
        _selftest()
        return 0
    raw = bytes.fromhex("".join(argv).replace(" ", ""))
    print(json.dumps(decode_notification(raw), indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
