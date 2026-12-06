# Unofficial itel Energy BMS BLE protocol

Independent research into the BLE telemetry protocol used by some itel Energy
battery packs. This is not affiliated with or endorsed by the vendor. Product
names are used only to describe compatibility.

Reversed from the vendor's Flutter Android app version 2.8.6 (AOT-compiled
Dart 3.12.2). This documents the read path needed to monitor battery voltage,
current, SOC, cell voltages and temperatures from a local dashboard.

Confidence tags:

- **[confirmed]** read directly from decompiled code and/or a mock payload
- **[inferred]** derived from code shape, standard UUID rules, or sanity checks
- **GAP** not recovered; the app itself does not expose it in the decompile

Reference implementations:

- `bms_protocol.py` - dependency-free Python encoder/decoder.
- `android-reference/` - native Android monitor that consumes the protocol.
- `docs/` - methodology, extracted notes, test vectors and open gaps.

---

## 1. BLE layer

- Service: `FF00`
- Notify characteristic: `FF01` (enable notifications / CCCD `2902`)
- Write characteristic: `FF02`
- Full UUIDs **[inferred]** (FlutterBluePlus 16-bit alias over the Bluetooth
  SIG base): `0000ff00-0000-1000-8000-00805f9b34fb`,
  `0000ff01-0000-1000-8000-00805f9b34fb`,
  `0000ff02-0000-1000-8000-00805f9b34fb`.
  The APK only contains the short strings `FF00`, `FF01`, `FF02`
  (`_ConnectedBmsChannel.prepare` @ `0x1a05328`), so verify the full UUIDs on
  your unit before hardcoding them.

Connection flow: connect -> discover services -> subscribe to `FF01` ->
write request frames to `FF02` -> parse frames from `FF01` notifications.

`FF02` write type **[confirmed on real unit]**: write-with-response returned
GATT status `3` (`GATT_WRITE_NOT_PERMITTED`), while write-without-response
succeeded. The client selects from the characteristic properties and retries
with `WRITE_TYPE_NO_RESPONSE` if the default write is rejected.

---

## 2. Frame layer

All multi-byte header fields are big-endian. A frame is:

| Offset | Size | Field | Notes |
|---:|---:|---|---|
| 0 | 2 | Header | `AA 55` |
| 2 | 2 | Version | `0x0200` / `0x0201` for type 3; `0x0100` for type 6; `0x0010` for type 7 |
| 4 | 1 | Type | `0x03` request (also accepted as response), `0x06`, `0x07` fragment |
| 5 | 1 | Parallel/metadata | app sends `0x02` |
| 6 | 2 | Session id | generated per send; echo/ignore for parsing |
| 8 | 1 | Flag | app sends `0x01` |
| 9 | 1 | Flag | app sends `0x01` |
| 10 | 2 | Payload length | length of the TLV block, big-endian |
| 12 | N | Payload | TLV entries (section 3) |
| 12+N | 2 | CRC16 | big-endian, see below |
| 14+N | 2 | Footer | `55 AA` |
| | | Total length | `16 + N` |

CRC **[confirmed]** from `ProtocolBuilder._serializeFrame` @ `0xd095b0` and
`ProtocolParser.parseFrame` @ `0xd1761c`:

- algorithm: CRC-16/CCITT-FALSE
- polynomial `0x1021`, init `0xFFFF`, no reflection, xorout `0x0000`
- computed over bytes `0 .. 12+N` (header + payload, excluding CRC/footer)
- transmitted high byte first (big-endian)

CRC reference:

```python
def crc16_ccitt(data: bytes) -> int:
    crc = 0xFFFF
    for b in data:
        crc ^= b << 8
        for _ in range(8):
            crc = ((crc << 1) ^ 0x1021) & 0xFFFF if crc & 0x8000 else (crc << 1) & 0xFFFF
    return crc
```

### Frame type / version

- Requests built by `BmsController` are `sendProtocolData(..., 3)`. With no
  explicit version, `ProtocolBuilder.buildFrame` selects `0x0201` for type 3.
  **[confirmed]**
- `BmsController._handleProtocolData` @ `0xd90088` accepts raw type `3` only.
  The warning text says `期望Type=0x6` but the actual compare is `cmp x4, #3`.
  Treat the wire type as `3` and the "6" message as a stale log string.
  **[confirmed by disassembly]** A real unit also responds with type `3` and
  version `0x0201`; voltage/current still use `/100`. A type-6 response would
  be dropped by the app.
