package hu.reelee81.reepdf.pdf

import com.itextpdf.io.colors.IccProfile
import com.itextpdf.io.source.ByteArrayOutputStream
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfString
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.colorspace.PdfCieBasedCs
import com.itextpdf.kernel.pdf.xobject.PdfImageXObject
import java.io.Closeable
import java.io.File
import kotlin.math.max
import kotlin.math.min

object PdfPngPage {
    fun write(image: PngImage, target: File, ensureActive: () -> Unit): Boolean = write(image, target, PngCompressor(), ensureActive)

    internal fun write(image: PngImage, target: File, compressor: PngCompressor, ensureActive: () -> Unit): Boolean =
        PdfDocument(PdfWriter(target.absolutePath, PdfIo.writerProperties())).use { pdf ->
            val page = pdf.addNewPage(PageSize(image.width.toFloat(), image.height.toFloat()))
            val canvas = PdfCanvas(page)
            val rows = Bands(image, pdf, compressor).use { it.draw(canvas, ensureActive) }
            canvas.release()
            page.flush()
            rows > 0
        }

    private class Bands(private val image: PngImage, private val pdf: PdfDocument, private val compressor: PngCompressor) : Closeable {
        private val rows = PngRows(image)
        private val pixels = PngOnWhite(image)
        private val colors = colorSpace()
        private var row = ByteArray(pixels.rowBytes)
        private var above = ByteArray(pixels.rowBytes)
        private val filtered = ByteArray(pixels.rowBytes)
        private val packed = ByteArrayOutputStream()

        fun draw(canvas: PdfCanvas, ensureActive: () -> Unit): Int {
            val band = (BAND_BYTES / (image.width * 4)).coerceIn(MIN_BAND_ROWS, MAX_BAND_ROWS)
            var top = 0
            while (top < image.height) {
                ensureActive()
                val wanted = min(band, image.height - top)
                val count = fill(wanted)
                top += count
                if (count > 0) {
                    val drawn = PdfImageXObject(described(PdfStoredStream().apply { store(packed) }, count))
                    drawn.makeIndirect(pdf)
                    canvas.addXObjectWithTransformationMatrix(
                        drawn, image.width.toFloat(), 0f, 0f, count.toFloat(), 0f, (image.height - top).toFloat()
                    )
                    drawn.flush()
                }
                if (count < wanted) break
            }
            return top
        }

        private fun fill(wanted: Int): Int {
            val step = max(1, pixels.channels * pixels.depth / 8)
            packed.reset()
            val output = compressor.into(packed)
            above.fill(0)
            var count = 0
            while (count < wanted) {
                pixels.convert(rows.next() ?: break, row)
                PngFilter.apply(rows.filter, row, above, step, filtered)
                output.write(rows.filter)
                output.write(filtered)
                val used = above
                above = row
                row = used
                count++
            }
            output.finish()
            return count
        }

        private fun described(stream: PdfStream, height: Int): PdfStream = stream.apply {
            put(PdfName.Type, PdfName.XObject)
            put(PdfName.Subtype, PdfName.Image)
            put(PdfName.Width, PdfNumber(image.width))
            put(PdfName.Height, PdfNumber(height))
            put(PdfName.ColorSpace, colors)
            put(PdfName.BitsPerComponent, PdfNumber(pixels.depth))
            put(PdfName.Filter, PdfName.FlateDecode)
            put(PdfName.DecodeParms, PdfDictionary().apply {
                put(PdfName.Predictor, PdfNumber(ROW_FILTERS))
                put(PdfName.Colors, PdfNumber(pixels.channels))
                put(PdfName.BitsPerComponent, PdfNumber(pixels.depth))
                put(PdfName.Columns, PdfNumber(image.width))
            })
        }

        private fun colorSpace(): PdfObject {
            val base = profile() ?: if (image.colors.isGray) PdfName.DeviceGray else PdfName.DeviceRGB
            val palette = pixels.palette ?: return base
            return PdfArray(listOf(PdfName.Indexed, base, PdfNumber(palette.size / 3 - 1), PdfString(palette).setHexWriting(true)))
                .makeIndirect(pdf)
        }

        private fun profile(): PdfObject? = try {
            image.profile?.let { IccProfile.getInstance(it, if (image.colors.isGray) 1 else 3) }?.let { profile ->
                PdfArray(listOf(PdfName.ICCBased, PdfCieBasedCs.IccBased.getIccProfileStream(profile))).makeIndirect(pdf)
            }
        } catch (_: Exception) {
            null
        }

        override fun close() = rows.use { compressor.close() }
    }

    private const val ROW_FILTERS = 15
    private const val BAND_BYTES = 8 * 1024 * 1024
    private const val MIN_BAND_ROWS = 256
    private const val MAX_BAND_ROWS = 2048
}
