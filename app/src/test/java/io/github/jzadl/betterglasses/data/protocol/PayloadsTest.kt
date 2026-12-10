package io.github.jzadl.betterglasses.data.protocol

import io.github.jzadl.betterglasses.domain.DeviceSnapshot
import io.github.jzadl.betterglasses.domain.StreamQuality
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PayloadsTest {
    @Test
    fun `volume payload carries type then level`() {
        assertArrayEquals(byteArrayOf(0, 70), Payloads.volume(70))
        assertArrayEquals(byteArrayOf(2, 200.toByte()), Payloads.volume(200, volumeType = 2))
        assertArrayEquals(byteArrayOf(0, 0xFF.toByte()), Payloads.volume(300))
    }

    @Test
    fun `p2p config uses stock TLV layout`() {
        val payload = Payloads.p2pWifiConfig("AiGlassDb_0042", channel = 6)
        val tlv = Tlv.decode(payload)

        assertArrayEquals(byteArrayOf(2), tlv[0x01])
        assertEquals("AiGlassDb_0042", tlv.getValue(0x02).toString(Charsets.UTF_8))
        assertEquals(0, tlv.getValue(0x03).size)
        assertArrayEquals(byteArrayOf(6), tlv[0x04])
    }

    @Test
    fun `parse volume supports one or three values`() {
        assertEquals(9, Payloads.parseVolume(byteArrayOf(9))?.media)
        val three = Payloads.parseVolume(byteArrayOf(10, 20, 30))!!
        assertEquals(10, three.media)
        assertEquals(20, three.call)
        assertEquals(30, three.system)
        assertNull(Payloads.parseVolume(ByteArray(0)))
    }

    @Test
    fun `device info maps battery firmware model and limits`() {
        val payload = Tlv.encode(
            listOf(
                ConfigKey.BATTERY to byteArrayOf(87),
                ConfigKey.FIRMWARE to "1.2.3".toByteArray(),
                ConfigKey.MODEL to "AG-01".toByteArray(),
                ConfigKey.SERIAL to "SN123".toByteArray(),
                ConfigKey.VOLUME to byteArrayOf(40, 50, 60),
                ConfigKey.BRIGHTNESS to byteArrayOf(75),
                ConfigKey.SCREEN_SWITCH to byteArrayOf(1),
                ConfigKey.RESOLUTION to byteArrayOf(2),
                ConfigKey.VIDEO_LIMIT to byteArrayOf(10),
                ConfigKey.AUDIO_LIMIT to byteArrayOf(30),
                ConfigKey.WIFI_SUPPORTED to byteArrayOf(1),
                ConfigKey.AUTHORIZATION to byteArrayOf(0x01, 0x0A),
            ),
        )

        val snapshot = Payloads.parseDeviceInfo(payload, DeviceSnapshot())

        assertEquals(87, snapshot.batteryPercent)
        assertEquals("1.2.3", snapshot.firmware)
        assertEquals("AG-01", snapshot.model)
        assertEquals("SN123", snapshot.serial)
        assertEquals(40, snapshot.volume?.media)
        assertEquals(75, snapshot.brightness)
        assertEquals(true, snapshot.screenOn)
        assertEquals(2, snapshot.resolution)
        assertEquals(10, snapshot.videoLimitMinutes)
        assertEquals(30, snapshot.audioLimitMinutes)
        assertEquals(true, snapshot.wifiSupported)
        assertEquals("01 0a", snapshot.authorizationState)
    }

    @Test
    fun `device info keeps previous values for absent keys`() {
        val previous = DeviceSnapshot(batteryPercent = 55, firmware = "old")
        val snapshot = Payloads.parseDeviceInfo(
            Tlv.encode(listOf(ConfigKey.MODEL to "new".toByteArray())),
            previous,
        )

        assertEquals(55, snapshot.batteryPercent)
        assertEquals("old", snapshot.firmware)
        assertEquals("new", snapshot.model)
    }

    @Test
    fun `push text is trimmed utf-8`() {
        assertArrayEquals("hello".toByteArray(Charsets.UTF_8), Payloads.pushText("  hello  "))
        assertArrayEquals(
            "café".toByteArray(Charsets.UTF_8),
            Payloads.pushText("café"),
        )
    }

    @Test
    fun `push text rejects blank input`() {
        assertNull(Payloads.pushText(""))
        assertNull(Payloads.pushText("   \n\t "))
    }

    @Test
    fun `push text enforces the fragmentable byte limit`() {
        val exactlyMax = "a".repeat(Payloads.MAX_PUSH_TEXT_BYTES)
        assertEquals(Payloads.MAX_PUSH_TEXT_BYTES, Payloads.pushText(exactlyMax)?.size)
        assertNull(Payloads.pushText(exactlyMax + "a"))
        // (MAX/2) two-byte characters exactly fill the byte budget.
        val pairs = Payloads.MAX_PUSH_TEXT_BYTES / 2
        assertEquals(Payloads.MAX_PUSH_TEXT_BYTES, Payloads.pushText("é".repeat(pairs))?.size)
        assertNull(Payloads.pushText("é".repeat(pairs + 1)))
    }

    @Test
    fun `binary firmware version formats as dotted decimal`() {
        // Hardware capture: key 0x02 = 01 00 01 00.
        val payload = Tlv.encode(listOf(ConfigKey.FIRMWARE to byteArrayOf(1, 0, 1, 0)))
        val snapshot = Payloads.parseDeviceInfo(payload, DeviceSnapshot())
        assertEquals("1.0.1", snapshot.firmware)
    }

    @Test
    fun `volume falls back to key 0x8E single byte`() {
        val payload = Tlv.encode(listOf(ConfigKey.VOLUME_LEVEL to byteArrayOf(42)))
        val snapshot = Payloads.parseDeviceInfo(payload, DeviceSnapshot())
        assertEquals(42, snapshot.volume?.media)
    }

    @Test
    fun `glass info request encodes key zero pairs`() {
        val payload = Payloads.GLASS_INFO_KEYS
        assertEquals(70, payload.size)
        assertArrayEquals(byteArrayOf(0x01, 0x00, 0x02, 0x00), payload.copyOfRange(0, 4))
        assertArrayEquals(
            byteArrayOf(0x01, 0x02, 0x05, 0x06),
            ByteArray(4) { payload[it * 2] },
        )
        assertEquals(0, payload.last().toInt())
    }

    @Test
    fun `all stream qualities match the observed wire values`() {
        assertArrayEquals(byteArrayOf(0x01, 0x1E, 0x3C), StreamQuality.LOW.wire)
        assertArrayEquals(byteArrayOf(0x02, 0x14, 0x1E), StreamQuality.MEDIUM.wire)
        assertArrayEquals(byteArrayOf(0x04, 0x0A, 0x0F), StreamQuality.BALANCED.wire)
        assertArrayEquals(byteArrayOf(0x06, 0x05, 0x0A), StreamQuality.HIGH.wire)
        assertArrayEquals(byteArrayOf(0x08, 0x00, 0x05), StreamQuality.MAX.wire)
    }
}
