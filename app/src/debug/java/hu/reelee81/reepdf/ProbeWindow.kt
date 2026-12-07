package hu.reelee81.reepdf

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

object ProbeWindow {
    fun keys(screen: Activity): List<String> {
        val config = screen.resources.configuration
        val insets = ViewCompat.getRootWindowInsets(screen.window.decorView)
        return listOf(
            "night=${flag((config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)}",
            "orientation=${if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"}",
            "requested=${screen.requestedOrientation}",
            "widthDp=${config.screenWidthDp}",
            "heightDp=${config.screenHeightDp}",
            "sw=${config.smallestScreenWidthDp}",
            "bars=${insets?.getInsets(WindowInsetsCompat.Type.systemBars())?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "-"}"
        )
    }

    fun orient(screen: Activity, name: String?): String {
        val value = ORIENTATIONS[name] ?: return "error=orientation"
        if ((screen as? MainActivity)?.orientationLocked == true) return "error=locked"
        screen.requestedOrientation = value
        return "ok=1"
    }

    fun flag(value: Boolean): String = if (value) "1" else "0"

    fun rect(box: Rect): String = "${box.left},${box.top},${box.right},${box.bottom}"

    fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    private val ORIENTATIONS = mapOf(
        "portrait" to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
        "landscape" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
        "auto" to ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    )
}