- `ProtocolParser` accepts type 3 with version `0x0200`/`0x0201`, type 6 with
  `0x0100`, and type 7 with `0x0010`. **[confirmed]**
- For type 7, `ProtocolBuilder.buildFragmentedFrames` @ `0xd0833c` splits large
  payloads. **[GAP]** the incoming fragment header fields (index/total) are not
  decoded here; normal status/cell/temperature responses are small single
  frames, so this only matters for very large reads (e.g. system status,
  history records).

### Reference request frame (read battery status, cmd `0x11`)

Description from the app's serializer, CRC computed:

```
AA 55 02 01 03 02 00 01 01 01 00 04 00 11 00 00 DB 07 55 AA
```

Tagged bytes:

```
AA 55        header
02 01        version 0x0201
03           type = request
02           parallel/metadata (app default)
00 01        session id (app picks a value)
01 01        flags
00 04        payload length = 4
00 11 00 00  TLV: cmd 0x0011, length 0
DB 07        CRC16-CCITT-FALSE over the first 16 bytes
55 AA        footer
```

[inferred] offset 5 is the `parallel` flag (builder hardcodes `parallel: 2`).
It does not affect parsing; mirroring the app is safest.

---

## 3. TLV payload

`BmsTlvProtocol.parsePayload` @ `0xd04d38`:

```
repeat:
  cmd    u16 big-endian
  length u16 big-endian
  value  length bytes
```

One frame can carry several TLVs. Read requests use length `0`:

```
cmd_hi cmd_lo 00 00
```

Response frames carry one or more TLV entries; iterate until the payload is
exhausted.

---

## 4. Request commands

Read requests use a zero-length TLV value. From `BmsController.request*`
methods (each ends in
`sendProtocolData(controller, buildReadCommand(protocol, cmd), 3)`):

| Cmd | Decimal | Request method | Payload |
|---:|---:|---|---|
| `0x10` | 16 | `requestDeviceInfo` | device identity strings |
| `0x11` | 17 | `requestBatteryStatus` | pack summary |
| `0x12` | 18 | `requestCellVoltages` | cell count + mV list |
| `0x14` | 20 | `requestTemperatureInfo` | sensor count + temperatures |
| `0x16` | 22 | `requestCloudControl` | cloud control block |
| `0x17` | 23 | `requestOvervoltageProtection` | protection params |
| `0x18` | 24 | `requestUndervoltageProtection` | protection params |
| `0x19` | 25 | `requestChargeOvercurrentProtection` | protection params |
| `0x1A` | 26 | `requestDischargeOvercurrentProtection` | protection params |
| `0x1B` | 27 | `requestBalanceParameters` | balance params |
| `0x1C` | 28 | `requestSocParameters` | SOC params |
| `0x1D` | 29 | `requestSleepConfig` | sleep config |
| `0x1E` | 30 | `requestProtectionReleaseRecovery` | release/recovery |
| `0x1F` | 31 | `requestCurrentLimitParams` | current limit |
| `0x20` | 32 | `requestCurrentVoltageRequestLimit` | request limit |
| `0x21` | 33 | `requestForceChargeParams` | force charge |
| `0x22` | 34 | `requestFullChargeParams` | full charge |
| `0x23` | 35 | `requestTemperatureProtection` | temp protection |
| `0x24` | 36 | `requestMosStatusControl` | MOS status |
| `0x25` | 37 | `requestBmsSleepStatus` | sleep status |
| `0x26` | 38 | `requestBmsRestartStatus` | restart status |
| `0x27` | 39 | `requestSystemSettingsParams` | system settings |
| `0x28` | 40 | `requestTotalCapacityEnergy` | capacity/energy |
| `0x32` | 50 | `requestCellNtcConfig` | cell/NTC config |
| `0x33` | 51 | `requestInverterProtocolConfig` | inverter protocol |
| `0x35` | 53 | `requestBmsSystemTime` | BMS clock |
| `0x39` | 57 | `requestAlarmStatus` | alarm block |
| `0x3A` | 58 | `requestHistoryRecord` | history record |
| `0x3B` | 59 | `requestDebugMode` | debug mode |
| `0x3D` | 61 | `requestDeviceExtendedInfo` | extended identity |
| `0xE3` | 227 | `requestHistoryRecordCount` | history count |

The app's "read all" sequences:

`BmsDataService.readAllData` @ `0xd8f1e4`:
`0x16 -> 0x10 -> 0x3D -> 0x11 -> 0x39 -> 0x33`

