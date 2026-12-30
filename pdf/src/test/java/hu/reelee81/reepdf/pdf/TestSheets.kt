package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfBoolean
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfPage
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject
import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.NupGeometry
import java.io.File
import kotlin.math.max
import kotlin.math.min

internal object TestSheets {
    fun visibleBox(page: PdfPage): Rectangle {
        val media = page.pageSize.takeIf { it.width > 0f && it.height > 0f } ?: Rectangle(PageSize.LETTER)
        val crop = page.cropBox.takeIf { it.width > 0f && it.height > 0f } ?: return media
        val left = max(media.left, crop.left)
        val bottom = max(media.bottom, crop.bottom)
        val right = min(media.right, crop.right)
        val top = min(media.top, crop.top)
        return if (right > left && top > bottom) Rectangle(left, bottom, right - left, top - bottom) else media
    }

    fun placeNested(canvas: PdfCanvas, page: PdfPage, matrix: DoubleArray, box: Rectangle, sourceIndex: Int, generation: String) {
        val form = page.copyAsFormXObject(canvas.document)
        form.bBox = PdfArray(box)
        tagLayer(form, page, sourceIndex, generation)
        canvas.saveState()
        val output = canvas.contentStream.outputStream
        for (value in matrix) output.writeDouble(value, true).writeSpace()
        output.writeString("cm\n")
        canvas.addXObjectWithTransformationMatrix(form, 1f, 0f, 0f, 1f, 0f, 0f).restoreState()
    }

    fun mark(page: PdfPage, cells: List<PdfEditProjection.Cell>, generation: String) {
        val streams = page.contentStreamCount
        val record = PdfDictionary().apply {
            put(PdfName("Streams"), PdfNumber(streams))
            put(PdfName("Length"), PdfNumber((0 until streams).sumOf { page.getContentStream(it).bytes.size }))
            put(PdfName("Cells"), numbers(cells.flatMap { listOf(it.sourceIndex.toDouble()) + it.matrix.toList() }))
            put(PdfName("Gen"), PdfString(generation))
        }
        if (cells.all { it.box != null && it.slot != null }) record.put(PdfName("Areas"), boxes(cells.flatMap { listOfNotNull(it.box, it.slot) }))
        if (cells.all { it.page != null && it.crop != null }) record.put(PdfName("Crops"), boxes(cells.flatMap { listOfNotNull(it.page, it.crop) }))
        PdfEditProjection.writablePrivateData(page.pdfObject).put(PdfName("Base"), record)
    }

    fun flat(source: File, out: File, matrix: DoubleArray, frame: NupBox? = null, isWholeSheet: Boolean = true): File {
        PdfDocumentWriter(out).use { target ->
            PdfObjectSource.open(source).use { pages ->
                val part = PdfSourcePart(source, pages, PdfPageCopier(pages, target, PdfContentTable()))
                val sheet = PdfSheetWriter(target, PdfEditProjection.newGeneration(), PdfPrivateText(), NupGeometry.A4_WIDTH_PT, NupGeometry.A4_HEIGHT_PT)
                for (index in pages.pages.indices) {
                    val page = part.page(index)
                    val box = page.visibleBox()
                    val slot = NupBox(0f, 0f, NupGeometry.A4_WIDTH_PT, NupGeometry.A4_HEIGHT_PT)
                    sheet.place(part, page, PdfEditProjection.Cell(index, matrix, box, slot), box, isWholeSheet)
                    if (frame != null) sheet.frame(frame)
                    sheet.finish(part.copier)
                }
            }
            target.finish()
        }
        return out
    }

    fun shownBox(file: File, index: Int = 0): NupBox = PdfObjectSource.open(file).use { source ->
        val loaded = PdfObjectSource.Loaded()
        source.loadPage(index, loaded)
        PdfSourcePage(PdfSourceObjects(source), loaded).visibleBox()
    }

    private fun tagLayer(form: PdfFormXObject, page: PdfPage, sourceIndex: Int, generation: String) {
        val layer = PdfEditProjection.privateData(page.pdfObject)?.getAsStream(PdfName("LayerForm")) ?: return
        val forms = page.resources.pdfObject.getAsDictionary(PdfName.XObject) ?: return
        val name = forms.keySet().firstOrNull { key ->
            val stream = forms.getAsStream(key)
            stream === layer || (layer.indirectReference != null && stream?.indirectReference == layer.indirectReference)
        } ?: return
        val copied = form.pdfObject.getAsDictionary(PdfName.Resources)?.getAsDictionary(PdfName.XObject)?.getAsStream(name) ?: return
        PdfEditProjection.writablePrivateData(copied).apply {
            put(PdfName("Layer"), PdfBoolean.TRUE)
            put(PdfName("Source"), PdfNumber(sourceIndex))
            put(PdfName("Gen"), PdfString(generation))
        }
    }

    private fun boxes(boxes: List<NupBox>) = numbers(boxes.flatMap { (x, y, width, height) -> listOf(x, y, width, height).map(Float::toDouble) })

    private fun numbers(values: List<Double>) = PdfArray().apply {
        for (value in values) add(PdfNumber(PdfNumberText.of(value).trim().toByteArray()))
    }
}
