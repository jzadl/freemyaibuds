# Debug log

Every build or runtime failure gets a 5 Whys analysis. The first "why" must be
grounded in an observed fact (CI log line, stack trace, or hardware log), not a
guess.

## Template

```
### YYYY-MM-DD – <short title>
Symptom: ...
Evidence: ...
1. Why ...
2. Why ...
3. Why ...
4. Why ...
5. Why ...
Root cause: ...
Fix: ...
Prevention: ...
```

## Entries

### 2026-12-09 – Initial repository is empty

Symptom: `jzadl/freemyaibuds` contained only `LICENSE` and an initial commit.

Evidence: `git log --oneline` showed `192dd36 Add MIT License to the project`;
no Gradle files, docs, or sources existed.

1. Why is there no app? The repository was created as a placeholder.
2. Why was it a placeholder? The work started in the local stock-APK analysis
   directory rather than in the repository.
3. Why did analysis happen outside the repo? The APK and decompiler output are
   hundreds of megabytes and must not be committed.
4. Why does that block the app? It does not; it only means documentation and
   source must be authored from scratch.
5. Why start with docs? The brief requires Phase 1 documentation before code,
   and protocol facts must be captured while the decompiled tree is available.

Root cause: repository bootstrap was deferred until the protocol was mapped.

Fix: Created `docs/` with architecture, protocol, findings, security, Bluetooth,
decisions, status, and this log; then scaffolded the Android project.

Prevention: Keep all deliverable text and code in the repository from the first
commit; keep decompiler output outside it.

### 2026-12-09 – RTSP URL scheme is not present in the stock binary

Symptom: A literal `rtsp://` does not appear in `libapp.so` or in the ABMate
smali, although the player requires an `rtsp://` URL.

Evidence: `strings libapp.so | grep rtsp` returned UI labels, method-channel
names, and FFmpeg arguments, but no URL. The only literal `rtsp://` strings in
the APK belong to unrelated libraries (`VideoAsset`, Media3, `LinkifyCompat`).

1. Why is the scheme missing? The glasses send the complete endpoint string over
   BLE notification `0xE8`; the phone does not build it.
2. Why does the phone not build it? The endpoint address is a device property
   (IP, port, path) delivered by firmware after the P2P link is up.
3. Why is it delivered over BLE rather than discovered? The glasses already have
   a control channel and can report the URL atomically.
4. Why did static analysis not find an example? The string is runtime data, not
   a constant, so no sample exists in the APK.
5. Why does that matter for our app? We must not assume a path or port.

Root cause: The RTSP URL is device-provided runtime data.

Fix: `WifiP2pController` exposes the `0xE8` notification as the endpoint. The
live screen normalises a missing scheme by prepending `rtsp://` and logs the raw
value.

### 2026-12-09 – CI checkout cannot fetch a SHA-256 commit

Symptom: Run `48447658663` failed during **Checkout** before any Gradle task
started. The annotation read `couldn't find remote ref
15b6241dac15d40bebcf7a54165ca63f279a4593f22060175bda2b6e15ff5867`, and `git`
exited with code `128`.

Evidence: The failing SHA is the full 64-character commit id from `git rev-parse
HEAD`. Locally, `git rev-parse --show-object-format` returns `sha256`. A manual
`git clone` of the same remote also produced a SHA-256 repository, so the remote
accepts and serves this format.

1. Why could checkout not find the ref? Its workspace repository was created
   with SHA-1 object ids, so the SHA-256 ref advertisement did not resolve.
2. Why was the workspace SHA-1? `actions/checkout` runs `git init`, which uses
   Git's default object format.
3. Why was the default SHA-1? The runner has no `init.defaultObjectFormat`
   setting; Git only selects SHA-256 when explicitly configured.
4. Why is the repository SHA-256? The local repository was initialised with
   `extensions.objectformat=sha256`, and GitHub accepted the push.
5. Why was the mismatch not caught earlier? The first CI run after the initial
   push failed at the same step, but no build log existed yet to compare formats.

Root cause: repository object format (SHA-256) did not match the format that
`actions/checkout` creates on the runner (SHA-1).

