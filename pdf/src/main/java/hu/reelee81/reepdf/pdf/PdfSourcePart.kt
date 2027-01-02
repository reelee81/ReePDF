package hu.reelee81.reepdf.pdf

import java.io.Closeable
import java.io.File

internal class PdfSourcePart(private val file: File, val source: PdfObjectSource, val copier: PdfPageCopier) : Closeable {
    private val objects = PdfSourceObjects(source)
    private var fitBounds: Result<PdfMuPdfFitBounds>? = null

    fun page(index: Int) = PdfSourcePage(objects, copier.loadPage(index))

    fun fitBounds(onFailure: (Throwable) -> Unit): PdfMuPdfFitBounds? {
        val measuring = fitBounds ?: runCatching { PdfMuPdfFitBounds(file.absolutePath) }.onFailure(onFailure).also { fitBounds = it }
        return measuring.getOrNull()
    }

    override fun close() {
        source.close()
        fitBounds?.getOrNull()?.close()
        fitBounds = null
    }
}
