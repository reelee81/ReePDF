package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun rememberMainErrorBubbleText(text: String, areaWidth: Float, style: MainPanelStyle): TextLayoutResult {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(text, areaWidth, style, density, measurer) {
        measurer.measure(
            text,
            TextStyle(
                color = style.viewerColors.errorBubbleText,
                fontSize = with(density) { TEXT_SIZE.toSp() },
                fontFamily = style.fontFamily
            ),
            constraints = Constraints(maxWidth = MainErrorBubbleGeometry(density.density).wrapWidth(areaWidth))
        )
    }
}

@Composable
fun MainErrorBubble(text: TextLayoutResult, spot: () -> MainErrorBubblePlacement.Spot?, style: MainPanelStyle, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val geometry = remember(density) { MainErrorBubbleGeometry(density.density) }
    val size = geometry.size(geometry.textWidth(text), text.size.height)
    Box(
        modifier.size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() })
            .drawBehind {
                val placed = spot() ?: return@drawBehind
                drawErrorBubble(geometry, placed.above, placed.arrowX, style)
                drawText(text, topLeft = Offset(geometry.textLeft, geometry.textTop(placed.above)))
            }
    )
}

object MainErrorBubblePlacement {
    class Spot(val left: Float, val top: Float, val above: Boolean, val arrowX: Float, val width: Int, val height: Int)

    fun place(text: TextLayoutResult, icon: Rect, field: Rect, areaLeft: Float, areaRight: Float, bottomLimit: Float, scale: Float): Spot {
        val geometry = MainErrorBubbleGeometry(scale)
        return place(geometry.textWidth(text), text.size.height, icon, field, areaLeft, areaRight, bottomLimit, geometry, scale)
    }

    internal fun place(
        textWidth: Int,
        textHeight: Int,
        icon: Rect,
        field: Rect,
        areaLeft: Float,
        areaRight: Float,
        bottomLimit: Float,
        geometry: MainErrorBubbleGeometry,
        scale: Float
    ): Spot {
        val gap = TIP_GAP_DP * scale
        val margin = MARGIN_DP * scale
        val size = geometry.size(textWidth, textHeight)
        val belowTop = max(icon.bottom + gap - geometry.arrowTip(above = false, size.height), field.bottom - geometry.boxTop(above = false))
        val above = belowTop + geometry.boxBottom(above = false, size.height) > bottomLimit - margin
        val aboveTop = min(icon.top - gap - geometry.arrowTip(above = true, size.height), field.top - geometry.boxBottom(above = true, size.height))
        val top = if (above) aboveTop else belowTop
        val minLeft = areaLeft - geometry.boxLeft
        val maxLeft = areaRight - geometry.boxRight(size.width)
        val preferred = icon.center.x - geometry.defaultArrowX(size.width)
        val left = if (maxLeft < minLeft) minLeft else preferred.coerceIn(minLeft, maxLeft)
        val arrowX = (icon.center.x - left).coerceIn(geometry.arrowMin(), geometry.arrowMax(size.width))
        return Spot(left, top, above, arrowX, size.width, size.height)
    }

    private const val TIP_GAP_DP = 6f
    private const val MARGIN_DP = 16f
}

internal class MainErrorBubbleGeometry(private val scale: Float) {
    val unit = scale / IMAGE_PX_PER_DP
    val textLeft = PAD_LEFT_DP * scale

    fun wrapWidth(areaWidth: Float): Int =
        min(WRAP_DP * scale, areaWidth - (PAD_LEFT_DP + PAD_RIGHT_DP) * scale + 2 * boxLeft).toInt().coerceAtLeast(1)

    fun textTop(above: Boolean): Float = (if (above) ABOVE_PAD_TOP_DP else BELOW_PAD_TOP_DP) * scale

    fun textWidth(text: TextLayoutResult): Int =
        ceil((0 until text.lineCount).maxOfOrNull { text.getLineRight(it) - text.getLineLeft(it) } ?: 0f).toInt()

    fun size(textWidth: Int, textHeight: Int): IntSize =
        IntSize((textWidth + (PAD_LEFT_DP + PAD_RIGHT_DP) * scale).roundToInt(), (textHeight + PAD_VERTICAL_DP * scale).roundToInt())

    val boxLeft = BOX_SIDE_PX * unit

    fun boxRight(width: Int): Float = width - BOX_SIDE_PX * unit

    fun boxTop(above: Boolean): Float = (if (above) BOX_EDGE_PX else BAR_EDGE_PX) * unit

