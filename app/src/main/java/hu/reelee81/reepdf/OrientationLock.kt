package hu.reelee81.reepdf

import android.content.pm.ActivityInfo
import android.view.Surface

object OrientationLock {

    fun fixed(rotation: Int, width: Int, height: Int): Int = when {
        width > height ->
            if (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_90) {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            }
        width < height ->
            if (rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_270) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            }
        else -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
    }
}
