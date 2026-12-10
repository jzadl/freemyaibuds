package io.github.jzadl.betterglasses.data.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameCodecTest {
    @Test
    fun `empty payload produces one header-only frame`() {
        val encoded = FrameCodec.encode(0x27, ByteArray(0), startSequence = 3)

        assertEquals(1, encoded.frames.size)
        val frame = encoded.frames.single()
        assertEquals(5, frame.size)
        assertEquals(3, frame[0].toInt())
        assertEquals(0x27, frame[1].toInt())
        assertEquals(CommandId.TYPE_REQUEST, frame[2].toInt())
        assertEquals(0, frame[3].toInt())
        assertEquals(0, frame[4].toInt())
        assertEquals(4, encoded.nextSequence)
    }

    @Test
    fun `fragment header encodes total and index`() {
        val payload = ByteArray(25) { it.toByte() }
        val encoded = FrameCodec.encode(0xE8, payload, startSequence = 0)

        assertEquals(2, encoded.frames.size)
        val first = encoded.frames[0]
        val second = encoded.frames[1]
        assertEquals(0x10, first[3].toInt() and 0xFF)
        assertEquals(0x11, second[3].toInt() and 0xFF)
        assertEquals(15, first[4].toInt())
        assertEquals(10, second[4].toInt())
        assertEquals(0, first[0].toInt())
        assertEquals(1, second[0].toInt())
        assertEquals(2, encoded.nextSequence)
    }

    @Test
    fun `sequence wraps within the low nibble`() {
        val encoded = FrameCodec.encode(0x01, ByteArray(45), startSequence = 15)

        assertEquals(3, encoded.frames.size)
        assertEquals(15, encoded.frames[0][0].toInt())
        assertEquals(0, encoded.frames[1][0].toInt())
        assertEquals(1, encoded.frames[2][0].toInt())
        assertEquals(2, encoded.nextSequence)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `payloads larger than sixteen frames are rejected`() {
        FrameCodec.encode(0x01, ByteArray(FrameCodec.DEFAULT_FRAGMENT_SIZE * 17), startSequence = 0)
    }

    @Test
    fun `assembler joins fragments even when chunks split mid-frame`() {
        val payload = ByteArray(50) { (it + 1).toByte() }
        val encoded = FrameCodec.encode(0xE7, payload, startSequence = 0).frames
        val wire = encoded.reduce { acc, bytes -> acc + bytes }

        val assembler = FrameAssembler()
        val first = assembler.offer(wire.copyOfRange(0, 7))
        val second = assembler.offer(wire.copyOfRange(7, 39))
        val third = assembler.offer(wire.copyOfRange(39, wire.size))

        assertTrue(first.isEmpty())
        assertTrue(second.isEmpty())
        val message = third.single()
        assertEquals(0xE7, message.command)
        assertEquals(CommandId.TYPE_REQUEST, message.type)
        assertArrayEquals(payload, message.payload)
    }

    @Test
    fun `assembler separates same-opcode notifications by type`() {
        val assembler = FrameAssembler()
        val request = FrameCodec.encode(0xE8, byteArrayOf(1), 0, type = CommandId.TYPE_REQUEST).frames.single()
        val notification = FrameCodec.encode(0xE8, byteArrayOf(2), 1, type = CommandId.TYPE_NOTIFICATION).frames.single()

        val messages = assembler.offer(request + notification)

        assertEquals(2, messages.size)
        assertEquals(CommandId.TYPE_REQUEST, messages[0].type)
        assertEquals(CommandId.TYPE_NOTIFICATION, messages[1].type)
        assertEquals(2, messages[1].payload.single().toInt())
    }

    @Test
    fun `assembler keeps multiple notifications in order`() {
        val assembler = FrameAssembler()
        val first = FrameCodec.encode(0x06, byteArrayOf(0, 10, 20), 0, type = CommandId.TYPE_NOTIFICATION).frames.single()
        val second = FrameCodec.encode(0x06, byteArrayOf(0, 30, 40), 1, type = CommandId.TYPE_NOTIFICATION).frames.single()

        val messages = assembler.offer(first + second)

        assertEquals(2, messages.size)
        assertEquals(10, messages[0].payload[1].toInt())
        assertEquals(30, messages[1].payload[1].toInt())
    }

    @Test
    fun `foreign packet bytes are skipped and following frames resync`() {
        // Hardware captures a non-ABMate packet on ff18 between frames.
        val foreign = byteArrayOf(
            0x55, 0xAA.toByte(), 0x00, 0x00, 0x06, 0x10, 0x00,
            0xF0.toByte(), 0x60, 0x00, 0x00, 0xA5.toByte(), 0x5A,
        )
        val frame = FrameCodec.encode(0xE6, byteArrayOf(0), 3, type = CommandId.TYPE_RESPONSE).frames.single()
        val next = FrameCodec.encode(0x27, byteArrayOf(9, 9), 4, type = CommandId.TYPE_RESPONSE).frames.single()

        val assembler = FrameAssembler()
        val messages = assembler.offer(foreign + frame + next)

        assertEquals(2, messages.size)
        assertEquals(0xE6, messages[0].command)
        assertEquals(0x27, messages[1].command)
    }

    @Test
    fun `foreign packet split across notifications still resyncs`() {
        val foreign = byteArrayOf(0x55, 0xAA.toByte(), 0x00, 0x01, 0x02, 0x03)
        val frame = FrameCodec.encode(0xE0, byteArrayOf(1), 1, type = CommandId.TYPE_RESPONSE).frames.single()

        val assembler = FrameAssembler()
        assertTrue(assembler.offer(foreign).isEmpty())
        val messages = assembler.offer(frame)
        assertEquals(1, messages.size)
        assertEquals(0xE0, messages[0].command)
    }

    @Test
    fun `reset discards partial data`() {
        val assembler = FrameAssembler()
        val fragment = FrameCodec.encode(0xE7, ByteArray(40), 0).frames.first()
        assembler.offer(fragment)
        assembler.reset()

        assertTrue(assembler.offer(ByteArray(0)).isEmpty())
    }
}
