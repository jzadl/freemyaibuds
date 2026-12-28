# Better Glasses

An independent, open Android and iOS client for the **AI smart glasses** sold with the
stock `com.topstep.aibuds` ("AiBuds", version 1.9.8) application.

The stock app is a Flutter application built on the Topstep WearKit / Bluetrum
(AB53xx) stack. Better Glasses re-implements the useful parts of that protocol
with native UIs — Kotlin/Jetpack Compose on Android, SwiftUI on iOS: device
discovery and bonding, battery and firmware information, display and recording
settings, Wi-Fi media transfer, and low-latency RTSP live video.

> **Status:** Phase 1 (reverse engineering and documentation) is complete.
> Phase 2 (the replacement application) is in progress on Android, and an iOS
> port lives in `ios/`. Nothing in this project has been validated against
> physical glasses yet. See `docs/status.md` for the exact feature state.

## Why

The stock application is closed source, account-locked, and ships a large amount
of third-party telemetry and AI infrastructure. Better Glasses is a clean,
auditable client that talks only to the glasses over Bluetooth LE, the glasses'
own Wi-Fi hotspot (Wi-Fi Direct on Android), and RTSP. It does not require the
vendor cloud account and does not implement firmware flashing or pairing wipes.

## Supported hardware

Target device: the AI smart glasses shipped with AiBuds 1.9.8 (Bluetrum AB53xx
family, BLE service `0000fdb3-0000-1000-8000-00805f9b34fb`).

Compatibility is detected at runtime from the advertised BLE service and the
device-info response. Other Bluetrum devices may work but are not a target.

## Build

Builds run on GitHub Actions only, for both platforms.

### Android

There is intentionally no checked-in Gradle wrapper binary so that the
repository stays free of opaque tooling; CI installs Gradle and the Android
SDK itself.

- Every push to `main` builds a debug APK and uploads it as a workflow artifact.
- Every `v*` tag builds a release APK and attaches it to a GitHub Release.

See `.github/workflows/build.yml`.

### iOS

The Xcode project in `ios/` is generated with XcodeGen from `ios/project.yml`,
so no `.xcodeproj` is checked in. CI runs the unit tests on a simulator,
archives a Release build and uploads `BetterGlasses-unsigned.ipa` as the
`better-glasses-ios-ipa` workflow artifact.

The IPA is unsigned on purpose: sign and install it with SideStore, AltStore,
or your own developer certificate.

See `.github/workflows/build-ios.yml`.

## Safety

These operations are deliberately **not** implemented:

- OTA / firmware flashing (`0xED`, `GlassStartOtaRequest`)
- factory reset (`0x24`)
- clearing the glasses pairing record (`0x2F`)

All commands that change persistent state are documented in `docs/protocol-ble.md` and are either read-only by
default or gated behind an explicit user action.

## Documentation

| Document | Contents |
| --- | --- |
| `docs/architecture.md` | App architecture and module layout |
| `docs/re-findings.md` | Stock app inventory, endpoints, keys, telemetry |
| `docs/protocol-ble.md` | BLE transport, framing, command reference |
| `docs/protocol-wifi-rtsp.md` | Wi-Fi Direct, HTTP media transfer, RTSP live video |
| `docs/bluetooth-audio.md` | Classic Bluetooth profiles and pairing behaviour |
| `docs/security.md` | Authentication, identifiers, privacy, lock-in |
| `docs/status.md` | Implemented / untested / planned features |
| `docs/decisions.md` | Engineering decisions and trade-offs |
| `docs/debug-log.md` | Root-cause analyses of every build or runtime failure |
| `docs/hardware-test.md` | Step-by-step bring-up script for first testing on physical glasses |

## License

MIT. See `LICENSE`.
