package hu.reelee81.reepdf

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CompoundButton
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.progressindicator.BaseProgressIndicator
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.viewer.MainScreenDialog
import hu.reelee81.reepdf.viewer.MainScreenDialogs

class ProbeDialogs(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val first = intent.getStringExtra(FIRST)
        return when (intent.getStringExtra(COMMAND)) {
            "menu" -> menu(first)
            "orient" -> ProbeWindow.orient(screen, first)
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
        val insets = ViewCompat.getRootWindowInsets(screen.window.decorView)
        return ProbeWindow.keys(screen) + listOf(
            "secure=${flag(secured())}",
            "softInput=${screen.window.attributes.softInputMode}",
            "ime=${flag(insets?.isVisible(WindowInsetsCompat.Type.ime()) == true)}",
            "queueHeld=${flag(ProbeQueue.held)}",
            "dialogOrder=${order()}",
            "panels=${panels()}",
            "overlayPercent=${percent()}",
            "overlayBar=${bar()}",
            "coordinatesText=${coordinatesText()}",
            "warnText=${warnText()}",
            "tsChecked=${timestampChecked()}"
        ) + passwordState()
    }

    private fun menu(name: String?): String {
        val id = MENU[name] ?: return "error=menu"
        val menu = screen.findViewById<Toolbar>(R.id.toolbar)?.menu ?: return "error=toolbar"
        if (menu.findItem(id) == null) return "error=missing"
        return if (menu.performIdentifierAction(id, 0)) "ok=1" else "error=refused"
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

    fun openNames(): String = DIALOGS.filter { (_, kind) -> isOpen(kind) }.joinToString(",") { (name, _) -> name }.ifEmpty { "none" }

    fun tap(name: String?): String? {
        val tap = TAPS[name] ?: return null
        if (!dialogs().isOpen(tap.kind) || !tap.enabled(dialogs())) return "error=disabled"
        tap.action(dialogs())
        return "ok=1"
    }

    fun positionState(): List<String> {
        val position = position(dialogs())
        return listOf(
            "posDialog=${flag(position != null)}",
            "posGrid=${position?.mark ?: "-"}",
            "posOk=${position?.let { flag(it.accepted) } ?: "-"}"
        )
    }

    private fun dialogs(): MainScreenDialogs = screen.screen.dialogs

    private fun isOpen(kind: MainDialog): Boolean = VIEW_OVERLAYS[kind]?.let(::shown) ?: dialogs().isOpen(kind)

    private fun outside(name: String?): String {
        val kind = DIALOGS.toMap()[name] ?: return "error=dialog"
        val id = VIEW_OVERLAYS[kind]
        if (id == null) {
            if (!dialogs().isOpen(kind)) return "error=closed"
            dialogs().close(kind)
            return "ok=1"
        }
        val overlay = screen.findViewById<View>(id) ?: return "error=missing"
        if (!overlay.isShown) return "error=closed"
        overlay.performClick()
        return "ok=1"
    }

    private fun shownLayers(): List<View> {
        val root = screen.findViewById<ViewGroup>(R.id.main) ?: return emptyList()
        return (0 until root.childCount).map(root::getChildAt).filter { it.isVisible }
    }

    private fun order(): String = shownLayers()
        .flatMap { layer ->
            if (layer === screen.dialogLayer) dialogs().shown.map { nameOfKind(it.kind) }
            else listOfNotNull(OVERLAYS.firstOrNull { (_, id) -> id == layer.id }?.first)
        }
        .joinToString(",")
        .ifEmpty { "none" }

    private fun panels(): String = shownLayers()
        .mapNotNull { layer ->
            if (layer === screen.dialogLayer) return@mapNotNull runCatching { composePanel(layer) }.getOrNull()
            val name = OVERLAYS.firstOrNull { (_, id) -> id == layer.id }?.first ?: return@mapNotNull null
            (layer as? ViewGroup)?.getChildAt(0)?.let { panel ->
                val at = IntArray(2)
                panel.getLocationOnScreen(at)
                "$name:${at[0]},${at[1]},${at[0] + panel.width},${at[1] + panel.height}"
            }
        }
        .joinToString(";")
        .ifEmpty { "none" }

    private fun composePanel(layer: View): String? {
        val top = dialogs().shown.lastOrNull() ?: return null
        if (layer.width <= 0 || layer.height <= 0) return null
        val rows = opaqueSpan(layer, 1, layer.height, layer.width / 2, 0) ?: return null
        val columns = opaqueSpan(layer, layer.width, 1, 0, (rows.first + rows.last) / 2) ?: return null
        val at = IntArray(2)
        layer.getLocationOnScreen(at)
        return "${nameOfKind(top.kind)}:${at[0] + columns.first},${at[1] + rows.first},${at[0] + columns.last + 1},${at[1] + rows.last + 1}"
    }

    private fun opaqueSpan(layer: View, width: Int, height: Int, left: Int, top: Int): IntRange? {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.translate(-left.toFloat(), -top.toFloat())
        layer.draw(canvas)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        val first = pixels.indexOfFirst { Color.alpha(it) > OVERLAY_ALPHA }
        if (first < 0) return null
        return first..pixels.indexOfLast { Color.alpha(it) > OVERLAY_ALPHA }
    }

    private fun coordinatesText(): String {
        val dialog = dialogs().shown.filterIsInstance<MainScreenDialog.MaxCoordinates>().lastOrNull() ?: return "-"
        return "${dialog.x},${dialog.y}" + if (dialog.imageTooLarge) ",tooLarge" else ""
    }

    private fun warnText(): String {
        val dialog = dialogs().shown.filterIsInstance<MainScreenDialog.ImportWarnings>().lastOrNull() ?: return "-"
        return dialog.lines.joinToString(";") { "${it.kind}:${clean(it.name)}:${it.pages}" }
    }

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

    private fun shown(id: Int): Boolean = screen.findViewById<View>(id)?.isVisible == true

    private fun label(id: Int): String = screen.findViewById<TextView>(id)?.let { clean(it.text) } ?: "-"

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    companion object {
        private const val COMMAND = "k"
        private const val FIRST = "a"

        val COMMANDS = setOf("menu", "orient", "secure", "pw", "pwEye", "tsRow", "outside", "queueHold", "queueRelease")

        private const val OVERLAY_ALPHA = 0x80

        private val DIALOGS = listOf(
            "chooser" to MainDialog.SIGNATURE_CHOOSER,
            "password" to MainDialog.PASSWORD,
            "timestamp" to MainDialog.TIMESTAMP,
            "battery" to MainDialog.BATTERY_OPTIMIZATION,
            "notifications" to MainDialog.NOTIFICATIONS,
            "about" to MainDialog.ABOUT,
            "position" to MainDialog.POSITION,
            "maxCoordinates" to MainDialog.MAX_COORDINATES,
            "importWarnings" to MainDialog.IMPORT_WARNINGS,
            "exitApp" to MainDialog.EXIT_APP
        )

        private val VIEW_OVERLAYS = mapOf(
            MainDialog.SIGNATURE_CHOOSER to R.id.overlay_dialog_signature_chooser,
            MainDialog.PASSWORD to R.id.overlay_dialog_password,
            MainDialog.TIMESTAMP to R.id.overlay_dialog_timestamp
        )

        private val OVERLAYS = VIEW_OVERLAYS.map { (kind, id) -> nameOfKind(kind) to id } + listOf(
            "progress" to R.id.overlay_progress_dialog,
            "update" to R.id.overlay_progress_dialog_update_ui
        )

        private class Tap(
            val kind: MainDialog,
            val action: (MainScreenDialogs) -> Unit,
            val enabled: (MainScreenDialogs) -> Boolean = { true }
        )

        private val TAPS: Map<String, Tap> = mapOf(
            "exitCancel" to Tap(MainDialog.EXIT_APP, { it.close(MainDialog.EXIT_APP) }),
            "exitOk" to Tap(MainDialog.EXIT_APP, MainScreenDialogs::exit),
            "warningsOk" to Tap(MainDialog.IMPORT_WARNINGS, { it.close(MainDialog.IMPORT_WARNINGS) }),
            "coordinatesOk" to Tap(MainDialog.MAX_COORDINATES, { it.close(MainDialog.MAX_COORDINATES) }),
            "batteryOk" to Tap(MainDialog.BATTERY_OPTIMIZATION, MainScreenDialogs::openBatterySettings),
            "batteryCancel" to Tap(MainDialog.BATTERY_OPTIMIZATION, { it.close(MainDialog.BATTERY_OPTIMIZATION) }),
            "notifOk" to Tap(MainDialog.NOTIFICATIONS, MainScreenDialogs::openNotificationSettings),
            "notifCancel" to Tap(MainDialog.NOTIFICATIONS, { it.close(MainDialog.NOTIFICATIONS) }),
            "aboutOk" to Tap(MainDialog.ABOUT, { it.close(MainDialog.ABOUT) }),
            "posOk" to Tap(MainDialog.POSITION, MainScreenDialogs::acceptPosition) { position(it)?.accepted == true },
            "posCancel" to Tap(MainDialog.POSITION, { it.close(MainDialog.POSITION) })
        ) + (1..9).associate { cell -> "posCell$cell" to Tap(MainDialog.POSITION, { it.selectPosition(cell) }) }

        private fun position(dialogs: MainScreenDialogs): MainScreenDialog.Position? =
            dialogs.shown.filterIsInstance<MainScreenDialog.Position>().lastOrNull()

        private fun nameOfKind(kind: MainDialog): String = DIALOGS.first { it.second == kind }.first

        private val MENU = mapOf(
            "light" to R.id.action_theme_light,
            "dark" to R.id.action_theme_dark,
            "system" to R.id.action_theme_system,
            "battery" to R.id.action_battery_optimization,
            "notifications" to R.id.action_notifications,
            "about" to R.id.action_about
        )

        private val PASSWORD_KEYS = listOf("pwTitle", "pwFile", "pwFileLines", "pwFileCut", "pwHint", "pwError", "pwLen", "pwVisible")
    }
}
