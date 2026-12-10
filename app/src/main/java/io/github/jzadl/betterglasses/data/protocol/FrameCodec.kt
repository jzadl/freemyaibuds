package io.github.jzadl.betterglasses.data.protocol

/**
 * Pure frame codec for the Bluetrum/ABMate transport.
 *
 * Header: `[sequence, command, type, fragment, length]`.
 * - `sequence` uses the low nibble and increments for every frame.
 * - `fragment` = `(totalFrames - 1) << 4 | fragmentIndex`.
 * - there is no checksum and no application-layer encryption.
 */
object FrameCodec {
    const val HEADER_SIZE = 5

    /**
     * Payload bytes per frame. Stock `RequestHandler`'s default constructor
     * uses `RequestSplitter(15)` — 20-byte total packets — and only enlarges
     * fragments after the device reports its max packet size (info key
     * `0xFF`). Sending 20-byte payload fragments (25-byte frames) was
     * confirmed on hardware to be silently dropped by the glasses
     * (2026-12-09 diagnostics: writes ACKed, zero notifications back).
     */
    const val DEFAULT_FRAGMENT_SIZE = 15

    data class Encoded(
        val frames: List<ByteArray>,
        val nextSequence: Int,
    )

    fun encode(
        command: Int,
        payload: ByteArray,
        startSequence: Int,
        type: Int = CommandId.TYPE_REQUEST,
        fragmentSize: Int = DEFAULT_FRAGMENT_SIZE,
    ): Encoded {
        require(command in 0..0xFF) { "command out of range: $command" }
        require(type in 1..3) { "type out of range: $type" }
        require(fragmentSize in 1..0xFF) { "fragment size out of range: $fragmentSize" }

        val total = if (payload.isEmpty()) 1 else (payload.size + fragmentSize - 1) / fragmentSize
        require(total <= 16) { "payload needs $total frames, maximum is 16" }

        var sequence = startSequence and 0x0F
        val frames = ArrayList<ByteArray>(total)
        for (index in 0 until total) {
            val from = index * fragmentSize
            val to = minOf(payload.size, from + fragmentSize)
            val length = (to - from).coerceAtLeast(0)
            val frame = ByteArray(HEADER_SIZE + length)
            frame[0] = sequence.toByte()
            frame[1] = command.toByte()
            frame[2] = type.toByte()
            frame[3] = (((total - 1) shl 4) or index).toByte()
            frame[4] = length.toByte()
            if (length > 0) {
                payload.copyInto(frame, HEADER_SIZE, from, to)
            }
            frames += frame
            sequence = (sequence + 1) and 0x0F
        }
        return Encoded(frames, sequence)
    }
}

data class FrameMessage(
    val sequence: Int,
    val command: Int,
    val type: Int,
    val payload: ByteArray,
)

/**
 * Streaming parser: accepts arbitrary notification chunks, handles several
 * frames per chunk, partial frames across chunks, and multi-fragment payloads.
 *
 * Reassembly is keyed by `(command, type, totalFrames)` so a notification for
 * an opcode cannot be merged into the response for that opcode.
 */
class FrameAssembler {
    private data class Key(val command: Int, val type: Int, val total: Int)

    private var residual = ByteArray(0)
    private var expectedSeq = 0
    private val pending = LinkedHashMap<Key, Array<ByteArray?>>()

