# Reverse-engineering findings

Inventory of the stock `com.topstep.aibuds` 1.9.8 package and the parts that
matter for an independent client. The full decompiled tree is not committed
because it is hundreds of megabytes; this document is the durable record.

## Package facts

| Item | Value |
| --- | --- |
| Package | `com.topstep.aibuds` |
| Version | 1.9.8 |
| UI toolkit | Flutter (AOT `libapp.so`) + native activities |
| Min SDK | 26 |
| Target / compile SDK | 36 |
| Main activity | `com.topstep.aibuds.MainActivity` |
| Native activities | `RtspPlayerActivity`, `RtspPlatformView` |
| Services | `AIService`, `MqttService` |
| Protection | PairIP wrapper (`com.pairip.VMRunner`) |
| ABIs | `arm64-v8a`, `armeabi-v7a` (XAPK split) |

The APK ships both a Flutter UI and a native RTSP player. The Flutter side
handles onboarding, account, AI chat, and most settings; the native side owns
Bluetooth, Wi-Fi, media download, and video.

## Vendor stack

| Component | Purpose |
| --- | --- |
| Topstep WearKit (`com.topstep.wearkit`) | Device abstraction and connector |
| ABMate adapter (`com.topstep.wearkit.abmate`) | Bluetrum-specific commands |
| Bluetrum `devicemanager` | Frame codec, GATT transport, command handlers |
| FitCloud SDK v2 | Account, device activation, fitness data |
| Realtek / JieLi OTA | Firmware update for other device families |
| Azure Speech | Cloud speech recognition |
| DuerOS | Baidu voice assistant integration |
| NetEase Cloud Music web JS | Music source |
| `com.starburst.sdk` | Vendor analytics/ads |
| LibVLC + FFmpeg | RTSP playback fallbacks |
| Sentry | Crash reporting |
| MQTT (Paho) | Push/control channel |

Only the Bluetrum BLE protocol and the Wi-Fi/RTSP media paths are reimplemented.
Everything account-, ads-, or OTA-related is out of scope.

## Permissions in the stock manifest (relevant subset)

```
BLUETOOTH, BLUETOOTH_ADMIN           (maxSdk 30)
BLUETOOTH_SCAN, BLUETOOTH_CONNECT    (S+)
ACCESS_FINE_LOCATION                 (BLE scan on <= 32)
ACCESS_COARSE_LOCATION
ACCESS_WIFI_STATE, CHANGE_WIFI_STATE
NEARBY_WIFI_DEVICES                  (T+)
INTERNET, ACCESS_NETWORK_STATE
CAMERA
RECORD_AUDIO
FOREGROUND_SERVICE
FOREGROUND_SERVICE_CONNECTED_DEVICE
POST_NOTIFICATIONS
WAKE_LOCK
REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
QUERY_ALL_PACKAGES
```

The last two are unnecessary for this client and are not included.

## BLE protocol identifiers

| Item | Value |
| --- | --- |
| Service | `0000fdb3-0000-1000-8000-00805f9b34fb` |
| Write characteristic | `0000ff17-0000-1000-8000-00805f9b34fb` |
| Notify characteristic | `0000ff18-0000-1000-8000-00805f9b34fb` |
| CCCD | `00002902-0000-1000-8000-00805f9b34fb` |
| SPP fallback | `00001101-0000-1000-8000-00805f9b34fb` |

Key classes:

- `com.bluetrum.devicemanager.cmd.Command` — opcode table.
- `.../RequestHandler` — frame construction and fragmentation.
- `.../ResponseHandler` — frame parsing and sequence tracking.
- `.../ResponseMerger` — reassembly keyed by command/type/total.
- `com.topstep.aibuds.earphone.DefaultDeviceCommManager` — notification and
  response registration, Wi-Fi addresses.
- `com.topstep.aibuds.earphone.MediaDownloadManager` — HTTP catalogue and
  downloads.

See `protocol-ble.md` for the full command map.

## Cloud endpoints found in `libapp.so` and smali

