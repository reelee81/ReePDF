package hu.reelee81.reepdf

import android.content.pm.ActivityInfo
import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test

class OrientationLockTest {
    @Test
    fun aPortraitPhoneKeepsItsUprightAndUpsideDownSides() {
        assertLock(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Surface.ROTATION_0, 1080, 2400)
        assertLock(ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, Surface.ROTATION_180, 1080, 2400)
    }

    @Test
    fun aPortraitPhoneTurnedSidewaysKeepsItsSide() {
        assertLock(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Surface.ROTATION_90, 2400, 1080)
        assertLock(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, Surface.ROTATION_270, 2400, 1080)
    }

    @Test
    fun aLandscapeTabletKeepsItsSides() {
        assertLock(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Surface.ROTATION_0, 2560, 1600)
        assertLock(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, Surface.ROTATION_180, 2560, 1600)
    }

    @Test
    fun aLandscapeTabletTurnedUprightKeepsItsSide() {
        assertLock(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Surface.ROTATION_270, 1600, 2560)
        assertLock(ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, Surface.ROTATION_90, 1600, 2560)
    }

    @Test
    fun aSquareOrUnknownDisplayKeepsTheCurrentRotation() {
        for (rotation in listOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)) {
            assertLock(ActivityInfo.SCREEN_ORIENTATION_LOCKED, rotation, 2000, 2000)
            assertLock(ActivityInfo.SCREEN_ORIENTATION_LOCKED, rotation, 0, 0)
        }
    }

    private fun assertLock(expected: Int, rotation: Int, width: Int, height: Int) {
        assertEquals(expected, OrientationLock.fixed(rotation, width, height))
    }
}