Fix: Added a workflow step before checkout:
`git config --global init.defaultObjectFormat sha256`.

Prevention: Treat the object format as part of the CI contract. If the
repository is ever recreated as SHA-1, remove that step; if checkout is replaced
by a manual clone, verify `git rev-parse --show-object-format` in the log.

### 2026-12-09 – Android SDK setup fails on the legacy `tools` package

Symptom: Run `48448041044` passed checkout (the SHA-256 fix worked) and then
failed in **Set up Android SDK** with `Warning: Failed to find package 'tools'`
and `sdkmanager failed with exit code 1`.

Evidence: The action log showed `packages: tools platform-tools` in the step
inputs, then `sdkmanager tools` printed the warning and exited. The action's
default package list still includes the retired `tools` package.

1. Why did the step fail? `android-actions/setup-android@v3` runs
   `sdkmanager tools platform-tools` by default.
2. Why does that command fail? The `tools` package was removed from the current
   SDK repository, so `sdkmanager` cannot resolve it.
3. Why did the workflow rely on the default? The SDK step never passed an
   explicit `packages:` value.
4. Why is `tools` unnecessary? Current runners ship `cmdline-tools`, and the
   build only needs `platform-tools`, the platform, and build-tools.
5. Why was this not caught locally? There is no local Android SDK, so CI is the
   only place the setup path runs.

Root cause: the workflow used an obsolete default SDK package list.

Fix: Set `packages: platform-tools` on the setup step; the platform and
build-tools are still installed by the following explicit `sdkmanager` call.

Prevention: Pin every third-party action's package inputs instead of relying on
defaults that can drift with the SDK repository.

### 2026-12-09 – First Kotlin compile failed on 4 static errors

Symptom: Run `48448720745` passed checkout and Android SDK setup, then failed
in `:app:compileDebugKotlin` with four compiler errors:
- `GlassesRepository.kt:289`: `Unresolved reference 'MEDIA_BASE_TIMEOUT_MS'`
- `WifiP2pController.kt:96,131`: `Unresolved reference 'message'`
- `LiveScreen.kt:25,181`: `Unresolved reference 'ChipDefaults'`
- `SettingsScreen.kt:112`: `Syntax error: Unexpected tokens`

Evidence: `gh run view 48448720745 --log-failed` showed those exact compiler
lines before `:app:compileDebugKotlin FAILED`.
1. `GlassesRepository.kt` referenced `MEDIA_BASE_TIMEOUT_MS` without defining it
   in `companion object`.
2. `WifiP2pController.kt` used `.onFailure { _status.update { ... it.message ... } }`,
   where the inner `it` (`P2pStatus`) shadowed the outer `it` (`Throwable`).
3. `LiveScreen.kt` imported `ChipDefaults` instead of Material 3's
   `FilterChipDefaults`.
4. `SettingsScreen.kt:112` had a trailing comma inside an `else { "...", }`
   expression block.

1. Why did these reach CI? Because no local Android SDK or Kotlin compiler is
   installed on the workstation.
2. Why was `MEDIA_BASE_TIMEOUT_MS` missing? A named constant was added at the
   call site to match `LIVE_URL_TIMEOUT_MS` without adding the companion val.
3. Why did `it.message` fail? Implicit `it` parameters were nested across
   `.onFailure { ... _status.update { ... } }`.
4. Why did `ChipDefaults` and the trailing comma slip in? `ChipDefaults` was
   confused with `FilterChipDefaults`, and the comma was left over while
   editing an argument list around an `if/else` expression.
5. Why were they only caught after fixing checkout and SDK setup? Earlier CI
   runs aborted before reaching `:app:compileDebugKotlin`.

Root cause: four small Kotlin/Material 3 mistakes introduced without local
compilation.

Fix:
- Defined `MEDIA_BASE_TIMEOUT_MS = 20_000L` in `GlassesRepository.kt`.
- Named the outer lambda parameter `failure` in `WifiP2pController.kt`.
- Replaced `ChipDefaults` with `FilterChipDefaults` in `LiveScreen.kt`.
- Removed the trailing comma inside the `else` block in `SettingsScreen.kt`.

