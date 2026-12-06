# Research methodology

This project documents a private BLE telemetry protocol by observing an Android
app and its interaction with real battery hardware. The goal is to publish
reusable protocol facts and reference code, not vendor implementation details.

## Evidence sources

1. **Static analysis of a locally obtained APK.** The vendor app is a Flutter
   application, so the BLE logic lives in the AOT-compiled Dart snapshot
   (`libapp.so`). String references, class/method symbols and decompiled control
   flow were used to recover frame construction, parsing offsets and command
   identifiers.
2. **Localization strings.** The app's own UI labels were used to give recovered
   commands human-readable names. Only short factual descriptions are published
   here; localization files are not redistributed.
3. **Mock payloads.** The vendor app contains test/mock payload builders. These
   were used to check field order and scaling before testing on hardware.
4. **Live hardware captures.** A real 4S battery pack was used to confirm the
   GATT UUIDs, notification behaviour, write type and voltage/current scaling.
5. **Cross-checks.** Total voltage is compared with the sum of cell voltages,
   and temperature values are checked against plausible ranges.

## Confidence labels

- **confirmed** - seen in decompiled logic and/or validated with a mock payload
  or real capture.
- **inferred** - consistent with the code shape, Bluetooth SIG conventions or
  sanity checks, but not directly verified on hardware.
- **GAP** - not recovered or not mapped to byte offsets.

`PROTOCOL.md` carries these labels per section and per field table.

## Artifact policy

The following are deliberately excluded from this repository:

- the vendor APK or any split APK;
- decompiled or reconstructed proprietary code;
- extracted images, localization files, fonts or other vendor assets;
- `.env` files, API keys, signing keys and private configuration;
- unsanitized device names, MAC addresses or serial numbers.

Useful facts are rewritten as original documentation and test vectors. If you
repeat this research, obtain the app through legitimate means and do not
redistribute its contents.

## Reproducing the work

1. Obtain a compatible battery and the vendor app through legitimate means.
2. Use a BLE scanner or the reference app to confirm service `FF00`, notify
   `FF01` and write `FF02`.
3. Subscribe to `FF01`, then send the read frame for command `0x11`.
4. Verify the CRC with `crc16_ccitt` and compare decoded voltage with the sum
   of cell voltages.
5. Capture additional responses for `0x12`, `0x14`, `0x10`, `0x39`, `0x15` and
   the configuration commands. Do not test the destructive `0x83=1` power-off
   unless the load is non-critical and a physical recovery method is available.
   The BMS may remain BLE-connectable after shutdown; reconnecting can wake it.
6. Sanitize captures before sharing: remove device names, MAC addresses,
   serial numbers, timestamps and location metadata.

## Limitations

- The protocol is not a published standard. Different firmware, pack sizes or
  OEM variants may use different fields or scaling.
- A single real unit is not enough to prove behaviour across all models.
- Some parsers were too large or too ambiguous to map without a larger set of
  aligned captures.
- This research is primarily read-oriented. Write commands for protection
  parameters are intentionally not implemented. The only write action exposed
  by the reference app is the destructive, confirmation-gated `0x83=1` BMS
  power-off/sleep. It turns off display and load output, but BLE may remain
  connectable and reconnecting can wake the BMS.
