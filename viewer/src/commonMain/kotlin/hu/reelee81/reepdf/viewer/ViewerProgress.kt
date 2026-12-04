package hu.reelee81.reepdf.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.PI

@Composable
internal fun ViewerProgressBar(indicator: Color, track: Color, modifier: Modifier = Modifier, percent: Int? = null) {
    val level = rememberProgressLevel(percent)
    if (percent == null || percent < 0) {
        IndeterminateBar(indicator, track, modifier)
        return
    }
    Canvas(modifier) {
        for (segment in linearProgressSegments(size.width, GAP_FRACTION_DP.roundToPx(), level.value)) {
            drawSegment(if (segment.indicator) indicator else track, segment.start, segment.end)
        }
    }
}

@Composable
private fun IndeterminateBar(indicator: Color, track: Color, modifier: Modifier) {
    val transition = rememberInfiniteTransition()
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = CYCLE_MS.toFloat(),
        animationSpec = infiniteRepeatable(tween(CYCLE_MS, easing = LinearEasing), RepeatMode.Restart)
    )
    Canvas(modifier) {
        val gap = GAP_FRACTION_DP.toPx() / size.width
        val first = segment(time, 333f, 850f) to segment(time, 0f, 750f)
        val second = segment(time, 1267f, 533f) to segment(time, 1000f, 567f)
        val active = listOf(first, second).filter { (start, end) -> end > start }
        var trackStart = 0f
        for ((start, end) in active.sortedBy { it.first }) {
            drawBar(track, trackStart, start - gap)
            drawBar(indicator, start, end)
            trackStart = end + gap
        }
        drawBar(track, trackStart, 1f)
    }
}

@Composable
internal fun ViewerProgressCircle(indicator: Color, track: Color, percent: Int, modifier: Modifier = Modifier) {
    val level = rememberProgressLevel(percent)
    if (percent < 0) {
        IndeterminateCircle(indicator, modifier)
        return
    }
    Canvas(modifier) {
        val circle = circleOf(this)
        for (arc in circularProgressArcs(level.value, circle.radius, circle.corner, CIRCLE_GAP.roundToPx())) {
            drawProgressArc(if (arc.indicator) indicator else track, arc, circle)
        }
    }
}