Prevention: Avoid nesting implicit `it` lambdas, verify Material 3 API names,
and check `if/else` blocks for stray trailing commas before pushing.

### 2026-12-09 – Media catalogue plain-text parsing swallowed by the JSON path

Symptom: Run `48450424178` passed Kotlin compilation, then failed
`:app:testDebugUnitTest` on exactly two tests:
`MediaCatalogParserTest > excludes the catalogue file itself` (line 46) and
`> plain text longer than the file name limit is ignored` (line 58). The next
push (`48452233702`, with the text-push feature) failed on the same two tests
only, confirming compilation and the new tests were clean.

Evidence: Both inputs are plain text (`media.config\nclip.mp4` and a 300-char
line), not JSON. `MediaCatalogParser.parse` ran
`JSONTokener(raw).nextValue()` unconditionally and only fell back to line
parsing when that threw.

1. Why did plain text not reach the line parser? `JSONTokener.nextValue()`
   accepts bare literals, so it returned the first line as a string instead of
   throwing.
2. Why did that break the `media.config` test? The JSON path received only
   that first literal, filtered it out as the catalogue file, and returned an
   empty list — a non-null result, so the line-parser fallback never ran and
   `clip.mp4` on the second line was lost.
3. Why did the over-length test fail? The JSON path had no name-length filter
   (only the line parser capped at 255), so the 300-char literal passed
   through as a file name.
4. Why was the JSON path tried at all for non-JSON input? `parse` treated any
   input as attempted JSON and used exceptions as the shape detector.
5. Why did that go unnoticed? There was no local JVM/Android toolchain to run
   the unit tests before CI (project rule: builds run on GitHub only), so the
   first execution of these tests was the CI run itself.

Root cause: shape detection by exception — `JSONTokener` is lenient enough to
"succeed" on plain-text literals, which short-circuited the line parser and
its filters.

Fix: Only enter the JSON path when the trimmed input starts with `[` or `{`;
start the shared 255-char name limit (`MAX_NAME_LENGTH`) in both paths.

Prevention: Dispatch on the first significant character for multi-shape
parsers, and keep shared filters in one place so both paths enforce them.

### 2026-12-09 – First hardware session: GATT connects, no BLE command answers

