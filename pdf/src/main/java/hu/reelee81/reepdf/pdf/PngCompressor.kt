package hu.reelee81.reepdf.pdf

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.zip.Adler32
import java.util.zip.Deflater
import kotlin.math.min

internal class PngCompressor(private val newCompressor: () -> Deflater = { Deflater(COMPRESSION_LEVEL, true) }) : Closeable {
    private val workers = Executors.newFixedThreadPool(WORKERS) { Thread(it, THREAD_NAME) }
    private val waiting = ArrayDeque<FutureTask<Piece>>()
    private val spare = ArrayDeque<Piece>()
    private val pieces = ArrayList<Piece>()

    fun into(target: OutputStream): Output = Output(target)

    override fun close() {
        try {
            workers.shutdownNow()
            workers.awaitTermination(1, TimeUnit.MINUTES)
        } finally {
            for (piece in pieces) piece.close()
        }
    }

    inner class Output(private val target: OutputStream) : OutputStream() {
        private val checksum = Adler32()
        private var piece = free().also { it.start() }

        init {
            target.write(HEADER)
        }

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            checksum.update(b, off, len)
            var from = off
            while (from < off + len) {
                if (piece.isFull) {
                    val full = piece
                    piece = (if (waiting.size < WORKERS) free() else oldest()).also { it.startAfter(full) }
                    compress(full)
                }
                from += piece.take(b, from, off + len - from)
            }
        }

        fun finish() {
            compress(piece)
            while (waiting.isNotEmpty()) spare += oldest()
            target.write(LAST_BLOCK)
            DataOutputStream(target).writeInt(checksum.value.toInt())
        }

        private fun free(): Piece = spare.removeFirstOrNull() ?: Piece(newCompressor).also { pieces += it }

        private fun compress(ready: Piece) {
            waiting += FutureTask { ready.also { it.compress() } }.also(workers::execute)
        }

        private fun oldest(): Piece = try {
            waiting.removeFirst().get().also { it.compressed.writeTo(target) }
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    private class Piece(newCompressor: () -> Deflater) : Closeable {
        private val content = ByteArray(WINDOW_BYTES + PIECE_BYTES)
        private val block = ByteArray(PngImage.BLOCK)
        private var hasWindow = false
        private var end = WINDOW_BYTES
        val compressed = ByteArrayOutputStream(PIECE_BYTES / 4)
        private val compressor = newCompressor()

        val isFull: Boolean
            get() = end == content.size

        fun start() {
            hasWindow = false
            end = WINDOW_BYTES
        }

        fun startAfter(previous: Piece) {
            previous.content.copyInto(content, 0, PIECE_BYTES)
            hasWindow = true
            end = WINDOW_BYTES
        }

        fun take(bytes: ByteArray, from: Int, wanted: Int): Int {
            val count = min(wanted, content.size - end)
            bytes.copyInto(content, end, from, from + count)
            end += count
            return count
        }

        fun compress() {
            compressor.reset()
            if (hasWindow) compressor.setDictionary(content, 0, WINDOW_BYTES)
            compressor.setInput(content, WINDOW_BYTES, end - WINDOW_BYTES)
            compressed.reset()
            do {
                val count = compressor.deflate(block, 0, block.size, Deflater.SYNC_FLUSH)
                compressed.write(block, 0, count)
            } while (count == block.size)
        }

        override fun close() = compressor.end()
    }

    companion object {
        const val WORKERS = 3
        const val PIECE_BYTES = 512 * 1024
        const val THREAD_NAME = "png-compressor"
        private const val WINDOW_BYTES = 32 * 1024
        private const val COMPRESSION_LEVEL = 4
        private val HEADER = byteArrayOf(0x78, 0x5E)
        private val LAST_BLOCK = byteArrayOf(3, 0)
    }
}
