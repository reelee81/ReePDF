package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerSignaturePlacementTest {
    private val signature = ViewerSignature(2.5f, listOf(floatArrayOf(0f, 0f, 1f, 0.4f)))

    @Test
    fun aPlacedSignatureIsSixtyMillimetersWideAroundTheTapWithItsWidth() {
        val mark = ViewerSignaturePlacement.place(signature, 0x3D5FEC, 2, ViewerTextPoint(300f, 400f), 595f, 842f)

        val box = ViewerSignaturePlacement.box(mark.path, mark.width)
        assertEquals(2, mark.page)
        assertEquals(ViewerMarkKind.SIGNATURE, mark.kind)
        assertEquals(2.5f, mark.width, 0f)
        assertEquals(ViewerSignature.PAD_WIDTH_ON_PAGE + 2.5f, box[2] - box[0], 0.01f)
        assertEquals(300f, (box[0] + box[2]) / 2, 0.01f)
        assertEquals(400f, (box[1] + box[3]) / 2, 0.01f)
    }

    @Test
    fun aSignatureLargerThanThePageShrinksToFitAndStaysInside() {
        val mark = ViewerSignaturePlacement.place(signature, 0, 0, ViewerTextPoint(0f, 0f), 50f, 300f)

        val box = ViewerSignaturePlacement.box(mark.path, mark.width)
        assertArrayEquals(floatArrayOf(0f, 0f, 50f), floatArrayOf(box[0], box[1], box[2]), 0.01f)
        assertTrue(mark.width < 2.5f)
    }

    @Test
    fun movingStopsAtThePageEdges() {
        val mark = line()
        val box = ViewerSignaturePlacement.box(mark.path, mark.width)

        val moved = ViewerSignaturePlacement.moved(mark, box, 500f, -500f, 100f, 100f)

        assertArrayEquals(floatArrayOf(79f, 1f, 99f, 11f), moved.path.points, 0.001f)
    }

    @Test
    fun theAreasTogetherCoverABoxOnlyWhereNoGapIsLeft() {
        val (left, right) = floatArrayOf(0f, 0f, 50f, 100f) to floatArrayOf(50f, 0f, 120f, 100f)
        val across = floatArrayOf(30f, 10f, 80f, 20f)

        assertTrue(ViewerSignaturePlacement.covers(listOf(left, right), across))
        assertFalse(ViewerSignaturePlacement.covers(listOf(left), across))
        assertFalse(ViewerSignaturePlacement.covers(listOf(left, floatArrayOf(51f, 0f, 120f, 100f)), across))
        assertFalse(ViewerSignaturePlacement.covers(listOf(left, floatArrayOf(50f, 15f, 120f, 100f)), across))
        assertTrue(ViewerSignaturePlacement.covers(listOf(left, floatArrayOf(50f, 0f, 120f, 15f), floatArrayOf(40f, 15f, 90f, 30f)), across))
        assertFalse(ViewerSignaturePlacement.covers(emptyList(), across))
    }

    @Test
    fun resizingKeepsTheProportionTheTopLeftCornerAndAMinimumSize() {
        val mark = line()
        val box = ViewerSignaturePlacement.box(mark.path, mark.width)

        val doubled = ViewerSignaturePlacement.resized(mark, box, ViewerTextPoint(9f + 44f, 9f + 24f), 100f, 100f)
        val tiny = ViewerSignaturePlacement.resized(mark, box, ViewerTextPoint(0f, 0f), 100f, 100f)
        val huge = ViewerSignaturePlacement.resized(mark, box, ViewerTextPoint(1000f, 1000f), 100f, 100f)

        assertArrayEquals(floatArrayOf(11f, 11f, 51f, 31f), doubled.path.points, 0.001f)
        assertEquals(4f, doubled.width, 0.001f)
        val tinyBox = ViewerSignaturePlacement.box(tiny.path, tiny.width)
        assertEquals(ViewerSignaturePlacement.MIN_SIDE, tinyBox[2] - tinyBox[0], 0.001f)
        val hugeBox = ViewerSignaturePlacement.box(huge.path, huge.width)
        assertEquals(100f, hugeBox[2], 0.001f)
        assertEquals(9f, hugeBox[0], 0.001f)
    }

    @Test
    fun theHandleIsTheBottomRightCornerAndInsideIsTheBox() {
        val box = floatArrayOf(10f, 10f, 50f, 30f)

        assertTrue(ViewerSignaturePlacement.onHandle(box, ViewerTextPoint(52f, 31f), 3f))
        assertFalse(ViewerSignaturePlacement.onHandle(box, ViewerTextPoint(10f, 10f), 3f))
        assertTrue(ViewerSignaturePlacement.inside(box, ViewerTextPoint(9f, 30f), 1f))
        assertFalse(ViewerSignaturePlacement.inside(box, ViewerTextPoint(8f, 30f), 1f))
    }

    private fun gripsAt(frame: FloatArray, stretches: Boolean, vararg points: Pair<Float, Float>): List<ViewerFrameGrip?> =
        points.map { (x, y) -> ViewerSignaturePlacement.gripAt(frame, ViewerTextPoint(x, y), 24f, 8f, stretches) }

    @Test
    fun everyOtherFrameHasOnlyItsCornerToResizeAndTheRestToMove() {
        val large = floatArrayOf(100f, 100f, 300f, 200f)

        assertEquals(
            listOf(ViewerFrameGrip.CORNER, ViewerFrameGrip.CORNER, ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE, null, null),
            gripsAt(large, false, 300f to 200f, 280f to 190f, 300f to 100f, 100f to 200f, 92f to 92f, 91f to 150f, 310f to 100f)
        )
        assertEquals(
            listOf(ViewerFrameGrip.CORNER, ViewerFrameGrip.MOVE),
            gripsAt(floatArrayOf(0f, 0f, 24f, 24f), false, 12f to 12f, 2f to 2f)
        )
    }

    @Test
    fun aFrameThatStretchesHasAHandleAtThreeOfItsCornersAndMovesEverywhereElse() {
        val large = floatArrayOf(100f, 100f, 300f, 200f)

        assertEquals(
            listOf(ViewerFrameGrip.WIDTH, ViewerFrameGrip.WIDTH, ViewerFrameGrip.WIDTH, ViewerFrameGrip.WIDTH),
            gripsAt(large, true, 300f to 100f, 300f to 122f, 280f to 110f, 320f to 88f)
        )
        assertEquals(
            listOf(ViewerFrameGrip.HEIGHT, ViewerFrameGrip.HEIGHT, ViewerFrameGrip.HEIGHT, ViewerFrameGrip.HEIGHT),
            gripsAt(large, true, 100f to 200f, 122f to 200f, 110f to 180f, 88f to 220f)
        )
        assertEquals(listOf(ViewerFrameGrip.CORNER, ViewerFrameGrip.CORNER), gripsAt(large, true, 300f to 200f, 280f to 190f))
        assertEquals(
            listOf(ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE),
            gripsAt(large, true, 100f to 100f, 200f to 150f, 300f to 150f, 200f to 200f)
        )
        assertEquals(listOf(null, null, null), gripsAt(large, true, 309f to 150f, 200f to 209f, 91f to 91f))
    }

    @Test
    fun theMiddleOfASmallFrameThatStretchesMovesAndEveryHandleIsTakenAtItsOwnCorner() {
        val small = floatArrayOf(0f, 0f, 24f, 24f)

        assertEquals(
            listOf(ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE, ViewerFrameGrip.MOVE),
            gripsAt(small, true, 12f to 12f, 17f to 17f, 2f to 2f, -6f to -6f)
        )
        assertEquals(
            listOf(ViewerFrameGrip.WIDTH, ViewerFrameGrip.HEIGHT, ViewerFrameGrip.CORNER, ViewerFrameGrip.CORNER),
            gripsAt(small, true, 24f to 4f, 4f to 24f, 24f to 24f, 19f to 23f)
        )
        assertEquals(listOf(ViewerFrameGrip.WIDTH, ViewerFrameGrip.HEIGHT), gripsAt(small, true, 16f to -10f, -10f to 16f))
        val flat = floatArrayOf(0f, 0f, 200f, 10f)
        assertEquals(
            listOf(ViewerFrameGrip.WIDTH, ViewerFrameGrip.CORNER, ViewerFrameGrip.HEIGHT, ViewerFrameGrip.MOVE),
            gripsAt(flat, true, 200f to 2f, 200f to 12f, 2f to 12f, 100f to 5f)
        )
    }

    private fun line() = ViewerMark(
        0, ViewerMarkKind.SIGNATURE, 0, 2f,
        ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(10f, 10f, 30f, 20f))
    )
}
