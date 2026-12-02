package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.exceptions.BadPasswordException
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.StampingProperties
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfIoDocumentTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = temp.root
    }

    @Test
    fun iTextLeavesTheReaderOpenWhenALockedDocumentCannotOpen() {
        val reader = WatchedReader(locked(), null)

        assertThrows(BadPasswordException::class.java) { PdfDocument(reader) }

        assertFalse(reader.closed)
        reader.close()
    }

    @Test
    fun aDocumentThatCannotOpenClosesItsReaderAndKeepsTheError() {
        val reader = WatchedReader(locked(), "wrong".toByteArray())

        assertThrows(BadPasswordException::class.java) { PdfIo.document(reader) }

        assertTrue(reader.closed)
    }

    @Test
    fun anOpenedDocumentKeepsItsReaderUntilItIsClosed() {
        val reader = WatchedReader(locked(), "secret".toByteArray())

        val pdf = PdfIo.document(reader)
        assertFalse(reader.closed)
        assertEquals(1, pdf.numberOfPages)
        pdf.close()

        assertTrue(reader.closed)
    }

    @Test
    fun aDocumentOpensFromItsPathWithThePassword() {
        val file = locked()

        assertThrows(BadPasswordException::class.java) { PdfIo.document(file.absolutePath) }
        assertThrows(BadPasswordException::class.java) { PdfIo.document(file.absolutePath, "wrong".toByteArray()) }
        PdfIo.document(file.absolutePath, "secret".toByteArray()).use { assertEquals(1, it.numberOfPages) }
    }

    @Test
    fun anAppendingDocumentThatCannotOpenClosesItsReaderAndWriter() {
        val reader = WatchedReader(locked(), null)
        var writer: WatchedWriter? = null

        assertThrows(BadPasswordException::class.java) {
            PdfIo.document(reader, StampingProperties().useAppendMode()) {
                WatchedWriter(File(dir, "locked_out.pdf")).also { writer = it }
            }
        }

        assertTrue(reader.closed)
        assertTrue(requireNotNull(writer).closed)
    }

    @Test
    fun aWriterThatCannotBeCreatedClosesTheReader() {
        val reader = WatchedReader(plain(), null)

        assertThrows(IOException::class.java) {
            PdfIo.document(reader, StampingProperties().useAppendMode()) { PdfWriter(File(dir, "missing/out.pdf").absolutePath) }
        }

        assertTrue(reader.closed)
    }

    @Test
    fun anOpenedAppendingDocumentKeepsReaderAndWriterUntilItIsClosed() {
        val reader = WatchedReader(plain(), null)
        val out = File(dir, "appended.pdf")
        var created: WatchedWriter? = null

        val pdf = PdfIo.document(reader, StampingProperties().useAppendMode()) { WatchedWriter(out).also { created = it } }
        val writer = requireNotNull(created)
        assertFalse(reader.closed)
        assertFalse(writer.closed)
        pdf.close()

        assertTrue(reader.closed)
        assertTrue(writer.closed)
        PdfDocument(PdfReader(out)).use { assertEquals(1, it.numberOfPages) }
    }

    private fun locked(): File = TestPdfs.locked(File(dir, "locked.pdf"))

    private fun plain(): File {
        val file = File(dir, "plain.pdf")
        PdfDocument(PdfWriter(file)).use { it.addNewPage(PageSize(300f, 300f)) }
        return file
    }

    private class WatchedReader(file: File, password: ByteArray?) :
        PdfReader(file.absolutePath, ReaderProperties().apply { if (password != null) setPassword(password) }) {
        var closed = false

        override fun close() {
            closed = true
            super.close()
        }
    }

    private class WatchedWriter(file: File) : PdfWriter(file) {
        var closed = false

        override fun close() {
            closed = true
            super.close()
        }
    }
}