    fun boxBottom(above: Boolean, height: Int): Float = height - (if (above) BAR_EDGE_PX else BOX_EDGE_PX) * unit

    fun barTop(above: Boolean, height: Int): Float = if (above) height - (BAR_EDGE_PX + BAR_PX) * unit else BAR_EDGE_PX * unit

    val bar = BAR_PX * unit

    fun arrowTip(above: Boolean, height: Int): Float = if (above) height - ARROW_TIP_PX * unit else ARROW_TIP_PX * unit

    fun arrowBase(above: Boolean, height: Int): Float = if (above) height - BAR_EDGE_PX * unit else BAR_EDGE_PX * unit

    val arrowHalf = ARROW_HALF_PX * unit

    val corner = CORNER_DP * scale

    fun defaultArrowX(width: Int): Float = width - ARROW_RIGHT_PX * unit

    fun arrowMin(): Float = boxLeft + corner + arrowHalf

    fun arrowMax(width: Int): Float = boxRight(width) - corner - arrowHalf

    private companion object {
        const val IMAGE_PX_PER_DP = 3f
        const val WRAP_DP = 240f
        const val PAD_LEFT_DP = 18f
        const val PAD_RIGHT_DP = 19f
        const val BELOW_PAD_TOP_DP = 24f
        const val ABOVE_PAD_TOP_DP = 14f
        const val PAD_VERTICAL_DP = 36f
        const val BOX_SIDE_PX = 12f
        const val BOX_EDGE_PX = 18f
        const val BAR_EDGE_PX = 42f
        const val BAR_PX = 6f
        const val ARROW_TIP_PX = 23.7f
        const val ARROW_HALF_PX = 15f
        const val ARROW_RIGHT_PX = 69f
        const val CORNER_DP = 4f
    }
}

private fun DrawScope.drawErrorBubble(geometry: MainErrorBubbleGeometry, above: Boolean, arrowX: Float, style: MainPanelStyle) {
    val colors = style.viewerColors
    val dark = style.night
    val unit = geometry.unit
    val width = size.width.toInt()
    val height = size.height.toInt()
    val box = Rect(geometry.boxLeft, geometry.boxTop(above), geometry.boxRight(width), geometry.boxBottom(above, height))
    val arrow = arrowPath(geometry, above, arrowX, height, 0f)
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
    drawShadow(box, unit)
    for ((step, alpha) in ARROW_HALO) {
        translate(0f, ARROW_HALO_SHIFT_PX * unit) {
            drawPath(arrowPath(geometry, above, arrowX, height, step * unit), Color.Black.copy(alpha = alpha / FULL_ALPHA))
        }
    }
    val rounded = Path().apply { addRoundRect(RoundRect(box, CornerRadius(geometry.corner))) }
    drawPath(rounded, Color.Black, blendMode = BlendMode.Clear)
    clipPath(rounded) {
        val barTop = geometry.barTop(above, height)
        val bodyTop = if (above) box.top else barTop + geometry.bar
        val bodyBottom = if (above) barTop else box.bottom
        drawRect(colors.errorBubbleBody, Offset(box.left, bodyTop), Size(box.width, bodyBottom - bodyTop), blendMode = BlendMode.Src)
        val edges = if (dark) DARK_SIDE else LIGHT_SIDE
        edges.forEachIndexed { index, color ->
            val inset = index * unit
            drawRect(color, Offset(box.left + inset, bodyTop), Size(unit, bodyBottom - bodyTop), blendMode = BlendMode.Src)
            drawRect(color, Offset(box.right - inset - unit, bodyTop), Size(unit, bodyBottom - bodyTop), blendMode = BlendMode.Src)
        }
        val rows = when {
            above && dark -> DARK_TOP
            above -> LIGHT_TOP
            dark -> DARK_BOTTOM
            else -> LIGHT_BOTTOM
        }
        rows.forEachIndexed { index, color ->
            val y = if (above) bodyTop + index * unit else bodyBottom - (rows.size - index) * unit
            drawRect(color, Offset(box.left, y), Size(box.width, unit), blendMode = BlendMode.Src)
        }
        drawRect(colors.errorBubbleBar, Offset(box.left, barTop), Size(box.width, geometry.bar), blendMode = BlendMode.Src)
    }
    drawPath(arrow, colors.errorBubbleBar)
    drawContext.canvas.restore()
}

