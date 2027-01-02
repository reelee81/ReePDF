package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.PDFDocument
import java.io.File

object PdfPasswordProbe {
    fun of(file: File, typed: String?, ensureActive: () -> Unit): PdfImportOperation.Probe {
        ensureActive()
        val document = try {
            MuPdfStart.document(file.absolutePath)
        } catch (_: RuntimeException) {
            return opened()
        }
        try {
            if (document !is PDFDocument || document.authenticatePasswordBytes(null)) return opened(document as? PDFDocument)
            for (candidate in typed?.let(PdfPasswords::inputCandidates).orEmpty()) {
                ensureActive()
                if (document.authenticatePasswordBytes(candidate)) return opened(document, candidate)
            }
            return PdfImportOperation.Probe(canOpen = false, noPages = false, failure = null)
        } finally {
            document.destroy()
        }
    }

    private fun opened(document: PDFDocument? = null, password: ByteArray? = null): PdfImportOperation.Probe {
        val pages = try {
            document?.countPages() ?: 0
        } catch (_: RuntimeException) {
            0
        }
        return PdfImportOperation.Probe(canOpen = true, noPages = false, failure = null, pages = pages, password = password)
    }
}
