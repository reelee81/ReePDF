package hu.reelee81.reepdf.pdf

import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

internal class PngRows(private val image: PngImage) : Closeable {
    private class Grid(val x: Int, val y: Int, val stepX: Int, val stepY: Int)

    private class Inflated(data: InputStream) : InflaterInputStream(data, Inflater(), PngImage.BLOCK) {
        override fun close() {
            try {
                super.close()
            } finally {
                inf.end()
            }
        }
    }

    private inner class Pass(val grid: Grid, private val start: Long) : Closeable {
        val width = (image.width - grid.x + grid.stepX - 1) / grid.stepX
        val bytes = if (width == 0) 0L else (image.height - grid.y + grid.stepY - 1) / grid.stepY * (1L + image.rowBytes(width))
        var filter = PngFilter.NONE
            private set
        private var row = ByteArray(image.rowBytes(width))
        private var above = ByteArray(row.size)
        private var input: DataInputStream? = null

        fun next(): ByteArray {
            val source = input ?: opened()
            val used = above
            above = row
            row = used
            filter = source.readUnsignedByte()
            source.readFully(row)
            PngFilter.undo(filter, row, above, image.pixelBytes)
            return row
        }

        private fun opened(): DataInputStream {
            val source = DataInputStream(Inflated(image.data()))
            input = source
            var left = start
            while (left > 0) {
                val skipped = source.skip(left)
                if (skipped <= 0) throw EOFException()
                left -= skipped
            }
            return source
        }

        override fun close() {
            input?.close()
        }
    }

    private val passes = ArrayList<Pass>()
    private val whole = ByteArray(if (image.isInterlaced) image.rowBytes(image.width) else 0)
    private var y = 0

    val filter: Int
        get() = if (image.isInterlaced) PngFilter.NEAREST else passes[0].filter

    init {
        var start = 0L
        for (grid in if (image.isInterlaced) INTERLACED else WHOLE) {
            val pass = Pass(grid, start)
            if (pass.width > 0) passes += pass
            start += pass.bytes
        }
    }

    fun next(): ByteArray? = try {
        if (image.isInterlaced) merged() else passes[0].next()
    } catch (_: IOException) {
        null
    }

    private fun merged(): ByteArray {
        whole.fill(0)
        for (pass in passes) if (y % pass.grid.stepY == pass.grid.y) spread(pass, pass.next())
        y++
        return whole
    }

    private fun spread(pass: Pass, row: ByteArray) {
        val bits = image.pixelBits
        for (index in 0 until pass.width) {
            val x = pass.grid.x + index * pass.grid.stepX
            if (bits < 8) {
                whole.addBits(x, bits, row.bitsAt(index, bits))
            } else {
                row.copyInto(whole, x * bits / 8, index * bits / 8, (index + 1) * bits / 8)
            }
        }
    }

    override fun close() {
        for (pass in passes) pass.close()
    }

    private companion object {
        val WHOLE = listOf(Grid(0, 0, 1, 1))
        val INTERLACED = listOf(
            Grid(0, 0, 8, 8), Grid(4, 0, 8, 8), Grid(0, 4, 4, 8), Grid(2, 0, 4, 4), Grid(0, 2, 2, 4), Grid(1, 0, 2, 2), Grid(0, 1, 1, 2)
        )
    }
}

internal fun ByteArray.bitsAt(index: Int, bits: Int): Int =
    (this[index * bits / 8].toInt() shr (8 - bits - index * bits % 8)) and ((1 shl bits) - 1)

internal fun ByteArray.addBits(index: Int, bits: Int, value: Int) {
    val at = index * bits / 8
    this[at] = (this[at].toInt() or (value shl (8 - bits - index * bits % 8))).toByte()
}
