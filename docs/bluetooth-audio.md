# Classic Bluetooth audio and pairing

The glasses are a **Bluetooth audio sink**: the phone is the audio source, and
the glasses play media and calls. This document records what the stock app does
around bonding and classic profiles, and what Better Glasses can do with
standard Android APIs.

Static source: `InternalConnector`, `WKConnector`, the Flutter Bluetooth
method channel, and the manifest of `com.topstep.aibuds` 1.9.8. Not yet
validated on hardware.

## Roles and profiles

| Profile | Role of glasses | Role of phone | Used for |
| --- | --- | --- | --- |
| A2DP (sink) | Sink | Source | Music and all app media audio |
| AVRCP (controller/target) | Target | Controller | Play/pause/next, absolute volume |
| HFP / HFP-AG | Headset (HF) | Audio gateway (AG) | Calls, microphone, SCO audio |
| GATT (BLE) | Peripheral | Central | Control protocol (`fdb3`) |
| SPP (RFCOMM) | Server | Client | Fallback control transport |

The stock connector's bond helper requests profile id **1**, which is
`BluetoothProfile.HEADSET` in the public API. Bonding is profile-agnostic at the
platform level, but requesting HEADSET causes the stack to attach the HFP
client and exposes the device as a headset in system settings.

The glasses do not act as an audio source and do not expose an A2DP source
profile. A phone cannot receive media *from* them over classic Bluetooth; media
files are downloaded over HTTP (see `protocol-wifi-rtsp.md`).

## Pairing behaviour

Observed stock flow:

1. Scan for BLE service `fdb3` and identify the glasses.
2. Call `BluetoothDevice.createBond()`.
3. Listen for `android.bluetooth.device.action.BOND_STATE_CHANGED`.
4. Treat `BOND_BONDED` as success, `BOND_NONE` with reason as failure.
5. Connect GATT and set up notifications.
6. The system separately connects A2DP/HFP according to its own policy.

The stock app never writes a PIN. The glasses use Just Works / numeric
comparison with no application-level pairing secret. A system pairing dialog may
still appear on some OEM builds.

Better Glasses follows the same flow but never assumes success:

- `createBond()` returning `true` only means the request was accepted.
- The UI stays in `Bonding` until `BOND_STATE_CHANGED` reports `BOND_BONDED`.
- `BOND_NONE` after `BOND_BONDING` is an error with the `reason` byte logged.
- The app never removes an existing bond unless the user explicitly chooses
  "Forget" from Android settings. It never sends `0x2F` (clear pair record).

## Connection and audio routing

After bonding, Android decides whether to attach A2DP and HFP. Better Glasses
observes:

```
android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED
android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED
android.bluetooth.device.action.ACL_CONNECTED
android.bluetooth.device.action.ACL_DISCONNECTED
```

It also reads `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` and shows
`TYPE_BLUETOOTH_A2DP` and `TYPE_BLUETOOTH_SCO` as the active media and
communication routes.

### What the app may switch with public APIs

- **Communication route (HFP/SCO):** `AudioManager.setCommunicationDevice()`
  on Android 12+ and `startBluetoothSco()` / `stopBluetoothSco()` on older
  versions. This is used by call apps, not for media.
- **Media route (A2DP):** there is no public API to force A2DP routing. The app
  opens the system Bluetooth settings / media output picker
  (`Settings.ACTION_BLUETOOTH_SETTINGS` and the media output dialog on Android
  11+). It does not use reflection or hidden `connect()` methods.
- **Profile connection:** `BluetoothA2dp` and `BluetoothHeadset` proxies expose
  `connect()`/`disconnect()` through `getProfileProxy`. These are public but
  system-managed; the UI only offers them as a fallback when the profile is
  disconnected, and reports the result asynchronously.

### Audio focus and effects

The stock app does not apply proprietary DSP for normal playback. It may route
AI assistant audio through SCO (see `BluetoothScoRecorder`). Better Glasses
plays media through the normal Android audio path and does not request audio
focus outside its own playback screens.

## Multipoint

The Bluetrum firmware supports multipoint (two phones or a phone plus a
computer). Relevant BLE commands:

| Opcode | Name | Payload |
| --- | --- | --- |
| `0x33` | Enable multipoint | `[0/1]` |
| `0x19` | Multipoint status | `[0/1]` |
| `0x1A` | Multipoint info | struct (connected device count/flags) |
| `0x1B` | Multipoint event | notification when a second host attaches |

The exact struct layout of `0x1A` was not fully recovered; the stock parser
keeps it as a raw byte array. Better Glasses exposes only the enable toggle
(`0x33`) and the boolean status (`0x19`), and shows the raw `0x1A` bytes in the
diagnostics panel. It does not guess at device names for the second host.

Multipoint is a persistent device setting. The app reads `0x19` first, shows the
current value, and asks for confirmation before sending `0x33`.

## Volume

There are two independent volume domains:

1. **A2DP absolute volume**, controlled by the system volume keys and AVRCP.
   The BLE protocol mirrors it with command `0x06` (media/call/system triple).
2. **Glasses-local volume**, config key `0x8E` inside `0xF7`. Some firmware
   revisions apply this to the decoder output independently of A2DP.

The app writes `0x8E` only from the Glasses screen, with the current value
shown first. It never fights the system volume keys: if a volume change arrives
as a `0x06` notification while the user is dragging the slider, the slider
follows the notification.

## AVRCP and media controls

The glasses send key events over BLE (`0x22` key event, `0x21` music control)
rather than relying solely on AVRCP. The stock app forwards these to the Android
media session. Better Glasses treats them as notifications and exposes them as
"glasses button" events in the debug log; it does not inject synthetic key
events into other apps.

## Source vs sink summary

- Glasses = A2DP **sink**, HFP **handset**, AVRCP **target**, BLE **peripheral**.
- Phone = A2DP **source**, HFP **audio gateway**, AVRCP **controller**, BLE
  **central**.
- There is no reverse audio path. Live video audio arrives inside the RTSP
  stream and is played by Media3; it is not routed through A2DP.
- The microphone used by the vendor AI assistant is either the phone microphone
  or HFP SCO; Better Glasses records only through standard Android audio APIs
  when the user starts a local recording.

## Hardware checklist

When glasses become available, verify:

- [ ] Bond dialog appears/does not appear; bond succeeds without a PIN.
- [ ] A2DP attaches automatically after bond; media plays through glasses.
- [ ] HFP attaches; SCO route appears during a call.
- [ ] AVRCP play/pause changes the phone media session.
- [ ] `0x06` volume notifications match the system volume.
- [ ] Multipoint `0x33` persists across power cycles and is readable via `0x19`.
- [ ] Forgetting the bond in system settings does not require the stock app.
