package hu.reelee81.reepdf.pdf

import com.itextpdf.io.source.ByteArrayOutputStream
import com.itextpdf.kernel.pdf.PdfOutputStream
import com.itextpdf.kernel.pdf.PdfStream

internal class PdfStoredStream : PdfStream() {
    fun store(content: ByteArrayOutputStream) {
        outputStream = PdfOutputStream(content)
    }
}
