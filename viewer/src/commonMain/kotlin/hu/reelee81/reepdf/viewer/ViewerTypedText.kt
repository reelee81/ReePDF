package hu.reelee81.reepdf.viewer

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal expect fun composedText(text: String): String

class ViewerMarkText(val text: String, val weight: Int, val size: Float, val matrix: FloatArray) {
    private var laidOut: LaidOut? = null
    private var inked: Inked? = null

    init {
        require(weight in WEIGHTS) { "Invalid text weight $weight" }
        require(size > 0f && size.isFinite()) { "Invalid text size $size" }
        require(matrix.size == 6 && matrix.all { it.isFinite() }) { "Invalid text matrix" }
        require(ViewerTypedLayout.codePoints(text) <= MAX_CHARS) { "The text is longer than $MAX_CHARS characters" }
    }

    internal fun lines(font: ViewerTextFont): List<ViewerTypedLine> {
        val known = laidOut?.takeIf { it.font === font } ?: LaidOut(font, ViewerTypedLayout.lines(font, text))
        laidOut = known
        return known.lines
    }

    internal fun letters(font: ViewerTextFont): ViewerMarkPath {
        val known = inked?.takeIf { it.font === font } ?: Inked(font, ViewerTypedPlacement.letters(this, font))
        inked = known
        return known.path
    }

    fun point(x: Float, y: Float): ViewerTextPoint =
        ViewerTextPoint(matrix[0] * x + matrix[2] * y + matrix[4], matrix[1] * x + matrix[3] * y + matrix[5])

    fun local(point: ViewerTextPoint): ViewerTextPoint? {
        val det = matrix[0] * matrix[3] - matrix[1] * matrix[2]
        if (abs(det) < 1e-9f) return null
        val x = point.x - matrix[4]
        val y = point.y - matrix[5]
        return ViewerTextPoint((matrix[3] * x - matrix[2] * y) / det, (matrix[0] * y - matrix[1] * x) / det)
    }

    internal fun carried(path: ViewerMarkPath, to: ViewerMarkText): ViewerMarkPath {
        val scale = to.size / size
        val points = FloatArray(path.points.size)
        for (index in points.indices step 2) {
            val (x, y) = local(ViewerTextPoint(path.points[index], path.points[index + 1])) ?: return path
            val (left, top) = to.point(x * scale, y * scale)
            points[index] = left
            points[index + 1] = top
        }
        return ViewerMarkPath(path.verbs, points)
    }

    internal fun copy(text: String = this.text, weight: Int = this.weight, size: Float = this.size, matrix: FloatArray = this.matrix) =
        ViewerMarkText(text, weight, size, matrix).also { if (it.text == this.text) it.laidOut = laidOut }

    private class LaidOut(val font: ViewerTextFont, val lines: List<ViewerTypedLine>)

    private class Inked(val font: ViewerTextFont, val path: ViewerMarkPath)

    companion object {
        val WEIGHTS = intArrayOf(100, 200, 300, 400, 500, 600, 700, 800, 900)
        const val DEFAULT_WEIGHT = 400
        const val UNITS_PER_EM = 2048f
        const val ASCENT = 1900f / UNITS_PER_EM
        const val LINE_HEIGHT = 2400f / UNITS_PER_EM
        const val MAX_CHARS = 5000
        const val MIN_SIZE = 4f
        const val MAX_SIZE = 2000f
        const val DEFAULT_SIZE = 12f

        fun weightName(weight: Int): String = "Roboto " + when (weight) {
            100 -> "Thin"
            200 -> "ExtraLight"
            300 -> "Light"
            400 -> "Regular"
            500 -> "Medium"
            600 -> "SemiBold"
            700 -> "Bold"
            800 -> "ExtraBold"
            900 -> "Black"
            else -> throw IllegalArgumentException("Invalid text weight $weight")
        }

        fun upright(text: String, weight: Int, size: Float, left: Float, top: Float) =
            ViewerMarkText(text, weight, size, floatArrayOf(1f, 0f, 0f, -1f, left, top))
    }
}

data class ViewerTypingDraft(
    val mark: ViewerMark,
    val cursor: Int,
    val pageWidth: Float,
    val pageHeight: Float,
    val editing: Set<ViewerMark> = emptySet(),
    val saved: Set<ViewerEditSession.SavedRef> = emptySet(),
    val changed: Boolean = false,
    val anchor: Int = cursor,
    val touch: Boolean = false
) {
    val isNew: Boolean
        get() = editing.isEmpty() && saved.isEmpty()

    val hasSelection: Boolean
        get() = anchor != cursor

    val selectedText: String?
        get() = mark.text?.text?.takeIf { hasSelection }?.substring(min(anchor, cursor), max(anchor, cursor))
}

