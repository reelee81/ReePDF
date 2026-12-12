package hu.reelee81.reepdf.viewer

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerShadowTest {
    @Test
    fun theWholeBlurFitsInTheRoomAroundTheSurface() {
        for (shadow in listOf(ViewerShadow.SOFT, ViewerShadow.WIDE)) {
            val cut = listOf(1f, 2.55f, 2.75f, 4f).filter { scale ->
                val blur = BLUR_SIGMAS * (shadow.radius.value * scale * SIGMA_PER_RADIUS + 0.5f)
                val drop = shadow.offset.y.value * scale
                blur + drop > ViewerShadow.room(shadow, Density(scale)) + shadow.radius.value * scale
            }
            assertEquals("$shadow", emptyList<Float>(), cut)
        }
    }

    @Test
    fun theRoomIsInWholePixelsSoTheShadowStaysOnThePixelGrid() {
        val rooms = listOf(ViewerShadow.SOFT, ViewerShadow.WIDE).map { shadow -> listOf(1f, 2.55f, 2.75f).map { ViewerShadow.room(shadow, Density(it)) } }
        assertEquals(listOf(listOf(7f, 17f, 19f), listOf(18f, 46f, 50f)), rooms)
    }

    private companion object {
        const val BLUR_SIGMAS = 3f
        const val SIGMA_PER_RADIUS = 0.57735f
    }
}
