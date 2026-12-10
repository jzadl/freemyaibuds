# Status

Last updated: 2026-12-09

This file is the single source of truth for what works, what is untested, and
what is intentionally missing. A feature is only marked **Done** when it is
implemented without stubs and has a defined failure path.

## Legend

- **Done** – implemented, builds, no fake data.
- **Untested** – implemented but not verified against physical glasses.
- **Planned** – designed but not implemented yet.
- **Blocked** – requires hardware or information that is not available.
- **Out of scope** – deliberately not implemented (safety or licensing).

## Phase 1 – Reverse engineering

| Item | State | Notes |
| --- | --- | --- |
| App inventory and vendor stack | Done | `docs/re-findings.md` |
| BLE UUIDs, framing, fragmentation | Done | `docs/protocol-ble.md` |
| BLE command / config key map | Done | `docs/protocol-ble.md` |
| Wi-Fi Direct handshake | Done | `docs/protocol-wifi-rtsp.md` |
| Media HTTP transfer format | Done | base URL from `0xE7`, `media.config` catalogue |
| RTSP start and endpoint delivery | Done | address arrives as a `0xE8` notification |
| Classic Bluetooth profile behaviour | Done | `docs/bluetooth-audio.md` |
| Cloud endpoints, keys, telemetry | Done | `docs/re-findings.md`, `docs/security.md` |
| Live-hardware validation | Blocked | no glasses available to the maintainer |

## Phase 2 – Replacement app

Implementation begins after the Phase 1 documentation commit. Nothing below is
hardware-validated yet.

| Feature | State | Notes |
| --- | --- | --- |
| Material 3 / dynamic colour UI | Planned | Compose, Material You on Android 12+ |
| Navigation and state management | Planned | Navigation Compose, `StateFlow` ViewModels |
| Permission onboarding (Android 12+) | Planned | BLE scan/connect, nearby Wi-Fi, notifications, camera |
| BLE scan with RSSI list | Planned | standard `BluetoothLeScanner` |
| Bonding with progress and retry | Planned | `createBond()` + `BOND_STATE_CHANGED` |
| GATT connect + MTU + notify setup | Planned | service `fdb3`, write `ff17`, notify `ff18` |
| Frame codec and reassembly | Planned | unit-testable pure Kotlin |
| Device info / battery / firmware | Planned | command `0x27`, TLV response |
| Volume read/write | Planned | `0x06`, `0x8E` |
| Brightness / screen / resolution | Planned | config command `0xF7` TLV |
| Recording time limits | Planned | config keys `0x82`, `0x83` |
| Take photo | Planned | command `0xE1` |
| Start / stop video recording | Planned | `0xE4` / `0xFA` |
| Wi-Fi Direct + RTSP live view | Planned | Media3 RTSP, TCP transport |
| Media catalogue + download | Planned | HTTP base from `0xE7` |
| Bluetooth devices hub | Planned | scan, bond, profile states, audio route |
| Active audio output display | Planned | `AudioManager.getDevices` + profile proxies |
| Background connection service | Planned | foreground service, connected-device type |
| Persistence of last device | Planned | DataStore |
| OTA / factory reset / pair wipe | Out of scope | safety policy |
| Vendor AI cloud assistant | Out of scope | requires vendor credentials; see decisions |

## Phase 3 – Extra features

Candidates are ranked in `docs/decisions.md`.

| Feature | State |
| --- | --- |
| Local recording library with playback | Planned |
| Live stream snapshot to gallery | Planned |
| Export diagnostics (redacted) | Planned |
| Per-device reconnect shortcut | Planned |
| On-device assistant with pluggable endpoint | Planned |
| Glasses text push (`0xFA`) | Planned |
| Media file deletion (`0xEB`) | Planned |

## Known limitations

- The RTSP URL is delivered by the glasses as a complete string. If a unit sends
  a bare `host:port/path`, the app normalises it by adding `rtsp://`.
- The media catalogue endpoint path is taken from the `0xE7` string. The app
  appends `media.config` only when the base does not already end in `/`.
- P2P role negotiation differs between Android vendors; the app accepts either
  role and always uses the group-owner address reported by the framework.
- No vendor cloud features (account, AI chat, translation, firmware metadata).
- No local Gradle toolchain is assumed; builds run in GitHub Actions.
