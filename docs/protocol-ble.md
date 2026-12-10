# BLE protocol

Everything here was derived statically from the stock `com.topstep.aibuds`
1.9.8 APK (Bluetrum `devicemanager` classes and Topstep ABMate adapter). It has
not yet been confirmed on hardware.

## GATT profile

| Role | UUID |
| --- | --- |
| Service | `0000fdb3-0000-1000-8000-00805f9b34fb` |
| Write (phone → glasses) | `0000ff17-0000-1000-8000-00805f9b34fb` |
| Notify (glasses → phone) | `0000ff18-0000-1000-8000-00805f9b34fb` |
| SPP fallback (RFCOMM) | `00001101-0000-1000-8000-00805f9b34fb` |

The stock connector prefers BLE and falls back to SPP when the platform reports
the service as unavailable. Better Glasses implements BLE only; SPP remains a
documented fallback for devices that refuse BLE writes.

Connection sequence observed in `InternalConnector`:

1. Scan for the service UUID.
2. `connectGatt(..., TRANSPORT_LE)`.
3. Discover services.
4. Enable notifications on `ff18` (CCCD `00002902-...`).
5. Request MTU 247 (the stock code tolerates refusal and keeps the default 23).
6. Stock then runs pre-connected operations before declaring connected,
   in this order: max-packet probe (`0x27` keys `FF`+`A0`, adopt the
   reported packet size), coprocessor probe (`0xE0` empty), and bond
   creation if not bonded. Better Glasses replicates this sequence
   (D-023). Fragment payload starts at the stock default of 15 bytes.

## Frame format

Every frame has a 5-byte header followed by a payload fragment:

```
offset 0  seq       low 4 bits: sequence number 0..15
                    high 4 bits: unused / reserved
offset 1  command   opcode (unsigned byte)
offset 2  type      1 = request (phone → glasses)
                    2 = response (glasses → phone, answer to request)
                    3 = notification (glasses → phone, unsolicited)
offset 3  frag      high 4 bits = (totalFragments - 1)
                    low  4 bits = fragmentIndex (0-based)
offset 4  length    payload bytes in this frame (0..255)
offset 5.. payload
```

The sequence number increments for **every frame**, including each fragment of
one logical message, and wraps at 16. The receiver in the stock code tracks an
`expectedSeqNum` and logs a mismatch but still processes the frame; our
implementation follows the same tolerant behaviour while surfacing the mismatch
in debug logs.

### Fragmentation

`RequestSplitter` in the stock `RequestHandler` default constructor is
`RequestSplitter(15)`: a 15-byte payload per frame (20-byte total packets),
split into `ceil(payloadSize / 15)` frames. The first frame carries the
header `frag = (total-1) << 4 | 0`, the next `... | 1`, and so on. There is no
checksum, encryption, or length prefix across the logical message; reassembly is
driven entirely by `command + type + total/index`. (Hardware-confirmed
2026-12-09: 25-byte frames from a 20-byte payload size were ACKed at ATT
level but silently dropped by the glasses — zero notifications came back.
The stock app only enlarges fragments after the device reports its max
packet size via device-info key `0xFF`.)

An empty payload still produces a 5-byte frame with `frag = 0` and `length = 0`.

The device may pack several frames into one notification. The parser must loop
over the notification buffer while at least 5 bytes remain, exactly like
`ResponseHandler`.

### Reassembly key

The stock `ResponseMerger` keys an in-flight message by `(command, type,
totalFrames)` and requires the fragment index to increase monotonically. In
practice a single command is in flight at a time, but our parser still keys by
command and type to avoid mixing a notification with a response for the same
opcode.

## Request/response semantics

- The phone sends `type = 1`.
- A reply to a request arrives as `type = 2` with the same opcode.
- Unsolicited state changes arrive as `type = 3`.
- Some opcodes are registered only as notifications (for example the Wi-Fi
  addresses), some only as responses (device info), and some as both.

The stock design uses a request queue with a default timeout of roughly 5
seconds per command. Better Glasses uses 6 seconds for control commands and 15
seconds for Wi-Fi/RTSP setup.

## Command reference

Values are shown in hex. "Blocked" commands are documented but never sent.

### Audio / earbud-side

