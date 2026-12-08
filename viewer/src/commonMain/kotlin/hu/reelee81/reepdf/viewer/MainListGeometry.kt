package hu.reelee81.reepdf.viewer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

internal class MainListBox(val index: Int, val left: Int, val top: Int, val width: Int, val height: Int) {
    val right: Int
        get() = left + width

    val bottom: Int
        get() = top + height
}

internal class MainListTarget(val index: Int, val offset: Int)

internal class MainListSpan(val left: Int, val right: Int) {
    val width: Int
        get() = right - left
}

internal class MainListThumb(val left: Int, val top: Int, val width: Int, val height: Int)

internal class MainListTrack(val margin: Int, val side: Int, val width: Int, val height: Int)

internal object MainListGeometry {
    const val MOVE_THRESHOLD = 0.5f
    const val SCROLL_RAMP_MS = 2000L
    private const val HEADER_SPANS = 4

    fun headerSpans(width: Int, box: Int, gap: Int): List<MainListSpan> {
        val each = (width - 2 * box - (HEADER_SPANS + 1) * gap) / HEADER_SPANS.toFloat()
        return List(HEADER_SPANS) { i ->
            val left = box + gap + i * (each + gap)
            val start = (left + 0.5f).toInt()
            MainListSpan(start, max(start, (left + each + 0.5f).toInt()))
        }
    }

    fun visible(boxes: List<MainListBox>, end: Int): IntRange? {
        var first = -1
        var last = -1
        for (box in boxes) {
            if (box.bottom <= 0 || box.top >= end) continue
            if (first < 0 || box.index < first) first = box.index
            if (box.index > last) last = box.index
        }
        return if (first < 0) null else first..last
    }

    fun reveal(index: Int, boxes: List<MainListBox>, end: Int, columns: Int, lineHeight: Int): MainListTarget? {
        if (boxes.isEmpty() || columns <= 0 || lineHeight <= 0) return null
        val box = boxes.firstOrNull { it.index == index }
        val alignTop = when {
            box == null -> index < boxes.minOf { it.index }
            box.height > end || box.top < 0 -> true
            box.bottom > end -> false
            else -> return null
        }
        val line = index / columns
        if (alignTop) return MainListTarget(line * columns, 0)
        val scroll = (line + 1) * lineHeight - end
        if (scroll <= 0) return MainListTarget(0, 0)
        return MainListTarget(scroll / lineHeight * columns, scroll % lineHeight)
    }

    fun scrolled(firstIndex: Int, firstOffset: Int, columns: Int, lineHeight: Int): Int =
        firstIndex / columns * lineHeight + firstOffset

    fun maxScroll(count: Int, columns: Int, lineHeight: Int, viewport: Int, before: Int, after: Int): Int {
        val lines = (count + columns - 1) / columns
        return max(0, before + lines * lineHeight + after - viewport)
    }

    fun thumbSize(track: MainListTrack, aspect: Float): Pair<Int, Int> {
        var width = track.width
        var height = max(1, (width * aspect).roundToInt())
        val length = max(0, track.height - 2 * track.margin)
        if (length in 1 until height) {
            val scale = length.toFloat() / height.toFloat()
            width = max(1, (width * scale).roundToInt())
            height = max(1, (height * scale).roundToInt())
        }
        return width to height
    }

    fun thumb(track: MainListTrack, aspect: Float, viewWidth: Int, center: Int): MainListThumb {
        val (width, height) = thumbSize(track, aspect)
        val right = viewWidth - track.side
        val top = (center - height / 2).coerceAtLeast(track.margin)
        val bottom = (top + height).coerceAtMost(track.height - track.margin)
        return MainListThumb(right - width, top, width, bottom - top)
    }

    fun thumbCenter(track: MainListTrack, aspect: Float, scrolled: Int, maxScroll: Int): Int {
        val height = thumbSize(track, aspect).second
        val length = max(0, track.height - 2 * track.margin)
        val proportion = if (maxScroll <= 0) 0f else scrolled.toFloat() / maxScroll.toFloat()
        val available = (length - height).coerceAtLeast(0)
        return track.margin + height / 2 + (available * proportion).toInt()
    }

