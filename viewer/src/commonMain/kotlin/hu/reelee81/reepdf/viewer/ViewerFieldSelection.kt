package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange

internal val TextFieldState.hasSelection: Boolean
    get() = !selection.collapsed

internal fun TextFieldState.deselect() = edit { selection = TextRange(selection.end) }
