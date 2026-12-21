package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerStrokeTest {
    @Test
    fun aTapIsADotAndTwoPointsAreALine() {
        val tap = ViewerStrokeBuilder(1f).apply { add(5f, 6f) }.path()
        val line = ViewerStrokeBuilder(1f).apply {
            add(0f, 0f)
            add(10f, 0f)
        }.path()

        assertArrayEquals(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), tap.verbs)
        assertArrayEquals(floatArrayOf(5f, 6f, 5f, 6f), tap.points, 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, 10f, 0f), line.points, 0f)
    }

    @Test
    fun longerStrokesAreSmoothedThroughTheMidpoints() {
        val builder = ViewerStrokeBuilder(1f)
        listOf(0f to 0f, 10f to 0f, 10f to 10f, 20f to 10f).forEach { (x, y) -> builder.add(x, y) }

        val path = builder.path()

        assertArrayEquals(
            byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.CUBIC, ViewerMarkPath.CUBIC, ViewerMarkPath.LINE),
            path.verbs
        )
        val p = path.points
        assertArrayEquals(floatArrayOf(0f, 0f), p.copyOfRange(0, 2), 0f)
        assertArrayEquals(floatArrayOf(10f, 5f), p.copyOfRange(6, 8), 0.0001f)
        assertArrayEquals(floatArrayOf(15f, 10f), p.copyOfRange(12, 14), 0.0001f)
        assertArrayEquals(floatArrayOf(20f, 10f), p.copyOfRange(14, 16), 0f)
        assertArrayEquals(floatArrayOf(20f / 3f, 0f, 10f, 5f - 10f / 3f), p.copyOfRange(2, 6), 0.0001f)
    }

    @Test
    fun pointsCloserThanTheMinimumAreSkippedButTheLastOneIsKept() {
        val builder = ViewerStrokeBuilder(2f)

        assertTrue(builder.add(0f, 0f))
        assertFalse(builder.add(1f, 1f))
        assertTrue(builder.add(3f, 0f))
        builder.finish(3.5f, 0f)
        builder.finish(3.5f, 0f)

        assertEquals(3, builder.size)
        assertArrayEquals(floatArrayOf(3.5f, 0f), builder.path().points.copyOfRange(builder.path().points.size - 2, builder.path().points.size), 0f)
    }

    @Test
    fun aStrokeIsHitWithinHalfItsWidthAndTheTolerance() {
        val path = ViewerStrokeBuilder(0f).apply {
            add(0f, 0f)
            add(100f, 0f)
        }.path()

        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.PEN, path, 4f, 50f, 6.9f, 5f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.PEN, path, 4f, 50f, 7.1f, 5f))
        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.HIGHLIGHTER, path, 20f, 105f, 0f, 0f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.PEN, path, 4f, 120f, 0f, 5f))
    }

    @Test
    fun aCurveIsHitAlongItsBendAndADotAroundItsPoint() {
        val curve = ViewerMarkPath(
            byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.CUBIC),
            floatArrayOf(0f, 0f, 0f, 100f, 100f, 100f, 100f, 0f)
        )
        val dot = ViewerStrokeBuilder(1f).apply { add(10f, 10f) }.path()

        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.PEN, curve, 2f, 50f, 75f, 1f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.PEN, curve, 2f, 50f, 40f, 1f))
        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.PEN, dot, 4f, 12f, 12f, 1f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.PEN, dot, 4f, 16f, 16f, 1f))
    }

    @Test
    fun aTextHighlightIsHitInsideAndNearItsRectangles() {
        val path = ViewerMarkPath.quads(ViewerTextRectangles.corners(floatArrayOf(10f, 10f, 50f, 20f, 10f, 30f, 30f, 40f)))

        assertEquals(10, path.verbs.size)
        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.TEXT_HIGHLIGHT, path, 0f, 40f, 15f, 1f))
        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.TEXT_HIGHLIGHT, path, 0f, 20f, 41f, 2f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.TEXT_HIGHLIGHT, path, 0f, 40f, 35f, 2f))
    }

    @Test
    fun aTextLineIsHitOnItsThinBandAndNearIt() {
        val underline = ViewerTextLines.path(floatArrayOf(10f, 50f, 60f, 50f, 0f, -1f, 10f, 0f), ViewerMarkKind.UNDERLINE, false, ViewerTextLines.MARKS)
        val strikethrough = ViewerTextLines.path(floatArrayOf(10f, 50f, 60f, 50f, 0f, -1f, 10f, 0f), ViewerMarkKind.STRIKETHROUGH, false, ViewerTextLines.MARKS)

        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.UNDERLINE, underline, 0f, 30f, 51.5f, 0f))
        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.UNDERLINE, underline, 0f, 30f, 53f, 2f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.UNDERLINE, underline, 0f, 30f, 55f, 2f))
        assertTrue(ViewerMarkHit.hits(ViewerMarkKind.STRIKETHROUGH, strikethrough, 0f, 30f, 47.5f, 0f))
        assertFalse(ViewerMarkHit.hits(ViewerMarkKind.STRIKETHROUGH, strikethrough, 0f, 30f, 51f, 0f))
    }

    private fun assertSeen(expected: List<Float>?, kind: ViewerMarkKind, path: ViewerMarkPath, width: Float, vararg clip: Float) {
        val seen = ViewerMarkHit.seen(kind, path, width, clip)
        if (expected == null) assertNull(seen?.toList()?.toString(), seen) else assertArrayEquals(expected.toFloatArray(), seen, 0.05f)
    }

    private fun lines(vararg points: Float) =
        ViewerMarkPath(ByteArray(points.size / 2) { if (it == 0) ViewerMarkPath.MOVE else ViewerMarkPath.LINE }, points)

    @Test
    fun theSeenPartOfALineIsItsInkInsideTheCutWithItsRoundEnds() {
        val line = lines(0f, 50f, 100f, 50f)

        assertSeen(listOf(-2f, 48f, 102f, 52f), ViewerMarkKind.PEN, line, 4f, -10f, 0f, 200f, 100f)
        assertSeen(listOf(20f, 48f, 60f, 52f), ViewerMarkKind.PEN, line, 4f, 20f, 0f, 60f, 100f)
        assertSeen(listOf(95f, 48f, 101.732f, 49f), ViewerMarkKind.PEN, line, 4f, 95f, 0f, 200f, 49f)
        assertSeen(listOf(101f, 48.268f, 102f, 51.732f), ViewerMarkKind.PEN, line, 4f, 101f, 0f, 200f, 100f)
        assertSeen(null, ViewerMarkKind.PEN, line, 4f, 102.5f, 0f, 200f, 100f)
        assertSeen(null, ViewerMarkKind.PEN, line, 4f, 20f, 52.5f, 60f, 100f)
        assertSeen(listOf(11f, 8.268f, 12f, 11.732f), ViewerMarkKind.PEN, lines(10f, 10f, 10f, 10f), 4f, 11f, 0f, 20f, 20f)
    }

    @Test
    fun aSlantedLineThatPassesTheCornerOfTheCutIsSeenOnlyWhereItsInkReachesIn() {
        val slanted = lines(0f, 30f, 30f, 0f)

        assertSeen(null, ViewerMarkKind.PEN, slanted, 10f, 20f, 20f, 100f, 100f)
        assertSeen(listOf(17f, 17f, 20.071f, 20.071f), ViewerMarkKind.PEN, slanted, 10f, 17f, 17f, 100f, 100f)
        assertSeen(listOf(17f, 17f, 20.071f, 20.071f), ViewerMarkKind.PEN, lines(30f, 0f, 0f, 30f, -20f, 30f), 10f, 17f, 17f, 100f, 100f)
        val dotAndLine = ViewerMarkPath(
            byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE, ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(16.5f, 16.5f, 16.5f, 16.5f, 50f, 50f, 60f, 50f)
        )
        assertSeen(listOf(46f, 46f, 64f, 54f), ViewerMarkKind.PEN, dotAndLine, 8f, 20f, 20f, 100f, 100f)
    }

    @Test
    fun theSeenPartOfAFilledShapeIsItsOwnAreaNotItsBox() {
        val dot = ViewerFormMarks.place(ViewerFormSymbol.DOT, 0, 1f, 40f, 0, ViewerTextPoint(50f, 50f), 100f, 100f).path
        val words = ViewerMarkPath.quads(ViewerTextRectangles.corners(floatArrayOf(10f, 10f, 50f, 20f, 10f, 30f, 30f, 40f)))
        val bent = ViewerMarkPath(
            byteArrayOf(ViewerMarkPath.MOVE) + ByteArray(7) { ViewerMarkPath.LINE } + ViewerMarkPath.CLOSE,
            floatArrayOf(0f, 0f, 100f, 0f, 100f, 50f, 90f, 50f, 90f, 10f, 10f, 10f, 10f, 50f, 0f, 50f)
        )

        assertSeen(null, ViewerMarkKind.BOX_DOT, dot, 0f, 0f, 0f, 42f, 42f)
        assertSeen(listOf(42f, 42f, 44f, 44f), ViewerMarkKind.BOX_DOT, dot, 0f, 0f, 0f, 44f, 44f)
        assertSeen(listOf(45f, 45f, 55f, 55f), ViewerMarkKind.BOX_DOT, dot, 0f, 45f, 45f, 55f, 55f)
        assertSeen(listOf(40f, 15f, 50f, 20f), ViewerMarkKind.TEXT_HIGHLIGHT, words, 0f, 40f, 15f, 90f, 90f)
        assertSeen(null, ViewerMarkKind.TEXT_HIGHLIGHT, words, 0f, 35f, 25f, 90f, 90f)
        assertSeen(listOf(5f, 20f, 10f, 40f), ViewerMarkKind.UNDERLINE, bent, 0f, 5f, 20f, 60f, 40f)
        assertSeen(null, ViewerMarkKind.UNDERLINE, bent, 0f, 20f, 20f, 80f, 60f)
    }

    @Test
    fun aSweepReachesTheEndInStepsNoLongerThanAsked() {
        val points = ViewerMarkHit.sweep(0f, 0f, 10f, 0f, 3f)
        assertTrue(ViewerMarkHit.within(null, -500f, 900f, 0f))
        assertTrue(ViewerMarkHit.within(floatArrayOf(10f, 20f, 30f, 40f), 31.5f, 20f, 2f))
        assertFalse(ViewerMarkHit.within(floatArrayOf(10f, 20f, 30f, 40f), 32.5f, 20f, 2f))
        assertFalse(ViewerMarkHit.within(FloatArray(4) { Float.NaN }, 0f, 0f, 5f))

        assertEquals(4, points.size)
        assertEquals(10f to 0f, points.last())
        assertTrue(points.zipWithNext().all { (a, b) -> b.first - a.first <= 3f })
        assertSweep(listOf(0f to 0f), ViewerMarkHit.sweep(0f, 0f, 0f, 0f, 3f))
    }

    private fun assertSweep(expected: List<Pair<Float, Float>>, actual: List<Pair<Float, Float>>) = assertEquals(expected, actual)
}
