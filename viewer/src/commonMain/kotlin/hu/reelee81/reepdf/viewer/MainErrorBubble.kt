package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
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
            .drawWithCache {
                val placed = spot() ?: return@drawWithCache onDrawBehind { }
                val shadow = obtainShadowContext().createDropShadowPainter(MainErrorBubbleShape(placed.above, placed.arrowX), ERROR_BUBBLE_SHADOW)
                onDrawBehind {
                    drawErrorBubble(geometry, placed.above, placed.arrowX, shadow, style)
                    drawText(text, topLeft = Offset(geometry.textLeft, geometry.textTop(placed.above)))
                }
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

internal data class MainErrorBubbleShape(private val above: Boolean, private val arrowX: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val geometry = MainErrorBubbleGeometry(density.density)
        val path = boxPath(geometry, boxRect(geometry, above, size))
        path.addPath(arrowPath(geometry, above, arrowX, size.height.toInt()))
        return Outline.Generic(path)
    }
}

private fun DrawScope.drawErrorBubble(
    geometry: MainErrorBubbleGeometry,
    above: Boolean,
    arrowX: Float,
    shadow: DropShadowPainter,
    style: MainPanelStyle
) {
    val colors = style.viewerColors
    val dark = style.night
    val unit = geometry.unit
    val height = size.height.toInt()
    val box = boxRect(geometry, above, size)
    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
    with(shadow) { draw(size) }
    val rounded = boxPath(geometry, box)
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
    drawPath(arrowPath(geometry, above, arrowX, height), colors.errorBubbleBar)
    drawContext.canvas.restore()
}

private fun boxRect(geometry: MainErrorBubbleGeometry, above: Boolean, size: Size): Rect =
    Rect(geometry.boxLeft, geometry.boxTop(above), geometry.boxRight(size.width.toInt()), geometry.boxBottom(above, size.height.toInt()))

private fun boxPath(geometry: MainErrorBubbleGeometry, box: Rect): Path =
    Path().apply { addRoundRect(RoundRect(box, CornerRadius(geometry.corner))) }

private fun arrowPath(geometry: MainErrorBubbleGeometry, above: Boolean, arrowX: Float, height: Int): Path {
    val base = geometry.arrowBase(above, height)
    return Path().apply {
        moveTo(arrowX, geometry.arrowTip(above, height))
        lineTo(arrowX - geometry.arrowHalf, base)
        lineTo(arrowX + geometry.arrowHalf, base)
        close()
    }
}

internal val ERROR_BUBBLE_SHADOW = Shadow(radius = 1.7.dp, offset = DpOffset(0.dp, 1.3.dp), alpha = 0.42f)
private val TEXT_SIZE = 14.dp
private val LIGHT_SIDE = listOf(Color(0xEC000000))
private val DARK_SIDE = listOf(Color(0xFFBABABA), Color(0xFFEFEFEF))
private val LIGHT_TOP = listOf(Color(0xED222222), Color(0xE7111111))
private val DARK_TOP = listOf(Color(0xFFE3E3E3), Color(0xFFF5F5F5))
private val LIGHT_BOTTOM = listOf(Color(0xEC000000), Color(0xF5000000))
private val DARK_BOTTOM = listOf(Color(0xFFBDBDBD), Color(0xFF676767))