    fun onThumb(track: MainListTrack, aspect: Float, viewWidth: Int, center: Int, x: Float, y: Float): Boolean {
        val (width, height) = thumbSize(track, aspect)
        val right = (viewWidth - track.side).toFloat()
        val top = (center - height / 2).toFloat()
        return x in (right - width)..right && y in top..(top + height)
    }

    fun dragTarget(track: MainListTrack, aspect: Float, y: Float, maxScroll: Int, columns: Int, lineHeight: Int, count: Int): Pair<Int, MainListTarget> {
        val half = thumbSize(track, aspect).second / 2f
        val start = track.margin + half
        val end = track.height - track.margin - half
        val clamped = min(max(y, start), end)
        val proportion = (clamped - start) / (end - start).coerceAtLeast(1f)
        val scroll = (proportion * maxScroll).toInt()
        val lines = max(1, (count + columns - 1) / columns)
        val line = (scroll / lineHeight).coerceIn(0, lines - 1)
        return clamped.toInt() to MainListTarget(line * columns, scroll - line * lineHeight)
    }

    fun moved(selected: MainListBox, x: Int, y: Int): Boolean =
        abs(y - selected.top) >= selected.height * MOVE_THRESHOLD || abs(x - selected.left) >= selected.width * MOVE_THRESHOLD

    fun dragTop(y: Int, height: Int, before: Int, viewport: Int, after: Int): Int =
        max(before + 1 - height, min(viewport - after - 1, y))

    fun swapTargets(selected: MainListBox, others: List<MainListBox>, left: Int, top: Int): List<MainListBox> {
        val right = left + selected.width
        val bottom = top + selected.height
        val centerX = (left + right) / 2
        val centerY = (top + bottom) / 2
        val targets = ArrayList<MainListBox>()
        val distances = ArrayList<Int>()
        for (other in others) {
            if (other.index == selected.index) continue
            if (other.bottom < top || other.top > bottom || other.right < left || other.left > right) continue
            val dx = abs(centerX - (other.left + other.right) / 2)
            val dy = abs(centerY - (other.top + other.bottom) / 2)
            val distance = dx * dx + dy * dy
            var at = 0
            while (at < distances.size && distance > distances[at]) at++
            targets.add(at, other)
            distances.add(at, distance)
        }
        return targets
    }

    fun dropTarget(selected: MainListBox, targets: List<MainListBox>, x: Int, y: Int): MainListBox? {
        val right = x + selected.width
        val bottom = y + selected.height
        val dx = x - selected.left
        val dy = y - selected.top
        var winner: MainListBox? = null
        var best = -1
        fun consider(target: MainListBox, diff: Int) {
            val score = abs(diff)
            if (score > best) {
                best = score
                winner = target
            }
        }
        for (target in targets) {
            if (dx > 0) {
                val diff = target.right - right
                if (diff < 0 && target.right > selected.right) consider(target, diff)
            }
            if (dx < 0) {
                val diff = target.left - x
                if (diff > 0 && target.left < selected.left) consider(target, diff)
            }
            if (dy < 0) {
                val diff = target.top - y
                if (diff > 0 && target.top < selected.top) consider(target, diff)
            }
            if (dy > 0) {
                val diff = target.bottom - bottom
                if (diff < 0 && target.bottom > selected.bottom) consider(target, diff)
            }
        }
        return winner
    }

    fun edgeOverflow(y: Int, dy: Float, height: Int, before: Int, viewport: Int, after: Int): Int {
        val topDiff = y - before
        if (dy < 0f && topDiff < 0) return topDiff
        if (dy > 0f) {
            val bottomDiff = y + height - (viewport - after)
            if (bottomDiff > 0) return bottomDiff
        }
        return 0
    }

    fun edgeScroll(maxStep: Int, height: Int, overflow: Int, elapsedMs: Long): Int {
        val ratio = min(1f, abs(overflow).toFloat() / height)
        val capped = (overflow.sign * maxStep * capCurve(ratio)).toInt()
        val time = if (elapsedMs > SCROLL_RAMP_MS) 1f else elapsedMs.toFloat() / SCROLL_RAMP_MS
        val value = (capped * rampCurve(time)).toInt()
        if (value == 0) return if (overflow > 0) 1 else -1
        return value
    }

    private fun rampCurve(t: Float): Float = t * t * t * t * t

    private fun capCurve(t: Float): Float {
        val s = t - 1f
        return s * s * s * s * s + 1f
    }
}
