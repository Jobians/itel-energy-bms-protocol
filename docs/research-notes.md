# Extracted research notes

This file records useful findings that are more detailed than the main protocol
reference but do not belong in a field-by-field specification. All information
is paraphrased from analysis of the vendor app and from real-device behaviour.
See [`../PROTOCOL.md`](../PROTOCOL.md) for byte layouts and confidence tags.

## Command groups

The app exposes many read requests and a few settings writes. The
monitoring-relevant reads are:

| Command | Purpose |
|---:|---|
| `0x10` | Device identity strings and version block |
| `0x11` | Pack summary: SOC, voltage, current, capacity, limits |
| `0x12` | Cell count and millivolt readings |
| `0x14` | Sensor count, cell temperatures and fixed temperature probes |
| `0x15` | Large system-status block (not fully mapped) |
| `0x16` | Cloud/remote-control block |
| `0x17`-`0x1B` | Protection and balance parameters |
| `0x1C` | SOC parameters |
| `0x1D` | Sleep configuration |
| `0x1E` | Protection release/recovery |
| `0x1F`-`0x22` | Current/voltage limits, force charge, full charge |
| `0x23` | Temperature protection parameters |
| `0x24`-`0x26` | MOS, sleep and restart status |
| `0x27` | System settings |
| `0x28` | Total capacity/energy |
| `0x32` | Cell/NTC configuration |
| `0x33` | Inverter protocol configuration |
| `0x35` | BMS clock |
| `0x39` | Alarm status block (partial) |
| `0x3A` | History record |
| `0x3B` | Debug mode |
| `0x3D` | Extended device identity |
| `0xE3` | History record count |

The app's broad refresh sequence for summary data is:

```text
0x16 -> 0x10 -> 0x3D -> 0x11 -> 0x39 -> 0x33
```

The cell screen refresh sequence is:

```text
0x10 -> 0x11 -> 0x12 -> 0x14
```

For a dashboard, `0x11` is enough for the main numbers. Poll `0x12` and `0x14`
less often, and wait for the previous response or roughly 200 ms before sending
the next request.

## Control writes

The settings model maps several commands that are not part of the read-only
dashboard path:

| Command | Purpose | Status |
|---:|---|---|
| `0x83` | BMS sleep control | **Confirmed as soft power-off/sleep on IPB-12100; BLE may stay active** |
| `0x84` | Timed wakeup time | Mapped, not tested |
| `0x85` | BMS restart | Mapped, not tested |

`OtherParamsConfig` maps `SLEEP_CONTROL` to `0x83`. The settings writer builds a
one-byte value: `1` turns off display and load output and `0` is the vendor
normal/cancel value. On the tested unit, `0x83=1` cut display and output, and
the active BLE link dropped, but the BMS stayed connectable. Reconnecting over
BLE woke it within about 5 seconds; that connection timed out with status `8`
as the display and load returned, and a later connection stayed up. Treat BLE
connection as a wake source, not as a safe way to keep the pack off. The
official app's local BLE path did not expose this control in the tested version.

## Response dispatch

The notification handler recognizes more commands than the app's public request
methods expose. Besides the telemetry commands above, it handles parallel-pack
information, system status, DTU information, charge/discharge switches, timed
charge/discharge schedules, debug data and a block of temperature-protection
parameter commands.

## Battery summary fields

The `0x11` payload is the most useful block. It includes:

- SOC, total voltage, signed current, remaining/full/design capacity and SOH;
- cycle count and balance flags;
- max/min cell voltage, cell position, max/min temperature and position;
- max cell-voltage difference and max temperature difference;
- cumulative charge/discharge capacity and energy;
- effective current, work mode, master/slave flag and communication address;
- production date encoded as seconds since 2000-01-01;
- battery life status.

The real unit confirmed the `/100` voltage/current scale. Its status frame had
version `0x0201`, so do not use the version to choose a different divisor.

## Device identity

The `0x10` block contains product ID, serial number, brand, hardware version,
software version, protocol version, battery code and manufacturer. The string
fields are zero-padded and separated by fixed offsets. The version-byte offsets
remain uncertain because the decompiled parser and the mock builder disagree.
Do not trust the version numbers until confirmed with a capture.

## Alarms and system status

The alarm block (`0x39`) has a header word and several count-prefixed lists of
flags. Some flags are shifted before display. The bit meanings were not
recovered, so the reference decoder does not expose alarm names.

The system-status block (`0x15`) is large and contains parallel-pack counts,
aggregate SOC/voltage/current/capacity, average SOC/SOH, requested limits, cell
extrema, temperatures, cycle counts, status flags and cumulative energy. The
field names are known but the byte offsets are not yet mapped.

## Why this matters to other users

The useful part is not the vendor implementation. It is the ability to:

- identify the BLE service and write type;
- validate frame headers and CRC;
- decode the common telemetry commands without the vendor app;
- sanity-check decoded voltage/current against cell readings;
- know which fields are still unsafe to rely on.

That information is enough to build an independent monitor while keeping the
remaining gaps clearly marked.