    fun offer(chunk: ByteArray): List<FrameMessage> {
        if (chunk.isEmpty()) return emptyList()
        val buffer = if (residual.isEmpty()) chunk else residual + chunk
        var offset = 0
        val messages = ArrayList<FrameMessage>()

        // Resync: the glasses multiplex foreign traffic onto ff18
        // (hardware-confirmed: a `55 AA … A5 5A` packet and `0xFC`
        // debug notifications). Stock's ResponseHandler discards each
        // notification buffer independently, so garbage cannot poison
        // later frames. We scan byte-by-byte instead, keeping
        // split-frame support: a header is plausible when its type and
        // fragment numbering fit and it starts a message (index 0) or
        // continues a pending one. Device-originated frames are type
        // 2 (response) or 3 (notification) — type 1 is phone-to-device
        // only — so resync candidates must be type 2/3, preferring one
        // whose sequence matches the expected counter. A plausible
        // header at the current offset with matching sequence is
        // accepted directly (any type).
        while (buffer.size - offset >= FrameCodec.HEADER_SIZE) {
            val sequence = buffer[offset].toInt() and 0x0F
            val command = buffer[offset + 1].toInt() and 0xFF
            val type = buffer[offset + 2].toInt() and 0xFF
            val fragmentByte = buffer[offset + 3].toInt() and 0xFF
            val total = (fragmentByte ushr 4) + 1
            val index = fragmentByte and 0x0F
            val plausibleHere = isPlausible(command, type, total, index, receivingOnly = false)
            if (!plausibleHere || sequence != expectedSeq) {
                val exact = findReceivingFrom(buffer, offset + 1, expectedSeq)
                if (exact >= 0) {
                    offset = exact
                    continue
                }
                if (!plausibleHere) {
                    val anyReceiving = findReceivingFrom(buffer, offset + 1, null)
                    if (anyReceiving >= 0) {
                        offset = anyReceiving
                        continue
                    }
                    offset++
                    continue
                }
                // Plausible but sequence-mismatched with no better
                // candidate ahead: accept it as the resync point.
            }
            val length = buffer[offset + 4].toInt() and 0xFF
            if (buffer.size - offset < FrameCodec.HEADER_SIZE + length) break

            val payloadStart = offset + FrameCodec.HEADER_SIZE
            val payload = buffer.copyOfRange(payloadStart, payloadStart + length)
            offset += FrameCodec.HEADER_SIZE + length
            expectedSeq = (sequence + 1) and 0x0F

            if (total == 1) {
                messages += FrameMessage(sequence, command, type, payload)
                continue
            }
            val key = Key(command, type, total)
            val slots = pending.getOrPut(key) {
                if (pending.size >= MAX_PENDING) pending.remove(pending.keys.first())
                arrayOfNulls(total)
            }
            slots[index] = payload
            if (slots.all { it != null }) {
                pending.remove(key)
                messages += FrameMessage(sequence, command, type, slots.merge())
            }
        }

        residual = if (offset >= buffer.size) ByteArray(0) else buffer.copyOfRange(offset, buffer.size)
        if (residual.size > MAX_RESIDUAL) {
            residual = ByteArray(0)
            expectedSeq = 0
        }
        return messages
    }

    private fun isPlausible(command: Int, type: Int, total: Int, index: Int, receivingOnly: Boolean): Boolean {
        val typeOk = if (receivingOnly) type in 2..3 else type in 1..3
        if (!typeOk || index >= total) return false
        if (index == 0) return true
        val slots = pending[Key(command, type, total)] ?: return false
        return slots[index] == null
    }

    private fun findReceivingFrom(buffer: ByteArray, from: Int, seq: Int?): Int {
        var pos = from
        while (buffer.size - pos >= FrameCodec.HEADER_SIZE) {
            val candidateSeq = buffer[pos].toInt() and 0x0F
            val candidateCmd = buffer[pos + 1].toInt() and 0xFF
            val candidateType = buffer[pos + 2].toInt() and 0xFF
            val frag = buffer[pos + 3].toInt() and 0xFF
            val total = (frag ushr 4) + 1
            val index = frag and 0x0F
            if ((seq == null || candidateSeq == seq) &&
                isPlausible(candidateCmd, candidateType, total, index, receivingOnly = true)
            ) {
                return pos
            }
            pos++
        }
        return -1
    }

    fun reset() {
        residual = ByteArray(0)
        expectedSeq = 0
        pending.clear()
    }

    private fun Array<ByteArray?>.merge(): ByteArray {
        val size = fold(0) { acc, part -> acc + (part?.size ?: 0) }
        val out = ByteArray(size)
        var position = 0
        for (part in this) {
            if (part == null) continue
            part.copyInto(out, position)
            position += part.size
        }
        return out
    }

    private companion object {
        const val MAX_PENDING = 16
        const val MAX_RESIDUAL = 4096
    }
}
