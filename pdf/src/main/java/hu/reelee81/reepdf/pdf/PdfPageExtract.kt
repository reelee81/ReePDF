package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfDocument
import java.io.File

object PdfPageExtract {
    fun write(source: File, pageNumber: Int, out: File) {
        if (out.exists()) out.delete()

        PdfIo.document(source.absolutePath).use { src ->
            PdfDocument(PdfIo.copyingWriter(out.absolutePath)).use { dest ->
                dest.setFlushUnusedObjects(true)
                PdfIo.copyingOurs(dest) { src.copyPagesTo(pageNumber, pageNumber, dest) }
                runCatching { dest.flushCopiedObjects(src) }
                runCatching { dest.lastPage?.flush() }
            }
        }
    }
}