Symptom: On physical AiBuds glasses (advertising as "Ray-Ban Meta"), the
first connect attempt failed with "The glasses did not expose the fdb3
control service." Later attempts connected ("Connected to AI Glasses")
but device details never arrived ("Connected, but device details did not
arrive in time"), and no Wi-Fi Direct feature worked either.

Evidence: The `fdb3` error only occurs after a successful GATT connection
with failed/short service discovery, so later attempts prove the service,
characteristics, and CCCD subscription all work. Every failure after that
is a request/response timeout — and every Wi-Fi flow begins with a BLE
command (`0xE6`, then `0xF2`/`0xE7`/`0xE8` notifications), so Wi-Fi
failure is downstream of the same missing BLE round-trip.

1. Why did device info (`0x27`) time out? No response frame from cmd `0x27`
   completed the pending waiter within 10 s.
2. Why would the glasses not respond? Either they never received a valid
   request, or they responded and the app never matched the frames.
3. Why might the first post-connect write not reach them? The transport
   requested MTU 247 but did not await negotiation; frames are 25 bytes,
   larger than the default-MTU payload (20), so first writes could race
   the negotiation.
4. Why did the first connect miss `fdb3` entirely? Discovery ran once,
   with no retry, so one transient empty discovery failed the attempt.
5. Why could none of this be seen? There was no transport logging at all:
   writes, callbacks, and raw notifications were invisible in diagnostics.

Root cause: not yet isolated — the round-trip failure is confirmed, but
distinguishing "request not delivered" (write type / MTU / framing)
from "response not matched" needs wire-level evidence from the glasses.

Fix (this commit): await MTU negotiation before marking connected;
retry service discovery once; pick the GATT write type from the ff17
characteristic properties; retry the read-only device-info request once;
record a 300-line transport log (stages, write statuses, raw-notification
hex, assembled frames) into the diagnostics export for the next session.

Prevention: Hardware bring-up builds must ship transport-level logging
from the start; do not debug a silent radio link from UI messages alone.

### 2026-12-09 – Root cause of the silent glasses: fragment size + info-request encoding

Symptom: After the transport-logging build, the diagnostics export showed
GATT connected, `fdb3` discovered (ff17 props=12 = WRITE|WRITE_NO_RESPONSE,
ff18 props=18 = READ|NOTIFY), notifications enabled, MTU negotiated to 512,
every frame write callback status=0 — and **zero notifications** across
`0x27` (×5) and `0xE6` (×2) attempts, all timing out.

Evidence: Exported transport log `better-glasses-20261209-194321.txt`
(phone OPPO CPH3669, Android 16). Re-reading the stock smali in
`re-work/apktool-full` then showed: `RequestHandler` default constructor =
`new RequestSplitter(0xF)` (15-byte payload fragments, 20-byte packets);
`DeviceInfoRequest.requireInfo(k)` appends `[k, 0x00]`; and
`GlassWifiConfigRequest.getPayload()` matches our `0xE6` TLV exactly.

1. Why did the glasses never answer? They conclusively received
   ACKed writes but produced no notifications at all.
2. Why would valid-looking frames be dropped? Our frames were 25 bytes
   (20-byte payload + 5 header); the stock initial packet size is 20
   bytes total, so the firmware's receive path can reject larger writes.
3. Why did `0x27` specifically also fail? Our payload was the bare
   35-key list; stock sends 70 bytes of `[key, 0x00]` pairs, which the
   firmware parses as TLV — our bytes decoded as garbage keys/lengths.
4. Why did Phase 1 document 20-byte payloads and a bare key list? The
   `DEFAULT_PAYLOAD_SIZE = 0x14` constant was read as the payload size
   (it is the total packet size, 15+5), and `requireInfo`'s trailing
   `0x00` write was missed.
5. Why did Wi-Fi Direct fail too? Downstream: `0xE6` (correctly encoded)
   was also fragmented at 25 bytes/frame and dropped the same way.

Root cause: two Phase-1 misreads — fragment payload size 20 instead of
15, and device-info request keys sent bare instead of as `[key, 0x00]`
pairs. The glasses silently drop malformed/oversized frames.

Fix: `FrameCodec.DEFAULT_FRAGMENT_SIZE` 20 → 15; `GLASS_INFO_KEYS`
encoded as key/zero pairs; also corrected `onMtuChanged` parameter
names to the platform order `(mtu, status)` (the hardware log's
"status=512 mtu=0" exposed the swap). Text-push cap becomes 240 bytes.

Prevention: Fragment-size and request-encoding constants must be
verified against the constructor/append code paths, not adjacent
constants; hardware diagnostics exports are now part of bring-up.

### 2026-12-09 – No answers from the glasses: full stock-connection trace before fixing

Symptom: Battery/firmware/model/volume/Wi-Fi all fail with "The glasses
did not answer in time" while the glasses are awake and connected.
`Capture` (photo/record) works. Two diagnostics exports show every GATT
write ACKed (status 0) and **zero** notifications ever received.

Evidence: Transport logs `better-glasses-20261209-194321.txt` (old build:
25-byte frames, bare 35-byte info request) and
`better-glasses-20261209-200317.txt` (same old build — the 20:00 session
predates the fixed APK, proven by `payload=35B`/`len=25` in its own log).
A line-by-line trace of the stock connection path in
`re-work/apktool-full` smali (`InternalConnector`, `BaseConnector`
impl `wearkit/base/internal/a`, `SimpleBleConnection`,
`DeviceCommManager`, `RequestHandler`, `ResponseHandler`, builtin
pre-connected operations) establishes:

- Stock GATT flow: RxBle connect → `requestMtu(515)` → discover →
  `setupNotification(DEFAULT)` on ff18 → connection created.
- Stock then runs **pre-connected operations in registration order**
  before declaring connected: (1) `MaxPacketSizeOperation`, (2)
  `DeviceCoprocessorOperation`, (3) `CreateBondOperation`.
- (1) sends `0x27` with payload `[FF 00 A0 00]` (key/zero pairs via
  `requireInfo`), expects a response, reads key `0xFF` (device max
  packet size) and calls `setMaxPacketSize(thatValue)`; fragment
  payload is `packetSize - 5`, starting from the `RequestSplitter(15)`
  default (20-byte packets).
- (2) sends `0xE0` with empty payload, expects a response whose first
  byte is the coprocessor type (0=none, 1=QZ V821, 2=TX W81X,
  3=Realtek, 4=BlueX, 5=USB UVC).
- (3) `BondProfileHelper.bind` creates the system bond if not bonded.
- Every stock request (`Request.withResponse() == true`, the default,
  with no overrides) expects a response and the queue is serial.
- `DeviceCommManager.reset()` resets host sequence numbers per
  connection; `ResponseHandler` tolerates seq mismatches (logs and
  resyncs) and keys reassembly by `(command, type, total, index)`.
- `GlassConfigRequest` (0xF7) is plain TLV `[key][len][value]`, and
  `setGlassVolume` sends key `0x8E` with value `[type, volume]` —
  byte-identical to our payloads.
- `RequestHandler` frame format (seq low nibble incrementing per
  frame, cmd, type=1, `((total-1)<<4)|index`, payload length) matches
  our `FrameCodec` exactly.

1. Why does every multi-frame command time out? Zero notifications were
   ever received, so no response ever completed a waiter.
2. Why would the glasses not respond to our frames? Verified deltas
   vs stock in the old build: 25-byte frames vs stock 20-byte initial
   packets, bare key list vs `[key, 0x00]` pairs, and sequence numbers
   continuing across connections instead of resetting.
3. Why did single-frame config writes (9 bytes) also time out? Their
   sequence numbers continued from earlier dropped frames, so even a
   well-formed frame arrived with an unexpected sequence; and/or the
   firmware only starts answering after its expected first exchanges.
4. Why does Capture work anyway? Single small frames (empty/1-byte
   payloads) fit even the old framing, and capture executes on the
   glasses regardless of response matching.
5. Why could our app not see any of this? Phase-1 docs had the wrong
   fragment size and request encoding, and no transport logging
   existed until the first hardware session forced it.

Root cause: our connect sequence diverged from stock in three
confirmed ways (fragment size, device-info encoding, sequence reset —
fixed in the `5706074`/`bb08f16`/`12fce5f` builds the user had not yet
installed during the reported session) and one remaining way: we never
run stock's pre-connected operations (max-packet probe `0x27 [FF,A0]`,
coprocessor `0xE0`, ensure-bond) that precede all other requests.

