package hu.reelee81.reepdf.pdf

import java.io.Closeable
import java.io.File
import java.util.BitSet

internal class PdfSourcePart(private val file: File, val source: PdfObjectSource, val copier: PdfPageCopier) : Closeable {
    val objects = PdfSourceObjects(source)
    val borrowedNames = PdfBorrowedNames(objects, PdfPartMemory.of(file))
    val listedForms = PdfListedForms(objects)
    val wrapperSizes by lazy { IntArray(source.objectCount) }
    private val drawings = BitSet()
    private var fitBounds: Result<PdfMuPdfFitBounds>? = null

    fun page(index: Int) = PdfSourcePage(objects, copier.loadPage(index))

    fun isLayer(form: PdfSourceForm): Boolean =
        !drawings[form.number] && PdfFormKeys.isLayer(form, objects).also { isLayer -> if (!isLayer) drawings.set(form.number) }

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