`BmsCellsController._readAllData` @ `0xdc9b08`:
`0x10 -> 0x11 -> 0x12 -> 0x14`

It awaits a delay between requests (constant `pool_0x7df8`, exact value not
recovered). For a dashboard, poll `0x11` for the summary and `0x12`/`0x14`
less often; send the next request only after the previous response (or after
~200 ms).

Handler dispatch is authoritative in `BmsController._handleTlvPayload`
@ `0xd908f8`: `0x13` = parallel info, `0x15` = system status, `0x34` = DTU
info, `0x36` = charge/discharge switch, `0x37` = timed charge/discharge,
`0x38` = other services, `0x3C` = debug data, `0x2A-0x31` all route to
`_handleTemperatureProtectionParams`, `0xE5` is special-cased/ignored.

### Write command: BMS power off / sleep — cmd `0x83` **[confirmed on real unit]**

This project is primarily read-oriented, but one write command has been
verified. The vendor settings model maps `SLEEP_CONTROL` to command `0x83`, and
`BmsController.setParameter` serializes it with a one-byte value. On the tested
IPB-12100 it turns off the display and load output, but it is **not a deep
shutdown**: the BLE radio can remain active and connectable.

| Value | Effect |
|---:|---|
| `0x01` | Turns off display and load output. The active BLE link drops, but the BMS may remain connectable/advertising. Reconnecting BLE can wake it and restore output and display. |
| `0x00` | Vendor normal/cancel value **[inferred]**; accepted while awake with no visible effect. Its effect on a sleeping BMS is not established. |

Observed recovery: the physical power button works. Reconnecting over BLE also
woke the unit. The wake connection dropped after about 5 seconds with Android
GATT status `8` (`GATT_CONN_TIMEOUT`) as the display and load output returned.
A second connection then stayed up. BLE connection/activity is therefore a wake
source, and `0x83=1` should not be treated as a guaranteed hard shutdown. If the
battery must remain off, do not reconnect over BLE.

The vendor app's local BLE path did not expose this control in the tested
version. Do not treat it as a normal setting or expose it without a
confirmation step.

Power-off frame (`0x83 = 1`, session `1`, CRC computed):

```text
AA 55 02 01 03 02 00 01 01 01 00 05 00 83 00 01 01 30 51 55 AA
```

Tagged bytes:

```text
AA 55        header
02 01        version 0x0201
03           type = request
02           parallel/metadata
00 01        session id (varies per send)
01 01        flags
00 05        payload length = 5
00 83 00 01 01  TLV: cmd 0x0083, length 1, value 1
30 51        CRC16-CCITT-FALSE
55 AA        footer
```

The normal value produces the same frame with value `0x00` and CRC `0x2070`:

```text
AA 55 02 01 03 02 00 01 01 01 00 05 00 83 00 01 00 20 70 55 AA
```

`0x84` (timed wakeup) and `0x85` (BMS restart) are also mapped by the settings
model but were not tested and are not exposed by the reference app.

---

## 5. Battery status — cmd `0x11`

Layout from `BmsTlvProtocol.parseBatteryStatus` @ `0xda0a40`; names from
`BmsBatteryStatus.toString` @ `0x1782bf8`. Offsets are relative to the TLV
value (not the frame).

| Off | Type | Scale | Field |
|---:|---|---|---|
| 0 | u16 BE | /10 | SOC (%) |
| 2 | u16 BE | /100 | Total voltage (V) |
| 4 | i16 BE | /100 | Total current (A, signed; + charge / - discharge) |
| 6 | u16 BE | /100 | Remaining capacity (Ah) |
| 8 | u16 BE | /100 | Full charge capacity (Ah) |
| 10 | u16 BE | /10 | SOH (%) |
| 12 | u16 BE | raw | Cycle count |
| 14 | u16 BE | /10 | Design capacity (Ah) |
| 16 | u16 BE | raw | Balance flags |
| 18 | u16 BE | raw | Max cell voltage (mV) |
| 20 | u16 BE | raw | Min cell voltage (mV) |
| 22 | u8 | raw | Max cell voltage position |
| 23 | u8 | raw | Min cell voltage position |
| 24 | u16 BE | /10 | Max cell temperature (degC) |
| 26 | u8 | raw | Max cell temperature position |
| 27 | u16 BE | /10 | Min cell temperature (degC) |
| 29 | u8 | raw | Min cell temperature position |
| 30 | u16 BE | raw | Max cell voltage diff (mV) |
| 32 | u16 BE | /10 | Max cell temperature diff (degC) |
| 49 | u32 BE | raw | Cumulative charge capacity |
| 53 | u32 BE | raw | Cumulative discharge capacity |
| 57 | u32 BE | /100 | Cumulative charge energy |
| 61 | u32 BE | /100 | Cumulative discharge energy |
| 65 | u16 BE | /100 | Effective current (A) |
| 67 | u8 | raw | Work mode |
| 70 | u8 | raw | Master/slave flag |
| 71 | u8 | raw | Communication address |
| 72 | u32 BE | seconds | Production date: `DateTime(2000,1,1) + value s` |
| 76 | u8 | raw | Battery life status |

