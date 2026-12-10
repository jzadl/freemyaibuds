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
