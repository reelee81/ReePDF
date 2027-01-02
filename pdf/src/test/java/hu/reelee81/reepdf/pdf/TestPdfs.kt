package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.EncryptionConstants
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfVersion
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import java.io.File
import java.security.Provider
import java.security.Security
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

    fun roboto(): ByteArray = File(requireNotNull(projectFolder("viewer/src/androidMain/res/font")), "roboto_regular.ttf").readBytes()

    fun locked(file: File): File {
        val properties = WriterProperties().setStandardEncryption(
            "secret".toByteArray(),
            "owner".toByteArray(),
            EncryptionConstants.ALLOW_PRINTING,
            EncryptionConstants.STANDARD_ENCRYPTION_128
        )
        return onePage(file, properties)
    }

    fun encrypted(file: File, password: ByteArray, revision: Int, isPacked: Boolean = false, content: String? = null, pages: Int = 1): File {
        val algorithm = when (revision) {
            2 -> EncryptionConstants.STANDARD_ENCRYPTION_40
            3 -> EncryptionConstants.STANDARD_ENCRYPTION_128
            4 -> EncryptionConstants.ENCRYPTION_AES_128
            else -> EncryptionConstants.ENCRYPTION_AES_256
        }
        val properties = WriterProperties()
            .setStandardEncryption(password, "owner".toByteArray(), EncryptionConstants.ALLOW_PRINTING, algorithm, null)
            .setPdfVersion(if (revision == 6) PdfVersion.PDF_2_0 else PdfVersion.PDF_1_7)
            .setFullCompressionMode(isPacked)
        onePage(file, properties, content, pages - 1)
        val written = PdfDocument(PdfReader(file.absolutePath, ReaderProperties().setPassword(password))).use {
            it.trailer.getAsDictionary(PdfName.Encrypt).getAsNumber(PdfName.R).intValue()
        }
        assertEquals("revision of ${file.name}", revision, written)
        return file
    }

    fun macProtected(file: File, password: ByteArray): File {
        val properties = WriterProperties()
            .setStandardEncryption(password, "owner".toByteArray(), EncryptionConstants.ALLOW_PRINTING, EncryptionConstants.ENCRYPTION_AES_256)
            .setPdfVersion(PdfVersion.PDF_2_0)
        return onePage(file, properties)
    }

    fun <T> withoutDigests(block: () -> T): T {
        val complete = Security.getProvider("BC")
        Security.removeProvider("BC")
        Security.addProvider(object : Provider("BC", 1.0, "No algorithms") {})
        try {
            return block()
        } finally {
            Security.removeProvider("BC")
            Security.addProvider(complete)
        }
    }

    fun nested(file: File, inCatalog: Boolean): File {
        val deep = "/Deep ${"[".repeat(NESTING)}${"]".repeat(NESTING)}"
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R ${if (inCatalog) deep else ""} >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] ${if (inCatalog) "" else deep} >>"
        )
        val pdf = StringBuilder("%PDF-1.7\n")
        val offsets = objects.mapIndexed { index, body -> pdf.length.also { pdf.append("${index + 1} 0 obj\n$body\nendobj\n") } }
        val xref = pdf.length
        pdf.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) pdf.append("${"$offset".padStart(10, '0')} 00000 n \n")
        pdf.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return file.apply { writeText("$pdf", Charsets.ISO_8859_1) }
    }

    fun outOfMemoryWhen(isFull: () -> Boolean): PdfLayoutChangeOperation.Progress =
        PdfLayoutChangeOperation.Progress({ if (isFull()) throw OutOfMemoryError() else 0L }, tickMs = 60_000L, idleMs = 1_000L)

    private const val NESTING = 100_000

    private fun onePage(file: File, properties: WriterProperties, content: String? = null, emptyPages: Int = 0): File {
        PdfDocument(PdfWriter(file.absolutePath, properties)).use { pdf ->
            val page = pdf.addNewPage(PageSize(300f, 300f))
            if (content == null) {
                PdfCanvas(page).rectangle(10.0, 10.0, 100.0, 100.0).fill().release()
            } else {
                page.pdfObject.put(PdfName.Contents, PdfStream(content.toByteArray(), 0).apply { makeIndirect(pdf) })
            }
            repeat(emptyPages) { pdf.addNewPage() }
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

    fun missingIn(pdf: PdfDocument): List<Int> = usedIn(pdf).filter { pdf.getPdfObject(it) == null }

    private fun usedIn(pdf: PdfDocument): Set<Int> {
        val used = HashSet<Int>()
        val waiting = ArrayDeque<PdfObject?>(listOf(pdf.trailer))
        while (waiting.isNotEmpty()) when (val value = waiting.removeFirst()) {
            is PdfIndirectReference -> if (used.add(value.objNumber)) waiting += value.refersTo
            is PdfDictionary -> for (key in value.keySet()) waiting += value.get(key, false)
            is PdfArray -> repeat(value.size()) { waiting += value.get(it, false) }
        }
        return used
    }

    fun unusedIn(pdf: PdfDocument): List<Int> {
        val used = usedIn(pdf)
        return (1 until pdf.numberOfPdfObjects).filter { number ->
            val written = pdf.getPdfObject(number)
            written != null && number !in used && (written as? PdfDictionary)?.getAsName(PdfName.Type) != PdfName.XRef
        }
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
