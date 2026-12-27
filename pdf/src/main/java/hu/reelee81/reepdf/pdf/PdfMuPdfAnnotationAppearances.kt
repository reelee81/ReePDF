package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Context
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Text
import java.io.File
import java.io.IOException

object PdfMuPdfAnnotationAppearances {
    private const val EMOJI_WIDTH = 1.3f

    fun textWidth(text: String): Float {
        val simple = text.filterNot(Char::isSurrogate)
        return measured(simple) + (text.length - simple.length) / 2 * EMOJI_WIDTH
    }

    private fun measured(text: String): Float {
        val font = Font("Helvetica")
        val shown = Text()
        try {
            val end = Matrix(1f)
            shown.showString(font, end, text)
            return end.e
        } finally {
            shown.destroy()
            font.destroy()
        }
    }

    fun generate(input: File, output: File) {
        val document = Document.openDocument(input.absolutePath)
        var pdf: PDFDocument? = null
        try {
            pdf = document.asPDF() ?: throw IOException("Not a PDF document")
            val page = pdf.loadPage(0) as? PDFPage ?: throw IOException("Missing PDF page")
            try {
                (page.annotations.orEmpty().toList() + page.widgets.orEmpty()).forEach { annotation ->
                    try {
                        annotation.requestSynthesis()
                        annotation.update()
                    } finally {
                        annotation.destroy()
                    }
                }
            } finally {
                page.destroy()
            }
            pdf.save(output.absolutePath, "pretty")
        } finally {
            pdf?.destroy()
            document.destroy()
            Context.emptyStore()
        }
    }
}