class ViewerTypedLine(val start: Int, val text: String, val offsets: FloatArray) {
    val width: Float
        get() = offsets.last()

    fun caretNear(x: Float): Int {
        var best = 0
        for (at in offsets.indices) {
            if (at > 0 && at < text.length && text[at].isLowSurrogate()) continue
            if (offsets[at] == offsets[best] || abs(offsets[at] - x) < abs(offsets[best] - x)) best = at
        }
        return start + best
    }
}

internal enum class ViewerLineStep {
    UP,
    DOWN,
    FIRST,
    LAST;

    fun from(row: Int, last: Int): Int = when (this) {
        UP -> row - 1
        DOWN -> row + 1
        FIRST -> 0
        LAST -> last
    }
}

internal object ViewerTypedLayout {
    private const val SOFT_HYPHEN = '\u00AD'

    fun codePoints(text: String): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            index += if (text[index].isHighSurrogate() && index + 1 < text.length && text[index + 1].isLowSurrogate()) 2 else 1
            count++
        }
        return count
    }

    fun visibleHyphens(text: String): String = text.replace(SOFT_HYPHEN, '-')

    fun accepted(font: ViewerTextFont, text: String): String {
        val composed = composedText(visibleHyphens(text.replace("\r\n", "\n").replace('\r', '\n')))
        val kept = StringBuilder(composed.length)
        var index = 0
        while (index < composed.length) {
            val step = if (composed[index].isHighSurrogate() && index + 1 < composed.length && composed[index + 1].isLowSurrogate()) 2 else 1
            val codePoint = if (step == 2) 0x10000 + ((composed[index].code - 0xD800) shl 10) + (composed[index + 1].code - 0xDC00) else composed[index].code
            if (codePoint == '\n'.code || font.has(codePoint)) kept.append(composed, index, index + step)
            index += step
        }
        return kept.toString()
    }

    fun limited(current: String, next: String, caret: Int): Pair<String, Int> {
        if (codePoints(next) <= ViewerMarkText.MAX_CHARS) return next to caret
        var prefix = 0
        val shorter = min(current.length, next.length)
        while (prefix < shorter && current[prefix] == next[prefix]) prefix++
        if (prefix > 0 && next[prefix - 1].isHighSurrogate()) prefix--
        var suffix = 0
        while (suffix < shorter - prefix && current[current.length - 1 - suffix] == next[next.length - 1 - suffix]) suffix++
        if (suffix > 0 && next[next.length - suffix].isLowSurrogate()) suffix--
        val inserted = next.substring(prefix, next.length - suffix)
        val room = ViewerMarkText.MAX_CHARS - codePoints(next.substring(0, prefix)) - codePoints(next.substring(next.length - suffix))
        var kept = 0
        var count = 0
        while (kept < inserted.length && count < room) {
            kept += if (inserted[kept].isHighSurrogate() && kept + 1 < inserted.length && inserted[kept + 1].isLowSurrogate()) 2 else 1
            count++
        }
        val text = next.substring(0, prefix) + inserted.substring(0, kept) + next.substring(next.length - suffix)
        val at = when {
            caret <= prefix -> caret
            caret >= next.length - suffix -> caret - (inserted.length - kept)
            else -> prefix + min(caret - prefix, kept)
        }
        return text to at.coerceIn(0, text.length)
    }

    fun lines(font: ViewerTextFont, text: String): List<ViewerTypedLine> {
        val result = ArrayList<ViewerTypedLine>()
        var start = 0
        for (line in text.split('\n')) {
            val offsets = FloatArray(line.length + 1)
            var total = 0L
            var index = 0
            while (index < line.length) {
                val pair = line[index].isHighSurrogate() && index + 1 < line.length && line[index + 1].isLowSurrogate()
                val codePoint = if (pair) 0x10000 + ((line[index].code - 0xD800) shl 10) + (line[index + 1].code - 0xDC00) else line[index].code
                total += font.advance(codePoint)
                val next = index + if (pair) 2 else 1
                for (at in index + 1..next) offsets[at] = total / 1000f
                index = next
            }
            result += ViewerTypedLine(start, line, offsets)
            start += line.length + 1
        }
        return result
    }

    fun widths(font: ViewerTextFont, mark: ViewerMarkText): FloatArray = mark.lines(font).map { it.width }.toFloatArray()

    fun caretAt(font: ViewerTextFont, mark: ViewerMarkText, point: ViewerTextPoint): Int {
        val local = mark.local(point) ?: return mark.text.length
        val lines = mark.lines(font)
        val row = floor(-local.y / (ViewerMarkText.LINE_HEIGHT * mark.size)).toInt().coerceIn(0, lines.lastIndex)
        return lines[row].caretNear(local.x / mark.size)
    }

    fun caret(font: ViewerTextFont, mark: ViewerMarkText, index: Int): Pair<Int, Float> {
        val lines = mark.lines(font)
        val at = index.coerceIn(0, mark.text.length)
        for ((row, line) in lines.withIndex()) {
            if (at <= line.start + line.text.length) return row to line.offsets[at - line.start]
        }
        val last = lines.last()
        return lines.lastIndex to last.width
    }

    fun caretLine(font: ViewerTextFont, mark: ViewerMarkText, index: Int): Pair<ViewerTextPoint, ViewerTextPoint> {
        val (row, x) = caret(font, mark, index)
        val line = ViewerMarkText.LINE_HEIGHT * mark.size
        return mark.point(x * mark.size, -row * line) to mark.point(x * mark.size, -(row + 1) * line)
    }

    fun heldText(font: ViewerTextFont, page: Int, mark: ViewerMarkText, index: Int, finger: ViewerTextPoint?, lift: Float = 0f): ViewerHeldText {
        val (row, x) = caret(font, mark, index)
        val aim = finger?.let(mark::local)?.let { it.x / mark.size } ?: x
        val at = aim.coerceIn(0f, mark.lines(font)[row].width)
        val line = ViewerMarkText.LINE_HEIGHT * mark.size
        val center = mark.point(at * mark.size, -(row + 0.5f) * line)
        val away = distance(center, mark.point(aim * mark.size, -(row + 0.5f) * line))
        val scale = hypot(mark.matrix[0], mark.matrix[1])
        val along = ViewerTextPoint(mark.matrix[0] / scale, mark.matrix[1] / scale)
        return ViewerHeldText(page, center, along, away, distance(mark.point(0f, 0f), mark.point(0f, line)), lift)
    }

    private fun distance(a: ViewerTextPoint, b: ViewerTextPoint): Float = hypot(a.x - b.x, a.y - b.y)

    fun selectionQuads(font: ViewerTextFont, mark: ViewerMarkText, from: Int, to: Int): FloatArray {
        val start = min(from, to).coerceIn(0, mark.text.length)
        val end = max(from, to).coerceIn(0, mark.text.length)
        if (start >= end) return FloatArray(0)
        val line = ViewerMarkText.LINE_HEIGHT * mark.size
        val quads = ArrayList<Float>()
        fun corner(x: Float, y: Float) {
            val point = mark.point(x, y)
            quads += point.x
            quads += point.y
        }
        val lineBreak = font.advance(' '.code) / 1000f
        for ((row, typed) in mark.lines(font).withIndex()) {
            val lineEnd = typed.start + typed.text.length
            if (start > lineEnd || end <= typed.start) continue
            val left = max(start, typed.start) - typed.start
            val right = min(end, lineEnd) - typed.start
            val x0 = typed.offsets[left] * mark.size
            val x1 = (typed.offsets[right] + if (end > lineEnd) lineBreak else 0f) * mark.size
            if (x0 >= x1) continue
            val top = -row * line
            val bottom = top - line
            corner(x0, top)
            corner(x1, top)
            corner(x1, bottom)
            corner(x0, bottom)
        }
        return quads.toFloatArray()
    }
}

