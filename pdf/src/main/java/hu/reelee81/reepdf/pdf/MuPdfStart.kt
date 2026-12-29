package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Context
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Image

internal object MuPdfStart {
    fun document(path: String): Document = started { Document.openDocument(path) }

    fun image(path: String): Image = started { Image(path) }

    fun font(name: String): Font = started { Font(name) }

    private inline fun <T> started(use: () -> T): T {
        Context.init()
        return use()
    }
}