| Opcode | Name | Payload | Direction |
| --- | --- | --- | --- |
| `01` | Device power | `[power]` | request/notify |
| `02` | Firmware version | string | request |
| `03` | Bluetooth name | string | request |
| `04` | EQ setting | 1 byte | request/notify |
| `05` | Key settings | array | request/notify |
| `06` | Volume | see note | request/notify |
| `07` | Play state | 1 byte | notify |
| `08` | Work mode | 1 byte | request/notify |
| `09` | In-ear status | 1 byte | request/notify |
| `0A` | Language | 1 byte | request/notify |
| `0C` | ANC mode | 1 byte | request/notify |
| `0D` | TWS | 1 byte | request |
| `0E` | TWS connected | 1 byte | request |
| `0F` | LED switch | 1 byte | request/notify |
| `11` | ANC gain | 1 byte | request/notify |
| `12` | Transparency gain | 1 byte | request/notify |
| `16` | Main side | 1 byte | request |
| `19` | Multipoint status | 1 byte | request/notify |
| `1A` | Multipoint info | struct | request/notify |
| `1B` | Multipoint event | struct | notify |
| `1C` | Voice recognition | 1 byte | request/notify |
| `20` | EQ / bass engine | 1 byte | request |
| `21` | Music control | 1 byte | request |
| `22` | Key event | 1 byte | notify |
| `23` | Auto shutdown | 1 byte | request |
| `24` | Factory reset | none | **blocked** |
| `25` | Set work mode | 1 byte | request |
| `26` | In-ear detect | 1 byte | request |
| `27` | Device info | key list | request |
| `28` | Notification toggle | 1 byte | request |
| `29` | Set language | 1 byte | request |
| `2A` | Finder | 1 byte | request |
| `2B` | Auto answer | 1 byte | request |
| `2C` | ANC mode | 1 byte | request |
| `2D` | Set Bluetooth name | string | request |
| `2E` | Set LED | 1 byte | request |
| `2F` | Clear pair record | none | **blocked** |
| `30` | ANC gain | 1 byte | request |
| `31` | Transparency gain | 1 byte | request |
| `32` | Spatial audio | 1 byte | request/notify |
| `33` | Multipoint enable | 1 byte | request |
| `34` | Speech recognition mode | 1 byte | request |
| `35` | ANC on/off | 1 byte | request |
| `36` | Bass engine | 1 byte | request |
| `37` | LE Audio BIS status | 1 byte | request |
| `38` | LE Audio BIS select | 1 byte | request |

Note on `06` volume: the stock `GlassVolume` model carries three independent
values (`mediaVolume`, `callVolume`, `systemVolume`) plus a `isFromApp` flag.
The wire layout is parsed by `GlassVolumePayloadHandler`; our implementation
reads the first three bytes as unsigned percentages and clamps to the range
reported by the device. Writing volume uses config key `0x8E` for glasses.

### Glasses / camera / Wi-Fi

