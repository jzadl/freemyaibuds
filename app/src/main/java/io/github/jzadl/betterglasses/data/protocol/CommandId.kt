package io.github.jzadl.betterglasses.data.protocol

/**
 * Opcodes from `com.bluetrum.devicemanager.cmd.Command`. Only commands that are
 * actually used by this app are kept here; the full map lives in
 * `docs/protocol-ble.md`.
 */
object CommandId {
    const val DEVICE_POWER = 0x01
    const val FIRMWARE_VERSION = 0x02
    const val VOLUME = 0x06
    const val MULTIPOINT_STATUS = 0x19
    const val MULTIPOINT_INFO = 0x1A
    const val MULTIPOINT_EVENT = 0x1B
    const val DEVICE_INFO = 0x27
    const val FACTORY_RESET = 0x24
    const val CLEAR_PAIR_RECORD = 0x2F
    const val MULTIPOINT_ENABLE = 0x33
    const val BIND_SK = 0x80
    const val BIND_SK_NOTIFY = 0x81
    const val REBIND_SK = 0x82
    const val UNBIND_SK = 0x83
    const val GLASS_SN = 0x85
    const val GLASS_MODEL = 0x86
    const val AUTHORIZATION_INFO = 0x8B
    const val TAKE_PHOTO = 0xE1
    const val COPROCESSOR_INFO = 0xE0
    const val CAMERA_OFF = 0xE2
    const val START_VIDEO = 0xE4
    const val SET_WIFI_CONFIG = 0xE6
    const val WIFI_FILE_ADDRESS = 0xE7
    const val STREAM = 0xE8
    const val RTSP_URL = 0xEF
    const val WIFI_DIRECT_ADDRESS = 0xF2
    const val RETRY_AUTH = 0xF4
    const val SET_CONFIG = 0xF7
    const val PUSH_TEXT = 0xFA
    const val DELETE_FILE = 0xEB
    const val WIFI_INFO = 0xEC
    const val GLASS_CONTROL = 0xFB

    const val TYPE_REQUEST = 1
    const val TYPE_RESPONSE = 2
    const val TYPE_NOTIFICATION = 3

    /** Commands that must never be sent. Enforced by the transport. */
    val blocked = setOf(FACTORY_RESET, CLEAR_PAIR_RECORD, 0xED)
}

/** Keys inside a `0x27` device-info TLV response and a `0xF7` config payload. */
object ConfigKey {
    const val BATTERY = 0x01
    const val FIRMWARE = 0x02
    const val VOLUME = 0x06
    const val VIDEO_LIMIT = 0x82
    const val AUDIO_LIMIT = 0x83
    const val SERIAL = 0x85
    const val MODEL = 0x86
    const val AUTHORIZATION = 0x8B
    const val BRIGHTNESS = 0x8C
    const val VOLUME_LEVEL = 0x8E
    const val RESOLUTION = 0x93
    const val SCREEN_SWITCH = 0x9A
    const val WIFI_SUPPORTED = 0xA3
}