Fix: replicate the stock pre-connected sequence in
`GlassesRepository.connect` in registration order, with the device-
reported max packet size driving the fragment size (clamped), the
coprocessor type recorded in the snapshot, and bonding ensured via
the standard `createBond` + bond-state broadcast. No other behaviour
changes in this commit, so the next hardware test is decisive: if
notifications still never arrive, the divergence is below the ABMate
layer (GATT/RxBle specifics) and that becomes the next trace target.

Prevention: connection-sequence changes must be verified against the
stock `InternalConnector` registration order and `internal/a` prepare
chain, not inferred from individual request classes.

### 2026-12-09 – Diagnostics kept coming from the pre-fix build

Symptom: Two successive "still nothing works" reports carried logs with
`payload=35B`, `len=25`, swapped MTU labels, and no commit stamp — the
signature of the pre-fix build (`6c1eca8`), exported after fixed builds
were already available. All builds shared `versionCode=1` /
`versionName=1.0.0-debug`, so an older downloaded APK was
indistinguishable and could be reinstalled over a newer one.

1. Why did the logs not change after fixes? The app under test was not
   the fixed build.
2. Why could the wrong APK be installed repeatedly? Identical
   versionCode/versionName across builds; no visible build identifier.
3. Why was the error not caught from the exports? The header lacked a
   commit stamp until the `12fce5f` build.

Root cause: build identity was invisible and versioning allowed silent
reinstallation of superseded APKs.

