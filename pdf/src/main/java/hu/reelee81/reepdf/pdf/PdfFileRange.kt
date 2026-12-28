package hu.reelee81.reepdf.pdf

import com.itextpdf.io.source.ByteArrayOutputStream
import com.itextpdf.io.source.RandomAccessFileOrArray
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.placeInFile
import java.io.EOFException
import java.io.OutputStream
import kotlin.math.min

internal class PdfFileRange private constructor(
    private val file: RandomAccessFileOrArray,
    private val start: Long,
    private val length: Int
) : ByteArrayOutputStream(0) {
    override fun size(): Int = length

    override fun writeTo(out: OutputStream) {
        val block = ByteArray(BLOCK)
        file.seek(start)
        var left = length
        while (left > 0) {
            val count = file.read(block, 0, min(left, block.size))
            if (count < 0) throw EOFException()
            out.write(block, 0, count)
            left -= count
        }
    }

    override fun toByteArray(): ByteArray = ByteArray(length).also {
        file.seek(start)
        file.readFully(it)
    }

    companion object {
        private const val BLOCK = 64 * 1024
        private const val CHECKED_BYTES = 20
        private val ENDS = listOf("", "\n", "\r\n", "\r").map { "${it}endstream" }

        fun of(stream: PdfStream): PdfFileRange? {
            val reader = stream.indirectReference?.document?.reader ?: return null
            val start = stream.placeInFile
            val length = stream.length
            if (start <= 0 || length <= PdfCopyingWriter.MAX_KEPT_IMAGE_BYTES || reader.isEncrypted) return null
            val file = reader.safeFile
            if (start + length > file.length() - CHECKED_BYTES) return null
            file.seek(start + length)
            val after = String(ByteArray(CHECKED_BYTES).also { file.readFully(it) }, Charsets.ISO_8859_1)
            return if (ENDS.any(after::startsWith)) PdfFileRange(file, start, length) else null
        }
    }
}