| Opcode | Name | Payload | Direction |
| --- | --- | --- | --- |
| `80` | Bind service key | `[platform, token…]` | request |
| `81` | Bind key notify | status | notify |
| `82` | Re-bind service key | `[platform, token…]` | request |
| `83` | Unbind service key | `[platform, token…]` | request |
| `84` | Language list | TLV | request |
| `85` | Glass SN | string | request |
| `86` | Glass device model | string | request |
| `87` | Supported voice commands | list | request |
| `88` | Music playback source | 1 byte | request |
| `89` | Current volume type | 1 byte | notify |
| `8A` | AI chat support | 1 byte | request |
| `8B` | Authorization info | struct | request/notify |
| `8C` | Brightness (config key) | 0–100 | config TLV |
| `8D` | Support volume control | bool | request |
| `8E` | Current volume (config key) | 0–100 | config TLV |
| `8F` | Current media type | 1 byte | request |
| `93` | Resolution (config key) | see below | config TLV |
| `95` | Show current volume | bool | request |
| `96` | Support detection | bool | request |
| `98` | Support A/V limits | bool | request |
| `9A` | Screen switch (config key) | bool | config TLV |
| `9B` | App list | list | request |
| `9C` | Speed | 1 byte | request |
| `9F` | AI chat Opus data | Opus frames | notify |
| `A0` | AI kit support | bitfield | request |
| `A3` | Wi-Fi support | bool | request |
| `A5` | Image post-processing | 1 byte | request |
| `B0` | AI chat state | 1 byte | notify |
| `B1` | AI record state | 1 byte | notify |
| `B2` | AI record data | PCM/Opus | notify |
| `B3` | Translate | TLV | request/notify |
| `BC` | Device live stream | — | notify |
| `BD` | Camera picture push | image | notify |
| `E0` | Coprocessor info | empty; reply 1 byte type code | request |
| `E1` | Take photo | `[mode]` | request |
| `E2` | Turn camera subsystem off | none | request |
| `E3` | AI picture push | image | notify |
| `E4` | Start video recording | none | request |
| `E5` | Start audio recording | none | request |
| `E6` | Set Wi-Fi config | TLV, see below | request |
| `E7` | Wi-Fi file address | UTF-8 URL | notify |
| `E8` | Start live stream / RTSP address | empty request; URL notify | both |
| `E9` | Coprocessor version | string | request |
| `EA` | Storage info | struct | request |
| `EB` | File manage / delete / format | command byte | request |
| `EC` | Wi-Fi info | struct | request/notify |
| `ED` | Try start OTA | none | **blocked** |
| `EE` | Media file count | integer | request |
| `EF` | Set time | epoch/struct | request |
| `F0` | Set time (alternate) | struct | request |
| `F2` | Wi-Fi Direct address | MAC string | notify |
| `F3` | Take photo (glass) | mode | request |
| `F4` | Retry authentication | mode | request |
| `F5` | WeChat Pay certification | data | request |
| `F6` | Glass work state | struct | request |
| `F7` | Set glass config | TLV | request |
| `F8` | Glass word / text | TLV/string | request |
| `FA` | Push text | UTF-8 string, max 240 bytes | request, no documented response |
| `FB` | Glass control | command | request |
| `FC` | Debug | command | request |

Opcodes are also used inside TLV responses; the same numeric value can mean a
config key rather than a top-level command. For example `0x8C` is brightness
when it appears inside a `0xF7` payload, not a command.

## Device info request (`0x27`)

`DeviceInfoRequest(1)` requests the "glass info" key set. Stock
`requireInfo(key)` appends `[key, 0x00]` per key, so the wire payload is
key/zero pairs (70 bytes for the 35 keys), **not** the bare key list
(hardware-confirmed 2026-12-09: the bare list drew no response):

```
01 02 05 06 09 0A 0D 0E 16 1C FE 26 80 81 84 85 86 8B 8D 8E 89 8F
82 83 96 98 9B 9A 93 9F 9C 8A A3 A5 FE
```

encoded on the wire as `01 00 02 00 05 00 …`.

`DeviceInfoRequest(0)` requests the earbud key set:

```
01 02 03 04 05 06 07 08 09 0A 0B 0C 0D 0E 0F 10 11 12 13 14 15 16 17
18 19 1A 1C 1D 1E 1F 20 F0 FE 25 26 80 81 84 85 86 8B 8D 8E 89 A3 A5
```

The response is TLV: repeated `[key][length][value…]`. One-byte values `0`/`1`
are exposed as booleans by the stock parser; larger values remain byte arrays.
Our parser keeps both the raw map and typed known fields so an unknown firmware
revision cannot crash the UI.

Known response keys used by the app:

| Key | Meaning | Decoding |
| --- | --- | --- |
| `01` | Battery / power | first byte percent |
| `02` | Firmware | ASCII/UTF-8 string |
| `05` | Key settings | raw |
| `06` | Volume | three bytes: media, call, system |
| `09` | In-ear | bool |
| `0A` | Language | byte |
| `0D`/`0E` | TWS / connected | bool |
| `16` | Main side | byte |
| `1C` | Voice recognition | bool |
| `26` | Call recording support | bool |
| `85` | Serial number | string |
| `86` | Model | string |
| `89` | Volume type | byte |
| `8A` | AI chat support | bool |
| `8B` | Authorization state | raw |
| `8D` | Volume control support | bool |
| `8E` | Current volume | byte |
| `8F` | Media type | byte |
| `93` | Resolution | byte/enum |
| `96` | Detection support | bool |
| `98` | A/V limit support | bool |
| `9A` | Screen switch | bool |
| `9B` | App list | list |
| `9C` | Speed | byte |
| `9F` | AI chat Opus support | bool |
| `A3` | Wi-Fi support | bool |
| `A5` | Image post-process support | byte |
| `FE` | Device capabilities | bitfield |