### Voltage/current scaling **[corrected by real capture]**

The divisor is **100** for voltage and current, including frames with version
`0x0201`:

```python
div = 100
total_voltage = u16 / div
total_current = i16 / div
```

The earlier version-based hypothesis (`0x0201` -> `/10`) was wrong. A real
device sent version `0x0201` with status voltage `0x0523` = 1315 and current
`-201`; decoding at `/100` gives **13.15 V** and **-2.01 A**, matching its four
reported cells at ~3290 mV (`4 x 3.29 = 13.16 V`). At `/10` the UI incorrectly
showed 131.50 V / -20.10 A.

The mock pack also decodes at `/100`: status value `0x12F2` = 4850 -> **48.5 V**.
Always sanity-check total voltage against `sum(cell voltages)`; if it is 10x
off, the payload was scaled differently.

### Mock decode

Value bytes (abridged through the temperature diff):

```
0357 12F2 00FA 09F6 0BB8 03B6 0064 012C
0000 1068 0ED8 00 01 0163 02 00FA 03 0190 0069
```

Decoded with `/100` for voltage/current:

```json
{
  "soc_pct": 85.5,
  "total_voltage_v": 48.5,
  "total_current_a": 2.5,
  "remaining_capacity_ah": 25.5,
  "full_capacity_ah": 30.0,
  "soh_pct": 95.0,
  "cycle_count": 100,
  "design_capacity_ah": 30.0,
  "max_cell_voltage_mv": 4200,
  "min_cell_voltage_mv": 3800,
  "max_cell_voltage_position": 0,
  "min_cell_voltage_position": 1,
  "max_cell_temperature_c": 35.5,
  "max_cell_temperature_position": 2,
  "min_cell_temperature_c": 25.0,
  "min_cell_temperature_position": 3,
  "max_cell_voltage_diff_mv": 400,
  "max_cell_temperature_diff_c": 10.5
}
```

---

## 6. Cell voltages — cmd `0x12`

`BmsTlvProtocol.parseCellVoltages` @ `0xda065c`:

```
u8    cell_count
u16be cell_count × cell voltage in mV
```

`BmsCellVoltage`: field `0x8` = count, field `0x10` = voltage list.

Mock: 16 cells, values like 3650, 3700, 3660, 3670, 3600, 3680, 3690, 3675 mV.
**[confirmed]**

---

## 7. Temperatures — cmd `0x14`

`BmsTlvProtocol.parseTemperatureInfo` @ `0xd9f77c`:

```
u8    sensor_count
i16be sensor_count × temperature / 10.0 degC
i16be mos_temperature           /10.0
i16be ambient_temperature       /10.0
i16be balance_temperature       /10.0
i16be busbar1_temperature       /10.0
i16be busbar2_temperature       /10.0
i16be busbar3_temperature       /10.0
i16be precharge_temperature     /10.0
```

`BmsTemperatureInfo`: `0x8` = sensor count, `0x10` = list, then fields
`0x14, 0x1c, 0x24, 0x2c, 0x34, 0x3c, 0x44` in the order above.
**[confirmed]** (mock verifies count + pairs; exact sample values were not
needed for the doc).

---

## 8. Other payloads

### Device info — cmd `0x10` **[confirmed]**

`BmsTlvProtocol.parseDeviceInfo` @ `0xda1768` returns: product id, serial
number, brand, hardware version, software version, protocol version, battery
code and manufacturer. The strings are NUL-terminated with start offsets:
product `0`, serial `16`, brand `36`, battery code `58`, manufacturer `98`.
The decompiled parser bounds them with `0..32`, `16..72`, `36..104`,
`58..196` and `98..228` before trimming at the first zero byte. The bounds
overlap because each field stops at its own NUL. A complete real capture passed
CRC validation and returned product id `IPB-12100`, brand `itel Energy` and
manufacturer `ChunYin`; the serial number and battery code also decoded but are
omitted here.

