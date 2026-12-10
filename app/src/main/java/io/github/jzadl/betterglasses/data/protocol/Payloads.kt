package io.github.jzadl.betterglasses.data.protocol

import io.github.jzadl.betterglasses.core.asAscii
import io.github.jzadl.betterglasses.core.uint8At
import io.github.jzadl.betterglasses.domain.DeviceSnapshot
import io.github.jzadl.betterglasses.domain.VolumeState

object Payloads {
    private val GLASS_INFO_KEY_LIST: List<Int> = listOf(
        0x01, 0x02, 0x05, 0x06, 0x09, 0x0A, 0x0D, 0x0E, 0x16, 0x1C, 0xFE,
        0x26, 0x80, 0x81, 0x84, 0x85, 0x86, 0x8B, 0x8D, 0x8E, 0x89, 0x8F,
        0x82, 0x83, 0x96, 0x98, 0x9B, 0x9A, 0x93, 0x9F, 0x9C, 0x8A, 0xA3,
        0xA5, 0xFE,
    )

    /**
     * "Glass info" key set from `DeviceInfoRequest(1)`. Stock
     * `requireInfo(key)` appends `[key, 0x00]` per key, so the wire payload
     * is key/zero pairs (70 bytes), NOT a bare key list (35 bytes). Sending
     * the bare list was confirmed on hardware to draw no response at all
     * (2026-12-09).
     */
    val GLASS_INFO_KEYS: ByteArray = ByteArray(GLASS_INFO_KEY_LIST.size * 2).also { out ->
        GLASS_INFO_KEY_LIST.forEachIndexed { index, key ->
            out[index * 2] = key.toByte()
            out[index * 2 + 1] = 0
        }
    }


    fun empty(): ByteArray = ByteArray(0)

    fun byte(value: Int): ByteArray = byteArrayOf(value.coerceIn(0, 255).toByte())

    fun ascii(value: String): ByteArray = value.toByteArray(Charsets.UTF_8)

    fun config(key: Int, value: ByteArray): ByteArray =
        Tlv.encode(listOf(key to value))

    fun config(entries: List<Pair<Int, ByteArray>>): ByteArray = Tlv.encode(entries)

    fun volume(value: Int, volumeType: Int = 0): ByteArray {
        // Stock setGlassVolume(int type, int volume) writes [type, volume].
        return byteArrayOf(volumeType.coerceIn(0, 255).toByte(), value.coerceIn(0, 255).toByte())
    }

    fun p2pWifiConfig(ssid: String, channel: Int = 0): ByteArray {
        val ssidBytes = ssid.toByteArray(Charsets.UTF_8)
        require(ssidBytes.size <= 32) { "SSID must be 32 bytes or less" }
        return Tlv.encode(
            listOf(
                0x01 to byteArrayOf(0x02), // P2P
                0x02 to ssidBytes,
                0x03 to ByteArray(0),
                0x04 to byteArrayOf(channel.coerceIn(0, 255).toByte()),
            ),
        )
    }

    fun stream(quality: ByteArray): ByteArray = quality.copyOf()