internal object ViewerTypedPlacement {
    fun mark(page: Int, color: Int, text: ViewerMarkText, font: ViewerTextFont): ViewerMark =
        ViewerMark(page, ViewerMarkKind.TYPED, color, 0f, boxes(text, ViewerTypedLayout.widths(font, text)), text)

    fun boxes(text: ViewerMarkText, widths: FloatArray): ViewerMarkPath {
        val verbs = ArrayList<Byte>()
        val points = ArrayList<Float>()
        val line = ViewerMarkText.LINE_HEIGHT * text.size
        for ((index, width) in widths.withIndex()) {
            if (width <= 0f) continue
            val top = -index * line
            val bottom = top - line
            val right = width * text.size
            val corners = floatArrayOf(0f, top, right, top, right, bottom, 0f, bottom)
            for (corner in 0 until 4) {
                val p = text.point(corners[corner * 2], corners[corner * 2 + 1])
                verbs += if (corner == 0) ViewerMarkPath.MOVE else ViewerMarkPath.LINE
                points += p.x
                points += p.y
            }
            verbs += ViewerMarkPath.CLOSE
        }
        return ViewerMarkPath(verbs.toByteArray(), points.toFloatArray())
    }

    fun letters(text: ViewerMarkText, font: ViewerTextFont): ViewerMarkPath {
        val verbs = ArrayList<Byte>()
        val points = ArrayList<Float>()
        val lineHeight = ViewerMarkText.LINE_HEIGHT * text.size
        for ((row, line) in text.lines(font).withIndex()) {
            val baseline = -(ViewerMarkText.ASCENT * text.size + row * lineHeight)
            var index = 0
            while (index < line.text.length) {
                val pair = line.text[index].isHighSurrogate() && index + 1 < line.text.length && line.text[index + 1].isLowSurrogate()
                val codePoint = if (pair) 0x10000 + ((line.text[index].code - 0xD800) shl 10) + (line.text[index + 1].code - 0xDC00) else line.text[index].code
                val ink = font.inkBox(codePoint)
                if (ink != null) {
                    val left = line.offsets[index] * text.size
                    val corners = floatArrayOf(ink[0], ink[1], ink[2], ink[1], ink[2], ink[3], ink[0], ink[3])
                    for (corner in 0 until 4) {
                        val p = text.point(left + corners[corner * 2] * text.size, baseline + corners[corner * 2 + 1] * text.size)
                        verbs += if (corner == 0) ViewerMarkPath.MOVE else ViewerMarkPath.LINE
                        points += p.x
                        points += p.y
                    }
                    verbs += ViewerMarkPath.CLOSE
                }
                index += if (pair) 2 else 1
            }
        }
        return ViewerMarkPath(verbs.toByteArray(), points.toFloatArray())
    }