Version bytes are two-byte major/minor pairs at:

| Off | Field | Real value |
|---:|---|---|
| `52-53` | hardware version | `1.3` |
| `54-55` | software version | `1.10` |
| `56-57` | protocol version | `1.23` |

The real version block is `01 03 01 0A 01 17`. This confirms the
`parseDeviceInfo` offsets; the mock builder's `76-81` offsets are wrong and
should not be used as protocol evidence.

**Length note:** the real `0x10` value is 114 bytes (`0x72`) and the response
payload is 118 bytes (`0x76`). The decompiled parser's `228` outer bound is a
maximum slice, not a required payload length. `parse_device_info` clamps each
bound to the supplied value and stops at NUL, so 114-byte and longer values
decode without raising.

### Alarm status — cmd `0x39` (partial)

`BmsTlvProtocol.parseAlarmStatus` @ `0xd94024` builds an `AlarmStatus` from a
header word plus several count-prefixed byte lists (one list is flagged bit
values shifted left by 1, another is 8 entries). The full bit meaning table was
not recovered. **GAP.**

### System status — cmd `0x15` (gap)

`parseSystemStatus` @ `0xd9e658` is a ~3988-byte parser. Field names are known
from `BmsSystemStatus.toString` (parallel count, online count, total SOC,
voltage/current, capacities, average SOC/SOH, request currents/voltages, cell
min/max values and positions, ambient/MOS temps, cycle counts, status flags,
cumulative capacities) but the byte offsets were not mapped. **GAP.**

### SOC params (`0x1C`), NTC config (`0x32`), extended info (`0x3D`)

Parsers exist at `0xd9c8c8`, `0xd99d14` and `0xd9203c` but were not
interpreted. **GAP.**

---

## 9. Verification plan / open gaps

1. Capture one notification from a real unit. Confirm:
   - full 128-bit UUIDs
   - offset 5 semantics and whether the session id is echoed
2. Compare `total_voltage` with `sum(cell_voltages)`; the real unit confirmed
   `/100`, but keep the check for other firmware variants.
3. `0x10` strings, version pairs and the 114-byte length are confirmed on one
   unit; capture other models/firmware to check variation.
4. For alarm/system-status/history blocks, capture a payload and align it with
   `BmsSystemStatus.toString` / `AlarmStatus`.
5. Large reads may arrive as type-7 fragments; decode the fragment
   index/count fields before relying on `0x15` or history records.

---

## 10. Reference decoder

`bms_protocol.py` in this directory implements:

- `crc16_ccitt(data)`
- `build_read_frame(cmd, version=0x0201, parallel=2, session=1)`
- `parse_frame(bytes)` (validates header/CRC/footer)
- `parse_tlv(payload)`
- `parse_battery_status(value, voltage_divisor=100)`
- `parse_cell_voltages(value)`
- `parse_temperature_info(value)`
- `parse_device_info(value)`
- CLI: `python3 bms_protocol.py <hex bytes>` prints the parsed frame and TLVs

It has a self-test (`python3 bms_protocol.py --selftest`) that round-trips a
request frame and decodes the mock battery-status payload plus a synthetic
device-info value.

Additional reference material:

- [`docs/methodology.md`](docs/methodology.md) - how the protocol was recovered
  and what is deliberately not published.
- [`docs/research-notes.md`](docs/research-notes.md) - command grouping,
  response dispatch and field notes.
- [`docs/test-vectors.md`](docs/test-vectors.md) - request frame, mock status,
  real-unit check, cell/temperature and device-info vectors.
- [`docs/open-gaps.md`](docs/open-gaps.md) - unverified fields and capture plan.

---

## 11. Scope, safety and license

This is primarily monitoring research, not a battery management or safety
system. Do not rely on it for protection decisions, and do not write arbitrary
protection parameters without understanding the risks. The reference app
exposes one experimental write action, `0x83=1` (BMS power off/sleep), behind a
confirmation dialog. It turns off display and load output, but BLE may remain
active; reconnecting can wake the BMS. Do not rely on it as a service
disconnect.

Source code is MIT-licensed. This document is licensed under Creative Commons
Attribution 4.0. These licenses permit commercial reuse; the research framing
describes the project's purpose, not a noncommercial restriction.
