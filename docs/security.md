# Security and privacy

This document describes what the stock app collects, what the BLE protocol
protects, and the security posture of Better Glasses.

## Threat model

The glasses are a local accessory. The relevant threats are:

1. **Unauthorised control** by another BLE central in radio range.
2. **Eavesdropping** on live video, media, or microphone audio.
3. **Persistent lock-in** through vendor accounts or pairing records.
4. **Data collection** by the stock app and its third-party SDKs.
5. **Bricking** through unsupported OTA or factory-reset commands.

Better Glasses cannot fix firmware weaknesses. It avoids making them worse and
documents what the hardware exposes.

## BLE link security

| Property | Observation |
| --- | --- |
| Pairing | Just Works / numeric comparison, no app-level PIN |
| Link encryption | LE encryption after bonding, provided by the OS |
| Frame encryption | None; frames are plaintext |
| Checksum / MAC | None |
| Replay protection | 4-bit sequence counter only |
| Authentication of commands | None beyond the BLE bond |

The frame format is `[seq, command, type, frag, len, payload]` with no
cryptographic protection. Anyone bonded to the glasses can send control
commands. The stock app does not add an application-layer secret for local
control.

The vendor service key (`0x80`/`0x82`) gates **cloud** AI features, not local
control. Better Glasses therefore does not need it, and not having it does not
weaken local security.

### What the app does about it

- Uses the OS bond; never disables encryption or uses `TRANSPORT_LE` without
  bonding for writes.
- Refuses OTA, factory reset, and pair-record clearing.
- Shows persistent-setting changes with old and new values.
- Does not implement a hidden "debug command" path in release builds.
- Logs commands without payload contents for image/audio opcodes.

### What it cannot do

- Prevent another bonded phone from controlling the glasses.
- Encrypt the RTSP stream; the glasses serve it in the clear on the P2P link.
- Verify firmware authenticity.

## Wi-Fi and RTSP exposure

- P2P uses WPS PBC with no passphrase. The group is short-lived and has no
  internet uplink on the glasses side.
- RTSP is unauthenticated. Anyone on the P2P group can read the stream.
- The HTTP media server has no authentication and serves the device's files.
- The app tears the P2P group down when the session ends to reduce exposure.
- The app does not enable station mode with a user-supplied SSID by default;
  that path is documented but only used when the user asks for it.

## Identifiers

| Identifier | Where it lives | Better Glasses |
| --- | --- | --- |
| BLE MAC address | Android bond store | Read for connection only; never uploaded |
| Wi-Fi Direct MAC | `0xF2` notification | Used for P2P; never persisted |
| Serial number | Device info key `0x85` | Displayed, stored with the device record |
| Model | Device info key `0x86` | Displayed, stored |
| Firmware | Device info key `0x02` | Displayed |
| Advertising ID | Android | Not accessed |
| Account ID | Vendor cloud | Not used |

The only persisted device data is the address, display name, model, serial, and
firmware of the last connected glasses, plus user preferences. It stays in the
app's private DataStore and is removed by "Forget device" and by clearing app
data.

## Stock app data collection

The stock app includes:

- Sentry crash reporting (two DSNs, see `re-findings.md`).
- FitCloud account and health-data sync.
- `com.starburst.sdk` analytics/ads.
- MQTT push.
- Azure Speech and DuerOS voice processing when the assistant is used.
- NetEase Cloud Music integration.

Better Glasses contains none of these SDKs. The manifest requests no
`AD_ID` permission and no `QUERY_ALL_PACKAGES`.

## Network calls made by Better Glasses

| Destination | When | Data |
| --- | --- | --- |
| Glasses HTTP server (P2P) | Media catalogue / download | File names, file bytes |
| Glasses RTSP server (P2P) | Live view | Video/audio stream |
| User-configured assistant endpoint | Only if the user enables it in Phase 3 | Text/audio the user submits |

There is no default vendor endpoint, no analytics endpoint, and no crash
upload. The app works fully offline.

## Secrets and keys

No vendor keys, tokens, DSNs, or signing secrets are stored in the repository.
The release build is signed with the Android debug key until a real keystore is
added; this is stated in release notes and is acceptable for a hobby device
client, not for store distribution.

## Safety policy for device commands

| Category | Policy |
| --- | --- |
| Read-only queries | Allowed freely |
| Reversible settings (brightness, volume, screen, limits) | Explicit user action, old value shown |
| Bonding | User action, standard OS dialog |
| Pair-record clearing (`0x2F`) | Never sent |
| Factory reset (`0x24`) | Never sent |
| OTA (`0xED`) | Never sent |
| Unknown opcodes | Not exposed in release builds |

The enum in `CommandId.kt` contains the blocked opcodes for documentation, but
`GlassesRepository` has no method that can send them. `AbMateTransport` also
refuses the three blocked opcodes as a second line of defence.

## Privacy defaults

- No notification listener, no accessibility service, no usage stats.
- Camera permission is requested only when the user opens live view or takes a
  photo.
- Microphone permission is not requested by the core app; Phase 3 assistant
  recording asks at the point of use.
- Downloaded media goes to app-scoped storage; exporting to the gallery is an
  explicit action.
- Diagnostics export is redacted: addresses are truncated, no serial numbers,
  no Wi-Fi credentials, no file contents.

## Reporting a security issue

Open a private security advisory on the repository. Do not include device
serials, Wi-Fi credentials, or unredacted logs in public issues.
