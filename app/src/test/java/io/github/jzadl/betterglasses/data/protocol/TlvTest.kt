package io.github.jzadl.betterglasses.data.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TlvTest {
    @Test
    fun `round trip keeps empty and binary values`() {
        val encoded = Tlv.encode(
            listOf(
                0x01 to byteArrayOf(42),
                0x02 to ByteArray(0),
                0x03 to byteArrayOf(0x00, 0x7F, 0xFF.toByte()),
            ),
        )

        val decoded = Tlv.decode(encoded)

        assertEquals(3, decoded.size)
        assertArrayEquals(byteArrayOf(42), decoded[0x01])
        assertArrayEquals(ByteArray(0), decoded[0x02])
        assertArrayEquals(byteArrayOf(0x00, 0x7F, 0xFF.toByte()), decoded[0x03])
    }

    @Test
    fun `duplicate keys keep the last value`() {
        val decoded = Tlv.decode(byteArrayOf(0x01, 1, 5, 0x01, 1, 9))
        assertArrayEquals(byteArrayOf(9), decoded[0x01])
    }

    @Test
    fun `truncated value is ignored`() {
        val decoded = Tlv.decode(byteArrayOf(0x01, 4, 1, 2))
        assertTrue(decoded.isEmpty())
    }

    @Test
    fun `trailing key without length is ignored`() {
        val decoded = Tlv.decode(byteArrayOf(0x01, 1, 7, 0x02))
        assertEquals(1, decoded.size)
        assertArrayEquals(byteArrayOf(7), decoded[0x01])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `encode rejects oversized values`() {
        Tlv.encode(listOf(0x01 to ByteArray(256)))
    }
}
