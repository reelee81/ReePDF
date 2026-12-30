package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.NupGeometry.A4_HEIGHT_PT
import hu.reelee81.reepdf.core.NupGeometry.A4_WIDTH_PT
import hu.reelee81.reepdf.core.PageSizes
import kotlin.math.max
import kotlin.math.min

object PdfPageSizes {
    fun isNeeded(config: NupConfig): Boolean {
        val rows = max(1, min(100, config.rows))
        val cols = max(1, min(100, config.cols))
        return rows == 1 && cols == 1
    }

    fun fallback(config: NupConfig): Pair<Float, Float> =
        if (config.isLandscape) A4_HEIGHT_PT to A4_WIDTH_PT else A4_WIDTH_PT to A4_HEIGHT_PT

    fun forThumbnails(
        source: PdfSourceParts,
        totalPages: Int,
        config: NupConfig,
        progressStage: (Long) -> PdfProgress
    ): PageSizes? {
        if (!isNeeded(config)) return null
        val (fallbackW, fallbackH) = fallback(config)
        return read(source, totalPages, fallbackW, fallbackH, progressStage(totalPages.toLong()))
    }

    fun read(
        source: PdfSourceParts,
        totalPages: Int,
        fallbackW: Float,
        fallbackH: Float,
        progress: PdfProgress
    ): PageSizes {
        val widths  = FloatArray(totalPages) { fallbackW }
        val heights = FloatArray(totalPages) { fallbackH }

        for ((part, first, last) in source.layout.runs(0, min(totalPages, source.total) - 1)) {
            PdfObjectSource.open(source.file(part)).use { pages ->
                val objects = PdfSourceObjects(pages)
                val loaded = PdfObjectSource.Loaded()
                for (local in first..last) {
                    val size = try {
                        pages.loadPage(local, loaded)
                        PdfSourcePage(objects, loaded).shownSize()
                    } catch (_: PdfObjectSource.BrokenObjectException) {
                        null
                    }
                    val index = source.layout.start(part) + local
                    if (size != null) {
                        widths[index] = size.first
                        heights[index] = size.second
                    }
                    progress.advance(1)
                }
            }
        }
        if (totalPages > source.total) progress.advance(totalPages - source.total)
        progress.idle()

        return PageSizes(widths, heights)
    }
}
