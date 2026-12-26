package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.MainPages
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageBatch
import hu.reelee81.reepdf.core.PageSizes
import hu.reelee81.reepdf.pdf.PdfPageSizes
import hu.reelee81.reepdf.pdf.PdfProgress
import hu.reelee81.reepdf.pdf.PdfSourceParts
import hu.reelee81.reepdf.viewer.MainListCells
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ListReader(private val host: OperationHost, private val progressStage: (remaining: Long) -> PdfProgress) {
    private val folder = host.folder

    suspend fun read(per: Int, cfg: NupConfig, pageSizes: PageSizes?): MainListCells =
        withContext(Dispatchers.IO) {
            host.cleaner.awaitIdle()
            try {
                if (!folder.nup.exists() || !PdfSourceParts.exists(folder.source)) return@withContext MainListCells.EMPTY

                val source = readableSource()
                val totalSrcPages = source.total
                if (totalSrcPages <= 0) return@withContext MainListCells.EMPTY

                val nupPages = MainPages.groupCount(totalSrcPages, per)
                val (fallbackW, fallbackH) = PdfPageSizes.fallback(cfg)

                val skipReadingAnyPdfSize = !PdfPageSizes.isNeeded(cfg)

                if (skipReadingAnyPdfSize) {
                    MainListCells(nupPages, null, null, fallbackW, fallbackH)
                } else {
                    val sizes = pageSizes?.takeIf { it.widths.size == totalSrcPages }
                        ?: PdfPageSizes.read(
                            source,
                            totalSrcPages,
                            PageBatch.PAGES,
                            fallbackW,
                            fallbackH,
                            progressStage(totalSrcPages.toLong())
                        )

                    val widths = FloatArray(nupPages)
                    val heights = FloatArray(nupPages)
                    for (g in 0 until nupPages) {
                        val (wPtsForLabel, hPtsForLabel) = MainPages.cellSize(g, per, totalSrcPages, sizes, fallbackW, fallbackH)
                        widths[g] = wPtsForLabel
                        heights[g] = hPtsForLabel
                    }
                    MainListCells(nupPages, widths, heights, fallbackW, fallbackH)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                MainListCells.EMPTY
            }
        }

    private fun readableSource(): PdfSourceParts {
        val dir = folder.source
        if (!PdfSourceParts.exists(dir)) return PdfSourceParts.empty(dir)
        return try { PdfSourceParts.open(dir) } catch (_: Exception) { PdfSourceParts.empty(dir) }
    }
}