    fun frame(text: ViewerMarkText, font: ViewerTextFont): FloatArray = outline(text, ViewerTypedLayout.widths(font, text), 0f)

    fun shown(text: ViewerMarkText, font: ViewerTextFont, pageWidth: Float, pageHeight: Float): FloatArray {
        val widths = ViewerTypedLayout.widths(font, text)
        val box = outline(text, widths, 0f)
        val wide = outline(text, widths, SHOWN_WIDTH)
        return floatArrayOf(
            min(box[0], max(wide[0], 0f)),
            min(box[1], max(wide[1], 0f)),
            max(box[2], min(wide[2], pageWidth)),
            max(box[3], min(wide[3], pageHeight))
        )
    }

    private fun outline(text: ViewerMarkText, widths: FloatArray, least: Float): FloatArray {
        val width = max(widths.maxOrNull() ?: 0f, least) * text.size
        val height = widths.size * ViewerMarkText.LINE_HEIGHT * text.size
        val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for ((x, y) in listOf(0f to 0f, width to 0f, width to -height, 0f to -height)) {
            val p = text.point(x, y)
            box[0] = min(box[0], p.x)
            box[1] = min(box[1], p.y)
            box[2] = max(box[2], p.x)
            box[3] = max(box[3], p.y)
        }
        return box
    }

    fun placed(
        page: Int,
        color: Int,
        text: String,
        weight: Int,
        size: Float,
        point: ViewerTextPoint,
        font: ViewerTextFont,
        pageWidth: Float,
        pageHeight: Float
    ): ViewerMark {
        val start = ViewerMarkText.upright(text, weight, size, point.x, point.y - ViewerMarkText.LINE_HEIGHT * size / 2)
        return mark(page, color, fitted(start, font, pageWidth, pageHeight), font)
    }

    fun fitted(text: ViewerMarkText, font: ViewerTextFont, pageWidth: Float, pageHeight: Float): ViewerMarkText {
        var current = text
        val box = frame(current, font)
        val width = box[2] - box[0]
        val height = box[3] - box[1]
        val shrink = min(if (width > pageWidth) pageWidth / width else 1f, if (height > pageHeight) pageHeight / height else 1f)
        val factor = min(max(shrink, ViewerMarkText.MIN_SIZE / current.size), 1f)
        if (factor < 1f) current = scaled(current, box[0], box[1], factor)
        val fitted = frame(current, font)
        val dx = within(fitted[0], 0f, pageWidth - (fitted[2] - fitted[0])) - fitted[0]
        val dy = within(fitted[1], 0f, pageHeight - (fitted[3] - fitted[1])) - fitted[1]
        return if (dx == 0f && dy == 0f) current else shifted(current, dx, dy)
    }

