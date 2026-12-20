package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import hu.reelee81.reepdf.core.LineDirection
import hu.reelee81.reepdf.pdf.PdfTextLettersTest.Companion.box
import hu.reelee81.reepdf.pdf.PdfTextLettersTest.Companion.column
import hu.reelee81.reepdf.pdf.PdfTextLettersTest.Companion.page
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextStripTest {
    @Test
    fun onLevelLinesTheEndsAreTheSidesOfTheBoxesToTheLastBit() {
        val slanted = Quad(15.3f, 100.1f, 27.4f, 100.1f, 10.7f, 112.2f, 22.8f, 112.2f)
        val flat = box(10.7f, 100.1f, 12.1f, 0.6f)
        val upsideDown = Quad(10.7f, 112.2f, 22.8f, 112.2f, 10.7f, 100.1f, 22.8f, 100.1f)
        val hardlyTilted = Quad(10.7f, 100.1f, 22.8f, 100.11f, 10.7f, 112.2f, 22.8f, 112.21f)
        val last = box(77.7f, 133.3f, 41.9f, 14.6f)
        for ((index, first) in listOf(box(10.7f, 100.1f, 12.1f, 12.1f), slanted, flat, upsideDown, hardlyTilted).withIndex()) {
            for (backwards in listOf(false, true)) {
                val letters = page {
                    for (quad in listOf(first, last)) {
                        startLine(1f, if (index == 4) 0.0008f else 0f, false)
                        add('a'.code, quad, 12.3f, backwards, Point(quad.ll_x, quad.ll_y - 3.1f))
                        endLine()
                    }
                }

                val shown = letters.shown(0, 2, 3.3f, 7.7f)

                val boxes = shown.boxes
                val (left, top, right, bottom) = shown.rectangles.toList()
                val (lastLeft, lastTop, lastRight, lastBottom) = shown.rectangles.drop(4)
                assertEnd(if (backwards) boxes[2] else boxes[0], (boxes[1] + boxes[3]) / 2, if (backwards) right else left, bottom, bottom - top, shown.start)
                assertEnd(if (backwards) boxes[4] else boxes[6], (boxes[5] + boxes[7]) / 2, if (backwards) lastLeft else lastRight, lastBottom, lastBottom - lastTop, shown.end)
                assertSides(backwards, !backwards, shown)
                assertSame(LineDirection.RIGHT, shown.start?.along)
                assertNull(shown.quads)
            }
        }
    }

    @Test
    fun aTurnedLineHasItsEndsWhereTheTextBeginsAndEnds() {
        for ((turn, backwards) in TURNS.map { it to false } + TURNS.map { it to true }) {
            val shown = turn.line(backwards).shown(1, 3)
            val start = checkNotNull(shown.start)
            val end = checkNotNull(shown.end)
            val (first, last) = if (backwards) 28f to 16f else 16f to 28f

            assertAt(turn.place(first, 106f), start.point)
            assertAt(turn.place(last, 106f), end.point)
            assertAt(turn.place(first, 111.76f), start.corner)
            assertAt(turn.place(last, 111.76f), end.corner)
            assertSides(backwards, !backwards, shown)
            assertEquals(12f, start.height, TINY)
            assertEquals(12f, end.height, TINY)
            assertEquals(turn.degrees, (start.along.degrees + 360f) % 360f, 1e-3f)
            assertSame(start.along, end.along)
        }
    }

    @Test
    fun theEndsLeadBackToTheSameLettersInEveryDirection() {
        for ((turn, backwards) in TURNS.map { it to false } + TURNS.map { it to true }) {
            val letters = turn.line(backwards)
            val shown = letters.shown(1, 3)
            val start = checkNotNull(shown.start).point
            val end = checkNotNull(shown.end).point

            assertEquals("${turn.degrees}", 1, checkNotNull(letters.caret(start.x, start.y)).index)
            assertEquals("${turn.degrees}", 3, checkNotNull(letters.caret(end.x, end.y)).index)
        }
    }

    @Test
    fun overTwoLinesWrittenBackwardsTheTextBeginsOnTheRightAndEndsOnTheLeft() {
        val letters = page {
            row(0x5D0 to 28f, 0x5D1 to 22f, 0x5D2 to 16f, 0x5D3 to 10f)
            row(0x5D4 to 28f, 0x5D5 to 22f, 0x5D6 to 16f, top = 120f)
        }

        val shown = letters.shown(2, 6)
        val start = checkNotNull(shown.start).point
        val end = checkNotNull(shown.end).point

        assertAt(Point(22f, 106f), start)
        assertAt(Point(22f, 126f), end)
        assertSides(startIsAhead = true, endIsAhead = false, shown)
        assertEquals(listOf(2, 6), listOf(start, end).map { checkNotNull(letters.caret(it.x, it.y)).index })
    }

    @Test
    fun whereBothDirectionsMeetTheOrderOfTheLettersDecides() {
        val hebrewFirst = page { row(0x5D0 to 22f, 0x5D1 to 16f, 0x5D2 to 10f, 'a'.code to 28f, 'b'.code to 34f) }
        assertBetween(10f, 40f, startIsAhead = false, hebrewFirst.shown(0, 5))

        val digitLast = page { row(0x5D0 to 22f, 0x5D1 to 16f, '7'.code to 10f) }
        assertBetween(28f, 10f, startIsAhead = true, digitLast.shown(0, 3))

        val digitFirst = page { row('7'.code to 22f, 0x5D0 to 16f, 0x5D1 to 10f) }
        assertBetween(28f, 10f, startIsAhead = true, digitFirst.shown(0, 3))

        val hebrewLast = page { row('a'.code to 10f, 'b'.code to 16f, 0x5D0 to 36f, 0x5D1 to 30f) }
        val shown = hebrewLast.shown(0, 4)
        assertAt(Point(10f, 106f), checkNotNull(shown.start).point)
        assertAt(Point(30f, 106f), checkNotNull(shown.end).point)
        assertSides(startIsAhead = false, endIsAhead = false, shown)
    }

    @Test
    fun aBoxThatGoesOnFromTheLineBeforeKeepsItsWritingDirection() {
        val letters = page {
            row(0x5D0 to 22f)
            row(0x5D1 to 16f, 0x5D2 to 10f)
        }
        assertBetween(28f, 10f, startIsAhead = true, letters.shown(0, 3))
    }

    @Test
    fun theSpacesAfterALineWrittenBackwardsDoNotTurnItRound() {
        val letters = page {
            row(0x5D0 to 28f, 0x5D1 to 22f, ' '.code to 16f)
            row(' '.code to 10f)
            row(0x5D2 to 28f, 0x5D3 to 22f, top = 120f)
            row(' '.code to 16f, top = 120f)
        }
        assertBetween(34f, 10f, startIsAhead = true, letters.shown(0, 4))

        val shown = letters.shown(1, 7)
        assertAt(Point(28f, 106f), checkNotNull(shown.start).point)
        assertAt(Point(16f, 126f), checkNotNull(shown.end).point)
        assertSides(startIsAhead = true, endIsAhead = false, shown)
    }

    @Test
    fun theEndsCarryTheirOwnPlaceInTheText() {
        val letters = page { row('a'.code to 10f, 'b'.code to 16f) }

        val shown = letters.highlight(PdfTextAnchor(Point(13f, 104f), 0), PdfTextAnchor(Point(90f, 111f), 2), 3f, 4f)

        val ends = listOf(shown.start, shown.end).map { checkNotNull(it) }
        assertEquals(listOf(listOf(10f, 100f, 0f), listOf(87f, 107f, 2f)), ends.map { listOf(it.anchor.x, it.anchor.y, it.index.toFloat()) })
        assertEquals(listOf(7f, 19f), ends.map { it.point.x })
        assertSame(PdfTextHighlight.NONE, letters.highlight(PdfTextAnchor(Point(16f, 106f), 1), PdfTextAnchor(Point(16f, 106f), 1), 0f, 0f))
    }

    @Test
    fun lettersDrawnBackOverTheLineAreNotWrittenBackwards() {
        val letters = page { row('a'.code to 22f, 'b'.code to 16f, 'c'.code to 10f) }
        assertBetween(10f, 28f, startIsAhead = false, letters.shown(0, 3))
    }

    @Test
    fun onlyATiltedLineHasTurnedCornersBesideTheBoxAroundIt() {
        for (turn in TURNS) {
            val shown = turn.line().shown(1, 3)
            val corners = listOf(16f to 99.76f, 28f to 99.76f, 28f to 111.76f, 16f to 111.76f).map { (x, y) -> turn.place(x, y) }
            val around = floatArrayOf(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })

            assertArrayEquals(around, shown.rectangles, TINY)
            if (turn.degrees % 90f == 0f) {
                assertNull(shown.quads)
            } else {
                assertArrayEquals(corners.flatMap { listOf(it.x, it.y) }.toFloatArray(), shown.quads, TINY)
            }
        }
    }

    @Test
    fun besideATiltedLineEveryBoxHasItsCornersAndAllRunTheSameWay() {
        val quads = TURNS.map { it.word() } + Quad(300f, 112f, 312f, 112f, 300f, 100f, 312f, 100f) + Quad(340f, 100f, 328f, 100f, 340f, 112f, 328f, 112f)
        val letters = page {
            for (turn in TURNS) with(turn) { letters() }
            startLine(1f, 0f, false)
            add('u'.code, quads[TURNS.size], 12f, false, null)
            endLine()
            startLine(-1f, 0f, false)
            add('m'.code, quads[TURNS.size + 1], 12f, false, null)
            endLine()
        }

        val shown = letters.hits(arrayOf(quads.toTypedArray()), 4f, 6f)

        val corners = checkNotNull(shown.quads)
        assertEquals(quads.size * PdfTextStrip.QUAD_SIZE, corners.size)
        for (index in quads.indices) {
            val xs = (0 until 4).map { corners[index * 8 + it * 2] }
            val ys = (0 until 4).map { corners[index * 8 + it * 2 + 1] }
            val area = (0 until 4).sumOf { (xs[it] * ys[(it + 1) % 4] - xs[(it + 1) % 4] * ys[it]).toDouble() } / 2
            assertEquals(144.0, area, 0.1)
            val around = floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
            assertArrayEquals(shown.rectangles.copyOfRange(index * 4, index * 4 + 4), around, TINY)
        }
    }

    @Test
    fun anUprightColumnIsHeldAtItsLeftSide() {
        val letters = page { column("あいう") }

        val shown = letters.shown(0, 3)

        assertEnd(105f, 20f, 100f, 20f, 10f, shown.start)
        assertEnd(105f, 50f, 100f, 50f, 10f, shown.end)
        assertEquals(90f, shown.start!!.along.degrees, 0f)
        assertNull(shown.quads)
    }

    @Test
    fun aBoxWithoutItsLetterFollowsItsOwnSides() {
        val tilted = Quad(106f, 92f, 114f, 98f, 100f, 100f, 108f, 106f)
        val narrow = Quad(62f, 10f, 62f, 10f, 50f, 10f, 50f, 10f)

        val shown = page { }.hits(arrayOf(arrayOf(tilted, narrow)), 0f, 0f)

        assertArrayEquals(floatArrayOf(106f, 92f, 114f, 98f, 108f, 106f, 100f, 100f, 62f, 10f, 62f, 10f, 50f, 10f, 50f, 10f), shown.quads, TINY)
    }

    @Test
    fun everyHitKnowsItsBoxesAndTheTurnedCornersComeOnlyWithATiltedOne() {
        val level = TURNS.first()
        val tilted = TURNS.first { it.degrees == 30f }
        val letters = page {
            with(level) { letters() }
            with(tilted) { letters() }
        }

        val straight = letters.hits(arrayOf(arrayOf(level.word()), arrayOf(level.word())), 0f, 0f)
        val mixed = letters.hits(arrayOf(arrayOf(level.word(), tilted.word()), arrayOf(tilted.word())), 0f, 0f)

        assertNull(straight.quads)
        assertArrayEquals(intArrayOf(0, 1, 2), straight.starts)
        assertArrayEquals(intArrayOf(0, 2, 3), mixed.starts)
        assertEquals(3 * PdfTextStrip.QUAD_SIZE, mixed.quads?.size)
        val both = letters.hits(arrayOf(arrayOf(level.word(), tilted.word())), 0f, 0f)
        assertArrayEquals(both.rectangles, mixed.rectangles.copyOf(8), 0f)
        assertArrayEquals(both.quads, mixed.quads?.copyOf(16), 0f)
        assertEquals(0, letters.hits(emptyArray(), 0f, 0f).count)
    }

    private fun assertEnd(x: Float, y: Float, cornerX: Float, cornerY: Float, height: Float, end: PdfTextEnd?) =
        assertEquals(listOf(x, y, cornerX, cornerY, height), checkNotNull(end).run { listOf(point.x, point.y, corner.x, corner.y, this.height) })

    private fun assertSides(startIsAhead: Boolean, endIsAhead: Boolean, shown: PdfTextHighlight) =
        assertEquals(listOf(startIsAhead, endIsAhead), listOf(shown.start, shown.end).map { checkNotNull(it).isAhead })

    private fun assertBetween(first: Float, last: Float, startIsAhead: Boolean, shown: PdfTextHighlight) {
        assertAt(Point(first, 106f), checkNotNull(shown.start).point)
        assertAt(Point(last, 106f), checkNotNull(shown.end).point)
        assertSides(startIsAhead, !startIsAhead, shown)
    }

    private fun PdfTextLetters.shown(from: Int, until: Int, left: Float = 0f, top: Float = 0f): PdfTextHighlight =
        highlight(PdfTextAnchor(before(from), from), PdfTextAnchor(after(until - 1), until), left, top)

    private fun PdfTextLetters.Builder.row(vararg letters: Pair<Int, Float>, top: Float = 100f) {
        startLine(1f, 0f, false)
        for ((code, left) in letters) add(code, box(left, top, 6f, 12f), 12f, code >= 0x590, Point(left, top + 9f))
        endLine()
    }

    private fun assertAt(expected: Point, actual: PdfTextPoint) =
        assertTrue("${actual.x}, ${actual.y} instead of ${expected.x}, ${expected.y}", abs(expected.x - actual.x) <= TINY && abs(expected.y - actual.y) <= TINY)

    private class Turn(val degrees: Float) {
        private val x = if (degrees % 180f == 90f) 0.0 else cos(Math.toRadians(degrees.toDouble()))
        private val y = if (degrees % 180f == 0f) 0.0 else sin(Math.toRadians(degrees.toDouble()))

        fun place(px: Float, py: Float) = Point((300 + x * px - y * py).toFloat(), (400 + y * px + x * py).toFloat())

        fun word(): Quad = quad(16f, 12f)

        fun line(backwards: Boolean = false): PdfTextLetters = page { letters(backwards) }

        fun PdfTextLetters.Builder.letters(backwards: Boolean = false) {
            startLine(x.toFloat(), y.toFloat(), false)
            for ((index, char) in "word".withIndex()) {
                val left = if (backwards) 28f - index * 6f else 10f + index * 6f
                add(char.code, quad(left, 6f), 12f, backwards, place(left, 109f))
            }
            endLine()
        }

        private fun quad(left: Float, width: Float): Quad {
            val corners = listOf(left to 100f, left + width to 100f, left to 112f, left + width to 112f).map { (px, py) -> place(px, py) }
            return Quad(corners[0].x, corners[0].y, corners[1].x, corners[1].y, corners[2].x, corners[2].y, corners[3].x, corners[3].y)
        }
    }

    private companion object {
        const val TINY = 1e-3f
        val TURNS = listOf(0f, 30f, 90f, 135f, 180f, 270f, 300f).map(::Turn)
    }
}
