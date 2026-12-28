package hu.reelee81.reepdf.pdf

import kotlin.math.min

internal class PngOnWhite(private val image: PngImage) {
    val channels = if (image.colors == PngImage.Colors.RGB || image.colors == PngImage.Colors.RGB_ALPHA) 3 else 1
    val depth = min(image.depth, 8)
    val rowBytes = (image.width * channels * depth + 7) / 8
    val palette: ByteArray? = if (image.colors == PngImage.Colors.PALETTE) paletteOnWhite() else null

    private val opaque = (1 shl image.depth) - 1
    private val key: IntArray? =
        if (palette != null || image.transparency.size < channels * 2) null
        else IntArray(channels) { image.transparency.word(it * 2) and opaque }

    fun convert(row: ByteArray, target: ByteArray) {
        if (image.depth == 16 || image.colors.hasAlpha || image.depth == 8 && key != null) {
            blend(row, target)
            return
        }
        row.copyInto(target)
        if (key == null) return
        for (x in 0 until image.width) if (row.bitsAt(x, depth) == key[0]) target.addBits(x, depth, opaque)
    }

    private fun blend(row: ByteArray, target: ByteArray) {
        var from = 0
        var to = 0
        repeat(image.width) {
            val alpha = if (image.colors.hasAlpha) row.sample(from, channels) else if (isKey(row, from)) 0 else opaque
            for (channel in 0 until channels) target[to++] = onWhite(row.sample(from, channel), alpha)
            from += image.pixelBytes
        }
    }

    private fun isKey(row: ByteArray, from: Int): Boolean {
        if (key == null) return false
        for (channel in key.indices) if (row.sample(from, channel) != key[channel]) return false
        return true
    }

    private fun paletteOnWhite() = ByteArray(image.palette.size / 3 * 3) { index ->
        onWhite(image.palette[index].toInt() and 0xFF, image.transparency.getOrElse(index / 3) { -1 }.toInt() and 0xFF)
    }

    private fun onWhite(value: Int, alpha: Int): Byte {
        if (image.depth < 16) return ((value * alpha + 0xFF * (0xFF - alpha) + 0x7F) / 0xFF).toByte()
        val blended = value.toLong() * alpha + WIDE * (WIDE - alpha)
        return ((blended * 0xFF + WIDE * WIDE / 2) / (WIDE * WIDE)).toByte()
    }

    private fun ByteArray.sample(from: Int, channel: Int): Int =
        if (image.depth == 16) word(from + channel * 2) else this[from + channel].toInt() and 0xFF

    private fun ByteArray.word(at: Int): Int = (this[at].toInt() and 0xFF shl 8) or (this[at + 1].toInt() and 0xFF)

    private companion object {
        const val WIDE = 65_535L
    }
}
