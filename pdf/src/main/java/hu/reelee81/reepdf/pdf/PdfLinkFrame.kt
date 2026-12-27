package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.colors.Color
import com.itextpdf.kernel.colors.DeviceCmyk
import com.itextpdf.kernel.colors.DeviceGray
import com.itextpdf.kernel.colors.DeviceRgb
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import kotlin.math.min

internal class PdfLinkFrame private constructor(
    private val color: Color,
    private val width: Float,
    private val dashes: FloatArray?,
    private val isUnderline: Boolean
) {
    fun drawOn(canvas: PdfCanvas, rect: Rectangle) {
        val middle = width / 2
        canvas.saveState().setStrokeColor(color).setLineWidth(width)
        dashes?.let { canvas.setLineDash(it, 0f) }
        if (isUnderline) {
            canvas.moveTo(rect.left.toDouble(), (rect.bottom + middle).toDouble()).lineTo(rect.right.toDouble(), (rect.bottom + middle).toDouble())
        } else {
            canvas.rectangle(Rectangle(rect.left + middle, rect.bottom + middle, rect.width - width, rect.height - width))
        }
        canvas.stroke().restoreState()
    }

    companion object {
        private const val WIDTH_INDEX = 2
        private const val DASHES_INDEX = 3
        private const val DEFAULT_WIDTH = 1f
        private const val DEFAULT_DASH = 3f

        fun of(link: PdfDictionary, rect: Rectangle): PdfLinkFrame? {
            val described = link.getAsDictionary(PdfName.BS)
            val corners = link.getAsArray(PdfName.Border)
            val describedWidth = described?.given(PdfName.W)
            val width = when {
                describedWidth != null -> (describedWidth as? PdfNumber)?.floatValue()
                corners != null -> corners.takeIf { it.size() in WIDTH_INDEX + 1..DASHES_INDEX + 1 }?.getAsNumber(WIDTH_INDEX)?.floatValue()
                described != null -> DEFAULT_WIDTH
                else -> null
            }?.takeIf { it > 0f && it.isFinite() } ?: return null
            val color = colorOf(link.getAsArray(PdfName.C)) ?: return null
            val style = described?.getAsName(PdfName.S)
            val dashes = when {
                described == null -> corners?.takeIf { it.size() > DASHES_INDEX }?.get(DASHES_INDEX)
                style == PdfName.D -> described.given(PdfName.D) ?: PdfArray(floatArrayOf(DEFAULT_DASH))
                else -> null
            }
            return PdfLinkFrame(
                color,
                if (width > min(rect.width, rect.height) / 2) DEFAULT_WIDTH else width,
                dashes?.let { dashesOf(it) ?: return null },
                style == PdfName.U
            )
        }

        private fun dashesOf(value: PdfObject): FloatArray? {
            val lengths = numbersOf(value as? PdfArray ?: return null).filter { it >= 0f }
            return lengths.toFloatArray().takeIf { it.size == value.size() && (it.isEmpty() || it.any { length -> length > 0f }) }
        }

        private fun colorOf(array: PdfArray?): Color? {
            if (array == null) return DeviceGray.BLACK
            val parts = numbersOf(array).map { it.coerceIn(0f, 1f) }.toFloatArray()
            return when (parts.size) {
                1 -> DeviceGray(parts[0])
                3 -> DeviceRgb(parts[0], parts[1], parts[2])
                4 -> DeviceCmyk(parts[0], parts[1], parts[2], parts[3])
                else -> null
            }
        }

        private fun numbersOf(array: PdfArray): List<Float> = array.mapNotNull { (it as? PdfNumber)?.floatValue()?.takeIf(Float::isFinite) }
    }
}
