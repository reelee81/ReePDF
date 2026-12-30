package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.NupCellLayout
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.NupGeometry.A4_HEIGHT_PT
import hu.reelee81.reepdf.core.NupGeometry.A4_WIDTH_PT
import hu.reelee81.reepdf.core.NupGeometry.DEFAULT_POSITION
import hu.reelee81.reepdf.core.PageSizes
import hu.reelee81.reepdf.core.PdfCropRect
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream

object PdfNupBuilder {
    @Throws(Exception::class)
    fun build(
        source: PdfSourceParts,
        outFile: File,
        config: NupConfig,
        rotation: IntArray,
        position: IntArray,
        crop: Map<Int, PdfCropRect>,
        progressStage: (Long) -> PdfProgress,
        warn: (message: String, error: Throwable) -> Unit = { _, _ -> }
    ): PageSizes? {
        val total = source.total
        val pageSizes = if (PdfPageSizes.isNeeded(config)) {
            val (fallbackW, fallbackH) = PdfPageSizes.fallback(config)
            PageSizes(FloatArray(total) { fallbackW }, FloatArray(total) { fallbackH })
        } else null
        if (total == 0) {
            FileOutputStream(outFile).use { }
            return pageSizes
        }

        val progress = progressStage(total.toLong())
        val per = (config.rows * config.cols).coerceAtLeast(1)
        val (width, height) = if (config.isLandscape) A4_HEIGHT_PT to A4_WIDTH_PT else A4_WIDTH_PT to A4_HEIGHT_PT
        try {
            PdfDocumentWriter(outFile).use { target ->
                OpenPart(source, target) { progress.advance(0) }.use { open ->
                    val sheet = PdfSheetWriter(target, PdfEditProjection.newGeneration(), PdfPrivateText(), width, height)
                    for (index in 0 until total) {
                        val part = open.of(index)
                        val local = source.layout.local(index)
                        val page = part.page(local)
                        page.shownSize()?.let { (shownWidth, shownHeight) ->
                            pageSizes?.widths?.set(index, shownWidth)
                            pageSizes?.heights?.set(index, shownHeight)
                        }
                        val pageBox = page.visibleBox()
                        val cropped = crop[index]?.applyTo(pageBox) ?: pageBox
                        val contentBox = if (config.scaleIndividually && config.fitIndividually) {
                            val measuring = part.fitBounds { warn("MuPDF open failed", it) }
                            runCatching { measuring?.contentBox(local, cropped) }
                                .onFailure { warn("Fit measurement failed on page ${index + 1}", it) }
                                .getOrNull()
                        } else null
                        val cell = NupCellLayout.place(
                            config = config,
                            pageWidth = width,
                            pageHeight = height,
                            slot = index % per,
                            pageBox = pageBox,
                            cropBox = cropped,
                            contentBox = contentBox,
                            quarterTurns = rotation.getOrElse(index) { 0 },
                            position = position.getOrElse(index) { DEFAULT_POSITION }
                        )
                        val slot = NupBox(cell.x, cell.y, cell.width, cell.height)
                        sheet.place(part, page, PdfEditProjection.Cell(index, cell.matrix, contentBox ?: cropped, slot, pageBox, cropped), cropped, per == 1)
                        if (config.drawFrame) sheet.frame(slot)
                        if (index % per == per - 1 || index == total - 1) sheet.finish(part.copier)
                        progress.advance(1)
                    }
                }
                target.finish()
            }
        } catch (e: Throwable) {
            runCatching { outFile.delete() }
            throw e
        }
        progress.idle()
        return pageSizes
    }

    private class OpenPart(private val source: PdfSourceParts, private val target: PdfDocumentWriter, private val ensureActive: () -> Unit) : Closeable {
        private val sharing = PdfContentTable()
        private var part: PdfSourcePart? = null
        private var number = -1

        fun of(page: Int): PdfSourcePart {
            val needed = source.layout.partOf(page)
            part?.takeIf { needed == number }?.let { return it }
            close()
            number = needed
            return open(source.file(needed)).also { part = it }
        }

        override fun close() {
            part?.close()
            part = null
        }

        private fun open(file: File): PdfSourcePart {
            val objects = PdfObjectSource.open(file)
            try {
                return PdfSourcePart(file, objects, PdfPageCopier(objects, target, sharing, ensureActive))
            } catch (e: Throwable) {
                objects.close()
                throw e
            }
        }
    }
}
