# Status

Last updated: 2026-12-09 (correct build `4b490ae` verified on hardware: probe/coprocessor/info/photo/volume round-trips work; assembler resync for foreign packets, binary firmware formatting, FlowRow layouts, and media auto-sync+delete-after-download implemented — hardware retest pending; see `docs/debug-log.md`)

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

The full vertical slice now exists: Compose UI, navigation, manual DI,
repositories, BLE transport, Wi-Fi Direct, RTSP, HTTP media, foreground service,
and persistence. Protocol behaviour is still derived from static analysis and
has not been validated against physical glasses.

| Feature | State | Notes |
| --- | --- | --- |
| Material 3 / dynamic colour UI | Done | Compose BOM 2024.12, Material You on Android 12+, teal fallback |
| Navigation and state management | Done | Navigation Compose, one `MainViewModel` fed by repository `StateFlow`s |
| Permission onboarding (Android 12+) | Done | BLE scan/connect, nearby Wi-Fi, notifications, legacy storage |
| BLE scan with RSSI list | Untested | standard `BluetoothLeScanner`, radar animation, explicit empty/error states; advertised name read from the scan record, "Ray-Ban Meta" recognised as a glasses hint (confirmed advertisement, 2026-12-09) |
| Bonding with progress and retry | Untested | `createBond()` + `BOND_STATE_CHANGED`, cancellable UI state |
| GATT connect + MTU + notify setup | Untested | service `fdb3`, write `ff17`, notify `ff18` |
| Frame codec and reassembly | Done | pure Kotlin, unit tests cover fragmentation, batching, sequence wrap |
| Device info / battery / firmware | Untested | command `0x27`, TLV response merged into a snapshot |
| Volume read/write | Untested | `0x06`; writes use `0x8E` behind a confirmation dialog |
| Brightness / screen controls | Out of scope | removed from UI: this hardware has no display (user-confirmed 2026-12-09); config keys remain parsed if ever reported |
| Capture resolution | Untested | config key `0x93` shown under Capture (moved out of the removed Display card) |
| Recording time limits | Untested | config keys `0x82`, `0x83` |
| Take photo | Done | `0xE1`; hardware-confirmed working 2026-12-09 (single-frame command answered even before the fragment-size fix) |
| Start / stop video recording | Done | `0xE4` / `0xFB`; hardware-confirmed working 2026-12-09 |
| Wi-Fi Direct + RTSP live view | Untested | `0xE6` replies now assemble reliably after resync fix; `0xF2`/RTSP still to confirm on hardware | `0xE6` → `0xF2` → P2P → `0xE8`; Media3 RTSP over TCP |
| Live snapshot to gallery | Untested | `PixelCopy` from the player surface into MediaStore |
| Media catalogue + download | Untested | auto-sync interval + delete-after-download (`0xEB`) implemented; untested end-to-end until Wi-Fi session confirms | HTTP base from `0xE7`, catalogue parser, cancellable transfers |
| Local media library and playback | Done | Media3/ExoPlayer for video, `BitmapFactory` for images |
| Bluetooth devices hub | Untested | scan, bond, A2DP/HFP profile state, P2P peer list |
| Active audio output display | Untested | `AudioManager.getDevices`, `setCommunicationDevice` on API 31+ |
| Background connection service | Untested | foreground service, `connectedDevice` type |
| Persistence of last device and theme | Done | DataStore preferences, backup rules exclude DataStore |
| OTA / factory reset / pair wipe | Out of scope | safety policy; transport rejects the opcodes |
| Vendor AI cloud assistant | Out of scope | requires vendor credentials; see D-002 |

## Phase 3 – Extra features

Ranking is recorded in `docs/decisions.md` (D-013).

| Feature | State | Notes |
| --- | --- | --- |
| Local recording library with playback | Done | video via Media3, images via `BitmapFactory` |
| Live stream snapshot to gallery | Untested | saved to `Pictures/Better Glasses` on Android 10+ |
| Export diagnostics (redacted) | Done | cache file shared through the app FileProvider |
| Per-device reconnect shortcut | Done | saved address/name, reconnect button on Home |
| Media file deletion | Done | deletes only files inside the app media folder, with a dialog |
| Glasses text push (`0xFA`) | Out of scope | UI removed 2026-12-09: this hardware has no display (user-confirmed); protocol code retained but unreachable from UI |
| On-device assistant with pluggable endpoint | Planned | no vendor credentials; design deferred |

## Unit tests

Pure-Kotlin tests run on every push (`:app:testDebugUnitTest`):

- `FrameCodecTest` – framing, fragmentation, sequence wrap, partial chunks,
  interleaved notifications, reset.
- `TlvTest` – round trip, duplicate keys, truncation, size limits.
- `PayloadsTest` – volume layout, P2P TLV layout, device-info mapping, quality
  wire values.
- `MediaCatalogParserTest` – JSON array/object/text catalogue shapes.
- `EndpointNormalizerTest` – RTSP and HTTP URL normalisation.

Tests are not a substitute for hardware validation. The Android framework paths
(BLE, P2P, Media3, MediaStore) remain untested.

## Known limitations

- No physical glasses are available to the maintainer, so every BLE/Wi-Fi flow
  is marked **Untested**.
- The RTSP URL is delivered by the glasses as a complete string. If a unit sends
  a bare `host:port/path`, the app normalises it by adding `rtsp://`.
- The media catalogue endpoint path is taken from the `0xE7` string. The app
  appends `media.config` to the normalised base.
- P2P role negotiation differs between Android vendors; the app requests group
  owner intent 15 on Android 10+ but accepts either role and always uses the
  group-owner address reported by the framework.
- No vendor cloud features (account, AI chat, translation, firmware metadata).
- No local Gradle toolchain is assumed; builds and tests run in GitHub Actions.
