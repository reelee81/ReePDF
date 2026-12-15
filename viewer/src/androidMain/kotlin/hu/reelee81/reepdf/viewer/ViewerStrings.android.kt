package hu.reelee81.reepdf.viewer

import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.ui.platform.LocalResources

internal class ProcessLanguages<T>(private val current: () -> T, private val use: (T) -> Unit, private val first: (T) -> Any?) {
    fun follow(screen: T) {
        if (first(current()) != first(screen)) use(screen)
    }
}

private val process = ProcessLanguages(LocaleList::getDefault, LocaleList::setDefault) { languages -> languages[0] }

@Composable
@NonRestartableComposable
internal actual fun SpeakScreenLanguage() = process.follow(LocalResources.current.configuration.locales)
