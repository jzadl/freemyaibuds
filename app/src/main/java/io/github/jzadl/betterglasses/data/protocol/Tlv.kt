package io.github.jzadl.betterglasses.data.protocol

/** TLV entries are `[key, length, value...]`, repeated. */
object Tlv {
    fun encode(entries: List<Pair<Int, ByteArray>>): ByteArray {
        val size = entries.sumOf { 2 + it.second.size }
        val out = ByteArray(size)
        var position = 0
        for ((key, value) in entries) {
            require(key in 0..0xFF) { "TLV key out of range: $key" }
            require(value.size <= 0xFF) { "TLV value too long: ${value.size}" }
            out[position++] = key.toByte()
            out[position++] = value.size.toByte()
            value.copyInto(out, position)
            position += value.size
        }
        return out
    }

    fun decode(data: ByteArray): Map<Int, ByteArray> {
        val result = LinkedHashMap<Int, ByteArray>()
        var position = 0
        while (position + 1 < data.size) {
            val key = data[position].toInt() and 0xFF
            val length = data[position + 1].toInt() and 0xFF
            val start = position + 2
            val end = start + length
            if (end > data.size) break
            result[key] = data.copyOfRange(start, end)
            position = end
        }
        return result
    }
}