private fun arrowPath(geometry: MainErrorBubbleGeometry, above: Boolean, arrowX: Float, height: Int, grow: Float): Path {
    val tip = geometry.arrowTip(above, height)
    val base = geometry.arrowBase(above, height)
    val direction = if (above) 1f else -1f
    val half = geometry.arrowHalf + grow * ARROW_SLANT
    return Path().apply {
        moveTo(arrowX, tip + direction * grow * ARROW_RISE)
        lineTo(arrowX - half, base - direction * grow)
        lineTo(arrowX + half, base - direction * grow)
        close()
    }
}

private fun DrawScope.drawShadow(box: Rect, unit: Float) {
    val left = box.left - SIDE_OUT.size * unit - unit / 2
    val right = box.right + SIDE_OUT.size * unit + unit / 2
    val top = box.top - TOP_OUT.size * unit - unit / 2
    val bottom = box.bottom + BOTTOM_OUT.size * unit + unit / 2
    val horizontal = profile(left, right, box.left, box.right, SIDE_OUT, SIDE_IN, SIDE_IN, SIDE_OUT, unit)
    val vertical = profile(top, bottom, box.top, box.bottom, TOP_OUT, TOP_IN, BOTTOM_IN, BOTTOM_OUT, unit)
    drawRect(
        Brush.horizontalGradient(*horizontal.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha / FULL_ALPHA) }.toTypedArray(), startX = left, endX = right),
        Offset(left, top),
        Size(right - left, bottom - top)
    )
    drawRect(
        Brush.verticalGradient(*vertical.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha / SHADOW_PEAK) }.toTypedArray(), startY = top, endY = bottom),
        Offset(left, top),
        Size(right - left, bottom - top),
        blendMode = BlendMode.DstIn
    )
}

private fun profile(
    start: Float,
    end: Float,
    near: Float,
    far: Float,
    nearOut: List<Float>,
    nearIn: List<Float>,
    farIn: List<Float>,
    farOut: List<Float>,
    unit: Float
): List<Pair<Float, Float>> {
    val span = end - start
    fun at(position: Float) = ((position - start) / span).coerceIn(0f, 1f)
    val stops = mutableListOf(0f to 0f)
    nearOut.indices.reversed().forEach { stops += at(near - (it + HALF) * unit) to nearOut[it] }
    nearIn.forEachIndexed { index, alpha -> stops += at(near + (index + HALF) * unit) to alpha }
    stops += at(near + (nearIn.size + HALF) * unit) to SHADOW_PEAK
    stops += at(far - (farIn.size + HALF) * unit) to SHADOW_PEAK
    farIn.indices.reversed().forEach { stops += at(far - (it + HALF) * unit) to farIn[it] }
    farOut.forEachIndexed { index, alpha -> stops += at(far + (index + HALF) * unit) to alpha }
    stops += 1f to 0f
    return stops
}

private val TEXT_SIZE = 14.dp
private const val FULL_ALPHA = 255f
private const val HALF = 0.5f
private const val SHADOW_PEAK = 106f
private const val ARROW_RISE = 1.56f
private const val ARROW_SLANT = 1.3f
private const val ARROW_HALO_SHIFT_PX = 2f
private val ARROW_HALO = listOf(6f to 1f, 5f to 1f, 4f to 1f, 3f to 3f, 2f to 3f, 1f to 5f)
private val SIDE_OUT = listOf(45f, 34f, 24f, 16f, 10f, 5f, 2f)
private val SIDE_IN = listOf(58f, 69f, 79f, 88f, 95f, 100f, 104f)
private val TOP_OUT = listOf(10f, 5f, 2f)
private val TOP_IN = listOf(15f, 22f, 33f, 45f, 57f, 68f, 79f, 87f, 94f, 99f, 104f)
private val BOTTOM_IN = listOf(94f, 99f, 104f, 104f, 104f)
private val BOTTOM_OUT = listOf(86f, 78f, 68f, 57f, 45f, 34f, 24f, 16f, 10f, 5f, 2f)
private val LIGHT_SIDE = listOf(Color(0xEC000000))
private val DARK_SIDE = listOf(Color(0xFFBABABA), Color(0xFFEFEFEF))
private val LIGHT_TOP = listOf(Color(0xED222222), Color(0xE7111111))
private val DARK_TOP = listOf(Color(0xFFE3E3E3), Color(0xFFF5F5F5))
private val LIGHT_BOTTOM = listOf(Color(0xEC000000), Color(0xF5000000))
private val DARK_BOTTOM = listOf(Color(0xFFBDBDBD), Color(0xFF676767))
