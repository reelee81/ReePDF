package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource as processPlural
import org.jetbrains.compose.resources.stringResource as processString

@Composable
internal fun stringResource(resource: StringResource): String {
    SpeakScreenLanguage()
    return processString(resource)
}

@Composable
internal fun stringResource(resource: StringResource, vararg formatArgs: Any): String {
    SpeakScreenLanguage()
    return processString(resource, *formatArgs)
}

@Composable
internal fun pluralStringResource(resource: PluralStringResource, quantity: Int, vararg formatArgs: Any): String {
    SpeakScreenLanguage()
    return processPlural(resource, quantity, *formatArgs)
}

@Composable
@NonRestartableComposable
internal expect fun SpeakScreenLanguage()
