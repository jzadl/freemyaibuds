# Hardware bring-up test guide

For the first session with physical glasses. Work top to bottom: each step
either passes (note it) or fails (stop, capture the evidence listed, and
report it — do not retry blindly; a suspected second attempt at a write
command can double-apply a setting).

Safety rules from the original brief apply throughout: read-only first,
persistent writes only behind their confirmation dialogs, and OTA /
factory reset / pair-record clearing are not implemented at any step.

## 0. Install

1. Open the latest successful **Build** run on GitHub Actions for `main`.
2. Download artifact `better-glasses-debug` and unzip it.
3. Install `app-debug.apk` (sideloading is fine; it is debug-signed and its
   `applicationId` differs from the stock app, so both can coexist).
4. Note the phone model and Android version — include them in any report.

## 1. Onboarding and permissions

1. Launch the app. The onboarding screen should appear.
2. Grant the requested permissions (nearby devices / Bluetooth, Wi-Fi,
   notifications). Denying one should show a banner, not a crash.
3. Finish onboarding; you should land on Home with "Connect your glasses".

## 2. Find the glasses (read-only)

1. Tap **Find glasses** (Devices tab), then **Scan**.
2. Within ~30 s the glasses should appear, sorted to the top and badged as
   the likely-glasses candidate (name match or `fdb3` service UUID), with
   live RSSI. Note the exact advertised name — it is useful protocol data.
3. Other nearby Bluetooth devices should also list (this is the device hub).

## 3. Connect (read-only)

1. Tap the glasses row's connect action.
2. Expected: progress → "Connected" snackbar, foreground-service
   notification appears, Home shows battery %, firmware, model/serial.
3. If a system pairing dialog appears, accept it and note that; the app
   also attempts bonding from the Devices hub separately.
4. Failure evidence to capture: the exact snackbar/error text, plus
   **Settings → Export diagnostics** (redacted; safe to share).

## 4. Read-only checks

1. Glasses tab: refresh details — every field should populate or read
   "Unknown", never crash. Record which fields stayed Unknown.
2. Devices tab: bonded list and audio outputs should render; selecting a
   call output is the only write here.

## 5. Capture (device-state, reversible)

1. **Take photo** — expect a "Photo captured" confirmation (or an error
   code from the glasses; record it verbatim).
2. **Record video**, watch it run, **Stop**. Recording state on the button
   must flip each time.

## 6. Text push (`0xFA`, new)

1. Glasses tab → **Text to glasses**: type a short message, check the
   byte counter, tap **Send**.
2. Expected: "Text sent to the glasses" and the message appears on the
   glasses display. Try an emoji and a >320-byte message (counter turns
   red, Send disabled).

## 7. Persistent settings (confirmation-gated)

One at a time, verify the dialog shows old → new before applying:
brightness, volume, display on/off, resolution, video/audio limits.
After each, disconnect/reconnect and confirm the value persisted.

## 8. Wi-Fi: media and live view

1. Media tab → start session: Wi-Fi Direct group forms, catalogue loads.
   Note how many files the glasses report.
2. Download one file, play it locally, then delete it from the library.
3. Live view: start the stream; a picture should appear within seconds.
   Try the snapshot button (saves to `Pictures/Better Glasses`).
4. Stop the live view and confirm the Wi-Fi session ends cleanly.

## Reporting results

### Troubleshooting: "connected in system Bluetooth, not connected in app"

System pairing/connection (classic audio or an OS-level BLE connect) does
**not** set the app's control-link state. The glasses are *Ready* only
after tapping **Connect** on their scan row, or **Connect glasses** on
their row under *Paired Bluetooth devices*. Note the physical AiBuds
hardware advertises as **"Ray-Ban Meta"** (confirmed 2026-12-09) — that
name is a first-class glasses hint in the app, not a sign of actual
Ray-Ban Meta hardware. If Connect fails with "did not expose the fdb3
control service", capture that exact message: it means the GATT service
discovery did not find the Bluetrum service this app targets.

For every step: pass/fail, phone model + Android version, exact error
text, and (for failures) the exported diagnostics file. Failed steps
become `docs/status.md` updates and, for build/runtime root causes,
entries in `docs/debug-log.md` — not guesses.
