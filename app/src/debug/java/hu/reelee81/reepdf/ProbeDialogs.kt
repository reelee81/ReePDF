package hu.reelee81.reepdf

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainMenuItem
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainTheme
import hu.reelee81.reepdf.viewer.MainMenuTags
import hu.reelee81.reepdf.viewer.MainProgressWindow
import hu.reelee81.reepdf.viewer.MainScreenDialog
import hu.reelee81.reepdf.viewer.MainScreenDialogs
import hu.reelee81.reepdf.viewer.MainScreenState

class ProbeDialogs(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val first = intent.getStringExtra(FIRST)
        return when (intent.getStringExtra(COMMAND)) {
            "menu" -> menu(first)
            "theme" -> theme(first)
            "menuOpen" -> menuOpen()
            "menuKey" -> menuKey()
            "menuMark" -> menuMark(first)
            "orient" -> ProbeWindow.orient(screen, first)
            "secure" -> secure(first)
            "pw" -> password(first.orEmpty())
            "pwEye" -> eye()
            "tsRow" -> timestampRow(first)
            "row" -> chooserRow(first)
            "rowEdit" -> chooserPlace(first)
            "outside" -> outside(first)
            "imeHide" -> {
                hideKeyboard()
                "ok=1"
            }
            in ProbeSemantics.COMMANDS -> ProbeSemantics.find(dialogNodes(), intent)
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
            "imeTop=${keyboardTop(insets)}",
            "queueHeld=${flag(ProbeQueue.held)}",
            "dialogOrder=${order()}",
            "panels=${panels()}",
            "overlayPercent=${percent()}",
            "overlayBar=${bar()}",
            "coordinatesText=${coordinatesText()}",
            "warnText=${warnText()}",
            "tsChecked=${timestampChecked()}",
            "tsOk=${timestamp(dialogs())?.let { flag(it.accepted) } ?: "-"}"
        ) + passwordState()
    }

    private fun menu(name: String?): String {
        val item = MENU[name] ?: return "error=menu"
        if (!dialogs().mayOpen) return "error=refused"
        val menu = screen.screen.menu
        menu.open()
        menu.choose(item)
        return if (menu.isOpen) "error=refused" else "ok=1"
    }

    private fun menuOpen(): String {
        val menu = screen.screen.menu
        menu.open()
        return if (menu.isOpen) "ok=1" else "error=refused"
    }

    private fun menuKey(): String {
        val decor = screen.window.decorView
        val handled = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { decor.dispatchKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_MENU)) }
        return "ok=1|handled=${handled.joinToString(",", transform = ::flag)}|menuShown=${flag(screen.screen.menu.isOpen)}"
    }

    private fun menuMark(value: String?): String {
        val off = when (value) {
            "off" -> true
            "real" -> !PdfProcessingNotifications.areOn(screen)
            else -> return "error=value"
        }
        screen.screen.menu.notificationsTurned(!off)
        return "ok=1|menuMark=${flag(off)}"
    }

    private fun theme(name: String?): String {
        val theme = MainTheme.entries.firstOrNull { it.stored == name } ?: return "error=theme"
        PrefsSettingsStore(screen.getSharedPreferences(EditorProfiles.APP_PREFS, Context.MODE_PRIVATE)).write(MainSettings.themeValue(theme))
        screen.showTheme(theme)
        return "ok=1"
    }

    private fun secured(): Boolean = (screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0

    private fun secure(value: String?): String {
        when (value) {
            "0" -> screen.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            "1" -> {
                if (!dialogs().isOpen(MainDialog.PASSWORD)) return "error=closed"
                screen.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            else -> return "error=value"
        }
        return "ok=1|secure=${flag(secured())}"
    }

    private fun password(value: String): String {
        val dialog = password(dialogs()) ?: return "error=password"
        dialog.enter(value)
        return "ok=1|len=${dialog.length}"
    }

    private fun eye(): String {
        val dialog = password(dialogs()) ?: return "error=password"
        dialogs().togglePasswordVisible()
        return "ok=1|visible=${flag(dialog.visible)}"
    }

    private fun passwordState(): List<String> {
        val dialog = password(dialogs()) ?: return PASSWORD_KEYS.map { "$it=-" }
        val file = dialog.fileName
        return listOf(
            "pwTitle=${clean(dialog.shownTitle)}",
            "pwFile=${file?.let(::clean) ?: "-"}",
            "pwFileLines=${if (file == null) "-" else dialog.fileLines}",
            "pwFileCut=${if (file == null) "-" else flag(dialog.fileCut)}",
            "pwHint=${clean(dialog.shownHint)}",
            "pwError=${flag(dialog.error != null)}",
            "pwLen=${dialog.length}",
            "pwVisible=${flag(dialog.visible)}"
        ) + passwordBoxes(dialog)
    }

    private fun passwordBoxes(dialog: MainScreenDialog.Password): List<String> {
        val nodes = dialogNodes()
        val field = nodes.lastOrNull { SemanticsProperties.Password in it.config }
        val title = nodes.lastOrNull { ProbeSemantics.text(it) == dialog.shownTitle }
        val file = dialog.fileName?.let { name -> nodes.lastOrNull { ProbeSemantics.text(it) == name } }
        return listOf(
            "pwField=${ProbeSemantics.box(field)}",
            "pwTitleBox=${ProbeSemantics.box(title)}",
            "pwFileBox=${ProbeSemantics.box(file)}"
        )
    }

    private fun dialogNodes(): List<SemanticsNode> {
        val root = (screen.dialogLayer as? ViewGroup)?.getChildAt(0) as? RootForTest ?: return emptyList()
        return root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
    }

    private fun hideKeyboard() {
        WindowCompat.getInsetsController(screen.window, screen.window.decorView).hide(WindowInsetsCompat.Type.ime())
    }

    private fun keyboardTop(insets: WindowInsetsCompat?): String {
        if (insets?.isVisible(WindowInsetsCompat.Type.ime()) != true) return "-"
        val visible = Rect()
        screen.window.decorView.getWindowVisibleDisplayFrame(visible)
        return visible.bottom.toString()
    }

    fun focus(): String? = password(dialogs())?.takeIf { it.focused }?.let { PASSWORD_FIELD }

    private fun timestampRow(index: String?): String {
        val dialog = timestamp(dialogs()) ?: return "error=timestamp"
        val row = index?.toIntOrNull()?.takeIf { it in dialog.checked.indices } ?: return "error=row"
        dialogs().toggleTimestamp(row)
        return "ok=1|checked=${timestampChecked()}"
    }

    private fun timestampChecked(): String {
        val dialog = timestamp(dialogs()) ?: return "-"
        return dialog.checked.withIndex()
            .filter { (_, checked) -> checked }
            .joinToString(",") { (index, _) -> index.toString() }
            .ifEmpty { "none" }
    }

    fun chooserRows(): Int = chooser(dialogs())?.takeIf { it.shownSettings.isNotEmpty() }?.rows ?: 0

    private fun chooserRow(index: String?): String {
        val dialog = chooser(dialogs()) ?: return "error=chooser"
        val row = index?.toIntOrNull()?.takeIf { it in 0 until dialog.rows } ?: return "error=row"
        val rows = MainScreenDialog.SignatureChooser
        if (row < rows.SETTING_ROWS && dialog.shownSettings.isEmpty()) return "error=row"
        val signatures = screen.screen.signatures
        val signature = row - rows.SETTING_ROWS
        val label = when (row) {
            in rows.DPI_ROWS -> dialog.shownSettings.getOrNull(row).also { signatures.selectDpi(row) }
            rows.SCAN_ROW -> dialog.shownSettings.getOrNull(row).also { signatures.toggleScanEffect() }
            rows.GRAY_ROW -> dialog.shownSettings.getOrNull(row).also { signatures.toggleGrayscale() }
            else -> dialog.signatures[signature].name.also { signatures.selectSignature(signature) }
        }
        return "ok=1|text=${clean(label)}"
    }

    private fun chooserPlace(index: String?): String {
        val dialog = chooser(dialogs()) ?: return "error=chooser"
        val row = index?.toIntOrNull()?.takeIf { it in 0 until dialog.rows } ?: return "error=row"
        val signature = row - MainScreenDialog.SignatureChooser.SETTING_ROWS
        if (signature < 0) return "error=edit"
        val signatures = screen.screen.signatures
        if (!signatures.canPlace(dialog, signature)) return "error=disabled"
        signatures.place(signature)
        return "ok=1"
    }

    fun openNames(): String = DIALOGS.filter { (_, kind) -> isOpen(kind) }.joinToString(",") { (name, _) -> name }.ifEmpty { "none" }

    fun tap(name: String?): String? {
        if (name == PROGRESS_CANCEL) return progressCancel()
        val tap = TAPS[name] ?: return null
        val state = screen.screen
        if (!state.dialogs.isOpen(tap.kind) || !tap.enabled(state)) return "error=disabled"
        tap.action(state)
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

    private fun progressCancel(): String {
        val operations = screen.screen.operations
        if (operations.operationWindow?.cancelEnabled != true) return "error=disabled"
        operations.cancelPressed()
        return "ok=1"
    }

    private fun dialogs(): MainScreenDialogs = screen.screen.dialogs

    private fun isOpen(kind: MainDialog): Boolean = dialogs().isOpen(kind)

    private fun outside(name: String?): String {
        val kind = DIALOGS.toMap()[name] ?: return "error=dialog"
        if (!dialogs().isOpen(kind)) return "error=closed"
        dialogs().close(kind)
        return "ok=1"
    }

    private fun shownLayer(): View? = screen.dialogLayer?.takeIf { it.isVisible }

    private fun layerNames(): List<String> {
        val operations = screen.screen.operations
        return dialogs().shown.map { nameOfKind(it.kind) } +
            listOfNotNull(
                WORK.takeIf { screen.screen.works.windowShown },
                PROGRESS.takeIf { operations.operationShown },
                UPDATE.takeIf { operations.updateShown }
            )
    }

    private fun order(): String = (if (shownLayer() == null) emptyList() else layerNames())
        .joinToString(",")
        .ifEmpty { "none" }

    private fun panels(): String = shownLayer()?.let { layer -> runCatching { composePanel(layer) }.getOrNull() } ?: "none"

    private fun composePanel(layer: View): String? {
        val top = layerNames().lastOrNull() ?: return null
        if (top == MENU_WINDOW) {
            val panel = dialogNodes().lastOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == MainMenuTags.PANEL } ?: return null
            return "$top:${ProbeSemantics.box(panel)}"
        }
        if (layer.width <= 0 || layer.height <= 0) return null
        val rows = opaqueSpan(layer, 1, layer.height, layer.width / 2, 0) ?: return null
        val columns = opaqueSpan(layer, layer.width, 1, 0, (rows.first + rows.last) / 2) ?: return null
        val at = IntArray(2)
        layer.getLocationOnScreen(at)
        return "$top:${at[0] + columns.first},${at[1] + rows.first},${at[0] + columns.last + 1},${at[1] + rows.last + 1}"
    }

    private fun opaqueSpan(layer: View, width: Int, height: Int, left: Int, top: Int): IntRange? {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.translate(-left.toFloat(), -top.toFloat())
        layer.draw(canvas)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        val first = pixels.indexOfFirst { Color.alpha(it) >= PANEL_ALPHA }
        if (first < 0) return null
        return first..pixels.indexOfLast { Color.alpha(it) >= PANEL_ALPHA }
    }

    private fun coordinatesText(): String {
        val dialog = dialogs().shown.filterIsInstance<MainScreenDialog.MaxCoordinates>().lastOrNull() ?: return "-"
        return "${dialog.x},${dialog.y}" + if (dialog.imageTooLarge) ",tooLarge" else ""
    }

    private fun warnText(): String {
        val dialog = dialogs().shown.filterIsInstance<MainScreenDialog.ImportWarnings>().lastOrNull() ?: return "-"
        return dialog.lines.joinToString(";") { "${it.kind}:${clean(it.name)}:${it.pages}" }
    }

    private fun shownWindow(): MainProgressWindow? = screen.screen.operations.let { it.operationWindow ?: it.updateWindow }

    private fun percent(): String {
        val window = shownWindow() ?: return "-"
        return if (window.percent >= 0) clean(screen.getString(R.string.progress_percent, window.percent)) else "-"
    }

    private fun bar(): String {
        val window = shownWindow() ?: return if (screen.screen.works.windowShown) "ind" else "-"
        return if (window.percent >= 0) "det" else "ind"
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    companion object {
        private const val COMMAND = "k"
        private const val FIRST = "a"

        val COMMANDS = setOf(
            "menu", "theme", "menuOpen", "menuKey", "menuMark", "orient", "secure", "pw", "pwEye", "tsRow", "row", "rowEdit", "outside", "imeHide", "queueHold", "queueRelease"
        ) + ProbeSemantics.COMMANDS

        private const val PANEL_ALPHA = 0xF0
        private const val PROGRESS_CANCEL = "progressCancel"
        private const val MENU_WINDOW = "menu"
        private const val PROGRESS = "progress"
        private const val WORK = "work"
        private const val UPDATE = "update"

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
            "exitApp" to MainDialog.EXIT_APP,
            MENU_WINDOW to MainDialog.MENU
        )

        private class Tap(
            val kind: MainDialog,
            val action: (MainScreenState) -> Unit,
            val enabled: (MainScreenState) -> Boolean = { true }
        )

        private val TAPS: Map<String, Tap> = mapOf(
            "chooserNew" to Tap(MainDialog.SIGNATURE_CHOOSER, { it.signatures.pickNew() }),
            "chooserRemove" to Tap(MainDialog.SIGNATURE_CHOOSER, { it.signatures.remove() }) { chooser(it.dialogs)?.selected != null },
            "chooserCancel" to Tap(MainDialog.SIGNATURE_CHOOSER, { it.dialogs.close(MainDialog.SIGNATURE_CHOOSER) }),
            "chooserOk" to Tap(MainDialog.SIGNATURE_CHOOSER, { it.signatures.accept() }) { chooser(it.dialogs)?.selected != null },
            "exitCancel" to Tap(MainDialog.EXIT_APP, { it.dialogs.close(MainDialog.EXIT_APP) }),
            "exitOk" to Tap(MainDialog.EXIT_APP, { it.dialogs.exit() }),
            "warningsOk" to Tap(MainDialog.IMPORT_WARNINGS, { it.dialogs.close(MainDialog.IMPORT_WARNINGS) }),
            "coordinatesOk" to Tap(MainDialog.MAX_COORDINATES, { it.dialogs.close(MainDialog.MAX_COORDINATES) }),
            "batteryOk" to Tap(MainDialog.BATTERY_OPTIMIZATION, { it.dialogs.openBatterySettings() }),
            "batteryCancel" to Tap(MainDialog.BATTERY_OPTIMIZATION, { it.dialogs.close(MainDialog.BATTERY_OPTIMIZATION) }),
            "notifOk" to Tap(MainDialog.NOTIFICATIONS, { it.dialogs.openNotificationSettings() }),
            "notifCancel" to Tap(MainDialog.NOTIFICATIONS, { it.dialogs.close(MainDialog.NOTIFICATIONS) }),
            "aboutOk" to Tap(MainDialog.ABOUT, { it.dialogs.close(MainDialog.ABOUT) }),
            "posOk" to Tap(MainDialog.POSITION, { it.dialogs.acceptPosition() }) { position(it.dialogs)?.accepted == true },
            "posCancel" to Tap(MainDialog.POSITION, { it.dialogs.close(MainDialog.POSITION) }),
            "tsOk" to Tap(MainDialog.TIMESTAMP, { it.dialogs.acceptTimestamp() }) { timestamp(it.dialogs)?.accepted == true },
            "tsCancel" to Tap(MainDialog.TIMESTAMP, { it.dialogs.close(MainDialog.TIMESTAMP) }),
            "pwOk" to Tap(MainDialog.PASSWORD, { it.dialogs.acceptPassword() }),
            "pwCancel" to Tap(MainDialog.PASSWORD, { it.dialogs.close(MainDialog.PASSWORD) })
        ) + (1..9).associate { cell -> "posCell$cell" to Tap(MainDialog.POSITION, { it.dialogs.selectPosition(cell) }) }

        private fun chooser(dialogs: MainScreenDialogs): MainScreenDialog.SignatureChooser? =
            dialogs.shown.filterIsInstance<MainScreenDialog.SignatureChooser>().lastOrNull()

        private fun position(dialogs: MainScreenDialogs): MainScreenDialog.Position? =
            dialogs.shown.filterIsInstance<MainScreenDialog.Position>().lastOrNull()

        private fun timestamp(dialogs: MainScreenDialogs): MainScreenDialog.Timestamp? =
            dialogs.shown.filterIsInstance<MainScreenDialog.Timestamp>().lastOrNull()

        private fun password(dialogs: MainScreenDialogs): MainScreenDialog.Password? =
            dialogs.shown.filterIsInstance<MainScreenDialog.Password>().lastOrNull()

        private fun nameOfKind(kind: MainDialog): String = DIALOGS.first { it.second == kind }.first

        private val MENU = mapOf(
            "light" to MainMenuItem.THEME_LIGHT,
            "dark" to MainMenuItem.THEME_DARK,
            "system" to MainMenuItem.THEME_SYSTEM,
            "battery" to MainMenuItem.BATTERY_OPTIMIZATION,
            "notifications" to MainMenuItem.NOTIFICATIONS,
            "about" to MainMenuItem.ABOUT
        )

        private const val PASSWORD_FIELD = "pwd_edittext"

        private val PASSWORD_KEYS = listOf(
            "pwTitle", "pwFile", "pwFileLines", "pwFileCut", "pwHint", "pwError", "pwLen", "pwVisible", "pwField", "pwTitleBox", "pwFileBox"
        )
    }
}
