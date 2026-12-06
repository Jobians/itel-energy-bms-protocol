# itel Energy BMS BLE protocol

Unofficial, reverse-engineered documentation and reference tooling for the
Bluetooth Low Energy telemetry protocol used by some itel Energy / BMS battery
packs.

This project is independent research. It is not affiliated with, endorsed by,
or supported by itel, its battery suppliers, or any related vendor. Product
names are used only to describe compatibility.

<p align="center">
  <img src="docs/images/reference-app.png" alt="BMS Battery Monitor reference app dashboard tested on an itel Energy IPB-12100" width="360">
</p>
<p align="center"><em>Android reference app dashboard tested on an itel Energy IPB-12100.</em></p>

## Contents

- [`PROTOCOL.md`](PROTOCOL.md) - the protocol notes: GATT layout, frame/CRC
  format, TLV commands, payload layouts and confidence tags.
- [`bms_protocol.py`](bms_protocol.py) - dependency-free Python encoder/decoder
  for request frames, status, cell voltages, temperatures and device info.
- [`android-reference/`](android-reference/) - small native Android app that
  scans for the BMS, subscribes to notifications, displays decoded telemetry
  and device identity, and includes a confirmation-gated BMS sleep/power-off
  action.
- [`docs/`](docs/) - research methodology, test vectors, extracted findings and
  open gaps.
- `LICENSE` - MIT for source code.
- `LICENSE-CC-BY-4.0` - CC BY 4.0 for documentation.

## Quick start

Python 3.10 or newer:

```bash
python3 bms_protocol.py --selftest
```

Decode a captured notification frame:

```bash
python3 bms_protocol.py "aa55020103020001010101000400110000db0755aa"
```

Build the Android reference app:

```bash
cd android-reference
gradle :app:assembleDebug
```

The debug APK is written to
`android-reference/app/build/outputs/apk/debug/app-debug.apk`.

The app targets Android 14+ behaviour, has `minSdk 24`, and uses only the
platform Android SDK (no Compose, AppCompat or third-party UI libraries). It
needs Bluetooth scan/connect permissions and, on Android 12+, the runtime
Bluetooth permissions.

## Protocol at a glance

| Item | Value |
|---|---|
| Service | `FF00` |
| Notify characteristic | `FF01` |
| Write characteristic | `FF02` |
| Notify descriptor | `2902` (CCCD) |
| Frame header | `AA 55` |
| Frame footer | `55 AA` |
| Checksum | CRC-16/CCITT-FALSE, big-endian |
| Multi-byte fields | big-endian |
| Battery summary command | `0x11` |
| Cell voltages command | `0x12` |
| Temperatures command | `0x14` |
| Device info command | `0x10` |

Confirmed on a real 4S unit:

- `FF02` needs write-without-response; write-with-response returns GATT status
  `3` (`GATT_WRITE_NOT_PERMITTED`).
- Status voltage and current use a fixed `/100` scaling.
- A frame with version `0x0201` still uses `/100`; the version does not select
  a different scale.
- `0x83=1` turns off display and load output on the tested IPB-12100, but it is
  not a deep shutdown. BLE may remain active and connectable; reconnecting can
  wake the BMS and restore output. The wake connection may drop with GATT
  status `8` before the display and load return.

See [`PROTOCOL.md`](PROTOCOL.md) for the full field tables and confidence
notes.

## Verification status

- Python self-test passes.
- Android debug and signed release builds pass, and lint reports no errors.
- Battery status, cell voltage and temperature layouts are confirmed from
  decompiled app logic, mock payloads and a real-unit status capture.
- Device-info strings, version pairs and the 114-byte value length are confirmed
  on a real unit; alarm bit meanings, system status and large fragmented payloads
  remain incomplete. See [`docs/open-gaps.md`](docs/open-gaps.md).

Runtime BLE testing requires physical hardware. There is no emulator substitute
for a real BLE GATT connection.

## Troubleshooting

**First connection times out (status 147).** The phone's Bluetooth can hold a
stale link from a previous session. Tap Connect a second time, which usually
works. If it still times out, turn phone Bluetooth off and on, then rescan. This
is a phone-side issue, not a BMS or protocol error.

## Safety and legal notes

- This is monitoring software, not a battery management or safety system. Do
  not use it as the only source of truth for charging, discharging, protection
  or emergency decisions.
- Writing arbitrary values to a BMS can damage the battery or create a safety
  hazard. The reference app exposes one write action, `0x83=1`
  (BMS power off/sleep), behind a confirmation dialog. It turns off display and
  load output, but BLE may remain connectable; reconnecting can wake the BMS.
  Do not rely on it as a service disconnect. Prefer read-only use unless you
  understand the protection settings and have a safe test setup.
- This repository does not contain vendor APKs, decompiled application code,
  extracted proprietary assets, signing keys, API keys or private captures.
  Findings are summarized in original words.
- If you use this work, you are responsible for complying with local law and
  any agreements that apply to your device.

## License

Source code is licensed under the [MIT License](LICENSE). Documentation and
protocol notes are licensed under
[Creative Commons Attribution 4.0](LICENSE-CC-BY-4.0).

Attribution: "itel Energy BMS BLE protocol research, Jobians, 2026."

These licenses permit commercial reuse. The "research" and "educational"
framing describes the project's purpose; it is not a noncommercial restriction.

## Contributing

Useful contributions are captures from other battery models, confirmation of
the open field offsets, and decoder improvements. Remove device names, MAC
addresses, serial numbers and any other personal identifiers before sharing a
capture. Do not submit decompiled vendor code or proprietary assets.
