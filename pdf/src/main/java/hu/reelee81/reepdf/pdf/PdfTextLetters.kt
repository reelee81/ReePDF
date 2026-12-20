package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import hu.reelee81.reepdf.core.LineDirection
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal class PdfTextLetters private constructor(
    private val codes: IntArray,
    private val corners: FloatArray,
    private val sizes: FloatArray,
    private val baselines: FloatArray,
    private val rightToLeft: BooleanArray,
    private val lineStarts: IntArray,
    private val directions: FloatArray,
    private val halfSizes: FloatArray,
    private val verticals: BooleanArray
) {
    val size: Int
        get() = codes.size

    fun word(x: Float, y: Float, tolerance: Float): PdfTextWord? {
        var found = -1
        var inside = false
        var best = Float.MAX_VALUE
        for (letter in codes.indices) {
            if (codes[letter] == SPACE) continue
            val outside = boxDistance(letter, x, y)
            if (outside == 0f) {
                val centre = centreDistance(letter, x, y)
                if (!inside || centre < best) {
                    found = letter
                    inside = true
                    best = centre
                }
            } else if (!inside && outside <= tolerance && outside < best) {
                found = letter
                best = outside
            }
        }
        if (found < 0) return null
        val start = wordStart(found)
        val end = wordEnd(found)
        var first = start
        var last = end
        while (first < last && trimmed(codes[first])) first++
        while (last > first && trimmed(codes[last])) last--
        if (trimmed(codes[first]) || found < first || found > last) return PdfTextWord(this, found, found, found, found)
        return PdfTextWord(this, first, last, start, end)
    }

    fun spanTouches(first: Int, last: Int, quad: Quad, tolerance: Float): Boolean {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (offset in first * STRIDE until (last + 1) * STRIDE step 2) {
            left = minOf(left, corners[offset])
            right = maxOf(right, corners[offset])
            top = minOf(top, corners[offset + 1])
            bottom = maxOf(bottom, corners[offset + 1])
        }
        val quadLeft = minOf(quad.ul_x, quad.ur_x, quad.ll_x, quad.lr_x)
        val quadRight = maxOf(quad.ul_x, quad.ur_x, quad.ll_x, quad.lr_x)
        val quadTop = minOf(quad.ul_y, quad.ur_y, quad.ll_y, quad.lr_y)
        val quadBottom = maxOf(quad.ul_y, quad.ur_y, quad.ll_y, quad.lr_y)
        return quadLeft <= right + tolerance && quadRight >= left - tolerance &&
            quadTop <= bottom + tolerance && quadBottom >= top - tolerance
    }

    fun caret(x: Float, y: Float): PdfTextCaret? {
        var found = -1
        var best = Float.MAX_VALUE
        var bestCentre = Float.MAX_VALUE
        for (letter in codes.indices) {
            val outside = boxDistance(letter, x, y)
            if (outside > best) continue
            val centre = centreDistance(letter, x, y)
            if (outside < best || centre < bestCentre) {
                found = letter
                best = outside
                bestCentre = centre
            }
        }
        if (found < 0) return null
        val line = lineOf(found)
        val forward = directions[line * 2] * (x - centre(found, X)) + directions[line * 2 + 1] * (y - centre(found, Y)) > 0
        val ahead = forward != rightToLeft[found]
        val midline = if (ahead) after(found) else before(found)
        val along = Point(directions[line * 2], directions[line * 2 + 1])
        return PdfTextCaret(if (ahead) found + 1 else found, clearOfLaterLines(line, midline), midline, along, lineHeight(found))
    }

    fun snapsTo(index: Int, handles: Quad, point: Point): Boolean {
        if (index < codes.size) {
            val offset = index * STRIDE
            return handles.ul_x == corners[offset + UL_X] && handles.ul_y == corners[offset + UL_Y] &&
                handles.lr_x == corners[offset + LL_X] && handles.lr_y == corners[offset + LL_Y]
        }
        val offset = codes.lastIndex * STRIDE
        return codes.isNotEmpty() && handles.ul_x == corners[offset + UL_X] && handles.ul_y == corners[offset + UL_Y] &&
            handles.lr_x == point.x && handles.lr_y == point.y
    }

    fun landing(handles: Quad?, point: Point): Int {
        val own = closest(point.x, point.y)
        if (handles == null || snapsTo(own, handles, point)) return own
        return (codes.size downTo 0).firstOrNull { snapsTo(it, handles, point) } ?: own
    }

    fun before(letter: Int): Point = onMidline(lineOf(letter), leading(letter, X), leading(letter, Y))

    fun after(letter: Int): Point = onMidline(lineOf(letter), trailing(letter, X), trailing(letter, Y))

    fun ends(): Pair<Point, Point>? = if (codes.isEmpty()) null else before(0) to after(codes.lastIndex)

    fun baselines(low: Int, high: Int, left: Float, top: Float): PdfTextBaselines {
        val boxes = boxes(low, high)
        val runs = FloatArray(boxes.size * PdfTextBaselines.RUN_SIZE)
        var estimated = 0
        boxes.forEachIndexed { index, box ->
            val letter = box.behind
            val quad = quad(box)
            val upX = quad.ul_x - quad.ll_x
            val upY = quad.ul_y - quad.ll_y
            val height = hypot(upX, upY)
            val unitX = if (height > 0f) upX / height else 0f
            val unitY = if (height > 0f) upY / height else -1f
            val vertical = verticals[lineOf(letter)]
            val known = sizes[letter] > 0f && (vertical || !baselines[letter].isNaN())
            if (!known) estimated++
            val lift = when {
                known && vertical -> height / 2
                known -> baselines[letter]
                else -> height * ESTIMATED_LIFT
            }
            val offset = index * PdfTextBaselines.RUN_SIZE
            runs[offset] = quad.ll_x + unitX * lift - left
            runs[offset + 1] = quad.ll_y + unitY * lift - top
            runs[offset + 2] = quad.lr_x + unitX * lift - left
            runs[offset + 3] = quad.lr_y + unitY * lift - top
            runs[offset + 4] = unitX
            runs[offset + 5] = unitY
            runs[offset + 6] = if (known) sizes[letter] else height * ESTIMATED_SIZE
            runs[offset + 7] = if (known && vertical) 1f else 0f
        }
        return PdfTextBaselines(runs, estimated)
    }

    fun text(first: Int, last: Int): String {
        val text = StringBuilder()
        for (letter in first..last) {
            val code = codes[letter]
            text.appendCodePoint(if (code < FIRST_PRINTABLE || code > Character.MAX_CODE_POINT) REPLACEMENT else code)
        }
        return text.toString()
    }

    fun quads(low: Int, high: Int): Array<Quad> = boxes(low, high).map(::quad).toTypedArray()

    fun highlight(low: PdfTextAnchor, high: PdfTextAnchor, left: Float, top: Float): PdfTextHighlight {
        val boxes = boxes(low.index, high.index)
        if (boxes.isEmpty()) return PdfTextHighlight.NONE
        val quads = boxes.map(::quad)
        val raw = FloatArray(quads.size * PdfTextHits.RECT_SIZE)
        quads.forEachIndexed { index, quad -> PdfTextQuads.put(raw, index, quad, left, top) }
        val strips = quads.zip(boxes) { quad, box -> strip(quad, box.behind) }
        return PdfTextHighlight(
            rectangles = PdfTextStrip.rectangles(strips, left, top),
            boxes = raw,
            start = strips.first().edge(isBackwards(boxes.first()), low, left, top),
            end = strips.last().edge(!isBackwards(boxes.last()), high, left, top),
            quads = PdfTextStrip.quads(strips, left, top)
        )
    }

    fun hits(found: Array<Array<Quad>>, left: Float, top: Float): PdfTextHits {
        val strips = found.map(::strips)
        val all = strips.flatten()
        return PdfTextHits(PdfTextStrip.rectangles(all, left, top), strips.runningFold(0) { count, hit -> count + hit.size }.toIntArray(), PdfTextStrip.quads(all, left, top))
    }

    private fun strips(quads: Array<Quad>): List<PdfTextStrip> {
        var next = 0
        return quads.map { quad ->
            val letter = firstLetter(quad, next).takeIf { it >= 0 } ?: letterInside(quad)
            if (letter >= 0) next = letter + 1
            strip(quad, letter)
        }
    }

    private fun strip(quad: Quad, letter: Int) = PdfTextStrip(quad, centered(quad, letter), directionOf(quad, letter))

    private fun boxes(low: Int, high: Int): List<Box> {
        val boxes = ArrayList<Box>()
        for (line in lineOf(low) until lineStarts.size - 1) {
            for (letter in max(low, lineStarts[line]) until min(high, lineStarts[line + 1])) {
                if (isNarrow(letter)) continue
                val box = boxes.lastOrNull()
                when {
                    box != null && joins(line, letter, box.ahead, LR_X, LL_X) && joins(line, letter, box.ahead, UR_X, UL_X) -> box.ahead = letter
                    box != null && joins(line, letter, box.behind, LL_X, LR_X) && joins(line, letter, box.behind, UL_X, UR_X) -> box.behind = letter
                    else -> boxes += Box(letter, letter)
                }
            }
        }
        return boxes
    }

    private fun joins(line: Int, letter: Int, edge: Int, side: Int, near: Int): Boolean {
        val x = corners[edge * STRIDE + side]
        val y = corners[edge * STRIDE + side + Y]
        val offset = letter * STRIDE
        val nearX = corners[offset + near] - x
        val nearY = corners[offset + near + Y] - y
        val across = abs(directions[line * 2] * nearY - directions[line * 2 + 1] * nearX)
        val gap = abs(along(line, nearX, nearY))
        val far = abs(along(line, corners[offset + side] - x, corners[offset + side + Y] - y))
        return across < JOIN_ACROSS * sizes[letter] && gap < JOIN_GAP * sizes[letter] && gap < far
    }

    private fun isNarrow(letter: Int): Boolean {
        val offset = letter * STRIDE
        return abs(corners[offset + LL_X] - corners[offset + LR_X]) < NARROW && abs(corners[offset + LL_Y] - corners[offset + LR_Y]) < NARROW
    }

    private fun quad(box: Box): Quad {
        val behind = box.behind * STRIDE
        val ahead = box.ahead * STRIDE
        return Quad(
            corners[behind + UL_X], corners[behind + UL_Y], corners[ahead + UR_X], corners[ahead + UR_Y],
            corners[behind + LL_X], corners[behind + LL_Y], corners[ahead + LR_X], corners[ahead + LR_Y]
        )
    }

    private fun isBackwards(box: Box): Boolean = box.ahead <= box.behind && (rightToLeft[box.behind] || rightToLeft[box.ahead])

    private fun centered(quad: Quad, letter: Int): Quad {
        val upX = quad.ul_x - quad.ll_x
        val upY = quad.ul_y - quad.ll_y
        val height = hypot(upX, upY)
        val known = letter >= 0 && height > 0f && !verticals[lineOf(letter)] && !baselines[letter].isNaN() && sizes[letter] > 0f
        if (!known) return quad
        val size = sizes[letter]
        val tall = tall(letter, height)
        val low = baselines[letter] + LETTER_MIDDLE * size - tall / 2
        val high = low + tall
        val unitX = upX / height
        val unitY = upY / height
        return Quad(
            quad.ll_x + unitX * high, quad.ll_y + unitY * high,
            quad.lr_x + unitX * high, quad.lr_y + unitY * high,
            quad.ll_x + unitX * low, quad.ll_y + unitY * low,
            quad.lr_x + unitX * low, quad.lr_y + unitY * low
        )
    }

    private fun directionOf(quad: Quad, letter: Int): LineDirection {
        if (letter >= 0) {
            val line = lineOf(letter)
            return LineDirection.of(directions[line * 2], directions[line * 2 + 1])
        }
        val aheadX = quad.ur_x + quad.lr_x - quad.ul_x - quad.ll_x
        val aheadY = quad.ur_y + quad.lr_y - quad.ul_y - quad.ll_y
        return if (aheadX != 0f || aheadY != 0f) LineDirection.of(aheadX, aheadY) else LineDirection.of(quad.ll_y - quad.ul_y, quad.ul_x - quad.ll_x)
    }

    private fun lineHeight(letter: Int): Float {
        val offset = letter * STRIDE
        return tall(letter, hypot(corners[offset + UL_X] - corners[offset + LL_X], corners[offset + UL_Y] - corners[offset + LL_Y]))
    }

    private fun tall(letter: Int, height: Float): Float = if (height < sizes[letter] * THIN_BOX) sizes[letter] * STANDARD_BOX else height

    private fun letterInside(quad: Quad): Int {
        val left = minOf(quad.ul_x, quad.ur_x, quad.ll_x, quad.lr_x)
        val right = maxOf(quad.ul_x, quad.ur_x, quad.ll_x, quad.lr_x)
        val top = minOf(quad.ul_y, quad.ur_y, quad.ll_y, quad.lr_y)
        val bottom = maxOf(quad.ul_y, quad.ur_y, quad.ll_y, quad.lr_y)
        for (letter in codes.indices) {
            if (codes[letter] == SPACE) continue
            val x = centre(letter, X)
            val y = centre(letter, Y)
            if (x in left..right && y in top..bottom) return letter
        }
        return -1
    }

    private fun firstLetter(quad: Quad, from: Int): Int {
        for (step in codes.indices) {
            val letter = (from + step) % codes.size
            val offset = letter * STRIDE
            if (corners[offset + UL_X] == quad.ul_x && corners[offset + UL_Y] == quad.ul_y &&
                corners[offset + LL_X] == quad.ll_x && corners[offset + LL_Y] == quad.ll_y
            ) {
                return letter
            }
        }
        return -1
    }

    private fun wordStart(letter: Int): Int {
        val lineStart = lineStarts[lineOf(letter)]
        var start = letter
        while (start > lineStart && !separates(start - 1, start)) start--
        return start
    }

    private fun wordEnd(letter: Int): Int {
        val lineEnd = lineStarts[lineOf(letter) + 1] - 1
        var end = letter
        while (end < lineEnd && !separates(end, end + 1)) end++
        return end
    }

    private fun separates(left: Int, right: Int): Boolean {
        if (codes[left] == SPACE || codes[right] == SPACE) return true
        val line = lineOf(left)
        val end = along(line, trailing(left, X), trailing(left, Y))
        val start = along(line, leading(right, X), leading(right, Y))
        val gap = if (rightToLeft[left] && rightToLeft[right]) end - start else start - end
        return gap > SPACE_GAP * sizes[right]
    }

    private fun closest(x: Float, y: Float): Int {
        var found = -1
        var bestAcross = Float.MAX_VALUE
        var bestBeside = Float.MAX_VALUE
        for (line in 0 until lineStarts.size - 1) {
            val fromStart = fromMiddle(line, lineStarts[line], UL_X, LL_X, x, y)
            val fromEnd = fromMiddle(line, lineStarts[line + 1] - 1, UR_X, LR_X, x, y)
            val across = abs(below(line, x, y))
            val beside = min(abs(fromStart), abs(fromEnd))
            val isOnLine = across <= halfSizes[line] && (fromStart > 0f) != (fromEnd > 0f)
            when {
                isOnLine -> {
                    bestAcross = 0f
                    bestBeside = 0f
                    found = line
                }
                across < halfSizes[line] -> if (beside <= bestBeside) {
                    bestAcross = 0f
                    bestBeside = beside
                    found = line
                }
                across <= bestAcross -> {
                    bestAcross = across
                    found = line
                }
            }
        }
        return if (found < 0) 0 else closestIn(found, x, y)
    }

    private fun closestIn(line: Int, x: Float, y: Float): Int {
        val below = below(line, x, y)
        if (below < -halfSizes[line]) return lineStarts[line]
        if (below > halfSizes[line]) return lineStarts[line + 1]
        var found = lineStarts[line]
        var best = Float.MAX_VALUE
        for (letter in lineStarts[line] until lineStarts[line + 1]) {
            val before = abs(along(line, x - leading(letter, X), y - leading(letter, Y)))
            val after = abs(along(line, x - trailing(letter, X), y - trailing(letter, Y)))
            if (before < best) {
                best = before
                found = letter
            }
            if (after < best) {
                best = after
                found = letter + 1
            }
        }
        return found
    }

    private fun fromMiddle(line: Int, letter: Int, upper: Int, lower: Int, x: Float, y: Float): Float =
        along(line, x - middle(letter, upper, lower), y - middle(letter, upper + Y, lower + Y))

    private fun below(line: Int, x: Float, y: Float): Float {
        val first = lineStarts[line]
        return directions[line * 2] * (y - middle(first, UL_Y, LL_Y)) - directions[line * 2 + 1] * (x - middle(first, UL_X, LL_X))
    }

    private fun middle(letter: Int, upper: Int, lower: Int): Float = (corners[letter * STRIDE + lower] + corners[letter * STRIDE + upper]) / 2

    private fun clearOfLaterLines(line: Int, midline: Point): Point {
        val half = halfSizes[line]
        val acrossX = -directions[line * 2 + 1]
        val acrossY = directions[line * 2]
        var shift = 0f
        var bestScore = -1f
        for (step in 0..CLEAR_STEPS) {
            val offset = half * CLEAR_SPAN * (2f * step / CLEAR_STEPS - 1f)
            val margin = marginToLaterLines(line, midline, midline.x + acrossX * offset, midline.y + acrossY * offset)
            if (margin < 0f) continue
            val score = min(margin, half * CLEAR_MARGIN) - CLEAR_PULL * abs(offset)
            if (score > bestScore) {
                bestScore = score
                shift = offset
            }
        }
        return if (shift == 0f) midline else Point(midline.x + acrossX * shift, midline.y + acrossY * shift)
    }

    private fun marginToLaterLines(line: Int, midline: Point, x: Float, y: Float): Float {
        var margin = Float.MAX_VALUE
        for (later in line + 1 until lineStarts.size - 1) {
            val first = lineStarts[later] * STRIDE
            val last = (lineStarts[later + 1] - 1) * STRIDE
            val startX = (corners[first + LL_X] + corners[first + UL_X]) / 2
            val startY = (corners[first + LL_Y] + corners[first + UL_Y]) / 2
            val endX = (corners[last + LR_X] + corners[last + UR_X]) / 2
            val endY = (corners[last + LR_Y] + corners[last + UR_Y]) / 2
            val dirX = directions[later * 2]
            val dirY = directions[later * 2 + 1]
            val fromStart = dirX * (midline.x - startX) + dirY * (midline.y - startY)
            val fromEnd = dirX * (midline.x - endX) + dirY * (midline.y - endY)
            if ((fromStart > 0f) == (fromEnd > 0f)) continue
            val off = abs(dirX * (y - startY) - dirY * (x - startX)) - halfSizes[later]
            if (off <= 0f) return -1f
            margin = min(margin, off)
        }
        return margin
    }

    private fun leading(letter: Int, axis: Int): Float =
        corners[letter * STRIDE + (if (rightToLeft[letter]) LR_X else LL_X) + axis]

    private fun trailing(letter: Int, axis: Int): Float =
        corners[letter * STRIDE + (if (rightToLeft[letter]) LL_X else LR_X) + axis]

    private fun along(line: Int, x: Float, y: Float): Float = directions[line * 2] * x + directions[line * 2 + 1] * y

    private fun onMidline(line: Int, x: Float, y: Float): Point {
        val first = lineStarts[line] * STRIDE
        val originX = (corners[first + LL_X] + corners[first + UL_X]) / 2
        val originY = (corners[first + LL_Y] + corners[first + UL_Y]) / 2
        val dirX = directions[line * 2]
        val dirY = directions[line * 2 + 1]
        val distance = dirX * (x - originX) + dirY * (y - originY)
        return Point(originX + dirX * distance, originY + dirY * distance)
    }

    private fun lineOf(letter: Int): Int {
        var low = 0
        var high = lineStarts.size - 2
        while (low < high) {
            val middle = (low + high + 1) ushr 1
            if (lineStarts[middle] <= letter) low = middle else high = middle - 1
        }
        return low
    }

    private fun boxDistance(letter: Int, x: Float, y: Float): Float {
        val offset = letter * STRIDE
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (corner in 0 until STRIDE step 2) {
            left = minOf(left, corners[offset + corner])
            right = maxOf(right, corners[offset + corner])
            top = minOf(top, corners[offset + corner + 1])
            bottom = maxOf(bottom, corners[offset + corner + 1])
        }
        return hypot(max(max(left - x, x - right), 0f), max(max(top - y, y - bottom), 0f))
    }

    private fun centreDistance(letter: Int, x: Float, y: Float): Float = hypot(centre(letter, X) - x, centre(letter, Y) - y)

    private fun centre(letter: Int, axis: Int): Float {
        val offset = letter * STRIDE + axis
        return (corners[offset + UL_X] + corners[offset + UR_X] + corners[offset + LL_X] + corners[offset + LR_X]) / POINTS
    }

    private class Box(var behind: Int, var ahead: Int)

    class Builder {
        private var codes = IntArray(INITIAL_LETTERS)
        private var corners = FloatArray(INITIAL_LETTERS * STRIDE)
        private var sizes = FloatArray(INITIAL_LETTERS)
        private var baselines = FloatArray(INITIAL_LETTERS)
        private var rightToLeft = BooleanArray(INITIAL_LETTERS)
        private var count = 0
        private var lineStarts = IntArray(INITIAL_LINES)
        private var directions = FloatArray(INITIAL_LINES * 2)
        private var halfSizes = FloatArray(INITIAL_LINES)
        private var verticals = BooleanArray(INITIAL_LINES)
        private var lines = 0
        private var lineStart = 0
        private var dirX = 1f
        private var dirY = 0f
        private var vertical = false

        fun startLine(dirX: Float, dirY: Float, vertical: Boolean) {
            lineStart = count
            this.dirX = dirX
            this.dirY = dirY
            this.vertical = vertical
        }

        fun add(code: Int, quad: Quad, size: Float, rightToLeft: Boolean, origin: Point?) {
            if (count == codes.size) growLetters()
            codes[count] = code
            val offset = count * STRIDE
            corners[offset + UL_X] = quad.ul_x
            corners[offset + UL_Y] = quad.ul_y
            corners[offset + UR_X] = quad.ur_x
            corners[offset + UR_Y] = quad.ur_y
            corners[offset + LL_X] = quad.ll_x
            corners[offset + LL_Y] = quad.ll_y
            corners[offset + LR_X] = quad.lr_x
            corners[offset + LR_Y] = quad.lr_y
            sizes[count] = size
            val upX = quad.ul_x - quad.ll_x
            val upY = quad.ul_y - quad.ll_y
            val height = hypot(upX, upY)
            baselines[count] = if (origin == null || height <= 0f) {
                Float.NaN
            } else {
                ((origin.x - quad.ll_x) * upX + (origin.y - quad.ll_y) * upY) / height
            }
            this.rightToLeft[count] = rightToLeft
            count++
        }

        fun endLine() {
            if (count == lineStart) return
            if (lines + 1 >= lineStarts.size) {
                lineStarts = lineStarts.copyOf(lineStarts.size * 2)
                directions = directions.copyOf(directions.size * 2)
                halfSizes = halfSizes.copyOf(halfSizes.size * 2)
                verticals = verticals.copyOf(verticals.size * 2)
            }
            lineStarts[lines] = lineStart
            directions[lines * 2] = dirX
            directions[lines * 2 + 1] = dirY
            var largest = 0f
            for (letter in lineStart until count) largest = max(largest, sizes[letter])
            halfSizes[lines] = largest / 2
            verticals[lines] = vertical
            lines++
        }

        fun build(): PdfTextLetters {
            val starts = lineStarts.copyOf(lines + 1)
            starts[lines] = count
            return PdfTextLetters(
                codes.copyOf(count),
                corners.copyOf(count * STRIDE),
                sizes.copyOf(count),
                baselines.copyOf(count),
                rightToLeft.copyOf(count),
                starts,
                directions.copyOf(lines * 2),
                halfSizes.copyOf(lines),
                verticals.copyOf(lines)
            )
        }

        private fun growLetters() {
            val capacity = codes.size * 2
            codes = codes.copyOf(capacity)
            corners = corners.copyOf(capacity * STRIDE)
            sizes = sizes.copyOf(capacity)
            baselines = baselines.copyOf(capacity)
            rightToLeft = rightToLeft.copyOf(capacity)
        }
    }

    internal companion object {
        const val STRIDE = 8
        const val POINTS = 4
        const val UL_X = 0
        const val UL_Y = 1
        const val UR_X = 2
        const val UR_Y = 3
        const val LL_X = 4
        const val LL_Y = 5
        const val LR_X = 6
        const val LR_Y = 7
        const val X = 0
        const val Y = 1
        const val SPACE = 0x20
        const val FIRST_PRINTABLE = 0x20
        const val REPLACEMENT = 0xFFFD
        const val SPACE_GAP = 0.15f
        const val CLEAR_STEPS = 40
        const val CLEAR_SPAN = 0.9f
        const val CLEAR_MARGIN = 0.25f
        const val CLEAR_PULL = 0.001f
        const val ESTIMATED_LIFT = 0.2f
        const val LETTER_MIDDLE = 0.27f
        const val THIN_BOX = 0.5f
        const val STANDARD_BOX = 1.17f
        const val ESTIMATED_SIZE = 0.8f
        const val JOIN_ACROSS = 0.1f
        const val JOIN_GAP = 0.5f
        const val NARROW = 0.1f
        const val INITIAL_LETTERS = 256
        const val INITIAL_LINES = 32
        val PUNCTUATION = setOf(
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt()
        )
        val KEPT_SIGNS = setOf('%'.code, '‰'.code, '‱'.code, '٪'.code, '﹪'.code, '％'.code)

        fun trimmed(code: Int): Boolean = code !in KEPT_SIGNS && Character.getType(code) in PUNCTUATION
    }
}