    fun moved(mark: ViewerMark, font: ViewerTextFont, dx: Float, dy: Float, pageWidth: Float, pageHeight: Float): ViewerMark {
        val text = mark.text ?: return mark
        val box = frame(text, font)
        val x = within(dx, -box[0], pageWidth - box[2])
        val y = within(dy, -box[1], pageHeight - box[3])
        return mark(mark.page, mark.color, shifted(text, x, y), font)
    }

    fun intoPage(mark: ViewerMark, font: ViewerTextFont, at: ViewerTextPoint, pageWidth: Float, pageHeight: Float): ViewerMark {
        val text = mark.text ?: return mark
        val box = frame(text, font)
        val width = box[2] - box[0]
        val height = box[3] - box[1]
        if (width <= pageWidth + ViewerMarkPath.SAME_PLACE && height <= pageHeight + ViewerMarkPath.SAME_PLACE) return mark
        val factor = max(min(pageWidth / width, pageHeight / height), ViewerMarkText.MIN_SIZE / text.size)
        if (factor >= 1f) return mark
        return moved(mark(mark.page, mark.color, scaled(text, at.x, at.y, factor), font), font, 0f, 0f, pageWidth, pageHeight)
    }

    fun resized(mark: ViewerMark, font: ViewerTextFont, corner: ViewerTextPoint, pageWidth: Float, pageHeight: Float): ViewerMark {
        val text = mark.text ?: return mark
        val view = shown(text, font, pageWidth, pageHeight)
        val left = view[0]
        val top = view[1]
        val width = view[2] - left
        val height = view[3] - top
        if (height <= 0f) return mark
        val wanted = ((corner.x - left) * width + (corner.y - top) * height) / (width * width + height * height)
        val (_, _, right, bottom) = frame(shifted(text, -left, -top), font)
        val largest = min(
            min(if (right > 0f) (pageWidth - left) / right else Float.MAX_VALUE, if (bottom > 0f) (pageHeight - top) / bottom else Float.MAX_VALUE),
            ViewerMarkText.MAX_SIZE / text.size
        )
        val factor = ViewerSignaturePlacement.factorWithin(wanted, ViewerMarkText.MIN_SIZE / text.size, largest)
        return mark(mark.page, mark.color, scaled(text, left, top, factor), font)
    }

    fun edited(mark: ViewerMark, font: ViewerTextFont, text: String, pageWidth: Float, pageHeight: Float): ViewerMark {
        val current = mark.text ?: return mark
        return mark(mark.page, mark.color, fitted(current.copy(text = text), font, pageWidth, pageHeight), font)
    }

    fun reweighted(mark: ViewerMark, font: ViewerTextFont, weight: Int): ViewerMark {
        val current = mark.text ?: return mark
        return mark(mark.page, mark.color, current.copy(weight = weight), font)
    }

    fun reweighted(mark: ViewerMark, font: ViewerTextFont, weight: Int, pageWidth: Float, pageHeight: Float): ViewerMark {
        val current = mark.text ?: return mark
        return mark(mark.page, mark.color, fitted(current.copy(weight = weight), font, pageWidth, pageHeight), font)
    }

    fun recolored(mark: ViewerMark, color: Int): ViewerMark = ViewerMark(mark.page, mark.kind, color, mark.width, mark.path, mark.text)

    private fun scaled(text: ViewerMarkText, x: Float, y: Float, factor: Float): ViewerMarkText {
        val m = text.matrix
        return text.copy(size = text.size * factor, matrix = floatArrayOf(m[0], m[1], m[2], m[3], x + (m[4] - x) * factor, y + (m[5] - y) * factor))
    }

    fun standsWhere(first: ViewerMarkText, second: ViewerMarkText, fonts: ViewerTextFonts): Boolean {
        val (before, after) = listOf(first, second).map { frame(it, fonts.font(it.weight)) }
        return before.indices.all { abs(after[it] - before[it]) <= ViewerMarkPath.SAME_PLACE }
    }

    fun shifted(text: ViewerMarkText, dx: Float, dy: Float): ViewerMarkText {
        val m = text.matrix
        return text.copy(matrix = floatArrayOf(m[0], m[1], m[2], m[3], m[4] + dx, m[5] + dy))
    }

    private fun within(value: Float, low: Float, high: Float): Float = if (high < low) low else value.coerceIn(low, high)

    private const val SHOWN_WIDTH = 2.5f
}
