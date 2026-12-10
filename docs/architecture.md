# Architecture

## Goals

- Keep the protocol layer independent of Android UI concerns.
- Make every I/O failure observable and retryable.
- Support a single connected pair of glasses with a stable foreground session.
- Stay small enough to audit and to build on a free CI runner.

## Modules and packages

```
io.github.jzadl.betterglasses
├── BetterGlassesApp.kt          Application + AppContainer
├── MainActivity.kt              Single activity, Compose host
├── core/                        Result, errors, hex, logging, time
├── data/
│   ├── ble/                     Scanner, GATT transport, frame codec
│   ├── protocol/                Command ids, TLV, payload builders/parsers
│   ├── device/                  GlassesRepository, connection state machine
│   ├── wifi/                    Wi-Fi Direct controller, media HTTP client
│   ├── bluetooth/               Classic profiles, audio route repository
│   └── settings/               DataStore preferences
├── domain/                      Immutable models and use-case-shaped APIs
├── service/                     Foreground connection service
└── ui/
    ├── theme/                   Material 3 colour, type, shapes
    ├── navigation/              Destinations and NavHost
    ├── components/              Shared cards, status chips, animations
    └── screens/                 Home, Devices, Glasses, Media, Live, Settings
```

Dependency direction is `ui → domain ← data`. `ui` never touches GATT or HTTP
directly. `data` never imports Compose.

## Runtime objects

`AppContainer` is created once in `BetterGlassesApp`:

| Object | Lifetime | Responsibility |
| --- | --- | --- |
| `SettingsStore` | app | Last device, preferences, feature flags |
| `BleScanner` | app | Scan sessions and results |
| `AbMateTransport` | connection | GATT lifecycle, write queue, frame reassembly |
| `GlassesRepository` | app | Session state, command API, polling |
| `WifiP2pController` | app | P2P discovery/connect, endpoint address |
| `MediaClient` | app | HTTP catalogue and downloads |
| `ClassicBluetoothRepository` | app | Bonded devices, profile states, audio routes |
| `GlassesConnectionService` | foreground | Keeps the session alive, exposes state |

ViewModels obtain the container through `viewModelFactory { initializer { ... } }`.

## Connection state machine

```
Idle → Scanning → Bonding → Connecting → Discovering → Ready
                                      ↘ Failed(reason) → Retry
Ready → Reconnecting → Ready
Ready → Disconnected → Idle
```

- `Scanning` is owned by `BleScanner`.
- `Bonding` is driven by `ACTION_BOND_STATE_CHANGED`; the app never assumes a
  bond succeeded just because `createBond()` returned true.
- `Discovering` performs service discovery, notification enablement, MTU
  request, and the initial device-info query.
- `Ready` means notifications are live and the first device-info response has
  been parsed (or timed out with a visible warning).

The state is a sealed interface in `domain/ConnectionState.kt`. UI maps each
state to a label, colour, and primary action; no screen invents its own state.

## Transport design

`AbMateTransport` owns one `BluetoothGatt` and a single writer coroutine.

1. `send(command, payload)` allocates the next 4-bit sequence number.
2. `FrameCodec.encode()` produces one or more 5-byte-header frames.
3. Frames are written to characteristic `ff17` using
   `WRITE_TYPE_DEFAULT`, one at a time, with a small inter-frame delay.
4. Notifications on `ff18` are appended to an accumulator. `FrameCodec.decode()`
   yields complete `(command, type, payload)` messages.
5. Requests await a `CompletableDeferred` keyed by command; notifications are
   emitted on a shared `MutableSharedFlow`.
6. Every request has a timeout and a typed `ProtocolError`.

There is no retry at the frame level. Retrying inside a fragmented message
would desynchronise the device sequence counter. Retries happen at the command
level, once, after a fresh device-info probe.

## Error model

```kotlin
sealed interface AppError {
    data object BluetoothDisabled : AppError
    data object PermissionDenied : AppError
    data object DeviceNotFound : AppError
    data class GattFailure(val status: Int) : AppError
    data object BondRejected : AppError
    data object Timeout : AppError
    data class Protocol(val detail: String) : AppError
    data class Wifi(val detail: String) : AppError
    data class Http(val code: Int) : AppError
    data class Unknown(val cause: Throwable) : AppError
}
```

Every repository method returns `AppResult<T>` (`Success` / `Failure`).
Exceptions are caught at the data boundary and converted; UI never sees a raw
`Throwable`. Each failure carries a human-readable message and a suggested
action (`Retry`, `Open settings`, `Re-pair`).

## Threading

- BLE callbacks arrive on a binder thread; they are immediately handed to the
  transport `CoroutineScope(Dispatchers.IO + SupervisorJob())`.
- `StateFlow` updates use immutable snapshots.
- GATT operations are serialised; Android's GATT stack does not tolerate
  concurrent `writeCharacteristic` or `discoverServices` calls.
- Media3 runs its own playback thread; the UI only observes player state.

## Persistence

`SettingsStore` (Preferences DataStore) stores:

- last connected device address and display name
- preferred live-stream quality tier
- whether the user accepted the "experimental" warning
- last media download directory

No credentials, tokens, or vendor account data are stored.

## Foreground service

`GlassesConnectionService` is a `connectedDevice` foreground service. It owns
the `GlassesRepository` session while the app is backgrounded, shows a
notification with connection state and battery, and stops when the user
disconnects. On Android 13+ the notification permission is requested during
onboarding; denial degrades to an unlisted service without crashing.

## UI

- Single `MainActivity`, edge-to-edge, dynamic colour when the platform supports
  it and a teal/amber fallback otherwise.
- Bottom navigation: Home, Devices, Glasses, Media.
- Live view is a full-screen destination that hides the bars and keeps the
  screen on.
- The Devices hub follows the Amazon Alexa pattern: a prominent scan card, an
  animated radar while scanning, a progress row during bonding, a "My devices"
  list, and a clear error row with Retry.
- Every destructive or persistent action uses a confirmation dialog that names
  the exact setting and its current value.

## Testing strategy

- Pure Kotlin unit tests for `FrameCodec`, TLV encoding/decoding, media catalogue
  parsing, and RTSP URL normalisation.
- Repository tests use fake transports (no Android framework).
- Instrumentation is limited to Compose smoke tests because no glasses are
  available in CI.
- Hardware validation remains manual and is tracked in `docs/status.md`.

## CI

```
push/tag → checkout → setup JDK 17 → setup Android SDK → setup Gradle (cache)
        → gradle :app:assembleDebug  (push)
        → gradle :app:assembleRelease (tag) → softprops/action-gh-release
```

Gradle dependency caches are restored by `gradle/actions/setup-gradle`. Failed
runs are diagnosed from the uploaded log; every failure gets a 5 Whys entry in
`docs/debug-log.md`.
