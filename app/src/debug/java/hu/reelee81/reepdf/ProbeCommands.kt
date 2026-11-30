package hu.reelee81.reepdf

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ListView
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import hu.reelee81.reepdf.core.PdfOperationScreen
import java.io.File

class ProbeCommands(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val first = intent.getStringExtra(FIRST)
        return when (intent.getStringExtra(COMMAND)) {
            "state" -> state()
            "field" -> field(first, intent.getStringExtra(SECOND).orEmpty())
            "type" -> type(first, intent.getStringExtra(SECOND).orEmpty())
            "edit" -> edit(first, intent.getStringExtra(SECOND).orEmpty(), intent.getStringExtra(START), intent.getStringExtra(END))
            "done" -> done(first)
            "hold" -> ProbeHold.hold(screen)
            "release" -> ProbeHold.release()
            "recreate" -> recreate()
            "tap" -> tap(first)
            "row" -> row(first)
            "saveXml" -> file(first, screen::writeSettingsXml)
            "loadXml" -> file(first, screen::readSettingsXml)
            else -> "error=command"
        }
    }

    private fun state(): String {
        val pages = screen.findViewById<RecyclerView>(R.id.rv_thumbnails).adapter?.itemCount ?: 0
        val selected = ViewModelProvider(screen)[PageItemsViewModel::class.java].pageItems.count { it.isSelected }
        val chooser = shown(R.id.overlay_dialog_signature_chooser)
        val chooserRows = if (chooser) screen.findViewById<ListView>(R.id.sic_listview)?.childCount ?: 0 else 0
        val busy = shown(R.id.overlay_progress_dialog) || shown(R.id.overlay_progress_dialog_update_ui) ||
            PdfOperationScreen.isPending(PdfOperations.runner(screen).state.value)
        val focus = screen.currentFocus?.id?.takeIf { it != View.NO_ID }?.let(screen.resources::getResourceEntryName)
        val cursor = (screen.currentFocus as? EditText)?.selectionStart ?: -1
        val errors = FIELDS.map { (name, id) -> "${name}Err=${clean(screen.findViewById<EditText>(id).error)}" }
        return (listOf(
            "main=1",
            "pages=$pages",
            "selected=$selected",
            "busy=${flag(busy)}",
            "chooser=${flag(chooser)}",
            "chooserRows=$chooserRows",
            "rows=${text(R.id.number_of_rows)}",
            "columns=${text(R.id.number_of_columns)}",
            "margin=${text(R.id.margin)}",
            "x=${text(R.id.signature_position_x)}",
            "y=${text(R.id.signature_position_y)}",
            "name=${text(R.id.file_name)}",
            "nameHint=${clean(screen.findViewById<EditText>(R.id.file_name).hint)}",
            "landscape=${checked(R.id.landscape)}",
            "frame=${checked(R.id.drawframe)}",
            "password=${checked(R.id.password_out)}",
            "scale=${screen.findViewById<TriStateSwitch>(R.id.scale).position}",
            "focus=${focus ?: "none"}",
            "cursor=$cursor",
            "hold=${flag(ProbeHold.held)}",
            "instance=${System.identityHashCode(screen)}"
        ) + errors).joinToString("|")
    }

    private fun field(name: String?, value: String): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        edit.requestFocus()
        edit.setText(value)
        edit.setSelection(edit.length())
        edit.onEditorAction(EditorInfo.IME_ACTION_DONE)
        return "ok=1|text=${clean(edit.text)}"
    }

    private fun type(name: String?, value: String): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        edit.requestFocus()
        edit.setText(value)
        edit.setSelection(edit.length())
        return "ok=1|text=${clean(edit.text)}|cursor=${edit.selectionStart}"
    }

    private fun edit(name: String?, value: String, start: String?, end: String?): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        val text = edit.text
        val from = start?.toIntOrNull() ?: return "error=range"
        val to = end?.toIntOrNull() ?: return "error=range"
        if (from < 0 || to !in from..text.length) return "error=range"
        edit.requestFocus()
        edit.setSelection(to)
        text.replace(from, to, value)
        return "ok=1|text=${clean(edit.text)}|cursor=${edit.selectionStart}"
    }

    private fun done(name: String?): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isFocused) return "error=focus"
        edit.onEditorAction(EditorInfo.IME_ACTION_DONE)
        return "ok=1|text=${clean(edit.text)}"
    }

    private fun recreate(): String {
        screen.window.decorView.post {
            if (!screen.isFinishing && !screen.isDestroyed) screen.recreate()
        }
        return "ok=1"
    }

    private fun tap(name: String?): String {
        val id = TAPS[name] ?: return "error=tap"
        val view = screen.findViewById<View>(id) ?: return "error=missing"
        if (!view.isShown || !view.isEnabled) return "error=disabled"
        view.performClick()
        return "ok=1"
    }

    private fun row(index: String?): String {
        if (!shown(R.id.overlay_dialog_signature_chooser)) return "error=chooser"
        val list = screen.findViewById<ListView>(R.id.sic_listview) ?: return "error=chooser"
        val position = index?.toIntOrNull() ?: return "error=row"
        val row = list.getChildAt(position - list.firstVisiblePosition) ?: return "error=row"
        row.performClick()
        return "ok=1"
    }

    private fun file(path: String?, action: (Uri) -> Unit): String {
        if (path.isNullOrBlank()) return "error=path"
        action(Uri.fromFile(File(path)))
        return "ok=1"
    }

    private fun shown(id: Int): Boolean = screen.findViewById<View>(id)?.isVisible == true

    private fun text(id: Int): String = clean(screen.findViewById<EditText>(id).text)

    private fun checked(id: Int): String = flag(screen.findViewById<CompoundButton>(id).isChecked)

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
        const val START = "c"
        const val END = "d"

        val FIELDS = mapOf(
            "rows" to R.id.number_of_rows,
            "columns" to R.id.number_of_columns,
            "margin" to R.id.margin,
            "x" to R.id.signature_position_x,
            "y" to R.id.signature_position_y,
            "name" to R.id.file_name
        )

        val TAPS = mapOf(
            "landscape" to R.id.landscape,
            "frame" to R.id.drawframe,
            "scale" to R.id.scale,
            "password" to R.id.password_out,
            "saveOne" to R.id.save_reeprofile1_pages,
            "saveTwo" to R.id.save_reeprofile2_pages,
            "loadOne" to R.id.load_reeprofile1_pages,
            "loadTwo" to R.id.load_reeprofile2_pages,
            "selectAll" to R.id.all_select,
            "signature" to R.id.add_signature,
            "chooserCancel" to R.id.sic_cancel
        )
    }
}
