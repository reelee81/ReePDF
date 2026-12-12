package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class MainErrorBubbleTest {
    @Test
    fun theBubbleIsTheTextPlusItsPaddingsInDp() {
        val poco = MainErrorBubbleGeometry(POCO)
        val honor = MainErrorBubbleGeometry(HONOR)
        assertSize(IntSize(662, 145), poco.size(560, 46))
        assertSize(IntSize(611, 134), honor.size(517, 42))
    }

    @Test
    fun theTextWrapsNarrowerWhenTheColumnIsNarrowerThanTheBubble() {
        val poco = MainErrorBubbleGeometry(POCO)
        val honor = MainErrorBubbleGeometry(HONOR)
        assertEquals(
            listOf(660, 657, 612, 436),
            listOf(poco.wrapWidth(992f), poco.wrapWidth(737f), honor.wrapWidth(1000f), honor.wrapWidth(510f))
        )
        val spot = MainErrorBubblePlacement.place(657, 46, ROWS_ICON, numberField(ROWS_ICON), 44f, 781f, 1536f, poco, POCO)
        assertEquals(listOf("44.0", "781.0"), listOf(spot.left + poco.boxLeft, spot.left + poco.boxRight(spot.width)).map(::rounded))
    }

    @Test
    fun theBubbleGoesBelowTheIconWhenItFits() {
        val spot = place(ROWS_ICON, bottomLimit = 1536f)
        assertSpot(listOf("33.0", "659.8", "false", "128.5", "662", "145"), spot)
    }

    @Test
    fun theBubbleGoesAboveWhenTheKeyboardIsTooClose() {
        val spot = place(ROWS_ICON, bottomLimit = 700f)
        assertSpot(listOf("33.0", "470.2", "true", "128.5", "662", "145"), spot)
    }

    @Test
    fun theBubbleShiftsInsideTheColumnAndTheArrowFollowsTheIcon() {
        val right = place(Rect(971f, 610f, 1026f, 665f), bottomLimit = 1536f)
        val narrow = place(ROWS_ICON, bottomLimit = 1536f, areaRight = 600f)
        val far = place(Rect(1000f, 610f, 1100f, 665f), bottomLimit = 1536f)
        assertEquals(
            listOf("385.0", "613.5", "33.0", "128.5", "385.0", "626.3"),
            listOf(right.left, right.arrowX, narrow.left, narrow.arrowX, far.left, far.arrowX).map(::rounded)
        )
    }

    @Test
    fun theArrowBaseStaysOffTheRoundedCorners() {
        val poco = MainErrorBubbleGeometry(POCO)
        val left = place(Rect(0f, 610f, 20f, 665f), bottomLimit = 1536f)
        val right = place(Rect(1000f, 610f, 1100f, 665f), bottomLimit = 1536f)
        assertEquals(
            listOf("11.0", "11.0", "11.0"),
            listOf(
                poco.corner,
                left.arrowX - poco.arrowHalf - poco.boxLeft,
                poco.boxRight(right.width) - right.arrowX - poco.arrowHalf
            ).map(::rounded)
        )
    }

    @Test
    fun theBubbleNeverCoversItsOwnField() {
        val poco = MainErrorBubbleGeometry(POCO)
        val framedIcon = Rect(645f, 647.5f, 700f, 702.5f)
        val framed = Rect(400f, 600f, 711f, 730f)
        val nameIcon = Rect(845f, 1039.875f, 900f, 1094.875f)
        val name = Rect(100f, 1000f, 911f, 1137.5f)
        val above = MainErrorBubblePlacement.place(560, 46, framedIcon, framed, 44f, 1036f, 800f, poco, POCO)
        val below = MainErrorBubblePlacement.place(560, 46, nameIcon, name, 44f, 1036f, 1536f, poco, POCO)
        assertEquals(
            listOf("true", "600.0", "616.8", "672.5", "false", "1137.5", "1120.7", "872.5"),
            listOf(
                above.above.toString(),
                rounded(above.top + poco.boxBottom(above = true, above.height)),
                rounded(above.top + poco.arrowTip(above = true, above.height)),
                rounded(above.left + above.arrowX),
                below.above.toString(),
                rounded(below.top + poco.boxTop(above = false)),
                rounded(below.top + poco.arrowTip(above = false, below.height)),
                rounded(below.left + below.arrowX)
            )
        )
    }

    @Test
    fun theShadowStaysInsideTheBubbleWindow() {
        for (scale in listOf(POCO, HONOR)) {
            val geometry = MainErrorBubbleGeometry(scale)
            val size = geometry.size(560, 46)
            val reach = BLUR_SIGMAS * (ERROR_BUBBLE_SHADOW.radius.value * scale * SIGMA_PER_RADIUS + 0.5f)
            val drop = ERROR_BUBBLE_SHADOW.offset.y.value * scale
            val needed = mapOf(
                "left" to (reach to geometry.boxLeft),
                "right" to (reach to size.width - geometry.boxRight(size.width)),
                "over the arrow" to (reach - drop to geometry.arrowTip(above = false, size.height)),
                "over the box" to (reach - drop to geometry.boxTop(above = true)),
                "under the box" to (reach + drop to size.height - geometry.boxBottom(above = false, size.height)),
                "under the arrow" to (reach + drop to size.height - geometry.arrowTip(above = true, size.height))
            )
            assertEquals("scale $scale", emptySet<String>(), needed.filterValues { (length, room) -> length > room }.keys)
        }
    }

    @Test
    fun aBubbleMovedWithoutATurnKeepsItsShadowImage() {
        val shapes = listOf(1536f, 1500f, 700f).map { place(ROWS_ICON, bottomLimit = it) }.map { MainErrorBubbleShape(it.above, it.arrowX) }
        assertEquals(2, shapes.toSet().size)
    }

    private fun place(icon: Rect, bottomLimit: Float, areaRight: Float = 1036f): MainErrorBubblePlacement.Spot =
        MainErrorBubblePlacement.place(560, 46, icon, numberField(icon), 44f, areaRight, bottomLimit, MainErrorBubbleGeometry(POCO), POCO)

    private fun numberField(icon: Rect): Rect = Rect(icon.right + 11f - 300f, icon.top - 26.125f, icon.right + 11f, icon.bottom + 28.875f)

    private fun assertSize(expected: IntSize, actual: IntSize) = assertEquals(expected, actual)

    private fun assertSpot(expected: List<String>, spot: MainErrorBubblePlacement.Spot) =
        assertEquals(
            expected,
            listOf(rounded(spot.left), rounded(spot.top), spot.above.toString(), rounded(spot.arrowX), spot.width.toString(), spot.height.toString())
        )

    private fun rounded(length: Float): String = "%.1f".format(Locale.ROOT, length)

    private companion object {
        const val POCO = 2.75f
        const val HONOR = 2.55f
        const val BLUR_SIGMAS = 3f
        const val SIGMA_PER_RADIUS = 0.57735f
        val ROWS_ICON = Rect(134f, 610f, 189f, 665f)
    }
}
