package hu.reelee81.reepdf.core

import kotlin.math.min

enum class MainField(internal val number: Boolean, internal val range: IntRange?) {
    ROWS(true, 1..100),
    COLUMNS(true, 1..100),
    MARGIN(true, 0..100),
    X(true, null),
    Y(true, null),
    NAME(false, null)
}

enum class MainFieldError {
    RANGE_1_100,
    RANGE_0_100,
    RANGE_0_209,
    RANGE_0_296,
    NO_FILE_NAME,
    RESERVED_NAME,
    HIDDEN_NAME
}

sealed interface FieldEdit {
    data object Kept : FieldEdit
    data class Cut(val length: Int) : FieldEdit
    data object Refused : FieldEdit
    data class Filtered(val text: String, val refused: String = "") : FieldEdit
}

object MainFields {
    private const val MAX_LENGTH = 3

    fun typed(field: MainField, text: CharSequence, start: Int, end: Int, inserted: CharSequence): FieldEdit {
        val edit = decided(field, text, start, end, inserted)
        if (!field.number || edit == FieldEdit.Refused) return edit
        val kept = if (edit is FieldEdit.Cut) inserted.subSequence(0, edit.length) else inserted
        val digits = kept.filter { it in '0'..'9' }.toString()
        return if (digits.length == kept.length) edit else FieldEdit.Filtered(digits)
    }

    fun set(field: MainField, value: String): String {
        if (!field.number) return FileNameRules.replaced(value.filterNot(::isLineBreak))
        val shown = when (val edit = decided(field, "", 0, 0, value)) {
            FieldEdit.Kept -> value
            is FieldEdit.Cut -> value.substring(0, edit.length)
            FieldEdit.Refused -> ""
            is FieldEdit.Filtered -> edit.text
        }
        return shown.substring(leadingZeros(field, shown))
    }

    fun leadingZeros(field: MainField, text: CharSequence): Int {
        if (!field.number) return 0
        var zeros = 0
        while (zeros + 1 < text.length && text[zeros] == '0' && text[zeros + 1] in '0'..'9') zeros++
        return zeros
    }

    fun error(field: MainField, text: String, landscape: Boolean): MainFieldError? = when (field) {
        MainField.ROWS, MainField.COLUMNS -> MainFieldError.RANGE_1_100.takeUnless { inRange(text, 1..100) }
        MainField.MARGIN -> MainFieldError.RANGE_0_100.takeUnless { inRange(text, 0..100) }
        MainField.X -> (if (landscape) MainFieldError.RANGE_0_296 else MainFieldError.RANGE_0_209).takeIf { text.isBlank() }
        MainField.Y -> (if (landscape) MainFieldError.RANGE_0_209 else MainFieldError.RANGE_0_296).takeIf { text.isBlank() }
        MainField.NAME -> nameError(FileNameRules.valid(text))
    }

    fun fileNameHint(rows: String, columns: String, templates: FileNameTemplates): String {
        val shownRows = rows.trim()
        val shownColumns = columns.trim()
        val first = (shownRows.isEmpty() || shownRows.toIntOrNull() == 1) &&
            (shownColumns.isEmpty() || shownColumns.toIntOrNull() == 1)
        return if (first) templates.first else templates.second
    }

    fun outputTemplate(name: String, rows: String, columns: String, templates: FileNameTemplates): String {
        val template = FileNameRules.valid(name)
        if (template.isNotBlank()) return template
        val shownRows = rows.trim().toIntOrNull() ?: 1
        val shownColumns = columns.trim().toIntOrNull() ?: 1
        return if (shownRows in 0..1 && shownColumns in 0..1) templates.first else templates.second
    }

    fun layout(rows: String, columns: String, margin: String, landscape: Boolean, frame: Boolean, mode: ScaleMode): NupConfig {
        val rowCount = value(MainField.ROWS, rows)
        val columnCount = value(MainField.COLUMNS, columns)
        val marginMm = min(value(MainField.MARGIN, margin), NupGeometry.maxMarginMm(rowCount, columnCount, landscape))
        return NupConfig(rowCount, columnCount, marginMm, landscape, frame, mode.scale, mode.fit)
    }

    fun changedOnLeave(field: MainField, entered: String?, left: String?): Boolean =
        leaveValue(field, entered) != leaveValue(field, left)

    private fun decided(field: MainField, text: CharSequence, start: Int, end: Int, inserted: CharSequence): FieldEdit {
        if (!field.number) return nameTyped(inserted)
        val cut = cut(text.length - (end - start), inserted)
        val kept = if (cut == null) FieldEdit.Kept else FieldEdit.Cut(cut)
        val range = field.range ?: return kept
        val result = text.subSequence(0, start).toString() + inserted.subSequence(0, cut ?: inserted.length) +
            text.subSequence(end, text.length)
        return if (result.isEmpty() || inRange(result, range)) kept else FieldEdit.Refused
    }

    private fun nameTyped(inserted: CharSequence): FieldEdit {
        val kept = StringBuilder(inserted.length)
        val refused = StringBuilder()
        for (char in inserted) {
            when {
                isLineBreak(char) || char == '\t' -> Unit
                FileNameRules.forbidden(char) -> refused.append(char)
                else -> kept.append(char)
            }
        }
        return if (kept.length == inserted.length) FieldEdit.Kept else FieldEdit.Filtered(kept.toString(), refused.toString())
    }

    private fun nameError(name: String): MainFieldError? = when {
        name.isBlank() -> MainFieldError.NO_FILE_NAME
        FileNameRules.reserved(name) -> MainFieldError.RESERVED_NAME
        FileNameRules.hidden(name) -> MainFieldError.HIDDEN_NAME
        else -> null
    }

    private fun cut(rest: Int, inserted: CharSequence): Int? {
        var keep = MAX_LENGTH - rest
        if (keep <= 0) return 0
        if (keep >= inserted.length) return null
        if (inserted[keep - 1].isHighSurrogate()) keep--
        return keep
    }

    private fun isLineBreak(char: Char): Boolean = char == '\n' || char == '\r'

    private fun inRange(text: String, range: IntRange): Boolean = text.toIntOrNull()?.let { it in range } == true

    private fun value(field: MainField, text: String): Int {
        val range = requireNotNull(field.range)
        return (text.trim().toIntOrNull() ?: range.first).coerceIn(range)
    }

    private fun leaveValue(field: MainField, text: String?): String? {
        val range = field.range ?: return text
        return if (text.isNullOrEmpty()) range.first.toString() else text
    }
}
