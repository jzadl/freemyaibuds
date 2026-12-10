package io.github.jzadl.betterglasses.core

private const val HEX = "0123456789ABCDEF"

fun ByteArray.toHex(): String {
    if (isEmpty()) return ""
    val out = StringBuilder(size * 3 - 1)
    forEachIndexed { index, byte ->
        if (index > 0) out.append(' ')
        val value = byte.toInt() and 0xFF
        out.append(HEX[value ushr 4]).append(HEX[value and 0x0F])
    }
    return out.toString()
}

fun Byte.toHexByte(): String {
    val value = toInt() and 0xFF
    return "${HEX[value ushr 4]}${HEX[value and 0x0F]}"
}

fun ByteArray.asAscii(): String =
    toString(Charsets.UTF_8).trim('\u0000', ' ', '\r', '\n', '\t')

fun ByteArray.utf8Trimmed(): String =
    toString(Charsets.UTF_8).takeWhile { it != '\u0000' }.trim()

fun ByteArray.uint8At(index: Int, fallback: Int = 0): Int =
    if (index in indices) this[index].toInt() and 0xFF else fallback

fun ByteArray.uint16LeAt(index: Int, fallback: Int = 0): Int {
    val low = uint8At(index, -1)
    val high = uint8At(index + 1, -1)
    return if (low < 0 || high < 0) fallback else low or (high shl 8)
}

fun ByteArray.uint32LeAt(index: Int, fallback: Long = 0): Long {
    if (index + 3 !in indices) return fallback
    return (uint8At(index).toLong()) or
        (uint8At(index + 1).toLong() shl 8) or
        (uint8At(index + 2).toLong() shl 16) or
        (uint8At(index + 3).toLong() shl 24)
}
