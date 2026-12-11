package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerProgressTest {
    @Test
    fun anEmptyBarIsTrackOnly() = assertSegments(linearProgressSegments(1000f, GAP, 0f), track(0f, 1000f))

    @Test
    fun aBarSplitsIntoIndicatorGapAndTrack() =
        assertSegments(linearProgressSegments(1000f, GAP, 0.25f), track(261f, 1000f), indicator(250f))

    @Test
    fun theGapGrowsInTheFirstPercentInFractionsOfAPixel() =
        assertSegments(linearProgressSegments(1000f, GAP, 0.00390625f), track(8.203125f, 1000f), indicator(3.90625f))

    @Test
    fun theSegmentEndsKeepTheirFractionsOfAPixel() =
        assertSegments(linearProgressSegments(999.5f, GAP, 0.5f), track(510.75f, 999.5f), indicator(499.75f))

    @Test
    fun aFullBarIsIndicatorOnly() = assertSegments(linearProgressSegments(1000f, GAP, 1f), indicator(1000f))

    @Test
    fun aHalfCircleLeavesTheGapOnBothEndsOfTheTrack() {
        val arcs = circularProgressArcs(0.5f, RADIUS, CORNER, GAP)
        assertArc(arcs[0], indicator = false, start = 190.1653f, sweep = 159.6694f)
        assertArc(arcs[1], indicator = true, start = 0f, sweep = 180f)
    }

    @Test
    fun anEmptyCircleIsAClosedTrackRing() {
        val arcs = circularProgressArcs(0f, RADIUS, CORNER, GAP)
        assertEquals(1, arcs.size)
        assertArc(arcs.single(), indicator = false, start = -3.6965f, sweep = 367.3931f)
    }

    @Test
    fun aFullCircleIsAClosedIndicatorRing() {
        val arcs = circularProgressArcs(1f, RADIUS, CORNER, GAP)
        assertEquals(1, arcs.size)
        assertArc(arcs.single(), indicator = true, start = 0f, sweep = 367.3931f)
    }

    @Test
    fun theCircleGapGrowsInFractionsOfAPixelToo() {
        val arcs = circularProgressArcs(0.005f, RADIUS, CORNER, GAP)
        assertArc(arcs[0], indicator = false, start = 5.0344f, sweep = 351.7311f)
        assertArc(arcs[1], indicator = true, start = 0f, sweep = 1.8f)
    }

    @Test
    fun anArcWithoutLengthIsNotDrawn() = assertNull(circularProgressArc(0.3f, 0.3f, 0f, 0f, RADIUS, CORNER, indicator = true))

    @Test
    fun theIndeterminateCircleStartsAsATwentyDegreeTailAtTheTop() {
        val (start, end) = circularIndeterminateEnds(0f)
        assertEquals(-20f / 360f, start, DELTA)
        assertEquals(0f, end, DELTA)
        val arc = circularProgressArc(start, end, 0f, 0f, RADIUS, CORNER, indicator = true)!!
        assertArc(arc, indicator = true, start = 340f, sweep = 20f)
    }

    @Test
    fun theIndeterminateCircleExpandsThenCollapsesWhileItTurns() {
        val (expandedStart, expandedEnd) = circularIndeterminateEnds(667f)
        assertEquals(167.7481f / 360f, expandedStart, DELTA)
        assertEquals(437.7481f / 360f, expandedEnd, DELTA)
        val (collapsedStart, collapsedEnd) = circularIndeterminateEnds(1334f)
        assertEquals(605.4963f / 360f, collapsedStart, DELTA)
        assertEquals(625.4963f / 360f, collapsedEnd, DELTA)
    }

    @Test
    fun theIndeterminateCircleEndsItsCycleWhereItStarted() {
        val (start, end) = circularIndeterminateEnds(5400f)
        assertEquals(2500f / 360f, start, DELTA)
        assertEquals(7f, end, DELTA)
    }

    private fun assertSegments(segments: List<ProgressSegment>, vararg expected: ProgressSegment) {
        assertEquals(expected.map { it.indicator }, segments.map { it.indicator })
        expected.zip(segments).forEach { (wanted, segment) ->
            assertEquals(wanted.start, segment.start, DELTA)
            assertEquals(wanted.end, segment.end, DELTA)
        }
    }

    private fun track(start: Float, end: Float) = ProgressSegment(start, end, indicator = false)

    private fun indicator(end: Float) = ProgressSegment(0f, end, indicator = true)

    private fun assertArc(arc: ProgressArc, indicator: Boolean, start: Float, sweep: Float) {
        assertEquals(indicator, arc.indicator)
        assertEquals(start, arc.start, ANGLE_DELTA)
        assertEquals(sweep, arc.sweep, ANGLE_DELTA)
    }

    private companion object {
        const val RADIUS = 62f
        const val CORNER = 4f
        const val GAP = 11f
        const val DELTA = 0.0001f
        const val ANGLE_DELTA = 0.001f
    }
}
