# Open gaps

These items are deliberately marked as incomplete. Do not present them as
confirmed protocol behaviour.

| Area | Command | Known | Missing |
|---|---:|---|---|
| Alarm meanings | `0x39` | Header word plus count-prefixed flag lists | Bit names and the full list layout |
| System status | `0x15` | Field names from the app's status model | Byte offsets for the ~3988-byte block |
| SOC parameters | `0x1C` | Parser exists | Field layout and scaling |
| NTC configuration | `0x32` | Parser exists | Field layout and scaling |
| Extended identity | `0x3D` | Parser exists | Field layout and scaling |
| Fragmented frames | type `0x07` | Large payloads can be split | Incoming index/count semantics |
| Session/parallel fields | all | App sends `parallel=2`, generated session id | Which response bytes echo them |
| Sleep wake source | `0x83` | BLE may remain connectable after output turns off; one reconnect woke the BMS | Whether connection alone, GATT reads, or polling wakes it; how long advertising persists; whether wake is deterministic |
| Timed wakeup | `0x84` | Command mapped and serialized as a value | Units, accepted range and whether it can recover a sleeping BMS |
| BMS restart | `0x85` | Command mapped | Behaviour, recovery path and safe test conditions |
| Other models | all | One 4S unit tested | Variation across firmware and pack sizes |

## How to close each gap

1. Capture a response with a BLE sniffer or a phone-side GATT logger.
2. Verify the frame header, length, CRC and footer before decoding.
3. Compare offsets against known fields such as SOC, total voltage and cell
   voltages.
4. Change one physical condition at a time: charge/discharge current, cell
   imbalance, temperature, alarm state, connected packs.
5. Record the exact firmware/version block and pack configuration.
6. Sanitize serial numbers, MAC addresses, device names and timestamps before
   publishing a vector.

## Fragmentation note

Normal `0x10`-`0x14` responses fit in a single notification on the tested unit.
Large system-status and history payloads may arrive as type-7 fragments. The
reference decoder currently validates a complete frame only; it does not
reassemble fragments.

## Safety note

Do not experiment with protection thresholds, current limits, MOS control or
firmware update commands on a battery you rely on. Read-only telemetry is the
default scope of this project.

The one verified write action, `0x83=1`, turns off display and load output, but
it is not a guaranteed hard shutdown: BLE may remain active, and reconnecting
can wake the BMS and restore output. Never send it while the battery is
powering a critical load. If it must stay off, do not reconnect over BLE.
