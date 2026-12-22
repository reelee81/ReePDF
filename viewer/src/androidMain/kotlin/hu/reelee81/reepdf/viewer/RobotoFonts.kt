package hu.reelee81.reepdf.viewer

import android.content.res.Resources
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

object RobotoFonts {
    fun file(weight: Int): Int = when (weight) {
        100 -> R.font.roboto_thin
        200 -> R.font.roboto_extralight
        300 -> R.font.roboto_light
        400 -> R.font.roboto_regular
        500 -> R.font.roboto_medium
        600 -> R.font.roboto_semibold
        700 -> R.font.roboto_bold
        800 -> R.font.roboto_extrabold
        900 -> R.font.roboto_black
        else -> throw IllegalArgumentException("No Roboto file for weight $weight")
    }

    fun bytes(resources: Resources, weight: Int): ByteArray = resources.openRawResource(file(weight)).use { it.readBytes() }

    internal fun family(vararg weights: Int): FontFamily = FontFamily(weights.map { Font(file(it), FontWeight(it)) })
}
