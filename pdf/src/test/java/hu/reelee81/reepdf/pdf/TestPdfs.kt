package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.EncryptionConstants
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfVersion
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue

internal object TestPdfs {
    private val input: File? = projectFolder("work/00_test_PDFs")
    private val output: File = projectFolder("work/00_test_PDFs_work") ?: File("../work/00_test_PDFs_work")

    fun file(name: String): File {
        val found = input?.walkTopDown()?.firstOrNull { it.isFile && it.name == name }
        assumeTrue("$name is not present in work/00_test_PDFs", found != null)
        return requireNotNull(found)
    }

    fun folder(name: String): File {
        val found = input?.walkTopDown()?.firstOrNull { it.isDirectory && it.name == name }
        assumeTrue("The $name folder is not present in work/00_test_PDFs", found != null)
        return requireNotNull(found)
    }

    fun outputFolder(name: String): File = File(output, name).apply { mkdirs() }

    fun locked(file: File): File {
        val properties = WriterProperties().setStandardEncryption(
            "secret".toByteArray(),
            "owner".toByteArray(),
            EncryptionConstants.ALLOW_PRINTING,
            EncryptionConstants.STANDARD_ENCRYPTION_128
        )
        return onePage(file, properties)
    }

    fun encrypted(file: File, password: ByteArray, revision: Int): File {
        val algorithm = when (revision) {
            2 -> EncryptionConstants.STANDARD_ENCRYPTION_40
            3 -> EncryptionConstants.STANDARD_ENCRYPTION_128
            4 -> EncryptionConstants.ENCRYPTION_AES_128
            else -> EncryptionConstants.ENCRYPTION_AES_256
        }
        val properties = WriterProperties()
            .setStandardEncryption(password, "owner".toByteArray(), EncryptionConstants.ALLOW_PRINTING, algorithm, null)
            .setPdfVersion(if (revision == 6) PdfVersion.PDF_2_0 else PdfVersion.PDF_1_7)
        onePage(file, properties)
        val written = PdfDocument(PdfReader(file.absolutePath, ReaderProperties().setPassword(password))).use {
            it.trailer.getAsDictionary(PdfName.Encrypt).getAsNumber(PdfName.R).intValue()
        }
        assertEquals("revision of ${file.name}", revision, written)
        return file
    }

    private fun onePage(file: File, properties: WriterProperties): File {
        PdfDocument(PdfWriter(file.absolutePath, properties)).use { pdf ->
            val page = pdf.addNewPage(PageSize(300f, 300f))
            PdfCanvas(page).rectangle(10.0, 10.0, 100.0, 100.0).fill().release()
        }
        return file
    }

    fun assertWorkFile(file: File) {
        val (crossReferenceStream, packedObjects) = layoutOf(file)
        assertTrue("${file.name} has no cross-reference stream", crossReferenceStream)
        assertEquals("objects of ${file.name} in object streams", 0, packedObjects)
    }

    fun assertPacked(file: File) {
        val (crossReferenceStream, packedObjects) = layoutOf(file)
        assertTrue("${file.name} has no cross-reference stream", crossReferenceStream)
        assertTrue("${file.name} has no object in an object stream", packedObjects > 0)
    }

    private fun layoutOf(file: File): Pair<Boolean, Int> {
        val reader = PdfReader(file)
        return PdfDocument(reader).use { pdf ->
            val packed = (1 until pdf.numberOfPdfObjects).count { number ->
                (pdf.getPdfObject(number)?.indirectReference?.objStreamNumber ?: 0) != 0
            }
            reader.hasXrefStm() to packed
        }
    }

    private fun projectFolder(name: String): File? =
        listOf(File("../$name"), File(name)).firstOrNull { it.isDirectory }
}
