package hu.reelee81.reepdf.pdf

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.InflaterInputStream
import kotlin.math.max

class PngImage private constructor(private val file: File, input: RandomAccessFile) {
    internal enum class Colors(val code: Int, val channels: Int, val depths: Set<Int>) {
        GRAY(0, 1, setOf(1, 2, 4, 8, 16)),
        RGB(2, 3, setOf(8, 16)),
        PALETTE(3, 1, setOf(1, 2, 4, 8)),
        GRAY_ALPHA(4, 2, setOf(8, 16)),
        RGB_ALPHA(6, 4, setOf(8, 16));

        val isGray: Boolean
            get() = this == GRAY || this == GRAY_ALPHA

        val hasAlpha: Boolean
            get() = this == GRAY_ALPHA || this == RGB_ALPHA
    }

    val width: Int
    val height: Int
    internal val depth: Int
    internal val colors: Colors
    internal val isInterlaced: Boolean
    internal var palette = ByteArray(0)
        private set
    internal var transparency = ByteArray(0)
        private set
    internal var profile: ByteArray? = null
        private set
    private val dataStart: Long
    private val dataLength: Int

    init {
        if (input.readInt() != HEADER_BYTES || input.readInt() != HEADER) throw IOException("No header")
        width = input.readInt()
        height = input.readInt()
        depth = input.readUnsignedByte()
        val code = input.readUnsignedByte()
        colors = Colors.entries.firstOrNull { it.code == code && depth in it.depths } ?: throw IOException("Unknown colors")
        val methods = input.readUnsignedShort()
        val interlacing = input.readUnsignedByte()
        if (methods != 0 || interlacing > 1) throw IOException("Unknown encoding")
        isInterlaced = interlacing == 1
        input.skipBytes(CHECKSUM_BYTES)

        var length = input.readInt()
        var name = input.readInt()
        while (name != DATA) {
            val next = input.filePointer + length + CHECKSUM_BYTES
            if (length < 0 || next > input.length()) throw EOFException()
            when (name) {
                PALETTE -> if (length <= MAX_PALETTE_BYTES) palette = input.bytes(length)
                TRANSPARENCY -> if (length <= MAX_TRANSPARENCY_BYTES) transparency = input.bytes(length)
                PROFILE -> profile = inflated(input.bytes(length))
            }
            input.seek(next)
            length = input.readInt()
            name = input.readInt()
        }
        dataStart = input.filePointer
        dataLength = length
        if (colors == Colors.PALETTE && palette.size < 3) throw IOException("No palette")
    }

    internal val pixelBits: Int
        get() = colors.channels * depth

    internal val pixelBytes: Int
        get() = max(1, pixelBits / 8)

    internal fun rowBytes(width: Int): Int = (width * pixelBits + 7) / 8

    internal fun data(): InputStream =
        Data(DataInputStream(FileInputStream(file).apply { channel.position(dataStart) }.buffered(BLOCK)), dataLength)

    private fun RandomAccessFile.bytes(count: Int): ByteArray = ByteArray(count).also { readFully(it) }

    private fun inflated(chunk: ByteArray): ByteArray? = try {
        val start = chunk.indexOf(0) + 2
        InflaterInputStream(chunk.inputStream(start, chunk.size - start)).use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    private class Data(private val input: DataInputStream, private var left: Int) : InputStream() {
        override fun read(): Int = throw UnsupportedOperationException()

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            while (left <= 0) {
                input.readInt()
                val next = input.readInt()
                if (input.readInt() != DATA) throw EOFException()
                left = next
            }
            return input.read(target, offset, minOf(length, left)).also { if (it > 0) left -= it }
        }

        override fun close() = input.close()
    }

    companion object {
        internal const val BLOCK = 64 * 1024
        private const val SIGNATURE = 0x89504E470D0A1A0AuL
        private const val HEADER = 0x49484452
        private const val PALETTE = 0x504C5445
        private const val TRANSPARENCY = 0x74524E53
        private const val PROFILE = 0x69434350
        private const val DATA = 0x49444154
        private const val HEADER_BYTES = 13
        private const val CHECKSUM_BYTES = 4
        private const val MAX_PALETTE_BYTES = 256 * 3
        private const val MAX_TRANSPARENCY_BYTES = 256

        fun open(file: File): PngImage? = RandomAccessFile(file, "r").use { input ->
            if (input.readLong().toULong() == SIGNATURE) PngImage(file, input) else null
        }
    }
}