### Glass config TLV (`0xF7`)

Payload is `[key][length][value…]` for each setting, concatenated.

| Key | Setting | Value |
| --- | --- | --- |
| `0x8C` | Brightness | 0–100 |
| `0x8E` | Volume | 0–100 |
| `0x93` | Resolution | device enum, read first |
| `0x9A` | Screen on/off | 0/1 |
| `0x83` | Audio recording limit | minutes |
| `0x82` | Video recording limit | minutes |
| `0x8B` | Service auth state | read-only |

Only send writable keys after reading the current value and asking the user to
confirm. `0x8B` is never written: it is the vendor authorization state.

### Text push (`0xFA`)

Payload is the message as a bare UTF-8 string (no TLV, no terminator added).
The frame codec fragments at 15 bytes per frame and allows at most 16
fragments, so the largest sendable payload is 240 bytes; longer text is
rejected before any write. No response shape is documented in the stock
mapping, so the app treats the command as fire-and-forget: a completed GATT
write is success, a failed write is the error. Untested on hardware.

## Wi-Fi config TLV (`0xE6`)

```
01 01 <mode>                       mode: 2 = P2P (see note)
02 <len> <ssid UTF-8>
03 <len> <password UTF-8>
04 01 <channel>                    channel, 0 = auto
```

`ABMateManager.WifiMode` defines `LOCAL_HOTSPOT = 0`, `STATION = 1`, `P2P = 2`.
The older `GlassWifiConfigRequest` class names `0` as station and `1` as AP,
so those two legacy values disagree across layers; only **P2P = 2** is used by
Better Glasses and is the only value verified by both code paths.

P2P mode uses SSID `AiGlassDb_<0..9999>`, empty password, channel 0. The stock
code sends this immediately before starting live streaming or file transfer.

## Live stream request (`0xE8`)

- `DeviceStartStreamingRequest()` sends an empty payload and starts the default
  stream.
- `DeviceStartStreamingRequest(quality)` sends 3 bytes:

```
[bitrateMbps, qualityFactor, iFrameInterval]
```

Payload layout is `[bitrateMbps, qualityFactor, iFrameInterval]`.

| UI quality | Payload | Bitrate | Quality factor | I-frame interval |
| --- | --- | --- | --- | --- |
| 0 | `01 1E 3C` | 1 | 30 | 60 |
| 25 | `02 14 1E` | 2 | 20 | 30 |
| 50 | `04 0A 0F` | 4 | 10 | 15 |
| 75 | `06 05 0A` | 6 | 5 | 10 |
| 100 | `08 00 05` | 8 | 0 | 5 |

The glasses answer with an `0xE8` notification whose payload is the complete
RTSP URL. Treat the payload as UTF-8 and trim at the first NUL.

## Authentication (`0x80`, `0x82`, `0x83`, `0xF4`)

The vendor uses an opaque "service key" token:

- `BindSKRequest(platform, token)` → payload `[platform][token UTF-8]`
- `ReBindSKRequest(platform, token)` → same layout
- `UnBindSKRequest(platform, token)` → same layout
- `RetryAuthRequest(mode)` → payload `[mode]`

The token is issued by the vendor cloud (`/v2/device/activate` or
`https://ai-test.topstepht.com/v1/auth/device`). Better Glasses does not have a
vendor token, so it **does not send bind commands**. The device remains usable
for BLE control, Wi-Fi, RTSP, and media because those paths do not require the
service key. AI chat and translation do require it and are therefore unavailable.

## Safety rules in code

- `CommandId.FACTORY_RESET`, `CLEAR_PAIR_RECORD`, `TRY_START_OTA` are present in
  the enum for documentation but `GlassesRepository` refuses to send them.
- Unknown opcodes can be sent only through the diagnostics screen, which is
  gated behind a debug build.
- All persistent writes show the old and new value before sending.
- A failed write is reported as a failed write; it is never followed by an
  automatic retry that could double-apply a setting.
