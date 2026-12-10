# Decisions

Architecture and product decisions, with the reasoning behind them. New
decisions are appended; superseded decisions are marked rather than deleted.

## D-001 – Target the Bluetrum ABMate protocol directly

**Decision:** Implement the glasses protocol natively instead of embedding the
stock WearKit AARs.

**Why:** The stock SDK is obfuscated, ships RxJava, ObjectBox, and vendor cloud
dependencies, and includes OTA paths we must not expose. The wire protocol is
small and fully observable. A native implementation is auditable and keeps the
APK small.

## D-002 – No vendor account, no vendor AI cloud

**Decision:** The app works without a Topstep/FitCloud account. AI cloud
features (`wss://ai-test.topstepht.com/v1/realtime`, `/v1/auth/device`) are not
called.

**Why:** Those endpoints require vendor-issued credentials and device
activation. Reusing them would be brittle and would leak user audio to an
unrelated account system. The app instead focuses on local device control and
leaves assistant integration behind a future pluggable provider.

## D-003 – Media3 for RTSP instead of bundling VLC/FFmpeg

**Decision:** Use `androidx.media3` ExoPlayer with the RTSP module.

**Why:** The stock app ships both LibVLC and an FFmpeg-based player. Media3 is
maintained by Google, plays RTSP over TCP, supports low-latency flags, and adds
far less binary size than LibVLC. Hardware decoding is handled by the platform.

## D-004 – Standard Android Bluetooth APIs only

**Decision:** Use `BluetoothLeScanner`, `BluetoothGatt`, `BluetoothAdapter`,
and profile proxies. Do not call hidden/system APIs for profile connection.

**Why:** Hidden APIs break on new Android releases and are blocked for Play
distribution. Consequences: bonding works everywhere; HFP communication routing
can be selected with `AudioManager.setCommunicationDevice`; A2DP media routing
is handed to the system Bluetooth UI. This is documented in the UI.

## D-005 – Manual dependency injection

**Decision:** A small `AppContainer` created in `Application` instead of Hilt.

**Why:** The graph is small. Manual DI removes kapt/ksp from CI, shortens build
time, and makes object lifetimes obvious. ViewModels are created with a factory
that reads the container.

## D-006 – Single Gradle module with package-level layers

**Decision:** One `:app` module with `core`, `data`, `domain`, `ui`, and
`service` packages.

**Why:** Multi-module builds add CI cost without a second consumer. Package
boundaries still enforce the dependency direction. If the protocol layer grows
a second consumer, it can be extracted to `:protocol` without rewrites.

## D-007 – GitHub Actions is the only build environment

**Decision:** No local Gradle builds; CI installs Gradle, the Android SDK, and
publishes artifacts.

**Why:** The maintainer machine is memory constrained and the brief requires a
reproducible, cached CI build. This also guarantees the build never depends on
local SDK state.

## D-008 – Release only on tags, debug on every push

**Decision:** `main` pushes upload a debug APK artifact; `v*` tags create a
GitHub Release with a signed-with-debug-key release APK.

**Why:** Debug artifacts enable quick hardware testing. Release tags are rare
and stable. Release signing is debug-key signed until a real keystore is added;
this is stated in the release notes.

## D-009 – Safe command whitelist

**Decision:** Only replay commands observed in the stock app. OTA, factory
reset, and pair-record clearing are never sent.

**Why:** These operations can brick or un-pair the glasses and cannot be undone
without the stock app. Persistent settings (brightness, volume, limits) require
an explicit user action and show a confirmation.

## D-010 – P2P role is accepted, not forced

**Decision:** The app connects with WPS PBC and accepts whichever device becomes
group owner. The endpoint address is always the `groupOwnerAddress` reported by
`WifiP2pInfo`, and the RTSP URL comes from the glasses.

**Why:** Stock code requests `groupOwnerIntent = 15` on Android 10+, but OEM
implementations differ. Hard-coding `192.168.49.1` is fragile.

## D-011 – Media catalogue starts at the BLE-provided base URL

**Decision:** Treat the `0xE7` notification as a base URL. Fetch `media.config`
from it (adding a slash if absent) and resolve file names relative to it.

**Why:** The stock `MediaDownloadManager` concatenates the base string with
`media.config` and downloads each entry from the same base. The device defaults
to port `8080` when no port is present.

## D-012 – No fake device data