    /**
     * Payload for the `0xFA` push-text request: the trimmed text as UTF-8.
     * Returns null for blank text or text that cannot be fragmented by
     * [FrameCodec] (at most 16 frames of [FrameCodec.DEFAULT_FRAGMENT_SIZE]).
     */
    fun pushText(text: String, maxBytes: Int = MAX_PUSH_TEXT_BYTES): ByteArray? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val bytes = trimmed.toByteArray(Charsets.UTF_8)
        return bytes.takeIf { it.size <= maxBytes }
    }

    /** Maximum push-text payload the frame codec can fragment (16 x 20). */
    const val MAX_PUSH_TEXT_BYTES: Int = 16 * FrameCodec.DEFAULT_FRAGMENT_SIZE

    /** Stock `DeleteFileRequest`: bare UTF-8 file name as payload. */
    fun deleteFile(fileName: String): ByteArray = fileName.toByteArray(Charsets.UTF_8)

    fun parseVolume(payload: ByteArray): VolumeState? {
        if (payload.isEmpty()) return null
        if (payload.size >= 3) {
            return VolumeState(
                media = payload.uint8At(0),
                call = payload.uint8At(1),
                system = payload.uint8At(2),
            )
        }
        val value = payload.uint8At(0)
        return VolumeState(value, value, value)
    }

    fun parseDeviceInfo(payload: ByteArray, previous: DeviceSnapshot): DeviceSnapshot {
        val tlv = Tlv.decode(payload)
        if (tlv.isEmpty()) return previous

        fun int(key: Int): Int? = tlv[key]?.takeIf { it.isNotEmpty() }?.let { it.uint8At(0) }
        fun bool(key: Int): Boolean? = tlv[key]?.takeIf { it.isNotEmpty() }?.let { it.uint8At(0) != 0 }
        fun text(key: Int): String? = tlv[key]?.takeIf { it.isNotEmpty() }?.asAscii()?.takeIf { it.isNotBlank() }

        // Key 0x02 is a binary version (hardware: 01 00 01 00), not text.
        // Printable payloads stay text; anything else is dotted decimal
        // with trailing zero components trimmed (01 00 01 00 -> "1.0.1").
        fun firmwareText(): String? {
            val raw = tlv[ConfigKey.FIRMWARE]?.takeIf { it.isNotEmpty() } ?: return previous.firmware
            val printable = raw.all { (it.toInt() and 0xFF) in 0x20..0x7E }
            if (printable) return text(ConfigKey.FIRMWARE) ?: previous.firmware
            val parts = raw.map { (it.toInt() and 0xFF).toString() }.dropLastWhile { it == "0" }
            return (parts.ifEmpty { listOf("0") }).joinToString(".")
        }

        return previous.copy(
            batteryPercent = int(ConfigKey.BATTERY)?.coerceIn(0, 100) ?: previous.batteryPercent,
            firmware = firmwareText(),
            model = text(ConfigKey.MODEL) ?: previous.model,
            serial = text(ConfigKey.SERIAL) ?: previous.serial,
            volume = tlv[ConfigKey.VOLUME]?.let { parseVolume(it) }
                ?: tlv[ConfigKey.VOLUME_LEVEL]?.takeIf { it.isNotEmpty() }?.let { level ->
                    // Key 0x8E carries the current media volume as one byte.
                    val value = level.uint8At(0).coerceIn(0, 100)
                    VolumeState(value, value, value)
                }
                ?: previous.volume,
            brightness = int(ConfigKey.BRIGHTNESS) ?: previous.brightness,
            screenOn = bool(ConfigKey.SCREEN_SWITCH) ?: previous.screenOn,
            resolution = int(ConfigKey.RESOLUTION) ?: previous.resolution,
            videoLimitMinutes = int(ConfigKey.VIDEO_LIMIT) ?: previous.videoLimitMinutes,
            audioLimitMinutes = int(ConfigKey.AUDIO_LIMIT) ?: previous.audioLimitMinutes,
            wifiSupported = bool(ConfigKey.WIFI_SUPPORTED) ?: previous.wifiSupported,
            authorizationState = tlv[ConfigKey.AUTHORIZATION]?.takeIf { it.isNotEmpty() }
                ?.joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
                ?: previous.authorizationState,
            lastUpdated = System.currentTimeMillis(),
        )
    }
}

object DeviceText {
    fun coprocessorLabel(value: Int?): String = when (value) {
        null -> "Unknown"
        0 -> "None"
        1 -> "QZ V821"
        2 -> "TX W81X"
        3 -> "Realtek"
        4 -> "BlueX"
        5 -> "USB UVC"
        else -> "Type $value"
    }
    fun resolutionLabel(value: Int?): String = when (value) {
        null -> "Unknown"
        0 -> "640 x 480"
        1 -> "1280 x 720"
        2 -> "1920 x 1080"
        else -> "Mode $value"
    }
}