Fix: `versionCode` = CI `GITHUB_RUN_NUMBER` (strictly increasing, so
downgrades are rejected by the installer), debug `versionNameSuffix`
includes the short commit SHA, Settings → About shows the commit, and
diagnostics exports already stamp `commit=`.

Prevention: every hardware report must quote the commit from
Settings → About or the diagnostics header before protocol conclusions
are drawn from it.

### 2026-12-09 – Correct build runs; frames parse but responses get lost, UI overflows

Symptom: On build `4b490ae` the probe (`0x27 [FF,A0]`), coprocessor
(`0xE0` = 1/QZ V821), full device-info (battery 85, model E1769), photo
and volume writes (`0xF7` echo replies) all round-trip — yet the user
reports no firmware, no volume value, Wi-Fi Direct always failing with
"glasses could not be found", and several squeezed/off-layout rows.

Evidence: Transport log `better-glasses-20261209-204859.txt`. After the
info response, a foreign 13-byte packet (`55 AA … A5 5A`, not an ABMate
frame) and periodic `0xFC` debug notifications (payload contains ASCII
"BATT…"/"LOGI…") enter the stream. The `0xE6` reply at 20:47:07 appears
in the raw notify log with **no** following "assembled" line (the
pending waiter timed out); the identical reply at 20:48:03 assembled
fine. Info response key `0x02` is binary (`01 00 01 00`), rendered as
control characters by the ASCII firmware parser. Key `0x06` volume is
a single byte (50).

1. Why does Wi-Fi Direct always fail? `ensureWifiSession` needs the
   `0xE6` response and then a `0xF2` notification; both must survive
   `FrameAssembler`.
2. Why do some replies never reach their waiter? The assembler keeps
   a cross-notification residual and parses at a fixed offset; after
   the foreign `55 AA` packet, its parse position is shifted, so
   subsequent real frames are consumed as garbage headers until
   chance realignment.
3. Why does stock not suffer this? `ResponseHandler` parses each
   notification buffer independently and discards trailing incomplete
   bytes, so a foreign packet can only corrupt its own buffer, never
   the stream position. (Frames are one-per-notification at stock's
   20-byte packet size.)
4. Why is firmware blank/garbled and volume "missing"? Key `0x02` is a
   binary version, not a string; volume is only read from key `0x06`
   and never displayed in Device info or diagnostics.
5. Why are chip rows squeezed/off-layout? Fixed `Row`s of five quality
   chips / three resolution chips exceed screen width; `Row` squeezes
   rather than wraps (needs `FlowRow`).
6. Why is there no media sync? Auto-sync, its interval setting, and
   delete-after-download (`0xEB` `DeleteFileRequest`, filename bytes)
   were never implemented — only manual session/download existed.
7. Why did this take several builds to surface? The assembler was
   unit-tested only with well-formed ABMate streams; the foreign
   packet and debug-notify traffic only exist on hardware.

Root cause (primary): `FrameAssembler` has no resynchronisation — one
foreign/non-ABMate packet permanently misaligns all following frames
until chance realignment. Secondary: binary firmware key parsed as
text; chip rows use non-wrapping `Row`; media auto-sync absent.

Fix: byte-wise resync in `FrameAssembler` (drop bytes until a header
with type 1–3 and valid fragment numbering; split-frame residual
retained for MTU < packet-size cases), binary-aware firmware
formatting, volume read from key `0x8E` as fallback and shown in the
UI/diagnostics, `FlowRow` chip layouts, and media auto-sync
(interval setting + due-check on connect/screen entry, download
missing files, optional `0xEB` delete from glasses afterwards).

Prevention: assembler tests must include foreign packets interleaved
with valid frames; any protocol stream that shares a characteristic
with debug/vendor traffic needs a resync strategy, not offset trust.

### 2026-12-09 – Wi-Fi Direct never opens: start-mode order found in stock connector

Symptom: On the correct build (`b420453`) BLE is fully healthy
(battery/firmware/model/volume/photo all round-trip), `0xE6` replies
status 0 every time, but no `0xF2` Wi-Fi-Direct-address notification
ever arrives and every Wi-Fi attempt ends in "glasses could not be
found".