@Composable
private fun IndeterminateCircle(indicator: Color, modifier: Modifier) {
    val transition = rememberInfiniteTransition()
    val time by transition.animateFloat(
        initialValue = 0f,
        targetValue = CIRCLE_CYCLE_MS.toFloat(),
        animationSpec = infiniteRepeatable(tween(CIRCLE_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart)
    )
    Canvas(modifier) {
        val circle = circleOf(this)
        val (start, end) = circularIndeterminateEnds(time)
        circularProgressArc(start, end, 0f, 0f, circle.radius, circle.corner, indicator = true)
            ?.let { drawProgressArc(indicator, it, circle) }
    }
}

@Composable
private fun rememberProgressLevel(percent: Int?): Animatable<Float, AnimationVector1D> {
    val level = remember { Animatable(0f) }
    LaunchedEffect(percent) {
        if (percent != null && percent >= 0) level.animateTo(percent / 100f, LEVEL_SPRING)
    }
    return level
}

internal fun Modifier.progressShown(percent: Int): Modifier =
    if (percent >= 0) progressSemantics(percent / PERCENT_SCALE) else progressSemantics()

internal class ProgressSegment(val start: Float, val end: Float, val indicator: Boolean)

internal fun linearProgressSegments(length: Float, gap: Int, fraction: Float): List<ProgressSegment> {
    val shown = fraction.coerceIn(0f, 1f)
    val startGap = (gap * shown.coerceIn(0f, GAP_RAMP) / GAP_RAMP).toInt()
    return listOf(
        ProgressSegment((shown * length + startGap).toInt().toFloat(), length.toInt().toFloat(), indicator = false),
        ProgressSegment(0f, (shown * length).toInt().toFloat(), indicator = true)
    ).filter { it.end > it.start }
}

internal class ProgressArc(val start: Float, val sweep: Float, val indicator: Boolean)

internal fun circularProgressArcs(fraction: Float, radius: Float, corner: Float, gap: Int): List<ProgressArc> {
    val shown = fraction.coerceIn(0f, 1f)
    val trackGap = (gap * shown.coerceIn(0f, GAP_RAMP) / GAP_RAMP).toInt().toFloat()
    return listOfNotNull(
        circularProgressArc(shown, 1f, trackGap, trackGap, radius, corner, indicator = false),
        circularProgressArc(0f, shown, 0f, 0f, radius, corner, indicator = true)
    )
}

internal fun circularIndeterminateEnds(time: Float): Pair<Float, Float> {
    val fraction = time / CIRCLE_CYCLE_MS
    val ms = time.toInt()
    var start = CIRCLE_ROTATION * fraction + CIRCLE_TAIL
    var end = CIRCLE_ROTATION * fraction
    for (cycle in EXPAND_DELAYS.indices) {
        end += FastOutSlowInEasing.transform(stepFraction(ms, EXPAND_DELAYS[cycle])) * CIRCLE_CYCLE_EXTRA
        start += FastOutSlowInEasing.transform(stepFraction(ms, COLLAPSE_DELAYS[cycle])) * CIRCLE_CYCLE_EXTRA
    }
    return start / FULL_TURN to end / FULL_TURN
}

internal fun circularProgressArc(
    start: Float,
    end: Float,
    startGap: Float,
    endGap: Float,
    radius: Float,
    corner: Float,
    indicator: Boolean
): ProgressArc? {
    var arc = if (end >= start) end - start else 1f + end - start
    var from = start % 1f
    if (from < 0f) from += 1f
    val cornerDegrees = degrees(corner / radius)
    val closing = arc - FULL_ARC
    if (closing >= 0f) {
        val extra = closing * cornerDegrees / HALF_TURN / GAP_RAMP
        arc += extra
        if (!indicator) from -= extra / 2f
    }
    val startGapDegrees = degrees(startGap / radius)
    val sweep = arc * FULL_TURN - startGapDegrees - degrees(endGap / radius)
    if (sweep <= 0f) return null
    return ProgressArc(from * FULL_TURN + startGapDegrees, sweep, indicator)
}

private class ProgressCircle(val center: Offset, val radius: Float, val thickness: Float, val corner: Float)

private fun circleOf(scope: DrawScope): ProgressCircle = with(scope) {
    val thickness = CIRCLE_THICKNESS.roundToPx()
    ProgressCircle(center, (size.minDimension - thickness) / 2f, thickness.toFloat(), (thickness / 2).toFloat())
}

private fun DrawScope.drawProgressArc(color: Color, arc: ProgressArc, circle: ProgressCircle) {
    val cornerDegrees = degrees(circle.corner / circle.radius)
    if (arc.sweep >= cornerDegrees * 2f) {
        drawArc(
            color = color,
            startAngle = arc.start + cornerDegrees - QUARTER_TURN,
            sweepAngle = arc.sweep - cornerDegrees * 2f,
            useCenter = false,
            topLeft = Offset(circle.center.x - circle.radius, circle.center.y - circle.radius),
            size = Size(circle.radius * 2f, circle.radius * 2f),
            style = Stroke(circle.thickness, cap = StrokeCap.Round)
        )
        return
    }
    val shorten = arc.sweep / (cornerDegrees * 2f)
    val width = circle.corner * 2f * shorten
    val height = circle.thickness * shorten
    rotate(arc.start + cornerDegrees * shorten, circle.center) {
        drawRoundRect(
            color = color,
            topLeft = Offset(circle.center.x - width / 2f, circle.center.y - circle.radius - height / 2f),
            size = Size(width, height),
            cornerRadius = CornerRadius(minOf(circle.corner * shorten, height / 2f))
        )
    }
}

private fun stepFraction(ms: Int, delay: Int): Float = ((ms - delay) / CIRCLE_STEP_MS.toFloat()).coerceIn(0f, 1f)

private fun degrees(radians: Float): Float = (radians * HALF_TURN / PI).toFloat()

private fun segment(time: Float, delay: Float, duration: Float): Float =
    FastOutSlowInEasing.transform(((time - delay) / duration).coerceIn(0f, 1f))

private fun DrawScope.drawBar(color: Color, start: Float, end: Float) =
    drawSegment(color, start.coerceIn(0f, 1f) * size.width, end.coerceIn(0f, 1f) * size.width)

private fun DrawScope.drawSegment(color: Color, from: Float, to: Float) {
    if (to - from <= 0f) return
    drawRoundRect(color, Offset(from, 0f), Size(to - from, size.height), CornerRadius(size.height / 2))
}

private val GAP_FRACTION_DP = 4.dp
private val CIRCLE_GAP = 4.dp
private val CIRCLE_THICKNESS = 3.dp
private const val CYCLE_MS = 1800
private const val CIRCLE_CYCLE_MS = 5400
private const val CIRCLE_STEP_MS = 667
private const val CIRCLE_ROTATION = 1520f
private const val CIRCLE_TAIL = -20f
private const val CIRCLE_CYCLE_EXTRA = 250f
private val EXPAND_DELAYS = intArrayOf(0, 1350, 2700, 4050)
private val COLLAPSE_DELAYS = intArrayOf(667, 2017, 3367, 4717)
private const val GAP_RAMP = 0.01f
private const val FULL_ARC = 0.99f
private const val FULL_TURN = 360f
private const val HALF_TURN = 180f
private const val QUARTER_TURN = 90f
private const val PERCENT_SCALE = 100f
private val LEVEL_SPRING = spring(dampingRatio = 1f, stiffness = 50f, visibilityThreshold = 1f / 10_000)