```
wss://ai-test.topstepht.com/v1/realtime
https://ai-test.topstepht.com/v1/auth/device
https://api.hetangsmart.com
https://fitcloud.hetangsmart.com
https://fitcloud.hetangsmart.com/v2/device/activate
https://fitcloud.hetangsmart.com/v2/auth/*
```

| Endpoint | Purpose | Used by Better Glasses |
| --- | --- | --- |
| `/v1/auth/device` | Exchange device identity for an AI service token | No |
| `/v1/realtime` | WebSocket for AI chat audio | No |
| `/v2/device/activate` | FitCloud device activation | No |
| `/v2/auth/*` | FitCloud account login/refresh | No |
| `api.hetangsmart.com` | Vendor backend | No |

The AI realtime channel carries Opus audio and requires the service key issued
after binding (`0x80`/`0x82`). Without a vendor account the token cannot be
obtained legitimately, so the feature is out of scope.

## Telemetry and third-party SDKs

| SDK / DSN | Data |
| --- | --- |
| Sentry `o4511194266861568` | Crashes, device model, app version |
| Sentry `o4509265154867200` | Crashes from a second module |
| `com.starburst.sdk` | Ad/analytics identifiers |
| FitCloud | Account, health, device activation |
| DuerOS / Azure Speech | Voice audio when the assistant is used |
| MQTT | Push tokens and account messages |

Meta-data:

```
com.topstep.aibuds.persimwear = eeaafmbv8pl2pgod7ir853ocg9hfhd7a
```

The DSNs and keys are recorded here for identification only. Better Glasses
contains no telemetry, no advertising ID access, and no vendor keys.

## Authentication and binding

Commands:

| Opcode | Request | Payload |
| --- | --- | --- |
| `0x80` | `BindSKRequest` | `[platform][token UTF-8]` |
| `0x82` | `ReBindSKRequest` | `[platform][token UTF-8]` |
| `0x83` | `UnBindSKRequest` | `[platform][token UTF-8]` |
| `0xF4` | `RetryAuthRequest` | `[mode]` |
| `0x8B` | Authorization info | read-only struct |

The token is opaque and issued by the vendor cloud. The app cannot forge it and
does not try. `0x8B` is read to display authorization state but never written.

## Media and streaming facts

| Item | Value |
| --- | --- |
| HTTP media port | 8080 (`0x1F90`) default |
| Catalogue | `<baseUrl>/media.config` |
| Catalogue formats | JSON array, `{"files":[...]}`, plain lines |
| RTSP URL | UTF-8 payload of `0xE8` notification |
| Stock RTSP args | `--rtsp-tcp --network-caching=200 --no-drop-late-frames --no-skip-frames --aout=opensles` |
| Stock player intent extra | `rtsp_url` |
| Wi-Fi P2P SSID | `AiGlassDb_<0..9999>` |
| Default P2P channel | 0 (auto) |
| Group owner intent | 15 on Android 10+ |
| Download no-data timeout | 120 s |
| Download total timeout | 7.5 min |

The full stream quality table is in `protocol-ble.md` and
`protocol-wifi-rtsp.md`.

## Stock app behaviour worth preserving

- Device info is requested immediately after notifications are enabled.
- The app polls battery periodically and on resume.
- Wi-Fi settings are sent before every live/media session.
- The RTSP player is a separate full-screen activity that keeps the screen on.
- A failed BLE write is reported to the UI; the stock code does not silently
  retry fragmented writes.
- The app requests MTU 247 but tolerates a smaller value.

## Stock app behaviour deliberately not preserved

- Account login and cloud sync.
- AI chat, translation, and voice assistant.
- OTA, factory reset, pair-record clearing.
- Ads, analytics, crash reporting.
- Music service integrations (NetEase, etc.).
- `QUERY_ALL_PACKAGES` and battery-optimisation exemption prompts.

## Open questions

These require hardware or dynamic analysis and are tracked in `status.md`:

1. Exact `0x1A` multipoint struct layout.
2. Whether the glasses send the RTSP URL with a scheme on all firmware.
3. Whether P2P group owner is always the glasses on OEM Android builds.
4. Exact device-info key set for newer firmware revisions.
5. Whether `0xE8` requires `0xE6` first or starts a default stream on its own.
