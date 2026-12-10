# Wi-Fi, media transfer, and RTSP

The glasses expose two different Wi-Fi personalities:

1. **Wi-Fi Direct (P2P)** for live video and bulk file transfer. The phone and
   the glasses form an ad-hoc group, and the glasses run an RTSP server and an
   HTTP file server on the group network.
2. **Station / AP mode** using an ordinary SSID and password. The stock app can
   configure this, but its primary path is P2P.

All facts below come from static analysis of `com.topstep.aibuds` 1.9.8
(`WifiP2pHelper`, `MediaDownloadManager`, `ABMateManager`, and the Flutter
`libapp.so`). They are **not yet confirmed on hardware**.

## Wi-Fi configuration over BLE (`0xE6`)

Before any Wi-Fi transfer the stock app sends command `0xE6` with a TLV payload:

```
01 01 <mode>
02 <len> <ssid UTF-8>
03 <len> <password UTF-8>
04 01 <channel>
```

- `mode`: `2` selects P2P. `ABMateManager.WifiMode` lists `LOCAL_HOTSPOT = 0`,
  `STATION = 1`, `P2P = 2`; the older `GlassWifiConfigRequest` names the first
  two values differently, so Better Glasses only relies on `2`.
- For P2P the SSID is `AiGlassDb_<0000..9999>`, the password is empty, the
  channel is `0` (auto), and the device is told to start P2P.
- The device replies with a little-endian integer status. `0` means the request
  was accepted. The stock code then waits for the Wi-Fi Direct state to reach
  `2` (`WIFI_P2P_STATE_ENABLED` / "opened") before continuing. A later `0xEC`
  Wi-Fi info notification and the P2P framework's group state are still used as
  the definitive signal that the link is usable.

The mode values are part of the public enum exposed by `ABMateManager`
(`WifiMode`). The app must not treat the P2P SSID as a normal Wi-Fi network: it
is not joined with `WifiManager`, it is joined through `WifiP2pManager`.

## Discovery and group formation

`WifiP2pHelper` wraps `WifiP2pManager`:

1. `initialize` a channel; check `ACCESS_FINE_LOCATION` / `NEARBY_WIFI_DEVICES`.
2. `discoverPeers` to populate the peer list.
3. Read the target MAC from BLE notification `0xF2` (Wi-Fi Direct address).
   The stock code may also match the peer by interface address or device name.
4. `connect` with a `WifiP2pConfig`:
   - `deviceAddress` = target MAC,
   - WPS setup method `PBC`,
   - `groupOwnerIntent` = 15 on Android 10+ (ask to become group owner).
5. Watch `WIFI_P2P_CONNECTION_CHANGED_ACTION`, then call
   `requestConnectionInfo` and read `WifiP2pInfo.groupOwnerAddress` and
   `groupFormed`.
6. The stock app accepts either role. Group owner intent is a preference, not a
   guarantee; some OEM stacks ignore it.

The RTSP and HTTP endpoints are always addressed through
`groupOwnerAddress`, never through a hard-coded `192.168.49.1`. The group owner
is normally the glasses, because they run the servers.

`WifiP2pHelper` also exposes `removeGroup` on teardown. The app removes the
group when the live view or media session ends so the Wi-Fi radio can return to
its normal network.

### Permissions

| Android version | Required |
| --- | --- |
| 13+ (API 33+) | `NEARBY_WIFI_DEVICES`, `ACCESS_FINE_LOCATION` for some OEMs |
| 12 and below | `ACCESS_FINE_LOCATION`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE` |
| All | `INTERNET`, `ACCESS_NETWORK_STATE` |

`NEARBY_WIFI_DEVICES` is a runtime permission. Location services must be enabled
on API 32 and below, otherwise `discoverPeers` silently returns an empty list.

## Endpoint addresses over BLE

| Opcode | Payload | Meaning |
| --- | --- | --- |
| `0xE7` | empty request; URL as notification | Starts the HTTP file server and delivers its base URL |
| `0xE8` | 3 quality bytes in request; URL or status in response | Starts RTSP and delivers the stream URL |
| `0xEC` | TLV/struct, request + notification | Wi-Fi state (mode, SSID, address) |
| `0xF2` | raw 6-byte MAC, notification | Wi-Fi Direct device address |

`0xE7` is the stock `GlassFileManageRequest`: an empty request. Its direct
response is a little-endian integer status; `0` means the server request was
accepted. The URL arrives separately as a UTF-8 notification. `0xE8` follows the
same pattern: the response carries either an inline URL or an integer status,
and a nonzero little-endian status means the camera refused to start.

`0xF2` carries the peer address as **six raw bytes**, not ASCII. The app also
accepts an ASCII `AA:BB:CC:DD:EE:FF` string for firmware variants that format it.

`0xE7` and `0xE8` are delivered **after** the Wi-Fi link is up. The stock app
waits for them with a timeout; the exact timeout is not exposed as a constant,
but the media downloader uses 120 s as a no-data timeout and 7.5 min as a total
download timeout (`NO_DATA_TIMEOUT_MS = 0x1D4C0`, `MAX_DOWNLOAD_TIME_MS =
0x6DDD00`).

The RTSP URL is runtime data. There is no `rtsp://` literal for the glasses in
the APK: the only occurrences belong to generic libraries. The app must treat
the `0xE8` payload as the complete endpoint and normalise it only when the
scheme is missing.

