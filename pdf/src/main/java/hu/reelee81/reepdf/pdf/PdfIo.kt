package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.CompressionConstants
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.StampingProperties
import com.itextpdf.kernel.pdf.WriterProperties
import java.io.Closeable
import java.io.IOException

object PdfIo {
    fun writerProperties(): WriterProperties =
        WriterProperties()
            .setFullCompressionMode(true)
            .setCompressionLevel(CompressionConstants.BEST_SPEED)

    fun workFileWriter(path: String): PdfWriter = DirectObjectWriter(path, writerProperties())

    fun copyingWriter(path: String): PdfWriter = PdfCopyingWriter(path, writerProperties())

    fun sharingWorkFileWriter(path: String, readableCopies: Boolean = true): PdfWriter =
        PdfSharingWriter(path, writerProperties(), direct = true, readableCopies = readableCopies)

    fun sameSourceWriter(path: String, properties: WriterProperties = writerProperties()): PdfWriter =
        PdfSharingWriter(path, properties, direct = false, readableCopies = false, sameSource = true)

    fun <T> withoutSharing(document: PdfDocument, block: () -> T): T {
        val writer = document.writer as? PdfSharingWriter ?: return block()
        val previous = writer.sharing
        writer.sharing = false
        try {
            return block()
        } finally {
            writer.sharing = previous
        }
    }

    fun <T> copyingOurs(document: PdfDocument, block: () -> T): T {
        val writer = document.writer as? PdfCopyingWriter ?: return block()
        writer.isSourceOurs = true
        try {
            return block()
        } finally {
            writer.isSourceOurs = false
        }
    }

    fun reader(path: String, password: ByteArray? = null): PdfReader =
        PdfReader(
            path,
            ReaderProperties().apply {
                if (password != null) {
                    setPassword(password)
                }
            }
        ).apply {
            setMemorySavingMode(true)
            isCloseStream = true
            setUnethicalReading(true)
        }

    fun document(path: String, password: ByteArray? = null): PdfDocument = document(reader(path, password))

    fun document(reader: PdfReader): PdfDocument = closedOnFailure(reader) { PdfDocument(reader) }

    fun document(reader: PdfReader, properties: StampingProperties, writer: () -> PdfWriter): PdfDocument {
        val output = closedOnFailure(reader) { writer() }
        return closedOnFailure(reader, output) { PdfDocument(reader, output, properties) }
    }

    inline fun <T> failingOnDeepNesting(block: () -> T): T = try {
        block()
    } catch (e: StackOverflowError) {
        throw IOException("The PDF is nested too deeply", e)
    }

    private inline fun <T> closedOnFailure(vararg parts: Closeable, open: () -> T): T = try {
        open()
    } catch (e: Throwable) {
        for (part in parts) {
            try {
                part.close()
            } catch (closing: Throwable) {
                e.addSuppressed(closing)
            }
        }
        throw e
    }

    private class DirectObjectWriter(path: String, properties: WriterProperties) : PdfWriter(path, properties) {
        override fun flushObject(pdfObject: PdfObject, canBeInObjStm: Boolean) = super.flushObject(pdfObject, false)
    }
}