**Decision:** Screens render explicit empty, loading, and error states. Any
feature that cannot be implemented is absent from navigation or labelled
"Untested" in status.

**Why:** The brief forbids skeletons and placeholder data. Honest state is more
useful for hardware bring-up than a convincing mock.

## D-013 – Phase 3 ranking

**Decision:** Prioritise: (1) local media library and playback, (2) live
snapshot, (3) notification/text push, (4) pluggable assistant, (5) media
deletion. Ranking favours features that work fully offline and reuse existing
transport code.

**Why:** These deliver immediate value without vendor credentials and have
small, testable surfaces.

## D-014 – Package and app identity

**Decision:** `applicationId = io.github.jzadl.betterglasses`, app name
"Better Glasses".

**Why:** Avoids colliding with the stock package, so both apps can be installed
during bring-up. The stock app can keep the glasses bonded while the new client
is tested.

## D-015 – Five-tab shell with two full-screen routes

**Decision:** Home, Devices, Glasses, Media, and Settings are top-level tabs.
Live view and local playback are nested full-screen routes without the bottom
bar. A single `MainViewModel` owns UI state and orchestration; repositories own
Android I/O.

**Why:** The tabs mirror the stock app's main jobs without copying its layout.
Live view needs maximum screen area and a black background, so it must not be
constrained by the tab bar. One ViewModel keeps Wi-Fi session setup and teardown
in a single place and avoids competing reconnects from several screens.

## D-016 – Confirm every persistent glasses write

**Decision:** Brightness, volume, screen state, resolution, video/audio limits,
and any other setting stored on the glasses require an explicit confirmation
dialog before the command is sent. Read-only refresh and capture actions do not.

**Why:** These writes survive a disconnect and can change how the glasses behave
for the next user. The stock app applies them silently; an independent client
should make the persistence visible. This also satisfies the safety rule for
commands that are not trivially reversible.

## D-017 – Snapshot through PixelCopy into MediaStore

**Decision:** Capture the live player's `SurfaceView` with `PixelCopy`, encode
PNG, and insert it into `MediaStore` under `Pictures/Better Glasses`. Android 9
and older use the deprecated `insertImage` path with `WRITE_EXTERNAL_STORAGE`
capped at API 28.

**Why:** PixelCopy captures exactly the decoded frame on screen, including
hardware-decoded output, without changing the RTSP pipeline. MediaStore keeps
the file visible in the gallery without broad storage permission on modern
Android. A snapshot is a local phone feature and never asks the glasses to
capture or store anything.

## D-018 – Persist theme choice, default to Material You

**Decision:** Store `themeMode` (system/light/dark) and `dynamicColor` in
DataStore. Dynamic colour defaults on where Android 12+ provides a wallpaper
palette; the app falls back to a fixed teal scheme elsewhere.

**Why:** The stock app is light-only. A dark theme is expected at night, and
Material You makes the replacement feel native without requiring a theme engine.
Persisting both values avoids resetting a deliberate choice on every launch.

## D-019 – Treat endpoint responses as status first, URL second

**Decision:** `0xE7` and `0xE8` requests may return an integer status or an
inline URL. The app checks for a plausible URL first, then interprets the
remaining payload as a little-endian status, then waits for the matching
notification. `0xF2` is decoded as six raw MAC bytes, with an ASCII fallback.

**Why:** The stock code treats `0xE6`/`0xE7`/`0xE8` responses as status integers
and receives the real endpoints as notifications. Some firmware revisions embed
the URL in the response. Handling both shapes avoids a false failure without
inventing an endpoint. A nonzero `0xE8` status is surfaced as a protocol error;
it is never retried automatically because a second start can leave the camera in
an unknown state.


## D-020 – Text push (`0xFA`) is fire-and-forget and byte-limited

**Decision:** Send the message as a trimmed UTF-8 string with
`expectResponse = false`. Reject blank text and anything over 320 UTF-8 bytes
before writing; the UI shows the byte count and disables Send when over.

**Why:** The stock mapping documents `0xFA` as a request string with no
response shape, so interpreting a first payload byte as a status code (as
`simpleCommand` does) could misreport an echo as a rejection, and waiting for
a reply that never comes would report a false timeout. The 320-byte cap is
the frame codec's hard limit (16 fragments × 20 bytes); `FrameCodec.encode`
throws past it, so validation must happen in `Payloads.pushText`, which is
unit-tested including multi-byte characters.


