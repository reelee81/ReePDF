package hu.reelee81.reepdf.viewer

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class MainThumbnailFitTest {
    @Test
    fun anA4PageRenderedIntoTheSharedBoxIsDrawnOneToOneOnBothPhones() {
        assertFit(IntRect(IntOffset.Zero, POCO_A4), POCO_A4, mainThumbnailBox(Density(POCO_DENSITY)))
        assertFit(IntRect(IntOffset(1, 0), HONOR_A4), HONOR_A4, mainThumbnailBox(Density(HONOR_DENSITY)))
    }

    @Test
    fun aPageLeavingRoomIsCenteredOnWholePixels() {
        assertFit(IntRect(0, 19, 308, 417), IntSize(308, 398), POCO_BOX)
        assertFit(IntRect(19, 0, 289, 435), IntSize(270, 435), POCO_BOX)
    }

    @Test
    fun aSmallerImageIsScaledToARoundedSize() {
        assertFit(IntRect(0, 1, 308, 435), IntSize(154, 217), POCO_BOX)
        assertFit(IntRect(0, 0, 308, 435), IntSize(300, 424), POCO_BOX)
    }

    private fun assertFit(expected: IntRect, image: IntSize, box: IntSize) = assertEquals(expected, fittedThumbnail(image, box))

    private companion object {
        const val POCO_DENSITY = 2.75f
        const val HONOR_DENSITY = 2.55f
        val POCO_A4 = IntSize(308, 435)
        val HONOR_A4 = IntSize(284, 403)
        val POCO_BOX = IntSize(308, 435)
    }
}
