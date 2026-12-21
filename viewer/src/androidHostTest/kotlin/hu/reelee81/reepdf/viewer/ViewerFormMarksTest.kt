package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerFormMarksTest {
    private fun place(symbol: ViewerFormSymbol, width: Float = 1f, size: Float = 12f, at: ViewerTextPoint = ViewerTextPoint(50f, 50f)) =
        ViewerFormMarks.place(symbol, 0x202FB0, width, size, 3, at, 100f, 100f)

    private val centered = ViewerFormSymbol.entries - ViewerFormSymbol.SQUARE

    private fun rectangle(left: Float, top: Float, right: Float, bottom: Float) = ViewerMark(
        3, ViewerMarkKind.BOX_SQUARE, 0x202FB0, 0f,
        ViewerMarkPath(ViewerFormMarks.shape(ViewerFormSymbol.SQUARE).verbs, floatArrayOf(left, top, right, top, right, bottom, left, bottom))
    )

    private fun turned(mark: ViewerMark): ViewerMark {
        val points = mark.path.points
        val turned = FloatArray(points.size) { index -> if (index % 2 == 0) 100f - points[index + 1] else points[index - 1] }
        return ViewerMark(mark.page, mark.kind, mark.color, mark.width, ViewerMarkPath(mark.path.verbs, turned))
    }

    @Test
    fun everySymbolIsDrawnInsideItsUnitBoxTheDotIsAClosedCircleOfHalfTheBoxAndTheSquareIsTheBoxItself() {
        for (symbol in centered) {
            val points = ViewerFormMarks.shape(symbol).points
            assertTrue(symbol.name, points.all { it in 0.1f..0.9f })
        }
        assertEquals(
            listOf(ViewerMarkPath.MOVE, ViewerMarkPath.CUBIC, ViewerMarkPath.MOVE, ViewerMarkPath.CUBIC),
            ViewerFormMarks.shape(ViewerFormSymbol.X).verbs.toList()
        )
        val dot = ViewerFormMarks.shape(ViewerFormSymbol.DOT)
        assertEquals(ViewerMarkPath.CLOSE, dot.verbs.last())
        val box = ViewerSignaturePlacement.box(dot, 0f)
        assertArrayEquals(floatArrayOf(0.25f, 0.25f, 0.75f, 0.75f), box, 0.0001f)
        val square = ViewerFormMarks.shape(ViewerFormSymbol.SQUARE)
        assertEquals(
            listOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.CLOSE),
            square.verbs.toList()
        )
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f), square.points, 0f)
        assertEquals(
            listOf(ViewerMarkKind.BOX_X, ViewerMarkKind.BOX_CHECK, ViewerMarkKind.BOX_DASH, ViewerMarkKind.BOX_DOT, ViewerMarkKind.BOX_SQUARE),
            ViewerFormSymbol.entries.map { it.kind }
        )
    }

    @Test
    fun everySymbolHasItsWeightInTheMiddleAndStaysInsideTheOldMargins() {
        for (symbol in centered) {
            val path = ViewerFormMarks.shape(symbol)
            val p = path.points
            var length = 0.0
            var sumX = 0.0
            var sumY = 0.0
            var index = 0
            var lastX = 0f
            var lastY = 0f
            for (verb in path.verbs) {
                when (verb) {
                    ViewerMarkPath.MOVE -> {
                        lastX = p[index]
                        lastY = p[index + 1]
                    }
                    ViewerMarkPath.LINE, ViewerMarkPath.CUBIC -> {
                        val cubic = verb == ViewerMarkPath.CUBIC
                        val endX = if (cubic) p[index + 4] else p[index]
                        val endY = if (cubic) p[index + 5] else p[index + 1]
                        var x0 = lastX.toDouble()
                        var y0 = lastY.toDouble()
                        for (step in 1..2000) {
                            val s = step / 2000.0
                            val m = 1 - s
                            val x = if (cubic) m * m * m * lastX + 3 * m * m * s * p[index] + 3 * m * s * s * p[index + 2] + s * s * s * endX else lastX + (endX - lastX) * s
                            val y = if (cubic) m * m * m * lastY + 3 * m * m * s * p[index + 1] + 3 * m * s * s * p[index + 3] + s * s * s * endY else lastY + (endY - lastY) * s
                            val piece = hypot(x - x0, y - y0)
                            length += piece
                            sumX += piece * (x + x0) / 2
                            sumY += piece * (y + y0) / 2
                            x0 = x
                            y0 = y
                        }
                        lastX = endX
                        lastY = endY
                    }
                }
                index += ViewerMarkPath.pointsOf(verb)
            }
            assertEquals(symbol.name, 0.5, sumX / length, 0.001)
            assertEquals(symbol.name, 0.5, sumY / length, 0.001)
            assertTrue(symbol.name, p.all { it in 800f / 7200f..6400f / 7200f })
        }
    }

    @Test
    fun aMarkIsPlacedCenteredOnTheTapInsideThePageWithItsWidthMeantForTwelvePoints() {
        val mark = place(ViewerFormSymbol.CHECK, width = 2f)

        assertEquals(ViewerMarkKind.BOX_CHECK, mark.kind)
        assertEquals(3, mark.page)
        assertEquals(0x202FB0, mark.color)
        assertEquals(2f, mark.width, 0.0001f)
        assertArrayEquals(floatArrayOf(44f, 44f, 56f, 56f), ViewerFormMarks.box(mark), 0.001f)
        assertEquals(4f, place(ViewerFormSymbol.CHECK, width = 2f, size = 24f).width, 0.0001f)
        assertArrayEquals(floatArrayOf(0f, 0f, 12f, 12f), ViewerFormMarks.box(place(ViewerFormSymbol.X, at = ViewerTextPoint(2f, 3f))), 0.001f)
        assertArrayEquals(floatArrayOf(88f, 88f, 100f, 100f), ViewerFormMarks.box(place(ViewerFormSymbol.X, at = ViewerTextPoint(99f, 98f))), 0.001f)
        val tooBig = ViewerFormMarks.place(ViewerFormSymbol.DASH, 0, 1f, 500f, 0, ViewerTextPoint(10f, 10f), 100f, 60f)
        assertArrayEquals(floatArrayOf(0f, 0f, 60f, 60f), ViewerFormMarks.box(tooBig), 0.001f)
    }

    @Test
    fun theDotIsAFillWithoutAStrokeWidth() {
        val dot = place(ViewerFormSymbol.DOT, width = 5f)

        assertEquals(ViewerMarkKind.BOX_DOT, dot.kind)
        assertTrue(dot.kind.fills)
        assertEquals(0f, dot.width, 0f)
        assertArrayEquals(floatArrayOf(47f, 47f, 53f, 53f), ViewerSignaturePlacement.box(dot.path, 0f), 0.001f)
        assertArrayEquals(floatArrayOf(44f, 44f, 56f, 56f), ViewerFormMarks.box(dot), 0.001f)
    }

    @Test
    fun theSizeTheWidthAndATurnAreReadBackFromTheMarkSoAnotherSymbolTakesItsPlaceAsItIs() {
        val mark = turned(place(ViewerFormSymbol.X, width = 3f))

        assertEquals(12f, ViewerFormMarks.size(mark), 0.001f)
        assertEquals(3f, ViewerFormMarks.width(mark), 0.001f)
        assertArrayEquals(floatArrayOf(44f, 44f, 56f, 56f), ViewerFormMarks.placement(mark).square(), 0.001f)
        val check = ViewerFormMarks.restyled(mark, ViewerFormSymbol.CHECK, 0xDD0000, 3f)
        val expected = turned(place(ViewerFormSymbol.CHECK, width = 3f))
        assertEquals(ViewerMarkKind.BOX_CHECK, check.kind)
        assertEquals(0xDD0000, check.color)
        assertEquals(3f, check.width, 0.001f)
        assertArrayEquals(expected.path.points, check.path.points, 0.001f)
    }

    @Test
    fun resizingKeepsTheTopLeftCornerAndTheProportionsAndStopsAtFourPointsAndThePageEdge() {
        val mark = place(ViewerFormSymbol.X, width = 1f)
        val box = ViewerFormMarks.box(mark)

        val doubled = ViewerFormMarks.resized(mark, box, ViewerTextPoint(68f, 68f), 100f, 100f)
        assertArrayEquals(floatArrayOf(44f, 44f, 68f, 68f), ViewerFormMarks.box(doubled), 0.001f)
        assertEquals(2f, doubled.width, 0.0001f)
        assertEquals(1f, ViewerFormMarks.width(doubled), 0.0001f)
        val smallest = ViewerFormMarks.resized(mark, box, ViewerTextPoint(44.5f, 44.5f), 100f, 100f)
        assertEquals(4f, ViewerFormMarks.size(smallest), 0.001f)
        val largest = ViewerFormMarks.resized(mark, box, ViewerTextPoint(1000f, 1000f), 100f, 100f)
        assertArrayEquals(floatArrayOf(44f, 44f, 100f, 100f), ViewerFormMarks.box(largest), 0.001f)
    }

    private fun body(mark: ViewerMark) = ViewerFramedMark(mark, emptySet()).body

    @Test
    fun aSmallMarkGrownToTheLargestAtOnceEndsAtThePageEdge() {
        for (symbol in ViewerFormSymbol.entries) for (place in 0..19) {
            val at = ViewerTextPoint(100f + place * 71.37f, 100f + place * 107.73f)
            val mark = ViewerFormMarks.place(symbol, 0x202FB0, 1f, 12f, 0, at, 1684f, 2384f)
            val grown = body(ViewerFormMarks.resized(mark, body(mark), ViewerTextPoint(1e6f, 1e6f), 1684f, 2384f))
            assertEquals("$symbol at $place", 0f, minOf(1684f - grown[2], 2384f - grown[3]), 0.002f)
        }
    }

    private fun assertSides(expected: List<Float>, actual: FloatArray) = assertArrayEquals(expected.toFloatArray(), actual, 0.001f)

    @Test
    fun aNewSquareIsAsTallAsTheXInsideTheSameFrameWhateverTheLineWidthIs() {
        val square = place(ViewerFormSymbol.SQUARE, width = 2.5f)

        assertEquals(ViewerMarkKind.BOX_SQUARE, square.kind)
        assertTrue(square.kind.fills && square.kind.formMark && square.kind.stretches)
        assertEquals(0f, square.width, 0f)
        assertArrayEquals(floatArrayOf(45f, 45f, 55f, 45f, 55f, 55f, 45f, 55f), square.path.points, 0.001f)
        assertSides(listOf(44f, 44f, 56f, 56f), ViewerFormMarks.box(square))
        assertSides(listOf(45f, 45f, 55f, 55f), body(square))
        assertEquals(12f, ViewerFormMarks.size(square), 0.001f)
        val x = place(ViewerFormSymbol.X)
        val ink = ViewerSignaturePlacement.box(x.path, x.width)
        assertEquals(ink[3] - ink[1], body(square)[3] - body(square)[1], 0.15f)
        assertSides(ViewerFormMarks.box(x).toList(), ViewerFormMarks.box(square))
        assertEquals(listOf(ViewerFormSymbol.SQUARE), ViewerFormSymbol.entries.filter { it.kind.stretches })
    }

    @Test
    fun theCornerKeepsTheShapeOfARectangleAndItsShorterSideNeverGetsSmallerThanTheSmallestDot() {
        val mark = rectangle(20f, 40f, 60f, 50f)
        fun resized(x: Float, y: Float) = ViewerFormMarks.resized(mark, body(mark), ViewerTextPoint(x, y), 100f, 100f)

        assertSides(listOf(20f, 40f, 100f, 60f), body(resized(100f, 60f)))
        assertSides(listOf(20f, 40f, 100f, 60f), body(resized(500f, 500f)))
        assertSides(listOf(19f, 39f, 101f, 61f), ViewerFormMarks.box(resized(500f, 500f)))
        assertSides(listOf(20f, 40f, 28f, 42f), body(resized(-500f, -500f)))
        assertSides(listOf(19f, 39f, 29f, 43f), ViewerFormMarks.box(resized(-500f, -500f)))
    }

    @Test
    fun theSmallestFrameIsFourPointsForEverySymbolTheSquareTooAndForOneTurnedFromAThinRectangle() {
        for (symbol in ViewerFormSymbol.entries) {
            val mark = place(symbol)
            val smallest = ViewerFormMarks.resized(mark, body(mark), ViewerTextPoint(0f, 0f), 100f, 100f)
            assertEquals(symbol.name, 4f, ViewerFormMarks.size(smallest), 0.001f)
        }
        val ink = ViewerFormMarks.resized(place(ViewerFormSymbol.DOT), ViewerFormMarks.box(place(ViewerFormSymbol.DOT)), ViewerTextPoint(0f, 0f), 100f, 100f)
            .let { ViewerSignaturePlacement.box(it.path, 0f) }
        assertEquals(ViewerFormMarks.MIN_SIDE, ink[2] - ink[0], 0.001f)
        val thin = rectangle(20f, 40f, 80f, 42f)
        for (symbol in centered) {
            val turned = ViewerFormMarks.restyled(thin, symbol, 0, 1f)
            assertArrayEquals(symbol.name, floatArrayOf(48f, 39f, 52f, 43f), ViewerFormMarks.placement(turned).square(), 0.001f)
        }
    }

    @Test
    fun aSideHandleMovesOnlyItsOwnSideBetweenTheSmallestSizeAndThePageEdge() {
        val mark = place(ViewerFormSymbol.SQUARE, at = ViewerTextPoint(33.37f, 61.13f))
        val box = body(mark)
        fun stretched(grip: ViewerFrameGrip, x: Float, y: Float) = ViewerFormMarks.stretched(mark, box, grip, ViewerTextPoint(x, y), 100f, 90f)

        val wide = stretched(ViewerFrameGrip.WIDTH, 80f, 5f)
        assertSides(listOf(box[0], box[1], 80f, box[3]), body(wide))
        assertSides(listOf(box[0] - 1, box[1] - 1, 81f, box[3] + 1), ViewerFormMarks.box(wide))
        for (index in 1 until mark.path.points.size step 2) assertEquals(mark.path.points[index], wide.path.points[index], 0f)
        assertSides(listOf(box[0], box[1], 100f, box[3]), body(stretched(ViewerFrameGrip.WIDTH, 900f, 900f)))
        assertSides(listOf(box[0], box[1], box[0] + 2f, box[3]), body(stretched(ViewerFrameGrip.WIDTH, -900f, 900f)))
        val tall = stretched(ViewerFrameGrip.HEIGHT, 5f, 80f)
        assertSides(listOf(box[0], box[1], box[2], 80f), body(tall))
        for (index in mark.path.points.indices step 2) assertEquals(mark.path.points[index], tall.path.points[index], 0f)
        assertSides(listOf(box[0], box[1], box[2], 90f), body(stretched(ViewerFrameGrip.HEIGHT, 900f, 900f)))
        assertSides(listOf(box[0], box[1], box[2], box[1] + 2f), body(stretched(ViewerFrameGrip.HEIGHT, 900f, -900f)))
        assertEquals(listOf(mark.page, mark.kind, mark.color, mark.width), listOf(wide.page, wide.kind, wide.color, wide.width))
    }

    @Test
    fun aRectangleSmallerThanTheSmallestSizeKeepsTheSideItsHandleDoesNotMove() {
        val flat = rectangle(10f, 10f, 50f, 11f)

        val wider = ViewerFormMarks.stretched(flat, body(flat), ViewerFrameGrip.WIDTH, ViewerTextPoint(70f, 11f), 100f, 100f)

        assertSides(listOf(10f, 10f, 70f, 11f), body(wider))
        assertSides(listOf(9.5f, 9.5f, 70.5f, 11.5f), ViewerFormMarks.box(wider))
    }

    @Test
    fun anotherSymbolSitsInTheMiddleOfARectangleAsLargeAsItsShorterSideAndTurnedWithIt() {
        val wide = rectangle(0f, 20f, 100f, 30f)
        val tall = rectangle(70f, 0f, 80f, 60f)

        for (symbol in centered) {
            val inWide = ViewerFormMarks.restyled(wide, symbol, 0xDD0000, 1f)
            assertEquals(symbol.kind, inWide.kind)
            assertArrayEquals(symbol.name, floatArrayOf(44f, 19f, 56f, 31f), ViewerFormMarks.placement(inWide).square(), 0.001f)
            assertArrayEquals(symbol.name, floatArrayOf(69f, 24f, 81f, 36f), ViewerFormMarks.placement(ViewerFormMarks.restyled(tall, symbol, 0, 1f)).square(), 0.001f)
        }
        val check = ViewerFormMarks.restyled(turned(wide), ViewerFormSymbol.CHECK, 0xDD0000, 1f)
        assertArrayEquals(turned(ViewerFormMarks.restyled(wide, ViewerFormSymbol.CHECK, 0xDD0000, 1f)).path.points, check.path.points, 0.001f)
        assertEquals(12f, ViewerFormMarks.size(wide), 0.001f)
    }

    @Test
    fun theSquareTakesTheFrameOfAnotherSymbolAndGivesTheSameFrameBackAtEverySize() {
        for (size in listOf(1.5f, 3f, 4f, 12f, 37.5f)) {
            val x = turned(place(ViewerFormSymbol.X, width = 2f, size = size))
            val square = ViewerFormMarks.restyled(x, ViewerFormSymbol.SQUARE, 0x202FB0, 2f)
            assertEquals(0f, square.width, 0f)
            assertEquals(size, ViewerFormMarks.size(square), 0.001f)
            assertSides(ViewerFormMarks.placement(x).square().toList(), ViewerFormMarks.box(square))
            assertEquals(maxOf(size - 2f, size / 2f), body(square)[2] - body(square)[0], 0.001f)
            assertArrayEquals(x.path.points, ViewerFormMarks.restyled(square, ViewerFormSymbol.X, 0x202FB0, 2f).path.points, 0.001f)
        }
    }

    @Test
    fun aRectangleKeepsItsShapeWhenOnlyItsColorChanges() {
        val wide = rectangle(0f, 20f, 100f, 30f)
        val red = ViewerFormMarks.restyled(wide, ViewerFormSymbol.SQUARE, 0xDD0000, 2.5f)

        assertEquals(0xDD0000, red.color)
        assertSame(wide.path, red.path)
        assertEquals(0f, red.width, 0f)
    }

    @Test
    fun aRectangleWithoutAnAreaIsBoxedByItsLongerSide() {
        assertArrayEquals(floatArrayOf(10f, 0f, 30f, 20f), ViewerFormMarks.placement(rectangle(10f, 10f, 30f, 10f)).square(), 0.001f)
        assertEquals(0f, ViewerFormMarks.size(rectangle(10f, 10f, 10f, 10f)), 0f)
    }

    @Test
    fun theBoxCoversTheInkOfAThickMark() {
        val thick = place(ViewerFormSymbol.DASH, width = 10f)

        val box = ViewerFormMarks.box(thick)

        assertArrayEquals(floatArrayOf(44f, 44f, 56f, 56f), ViewerFormMarks.placement(thick).square(), 0.001f)
        assertEquals(44f + 800f / 7200f * 12f - 5f, box[0], 0.001f)
        assertEquals(44f, box[1], 0.001f)
        assertEquals(56f + 5f - 800f / 7200f * 12f, box[2], 0.001f)
    }

    @Test
    fun everyLineIconIsTwentyUnitsOnItsLongerSideTwoUnitsWideTheDotIsHalfTheDrawingAndTheSquareEighteenUnits() {
        for (symbol in ViewerFormSymbol.entries) {
            val icon = ViewerFormIcons.of(symbol)
            val path = icon.root[0] as VectorPath

            assertEquals(24f, icon.viewportWidth, 0f)
            assertEquals(24f, icon.viewportHeight, 0f)
            assertEquals(ViewerFormIcons.nodes(symbol), path.pathData)
            if (symbol.kind.fills) {
                assertNotNull(path.fill)
                assertNull(path.stroke)
            } else {
                assertNull(path.fill)
                assertNotNull(path.stroke)
                assertEquals(2f, path.strokeLineWidth, 0f)
                assertEquals(StrokeCap.Round, path.strokeLineCap)
                assertEquals(StrokeJoin.Round, path.strokeLineJoin)
            }
        }
        for (symbol in ViewerFormSymbol.entries.filter { !it.kind.fills }) {
            val ink = iconInk(symbol)
            val width = ink.maxOf { it[0] } - ink.minOf { it[0] } + 2f
            val height = ink.maxOf { it[1] } - ink.minOf { it[1] } + 2f
            assertEquals(symbol.name, 20f, maxOf(width, height), 0.001f)
            assertTrue(symbol.name, ink.all { abs(it[0] - 12f) + 1f <= 12f && abs(it[1] - 12f) + 1f <= 12f })
        }
        val dot = ViewerFormIcons.nodes(ViewerFormSymbol.DOT)
        assertEquals(PathNode.Close, dot.last())
        assertEquals(17f, (dot.first() as PathNode.MoveTo).x, 0.001f)
        assertEquals(12f, (dot.first() as PathNode.MoveTo).y, 0.001f)
        val square = ViewerFormIcons.nodes(ViewerFormSymbol.SQUARE)
        assertEquals(PathNode.Close, square.last())
        assertEquals(listOf(3f to 3f, 21f to 3f, 21f to 21f, 3f to 21f), iconInk(ViewerFormSymbol.SQUARE).map { it[0] to it[1] })
    }

    @Test
    fun everyIconSitsInTheMiddleOfItsRoundFrameWithItsFarthestEndsEquallyFarFromIt() {
        for (symbol in ViewerFormSymbol.entries) {
            val ink = iconInk(symbol)
            fun farthest(x: Float, y: Float) = ink.maxOf { hypot(it[0] - x, it[1] - y) }
            val middle = farthest(12f, 12f)
            for (step in 0 until 32) {
                val angle = step * PI / 16
                assertTrue(symbol.name, middle <= farthest(12f + 0.05f * cos(angle).toFloat(), 12f + 0.05f * sin(angle).toFloat()))
            }
        }
    }

    private fun iconInk(symbol: ViewerFormSymbol): List<FloatArray> {
        val ink = ArrayList<FloatArray>()
        var x = 0f
        var y = 0f
        for (node in ViewerFormIcons.nodes(symbol)) {
            when (node) {
                is PathNode.MoveTo -> {
                    x = node.x
                    y = node.y
                    ink += floatArrayOf(x, y)
                }
                is PathNode.LineTo -> {
                    x = node.x
                    y = node.y
                    ink += floatArrayOf(x, y)
                }
                is PathNode.CurveTo -> {
                    for (step in 1..200) {
                        val s = step / 200f
                        val m = 1 - s
                        ink += floatArrayOf(
                            m * m * m * x + 3 * m * m * s * node.x1 + 3 * m * s * s * node.x2 + s * s * s * node.x3,
                            m * m * m * y + 3 * m * m * s * node.y1 + 3 * m * s * s * node.y2 + s * s * s * node.y3
                        )
                    }
                    x = node.x3
                    y = node.y3
                }
                else -> Unit
            }
        }
        return ink
    }

    @Test
    fun aFormMarkOfAnUnknownShapeIsBoxedByItsBounds() {
        val odd = ViewerMark(0, ViewerMarkKind.BOX_X, 0, 1f, ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(10f, 10f, 30f, 20f)))

        assertArrayEquals(floatArrayOf(10f, 5f, 30f, 25f), ViewerFormMarks.placement(odd).square(), 0.001f)
        assertEquals(20f, ViewerFormMarks.size(odd), 0.001f)
    }
}
