package hu.reelee81.reepdf

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CompoundButton
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.progressindicator.BaseProgressIndicator

class ProbeDialogs(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val first = intent.getStringExtra(FIRST)
        return when (intent.getStringExtra(COMMAND)) {
            "menu" -> menu(first)
            "orient" -> orient(first)
            "secure" -> secure(first)
            "pw" -> password(first.orEmpty())
            "pwEye" -> eye()
            "tsRow" -> timestampRow(first)
            "outside" -> outside(first)
            "queueHold" -> ProbeQueue.hold(screen)
            "queueRelease" -> ProbeQueue.release()
            else -> "error=command"
        }
    }

    fun state(): List<String> {
        val config = screen.resources.configuration
        val insets = ViewCompat.getRootWindowInsets(screen.window.decorView)
        return listOf(
            "night=${flag((config.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)}",
            "orientation=${if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) "land" else "port"}",
            "requested=${screen.requestedOrientation}",
            "widthDp=${config.screenWidthDp}",
            "heightDp=${config.screenHeightDp}",
            "sw=${config.smallestScreenWidthDp}",
            "secure=${flag(secured())}",
            "softInput=${screen.window.attributes.softInputMode}",
            "ime=${flag(insets?.isVisible(WindowInsetsCompat.Type.ime()) == true)}",
            "bars=${insets?.getInsets(WindowInsetsCompat.Type.systemBars())?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "-"}",
            "queueHeld=${flag(ProbeQueue.held)}",
            "dialogOrder=${order()}",
            "panels=${panels()}",
            "overlayPercent=${percent()}",
            "overlayBar=${bar()}",
            "coordinatesText=${textOf(R.id.overlay_dialog_max_coordinates, R.id.dmc_text)}",
            "warnText=${textOf(R.id.overlay_dialog_import_warnings, R.id.iw_text)}",
            "tsChecked=${timestampChecked()}"
        ) + passwordState()
    }

    private fun menu(name: String?): String {
        val id = MENU[name] ?: return "error=menu"
        val menu = screen.findViewById<Toolbar>(R.id.toolbar)?.menu ?: return "error=toolbar"
        if (menu.findItem(id) == null) return "error=missing"
        return if (menu.performIdentifierAction(id, 0)) "ok=1" else "error=refused"
    }

    private fun orient(name: String?): String {
        val value = ORIENTATIONS[name] ?: return "error=orientation"
        if (screen.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LOCKED) return "error=locked"
        screen.requestedOrientation = value
        return "ok=1"
    }

    private fun secured(): Boolean = (screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0

    private fun secure(value: String?): String {
        when (value) {
            "0" -> screen.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            "1" -> {
                if (!shown(R.id.overlay_dialog_password)) return "error=closed"
                screen.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            else -> return "error=value"
        }
        return "ok=1|secure=${flag(secured())}"
    }

    private fun passwordField(): PasswordToggleEditText? =
        if (shown(R.id.overlay_dialog_password)) screen.findViewById(R.id.pwd_edittext) else null

    private fun password(value: String): String {
        val edit = passwordField() ?: return "error=password"
        edit.requestFocus()
        edit.setText(value)
        edit.setSelection(edit.length())
        return "ok=1|len=${edit.length()}"
    }

    private fun eye(): String {
        val edit = passwordField() ?: return "error=password"
        edit.toggleVisibility()
        return "ok=1|visible=${flag(edit.transformationMethod == null)}"
    }

    private fun passwordState(): List<String> {
        val edit = passwordField() ?: return PASSWORD_KEYS.map { "$it=-" }
        val file = screen.findViewById<TextView>(R.id.pwd_file_name)?.takeIf { it.isVisible }
        val fileCut = file?.layout?.let { layout -> layout.lineCount > 0 && layout.getEllipsisCount(layout.lineCount - 1) > 0 }
        return listOf(
            "pwTitle=${label(R.id.pwd_popup_title)}",
            "pwFile=${file?.let { clean(it.text) } ?: "-"}",
            "pwFileLines=${file?.lineCount ?: "-"}",
            "pwFileCut=${fileCut?.let(::flag) ?: "-"}",
            "pwHint=${clean(edit.hint)}",
            "pwError=${flag(edit.currentHintTextColor == ContextCompat.getColor(screen, R.color.password_error_text_color))}",
            "pwLen=${edit.length()}",
            "pwVisible=${flag(edit.transformationMethod == null)}"
        )
    }

    private fun timestampList(): ListView? =
        if (shown(R.id.overlay_dialog_timestamp)) screen.findViewById(R.id.dts_listview) else null

    private fun timestampRow(index: String?): String {
        val list = timestampList() ?: return "error=timestamp"
        val position = index?.toIntOrNull() ?: return "error=row"
        val row = list.getChildAt(position - list.firstVisiblePosition) ?: return "error=row"
        row.performClick()
        return "ok=1|checked=${timestampChecked()}"
    }

    private fun timestampChecked(): String {
        val list = timestampList() ?: return "-"
        return list.children.withIndex()
            .filter { (_, row) -> ((row as? ViewGroup)?.getChildAt(1) as? CompoundButton)?.isChecked == true }
            .joinToString(",") { (index, _) -> (list.firstVisiblePosition + index).toString() }
            .ifEmpty { "none" }
    }

    private fun outside(name: String?): String {
        val id = DIALOGS.toMap()[name] ?: return "error=dialog"
        val overlay = screen.findViewById<View>(id) ?: return "error=missing"
        if (!overlay.isShown) return "error=closed"
        overlay.performClick()
        return "ok=1"
    }

    private fun shownOverlays(): List<Pair<String, View>> = OVERLAYS
        .mapNotNull { (name, id) -> screen.findViewById<View>(id)?.takeIf { it.isVisible }?.let { name to it } }
        .sortedBy { (_, view) -> (view.parent as? ViewGroup)?.indexOfChild(view) ?: -1 }

    private fun order(): String = shownOverlays().joinToString(",") { it.first }.ifEmpty { "none" }

    private fun panels(): String = shownOverlays()
        .mapNotNull { (name, overlay) ->
            (overlay as? ViewGroup)?.getChildAt(0)?.let { panel ->
                val at = IntArray(2)
                panel.getLocationOnScreen(at)
                "$name:${at[0]},${at[1]},${at[0] + panel.width},${at[1] + panel.height}"
            }
        }
        .joinToString(";")
        .ifEmpty { "none" }

    private fun percent(): String {
        val id = when {
            shown(R.id.overlay_progress_dialog) -> R.id.progress_bar_percent
            shown(R.id.overlay_progress_dialog_update_ui) -> R.id.progress_bar_update_ui_percent
            else -> return "-"
        }
        return screen.findViewById<TextView>(id)?.takeIf { it.isVisible }?.let { clean(it.text) } ?: "-"
    }

    private fun bar(): String {
        val id = when {
            shown(R.id.overlay_progress_dialog) -> R.id.progress_bar_indicator
            shown(R.id.overlay_progress_dialog_update_ui) -> R.id.progress_bar_indicator_update_ui
            else -> return "-"
        }
        val indicator = screen.findViewById<BaseProgressIndicator<*>>(id) ?: return "-"
        return if (indicator.isIndeterminate) "ind" else "det"
    }

    private fun textOf(overlay: Int, text: Int): String = if (shown(overlay)) label(text) else "-"

    private fun shown(id: Int): Boolean = screen.findViewById<View>(id)?.isVisible == true

    private fun label(id: Int): String = screen.findViewById<TextView>(id)?.let { clean(it.text) } ?: "-"

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    companion object {
        private const val COMMAND = "k"
        private const val FIRST = "a"

        val COMMANDS = setOf("menu", "orient", "secure", "pw", "pwEye", "tsRow", "outside", "queueHold", "queueRelease")

        val DIALOGS = listOf(
            "chooser" to R.id.overlay_dialog_signature_chooser,
            "password" to R.id.overlay_dialog_password,
            "timestamp" to R.id.overlay_dialog_timestamp,
            "battery" to R.id.overlay_dialog_battery_optimization,
            "notifications" to R.id.overlay_dialog_notifications,
            "about" to R.id.overlay_dialog_about,
            "position" to R.id.overlay_dialog_position_on_page,
            "maxCoordinates" to R.id.overlay_dialog_max_coordinates,
            "importWarnings" to R.id.overlay_dialog_import_warnings,
            "exitApp" to R.id.overlay_dialog_exit_app
        )

        private val OVERLAYS = DIALOGS + listOf(
            "progress" to R.id.overlay_progress_dialog,
            "update" to R.id.overlay_progress_dialog_update_ui
        )

        private val MENU = mapOf(
            "light" to R.id.action_theme_light,
            "dark" to R.id.action_theme_dark,
            "system" to R.id.action_theme_system,
            "battery" to R.id.action_battery_optimization,
            "notifications" to R.id.action_notifications,
            "about" to R.id.action_about
        )

        private val ORIENTATIONS = mapOf(
            "portrait" to ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            "landscape" to ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            "auto" to ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        )

        private val PASSWORD_KEYS = listOf("pwTitle", "pwFile", "pwFileLines", "pwFileCut", "pwHint", "pwError", "pwLen", "pwVisible")
    }
}
