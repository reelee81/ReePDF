package hu.reelee81.reepdf

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

object ProbeWindow {
    private var late = 0

    fun onProcessChanged() {
        val screen = ProbeScreens.window ?: return
        if (windowNight(screen) != night(screen)) late++
    }

    fun keys(screen: Activity): List<String> {
        val config = screen.resources.configuration
        val insets = ViewCompat.getRootWindowInsets(screen.window.decorView)
        return listOf(
            "night=${flag(night(screen))}",
            "windowNight=${flag(windowNight(screen))}",
            "late=$late",
            "orientation=${if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"}",
            "requested=${screen.requestedOrientation}",
            "widthDp=${config.screenWidthDp}",
            "heightDp=${config.screenHeightDp}",
            "sw=${config.smallestScreenWidthDp}",
            "bars=${insets?.getInsets(WindowInsetsCompat.Type.systemBars())?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "-"}",
            "instance=${System.identityHashCode(screen)}",
            "lang=${config.locales[0].toLanguageTag()}",
            "langs=${config.locales.toLanguageTags()}",
            "fontScale=${config.fontScale}",
            "fontWeight=${if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) config.fontWeightAdjustment else "-"}",
            "assets=${ASSETS.find(config.toString())?.groupValues?.get(1) ?: "0"}"
        )
    }

    fun orient(screen: Activity, name: String?): String {
        val value = ORIENTATIONS[name] ?: return "error=orientation"
        if ((screen as? MainActivity)?.orientationLocked == true) return "error=locked"
        screen.requestedOrientation = value
        return "ok=1"
    }

    fun night(screen: AppCompatActivity, name: String?): String {
        screen.delegate.localNightMode = NIGHT_MODES[name] ?: return "error=night"
        return "ok=1"
    }

    fun language(tags: String?): String {
        val before = AppCompatDelegate.getApplicationLocales().toLanguageTags().ifEmpty { NO_LANGUAGE }
        if (tags != null) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags.takeUnless { it == NO_LANGUAGE }))
        return "ok=1|was=$before"
    }

    fun processLanguage(tags: String?): String {
        val before = LocaleList.getDefault().toLanguageTags()
        if (tags != null) LocaleList.setDefault(LocaleList.forLanguageTags(tags))
        return "ok=1|was=$before"
    }

    private fun night(screen: Activity): Boolean =
        (screen.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun windowNight(screen: Activity): Boolean = (screen.window.decorView.background as? ColorDrawable)?.color == Color.BLACK

    fun flag(value: Boolean): String = if (value) "1" else "0"

    fun rect(box: Rect): String = "${box.left},${box.top},${box.right},${box.bottom}"

    fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    private val ORIENTATIONS = mapOf(
        "portrait" to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
        "landscape" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
        "auto" to ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    )

    private val NIGHT_MODES = mapOf(
        "dark" to AppCompatDelegate.MODE_NIGHT_YES,
        "light" to AppCompatDelegate.MODE_NIGHT_NO,
        "off" to AppCompatDelegate.MODE_NIGHT_UNSPECIFIED
    )

    private const val NO_LANGUAGE = "off"

    private val ASSETS = Regex(" as\\.(\\d+)")
}
