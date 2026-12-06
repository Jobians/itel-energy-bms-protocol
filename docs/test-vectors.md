# Test vectors

These vectors are reconstructed from protocol analysis and a real-unit capture.
They are published as protocol facts, not as vendor source code.

## CRC and request frame

Request battery status (`0x11`) with version `0x0201`:

```text
AA 55 02 01 03 02 00 01 01 01 00 04 00 11 00 00 DB 07 55 AA
```

Expected:

- header `AA55`
- version `0x0201`
- type `0x03`
- payload length `4`
- TLV command `0x0011`, length `0`
- CRC `0xDB07`
- footer `55AA`

Run:

```bash
python3 bms_protocol.py "aa55020103020001010101000400110000db0755aa"
python3 bms_protocol.py --selftest
```

## BMS power-off / sleep write (`0x83`)

Tested on an `itel Energy IPB-12100` (firmware `1.10`, protocol `1.23`).

Power off / sleep:

```text
AA 55 02 01 03 02 00 01 01 01 00 05 00 83 00 01 01 30 51 55 AA
```

Normal/cancel value:

```text
AA 55 02 01 03 02 00 01 01 01 00 05 00 83 00 01 00 20 70 55 AA
```

Frame fields:

- type `0x03`
- payload length `5`
- TLV command `0x0083`, length `1`
- value `0x01` = power off, `0x00` = vendor normal/cancel value
- CRC `0x3051` for power off, `0x2070` for normal
- the session id varies per send; the frames above use session `1`

Observed behavior:

- `0x83=1` immediately turned off the display and load output.
- The active BLE connection dropped, but the BMS remained connectable and
  advertising.
- Reconnecting over BLE woke the BMS within about 5 seconds. That wake
  connection dropped with Android GATT status `8` (`GATT_CONN_TIMEOUT`), then
  the display and load output returned.
- A second connection stayed up after the BMS was awake.
- `0x83=0` was accepted while awake but had no visible effect. Its effect on a
  sleeping BMS is not established.
- `0x84` (timed wakeup) and `0x85` (restart) were not tested.

Do not send `0x83=1` on a battery powering a critical load. It is not a
guaranteed hard shutdown: BLE can remain active, and reconnecting may wake the
BMS and restore output. If the battery must stay off, do not reconnect over BLE.

## Battery status mock

Value bytes relative to the `0x11` TLV value:

```text
0357 12F2 00FA 09F6 0BB8 03B6 0064 012C
0000 1068 0ED8 00 01 0163 02 00FA 03 0190 0069
```

Expected decode with `/100` for voltage and current:

| Field | Value |
|---|---:|
| SOC | 85.5% |
| Total voltage | 48.5 V |
| Total current | 2.5 A |
| Remaining capacity | 25.5 Ah |
| Full capacity | 30.0 Ah |
| SOH | 95.0% |
| Cycle count | 100 |
| Design capacity | 30.0 Ah |
| Max cell voltage | 4200 mV |
| Min cell voltage | 3800 mV |
| Max cell position | 0 |
| Min cell position | 1 |
| Max cell temperature | 35.5 degC |
| Max temperature position | 2 |
| Min cell temperature | 25.0 degC |
| Min temperature position | 3 |
| Max cell-voltage difference | 400 mV |
| Max temperature difference | 10.5 degC |

## Real-unit status check

From a real 4S pack with version `0x0201`:

| Raw | Decode | Cross-check |
|---:|---:|---|
| voltage `0x0523` = 1315 | 13.15 V | four cells at ~3290 mV = ~13.16 V |
| current `-201` | -2.01 A | discharge direction |
| SOC field | app value | consistent with cell voltages |
| cell count | 4 | matches pack configuration |

This is the vector that corrected the earlier version-based scaling hypothesis.
The correct divisor is `100` for both voltage and current.

## Cell voltages

Payload for three cells:

```text
03 0E42 0E74 0E4C
```

Expected:

- count `3`
- cells `[3650, 3700, 3660]` mV
- min `3650` mV
- max `3700` mV
- delta `50` mV

## Temperatures

Payload with two cell sensors and zeroed fixed probes:

```text
02 00FA 0104 0000 0000 0000 0000 0000 0000 0000 0000
```

Expected:

- sensor count `2`
- cell temperatures `[25.0, 26.0]` degC
- MOS, ambient, balance, busbar 1-3 and precharge temperatures all `0.0`
  degC in this synthetic vector

## Device info

Synthetic 114-byte `0x10` value. Unused bytes are `00`, and each string is
NUL-terminated:

| Offset | Bytes | Decode |
|---:|---|---|
| `0x00` | `TEST-MODEL` | product id |
| `0x10` | `SN00000001` | serial number |
| `0x24` | `ExampleBrand` | brand |
| `0x34` | `01 02 03 04 05 06` | version pairs; offsets confirmed |
| `0x3a` | `BATT0001` | battery code |
| `0x62` | `Example Co` | manufacturer |

Expected decode:

| Field | Value |
|---|---|
| Product id / model | `TEST-MODEL` |
| Serial number | `SN00000001` |
| Brand | `ExampleBrand` |
| Hardware version | `1.2` |
| Software version | `3.4` |
| Protocol version | `5.6` |
| Battery code | `BATT0001` |
| Manufacturer | `Example Co` |

The version values in this synthetic vector are arbitrary; the real unit below
confirms their offsets. The decoder also accepts the same value padded to 228
bytes. Truncated values return only the fields that fit, and missing fields are
`null`.

## Real-unit device info check

From the Android reference app and a complete `0x10` frame from a real unit:

| Field | Value |
|---|---|
| Product id / model | `IPB-12100` |
| Brand | `itel Energy` |
| Serial number | withheld |
| Hardware version | `1.3` |
| Software version / firmware | `1.10` |
| Protocol version | `1.23` |
| Battery code | withheld |
| Manufacturer | `ChunYin` |

The capture is a 134-byte frame with a 118-byte payload and a 114-byte `0x10`
value; the CRC validated. This confirms the NUL-terminated string starts at
`0`, `16`, `36` and `98`, and the version pairs at `52-53`, `54-55` and
`56-57`. The mock builder's `76-81` offsets are incorrect. The serial number
and battery code are deliberately omitted and must not be published.

## Notes

- All multi-byte values are big-endian.
- Signed current uses two's complement.
- The mock vector is synthetic; it is not a capture from a specific battery.
- Sanitize real captures before sharing them: remove names, MAC addresses and
  serial numbers.