Evidence: Transport log `better-glasses-20261209-211149.txt` — three
`0xE6` sends, three assembled `0xE6` type-2 replies payload `[00]`,
zero `0xF2`/`0xEC` frames in the following minutes. Tracing
`AbMateWifiP2pConnector.establishConnection` in the stock smali:

1. Why does the glasses Wi-Fi never open? The `0xF2` notification is
   only sent after Wi-Fi Direct is actually opened by the firmware.
2. Why does our `0xE6` not open it? `0xE6` only writes the Wi-Fi
   config (mode/SSID/password/channel); stock then immediately sends
   the mode start command.
3. Why did we wait for `0xF2` before sending `0xE7`/`0xE8`? Our
   session order was E6 → wait F2 → join P2P → E7/E8 — exactly
   inverted versus stock's E6 → startMode(E7/E8) → wait config-state
   (`0xEC` == 2) → wait F2 → join P2P → endpoint notification.
4. Why did the firmware accept `0xE6` (status 0) yet stay silent? It
   stored the config and waited for the start command that never came.
5. Why could Phase 1 miss this? The sequence spans three classes
   (`AbMateWifiP2pConnector`, `AbMateWifiConnector.startMode`,
   `ABMateManager` internals); each request was documented correctly
   in isolation, but their ordering was never traced.
6. Why did peer-search fallback not rescue the session? The hotspot
   genuinely never opens without the start command, so no peer exists
   to find.
7. Why is the config-state gate (`0xEC` == 2) not load-bearing for
   us? Stock waits for it between startMode and F2; the F2 arrival
   itself proves the radio is open, so we treat EC as advisory.

Root cause: session establishment order — the mode start command
(`0xE7` file server / `0xE8` RTSP) must be sent immediately after
`0xE6`, before waiting for `0xF2`.

Fix: restructure `ensureWifiSession` to stock order
(E6 → begin mode → advisory EC wait → F2 wait → P2P join), splitting
`GlassesRepository` into `beginFileServer`/`beginLiveStream` +
`awaitMediaBase`/`awaitRtspUrl`, and tracking `0xEC` config state.


## 2026-12-09 – Build f65a561: F2 now arrives; RTSP rejected with 0xFE, file start 0x01, P2P join silent

Evidence (diagnostics `…-213430.txt`, one session):
1. FILE attempt: `0xE6` → `0xE7` (status 0) → `0xEC`=2 and `0xF2` (6B MAC `60:C2:2A:57:61:60`) arrive ~3s later. Order fix works.
2. RTSP attempts: `0xE8` answered `0xFE` immediately every time (our tier payload), stock response codes (ByteToInteger handler + `startRtspInternal$1$1` callback): 0=ok, 1/3/5/4=file-transfer error, 6=unsupported, anything else=operation error. Stock app live path `DeviceStartStreamingRequest.Companion.live()` sends EMPTY payload (firmware defaults) — our tiers are byte-identical to stock `Tier` table (verified (1,30,60),(2,20,30),(4,10,15),(6,5,10),(8,0,5)), so firmware rejects parameters on this build/resolution. Fix: tier first, empty-payload fallback exactly as stock `live()`.
3. Later FILE attempts: `0xE7` answers `0x01` (busy) — previous session's radio/file-server state persists (stock has no radio-off in this flow; radio times out), and nobody noticed because Wi-Fi stages were not in diagnostics. Fix: repo retries E7 once after 3s pause; all session stages now logged (`logDiagnostic` + P2P controller logger).
4. P2P join after F2 never formed (no Wi-Fi logging existed). Stock `P2pConnector` discovers peers first, connects to the discovered peer, stops discovery before connect, clears local services and deletes persistent groups (reflective netId 0..31). We connected by bare MAC. Fix: discover → wait for peer by MAC/SSID → stop discovery → clearLocalServices → deletePersistentGroups → connect (PBC, intent 15).

No guessed opcodes: empty E8 payload and P2P steps are copied from stock smali (`Companion.live()`, `startRtspInternal`, `P2pConnector.establishConnection/connectToDevice/deletePersistentGroups`).
