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