## D-021 – CI posts build results to Telegram automatically

**Decision:** The `Notify Telegram` step in `.github/workflows/build.yml`
runs on every build (`always()`, `continue-on-error`): it mirrors the APK
anonymously to BuzzHeavier, computes its SHA-256, and sends the document
to Telegram with the standard caption (status, duration, branch, hashes,
artifact, commit, run/download links) and a **Mirror with Buzzheavier**
inline button when mirroring succeeds. Credentials live in the
`TELEGRAM_BOT_TOKEN` / `TELEGRAM_CHAT_ID` repository secrets; the step
skips itself when they are unset and never fails the build.

**Why:** Installing test builds on the phone was a manual download/
unzip/copy loop. Automating the hand-off (same message shape every time)
removes that friction and gives every build a tamper-evident hash.
Anonymous BuzzHeavier uploads expire after a few days, so the GitHub
artifact remains the permanent copy and the mirror is a convenience.


## D-022 – Stock fragment size (15) and device-info request encoding

**Decision:** Fragment payloads at 15 bytes (20-byte total frames) always,
and encode the `0x27` request as `[key, 0x00]` pairs (70 bytes). This
supersedes the 320-byte text-push cap in D-020 — the cap is now
16 × 15 = 240 bytes.

**Why:** Hardware diagnostics (2026-12-09, OPPO CPH3669 / Android 16)
showed every GATT write ACKed with status 0 and **zero notifications**
back, for both `0x27` and the (correctly encoded) `0xE6`. Re-reading the
stock smali corrected two Phase-1 errors: `RequestHandler()` constructs
`RequestSplitter(0xF)` (15-byte payloads; the `0x14` constant is the
20-byte *packet* size), enlarging fragments only after the device
reports its max packet size via info key `0xFF`; and `requireInfo()`
appends `[key, 0x00]` per key, so our bare 35-byte key list was parsed
by the firmware as garbage TLV. Either defect alone can make the
firmware silently drop the message; both are fixed to match stock.
Adopting the device-reported packet size is deferred — 15-byte
fragments work at any reported size.

## D-023 – Replicate stock pre-connected operations on connect

**Decision:** After GATT connect + notify + MTU, run stock's pre-connected
operations in registration order before the first user request:
(1) max-packet probe — `0x27` with `[FF 00 A0 00]`, adopt the key-`0xFF`
reported packet size as the fragment size (`packet - 5`, clamped);
(2) coprocessor probe — `0xE0` empty, record the 1-byte type;
(3) ensure system bond (`createBond` + wait, no-op if bonded).
All three are best-effort (logged, non-fatal); sequence numbers reset
to 0 per connection, matching `DeviceCommManager.reset()`.

**Why:** A full trace of the stock connector (`InternalConnector`
registration order, `internal/a` prepare chain, `SimpleBleConnection`,
builtin operations) showed these exchanges always precede every other
request, and two earlier divergences (fragment size, request encoding)
had already been proven harmful on hardware. Replicating the exact
stock sequence removes the last known ABMate-layer delta, so the next
hardware test either works or isolates the fault below that layer.

## D-024 – Assembler resync, media auto-sync with delete-after-download

**Decision:** (1) `FrameAssembler` resynchronises byte-by-byte past
bytes that cannot start a valid ABMate header (type 1–3, fragment
index < total), retaining split-frame residual. (2) Media can
auto-sync on an interval (Off/15m/1h/6h, default Off, checked on
connect-ready and on Media screen entry) or on demand (Sync now);
present files are skipped by basename. (3) After a successful
download, the file is deleted from the glasses with stock
`DeleteFileRequest` (`0xEB` + UTF-8 name) when the
delete-after-download setting is on (default on, user-requested
2026-12-09).

**Why:** Hardware log `better-glasses-20261209-204859.txt` proved a
foreign packet (`55 AA … A5 5A`) plus periodic `0xFC` debug
notifications permanently misalign offset-based parsing — the `0xE6`
reply was received but never assembled, cascading into every
Wi-Fi Direct failure. Stock avoids this by discarding each
notification buffer independently; byte-wise resync keeps correct
split-frame handling (needed when MTU < device packet size) without
inheriting misalignment. Auto-sync + delete-after-download was an
explicit user requirement; the interval gates the Wi-Fi session cost.
