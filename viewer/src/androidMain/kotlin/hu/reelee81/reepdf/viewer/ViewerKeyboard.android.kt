package hu.reelee81.reepdf.viewer

import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

@Composable
internal actual fun rememberKeyboardHide(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        val keyboard = view.context.getSystemService(InputMethodManager::class.java)
        val hide: () -> Unit = { keyboard?.hideSoftInputFromWindow(view.windowToken, 0) }
        hide
    }
}
