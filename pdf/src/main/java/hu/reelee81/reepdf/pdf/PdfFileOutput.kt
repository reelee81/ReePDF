package hu.reelee81.reepdf.pdf

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

internal class PdfFileOutput(file: File) : Closeable {
    private val target = RandomAccessFile(file, "rw")
    private val buffer = ByteArray(BUFFER_BYTES)
    private val digits = ByteArray(PdfByteText.MAX_DIGITS)
    private var used = 0
    private var flushed = 0L

    val position: Long get() = flushed + used

    fun write(bytes: ByteArray, from: Int = 0, count: Int = bytes.size) {
        if (count > buffer.size - used) flush()
        if (count > buffer.size) {
            target.write(bytes, from, count)
            flushed += count
        } else {
            System.arraycopy(bytes, from, buffer, used, count)
            used += count
        }
    }

    fun write(text: String) = write(text.toByteArray(Charsets.ISO_8859_1))

    fun write(number: Long) = write(digits, 0, PdfByteText.writeDigits(number, digits, 0))

    fun overwrite(at: Long, number: Long) {
        val count = PdfByteText.writeDigits(number, digits, 0)
        if (at >= flushed) {
            System.arraycopy(digits, 0, buffer, (at - flushed).toInt(), count)
        } else {
            flush()
            target.seek(at)
            target.write(digits, 0, count)
            target.seek(flushed)
        }
    }

    fun finish() {
        flush()
        target.setLength(flushed)
    }

    override fun close() = target.close()

    private fun flush() {
        target.write(buffer, 0, used)
        flushed += used
        used = 0
    }

    private companion object {
        const val BUFFER_BYTES = 256 * 1024
    }
}
