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

## Notes

- All multi-byte values are big-endian.
- Signed current uses two's complement.
- The mock vector is synthetic; it is not a capture from a specific battery.
- Sanitize real captures before sharing them: remove names, MAC addresses and
  serial numbers.
