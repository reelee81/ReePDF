package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.delete
import androidx.compose.ui.text.TextRange
import hu.reelee81.reepdf.core.FieldEdit
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainFields

internal class MainFieldTyping(private val field: MainField, private val onRefused: (String) -> Unit = {}) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val changes = changes
        val ranges = (0 until changes.changeCount).map { changes.getOriginalRange(it) to changes.getRange(it) }
        val change = MainTextChange.of(originalText, asCharSequence(), ranges) ?: return
        val inserted = asCharSequence().subSequence(change.start, change.end)
        when (val edit = MainFields.typed(field, originalText, change.originalStart, change.originalEnd, inserted)) {
            FieldEdit.Kept -> Unit
            is FieldEdit.Cut -> replace(change.start + edit.length, change.end, "")
            FieldEdit.Refused -> {
                revertAllChanges()
                return
            }
            is FieldEdit.Filtered -> {
                replace(change.start, change.end, edit.text)
                if (edit.refused.isNotEmpty()) onRefused(edit.refused)
            }
        }
        val zeros = MainFields.leadingZeros(field, asCharSequence())
        if (zeros > 0) delete(0, zeros)
    }
}

internal class MainTextChange(val originalStart: Int, val originalEnd: Int, val start: Int, val end: Int) {
    companion object {
        fun of(original: CharSequence, current: CharSequence, ranges: List<Pair<TextRange, TextRange>>): MainTextChange? {
            ranges.singleOrNull()?.let { (old, new) -> return MainTextChange(old.min, old.max, new.min, new.max) }
            if (original.contentEquals(current)) return null
            val limit = minOf(original.length, current.length)
            var prefix = 0
            while (prefix < limit && original[prefix] == current[prefix]) prefix++
            var suffix = 0
            while (suffix < limit - prefix && original[original.length - 1 - suffix] == current[current.length - 1 - suffix]) suffix++
            return MainTextChange(prefix, original.length - suffix, prefix, current.length - suffix)
        }
    }
}
