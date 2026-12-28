package hu.reelee81.reepdf.pdf

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

internal class TestPng(
    val width: Int,
    val height: Int,
    private val type: Int,
    private val depth: Int,
    private val interlaced: Boolean = false,
    keyed: Boolean = false,
    filter: Int? = null
) {
    private val random = Random(width * 31 + height)
    private val channels = when (type) {
        RGB -> 3
        GRAY_ALPHA -> 2
        RGB_ALPHA -> 4
        else -> 1
    }
    private val largest = (1 shl depth) - 1
    val palette = if (type == PALETTE) random.nextBytes(3 shl depth) else ByteArray(0)
    private val samples = samples(keyed)
    val transparency = when {
        !keyed -> ByteArray(0)
        type == PALETTE -> random.nextBytes(1 shl (depth - 1)).also { it[0] = 0 }
        else -> firstColor()
    }
    private val step = maxOf(1, channels * depth / 8)

    val lines: List<ByteArray> = if (interlaced) (1..7).flatMap { lines(it, filter) } else lines(null, filter)

    val onWhite = ByteArray(width * height * 3) { onWhite(it / 3, it % 3) }

    fun header(type: Int = this.type, depth: Int = this.depth, methods: Int = 0, interlacing: Int = if (interlaced) 1 else 0): ByteArray {
        val content = ByteArrayOutputStream()
        DataOutputStream(content).run {
            writeInt(width)
            writeInt(height)
            writeByte(depth)
            writeByte(type)
            writeShort(methods)
            writeByte(interlacing)
        }
        return chunk(HEADER, content.toByteArray())
    }

    fun bytes(
        header: ByteArray = header(),
        colors: ByteArray = chunkUnlessEmpty(PALETTE_CHUNK, palette) + chunkUnlessEmpty(TRANSPARENCY_CHUNK, transparency),
        data: List<ByteArray> = listOf(compressed(lines))
    ): ByteArray = joined(listOf(SIGNATURE, header, colors) + data.map { chunk(DATA, it) } + chunk(END, ByteArray(0)))

    fun firstColor(): ByteArray = samples.copyOf(channels).flatMap { listOf((it shr 8).toByte(), it.toByte()) }.toByteArray()

    private fun samples(keyed: Boolean): IntArray {
        val samples = IntArray(width * height * channels) { random.nextInt(largest + 1) }
        for (pixel in 0 until width * height) {
            val at = pixel * channels
            if (type == GRAY_ALPHA || type == RGB_ALPHA) {
                val alpha = at + channels - 1
                samples[alpha] = listOf(0, largest, samples[alpha]).random(random)
            } else if (keyed && random.nextInt(4) == 0) {
                samples.copyInto(samples, at, 0, channels)
            }
        }
        return samples
    }

    private fun onWhite(pixel: Int, color: Int): Byte {
        val at = pixel * channels
        val value = samples[at + if (channels > 2) color else 0]
        if (type == PALETTE) return blended(palette[value * 3 + color].toInt() and 0xFF, transparency.getOrElse(value) { -1 }.toInt() and 0xFF, 0xFF)
        val isHidden = transparency.isNotEmpty() && (0 until channels).all { samples[at + it] == samples[it] }
        val alpha = if (type == GRAY_ALPHA || type == RGB_ALPHA) samples[at + channels - 1] else if (isHidden) 0 else largest
        return blended(value, alpha, largest)
    }

    private fun blended(value: Int, alpha: Int, largest: Int): Byte {
        val share = alpha.toDouble() / largest
        return (0xFF * (value.toDouble() / largest * share + 1 - share)).roundToInt().toByte()
    }

    private fun lines(pass: Int?, filter: Int?): List<ByteArray> {
        val lines = ArrayList<ByteArray>()
        var above: ByteArray? = null
        for (y in 0 until height) {
            val row = packed(y, pass)
            if (row.isEmpty()) continue
            val kind = filter ?: (lines.size % 5)
            lines += byteArrayOf(kind.toByte()) + filtered(kind, row, above ?: ByteArray(row.size))
            above = row
        }
        return lines
    }

    private fun packed(y: Int, pass: Int?): ByteArray {
        val packed = ByteArrayOutputStream()
        var bits = 0
        var count = 0
        for (x in 0 until width) {
            if (pass != null && PASSES[y % 8][x % 8] != '0' + pass) continue
            for (channel in 0 until channels) {
                bits = (bits shl depth) or samples[(y * width + x) * channels + channel]
                count += depth
                while (count >= 8) {
                    count -= 8
                    packed.write(bits shr count)
                    bits = bits and ((1 shl count) - 1)
                }
            }
        }
        if (count > 0) packed.write(bits shl (8 - count))
        return packed.toByteArray()
    }

    private fun filtered(kind: Int, row: ByteArray, above: ByteArray) = ByteArray(row.size) { (row[it] - guess(kind, row, above, it, step)).toByte() }

    companion object {
        const val GRAY = 0
        const val RGB = 2
        const val PALETTE = 3
        const val GRAY_ALPHA = 4
        const val RGB_ALPHA = 6
        val DEPTHS = mapOf(
            GRAY to listOf(1, 2, 4, 8, 16), RGB to listOf(8, 16), PALETTE to listOf(1, 2, 4, 8), GRAY_ALPHA to listOf(8, 16), RGB_ALPHA to listOf(8, 16)
        )
        const val HEADER = 0x49484452
        const val PALETTE_CHUNK = 0x504C5445
        const val TRANSPARENCY_CHUNK = 0x74524E53
        const val PROFILE_CHUNK = 0x69434350
        const val DATA = 0x49444154
        const val END = 0x49454E44
        val SIGNATURE = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        private val PASSES = listOf("16462646", "77777777", "56565656", "77777777", "36463646", "77777777", "56565656", "77777777")

        fun chunk(name: Int, content: ByteArray, length: Int = content.size): ByteArray {
            val named = ByteArrayOutputStream().also { DataOutputStream(it).writeInt(name) }.toByteArray() + content
            val chunk = ByteArrayOutputStream()
            DataOutputStream(chunk).run {
                writeInt(length)
                write(named)
                writeInt(CRC32().apply { update(named) }.value.toInt())
            }
            return chunk.toByteArray()
        }

        fun compressed(content: ByteArray): ByteArray =
            ByteArrayOutputStream().also { output -> DeflaterOutputStream(output).use { it.write(content) } }.toByteArray()

        fun compressed(lines: List<ByteArray>): ByteArray = compressed(joined(lines))

        fun rows(lines: ByteArray, rowBytes: Int, step: Int): List<ByteArray> {
            var above = ByteArray(rowBytes)
            return List(lines.size / (rowBytes + 1)) { line ->
                val from = line * (rowBytes + 1)
                val row = lines.copyOfRange(from + 1, from + 1 + rowBytes)
                for (at in row.indices) row[at] = (row[at] + guess(lines[from].toInt(), row, above, at, step)).toByte()
                above = row
                row
            }
        }

        private fun guess(kind: Int, row: ByteArray, above: ByteArray, at: Int, step: Int): Int {
            val left = if (at < step) 0 else row[at - step].toInt() and 0xFF
            val up = above[at].toInt() and 0xFF
            val corner = if (at < step) 0 else above[at - step].toInt() and 0xFF
            return when (kind) {
                0 -> 0
                1 -> left
                2 -> up
                3 -> (left + up) / 2
                else -> listOf(left, up, corner).minBy { abs(left + up - corner - it) }
            }
        }

        private fun joined(parts: List<ByteArray>): ByteArray = ByteArrayOutputStream().also { output -> parts.forEach(output::write) }.toByteArray()

        private fun chunkUnlessEmpty(name: Int, content: ByteArray) = if (content.isEmpty()) content else chunk(name, content)
    }
}