```
raw = "192.168.49.1:554/live"
normalised = "rtsp://192.168.49.1:554/live"

raw = "rtsp://192.168.49.1:8554/stream"
normalised = unchanged
```

Trailing NUL bytes and whitespace are trimmed. If the payload is empty, the
request failed and the UI must show an error rather than guessing a URL.

## HTTP media transfer

The media catalogue lives at:

```
<baseUrl>/media.config
```

where `<baseUrl>` is the `0xE7` string. The stock code concatenates the base
string with `media.config`; if the base has no scheme the HTTP client adds
`http://`. If no port is present the default is **8080** (`0x1F90`). The
downloader also reserves ports 8080–8100 for its own local server during OTA,
which confirms 8080 as the device default.

### Catalogue formats

`MediaDownloadManager` tolerates three shapes:

1. **JSON array**

   ```json
   ["VID_0001.MP4", "IMG_0002.JPG"]
   ```

2. **JSON object**

   ```json
   { "files": ["VID_0001.MP4", "IMG_0002.JPG"] }
   ```

3. **Plain text**, one file name per line, with optional `key=value` or
   `name:size` decorations. The parser falls back to line splitting when JSON
   decoding fails and keeps tokens that look like file names.

File names are requested relative to the same base URL. The stock downloader
strips HTTP headers if the device prepends them and stores files in a directory
derived from the base URL. Better Glasses stores downloads under
`Android/data/io.github.jzadl.betterglasses/files/media/<device>` and records
them in the local library.

### Download behaviour

- One file at a time over `HttpURLConnection` (the stock `HttpTransManager` is a
  thin wrapper around it).
- Progress is reported per file and for the batch.
- A stalled connection is aborted after 120 s without data; a whole batch is
  aborted after 7.5 min.
- Partial files are deleted on cancellation, never shown in the library.
- The app does not delete files on the glasses. `0xEB` (file manage) is
  documented but not implemented; see `docs/status.md`.

## RTSP live video

### Start sequence

1. Connect BLE and wait for `Ready`.
2. Send `0xE6` P2P config.
3. Form the P2P group and wait for `groupFormed` and a group-owner address.
4. Send `0xE8` with either an empty payload (default quality) or a 3-byte
   quality payload.
5. Wait for the `0xE8` notification containing the RTSP URL.
6. Hand the URL to Media3 ExoPlayer with the RTSP module.

The stock `RtspPlayerActivity` receives the URL in the `rtsp_url` intent extra
and starts LibVLC with:

```
--rtsp-tcp
--network-caching=200
--no-drop-late-frames
--no-skip-frames
--aout=opensles
```

The Flutter/FFmpeg path uses the equivalent
`-rtsp_transport tcp -fflags nobuffer -flags low_delay`.

Better Glasses uses Media3 with `RtspMediaSource.Factory().setForceUseRtpTcp(true)`
and a small buffer. There is no UDP fallback: the stock app forces TCP, and UDP
loses packets on congested 2.4 GHz links.

### Quality tiers (`0xE8` request payload)

Payload layout is `[bitrateMbps, qualityFactor, iFrameInterval]`.

| Tier | Payload bytes | Bitrate (Mbps) | Quality factor | I-frame interval |
| --- | --- | --- | --- | --- |
| 0 (lowest) | `01 1E 3C` | 1 | 30 | 60 |
| 25 | `02 14 1E` | 2 | 20 | 30 |
| 50 | `04 0A 0F` | 4 | 10 | 15 |
| 75 | `06 05 0A` | 6 | 5 | 10 |
| 100 (highest) | `08 00 05` | 8 | 0 | 5 |

The stock `DeviceStartStreamingRequest.Tier` constructor stores these in the
order `(bitrate, qualityFactor, iFrameInterval)`, and `getPayload()` writes them
in that order. Better Glasses maps its five quality labels to these bytes and
logs the raw payload.

### Player behaviour

- Full-screen, landscape-capable, keep-screen-on.
- Show connection state, buffered position, and a retry action.
- On error, tear down the player and the P2P group; do not silently reconnect
  (a new `0xE8`/`0xE6` cycle is required).
- Snapshot: `Player.getCurrentFrame()` is not available for RTSP, so the app
  renders the `SurfaceView`/`TextureView` into a `Bitmap` through
  `PixelCopy` on API 26+.

### Teardown

Stop the player, send no stop command (none was observed in the stock app),
remove the P2P group, and optionally switch Wi-Fi back to the previous network.
The glasses stop streaming when the RTSP client disconnects.

## Failure modes and UI contract

| Failure | Detection | UI |
| --- | --- | --- |
| Wi-Fi P2P disabled | `WIFI_P2P_STATE_CHANGED_ACTION` disabled | "Enable Wi-Fi" action |
| Peer not found | discovery timeout (30 s) | Retry / "Keep glasses awake" |
| Group not formed | connection info `groupFormed == false` | Retry, show peer status |
| No RTSP URL | `0xE8` timeout (15 s) | Retry stream, show BLE state |
| Player error | Media3 `Player.Listener.onPlayerError` | Error card + retry |
| Media server unreachable | HTTP connect timeout (5 s) | Show base URL and retry |
| Empty catalogue | `media.config` empty or 0 files | Empty state, not an error |

Every failure keeps the BLE session alive. Wi-Fi problems must never drop the
control channel.
