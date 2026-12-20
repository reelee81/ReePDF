package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainPages
import hu.reelee81.reepdf.core.MainTheme
import kotlinx.coroutines.CompletableDeferred

interface MainDialogShell {
    fun passwordWindow(shown: Boolean)
    fun exitApp()
    fun openBatterySettings()
    fun openNotificationSettings()
    fun openLink(url: String)
    fun writeEmail(address: String)
    fun applyTheme(theme: MainTheme)
    fun chooseSettingsTarget()
    fun chooseSettingsFile()
}

enum class MainPasswordTitle {
    ENTER,
    AGAIN
}

enum class MainPasswordError {
    WRONG,
    EMPTY,
    UNSUPPORTED,
    MISMATCH
}

class MainImportWarning(val name: String, val skippedPages: Int, val missingContent: Boolean, val earlierRevision: Boolean)

enum class MainWarningKind {
    SKIPPED_PAGES,
    MISSING_CONTENT,
    EARLIER_REVISION
}

class MainWarningLine(val kind: MainWarningKind, val name: String, val pages: Int)

sealed class MainScreenDialog(val kind: MainDialog) {
    class SignatureChooser internal constructor(
        signatures: List<MainSignatureFile>,
        dpi: Int,
        scanEffect: Boolean,
        grayscale: Boolean,
        selected: Int?
    ) : MainScreenDialog(MainDialog.SIGNATURE_CHOOSER) {
        var signatures: List<MainSignatureFile> by mutableStateOf(signatures)
            internal set

        var dpi: Int by mutableIntStateOf(dpi)
            internal set

        var scanEffect: Boolean by mutableStateOf(scanEffect)
            internal set

        var grayscale: Boolean by mutableStateOf(grayscale)
            internal set

        var selected: Int? by mutableStateOf(selected)
            internal set

        var listed: Int by mutableIntStateOf(0)
            internal set

        var shownSettings: List<String> = emptyList()
            internal set

        internal var placerSignature: String? = null

        val selectedSignature: MainSignatureFile?
            get() = selected?.let(signatures::getOrNull)

        val rows: Int
            get() = SETTING_ROWS + signatures.size

        companion object {
            const val SETTING_ROWS = 4
            val DPI_ROWS = 0..1
            const val SCAN_ROW = 2
            const val GRAY_ROW = 3
        }
    }

    data object Menu : MainScreenDialog(MainDialog.MENU)

    data object ExitApp : MainScreenDialog(MainDialog.EXIT_APP)

    class MaxCoordinates(val x: Int, val y: Int, val imageTooLarge: Boolean) : MainScreenDialog(MainDialog.MAX_COORDINATES)

    class ImportWarnings(val lines: List<MainWarningLine>) : MainScreenDialog(MainDialog.IMPORT_WARNINGS)

    data object BatteryOptimization : MainScreenDialog(MainDialog.BATTERY_OPTIMIZATION)

    data object Notifications : MainScreenDialog(MainDialog.NOTIFICATIONS)

    data object About : MainScreenDialog(MainDialog.ABOUT)

    class Position(val slots: List<Int>, val fromMainWindow: Boolean, private val current: Int?) : MainScreenDialog(MainDialog.POSITION) {
        var selected: Int? by mutableStateOf(current)
            internal set

        val mark: Int
            get() = selected ?: 0

        val accepted: Boolean
            get() = MainPages.positionAccepted(selected, current)
    }

    class Timestamp : MainScreenDialog(MainDialog.TIMESTAMP) {
        var checked: List<Boolean> by mutableStateOf(List(TIME_TOKENS.size) { false })
            internal set

        val accepted: Boolean
            get() = true in checked

        val insertion: String
            get() = TIME_TOKENS.filterIndexed { row, _ -> checked[row] }.joinToString("")
    }

    class Password internal constructor(
        val title: MainPasswordTitle,
        val fileName: String?,
        error: MainPasswordError?
    ) : MainScreenDialog(MainDialog.PASSWORD) {
        internal val input = TextFieldState()

        val length: Int
            get() = input.text.length

        var error: MainPasswordError? by mutableStateOf(error)
            internal set

        var visible: Boolean by mutableStateOf(false)
            internal set

        var shownTitle: String = ""
            internal set

        var shownHint: String = ""
            internal set

        var fileLines: Int = 0
            internal set

        var fileCut: Boolean = false
            internal set

        var focused: Boolean = false
            internal set

        internal var autofillCancel: (() -> Unit)? = null

        internal val answer = CompletableDeferred<String?>()

        fun enter(text: String) = input.setTextAndPlaceCursorAtEnd(text)
    }

    companion object {
        private val TIME_TOKENS = listOf("[YYYY]", "[YY]", "[MM]", "[DD]", "[hh]", "[mm]", "[ss]")
    }
}

class MainScreenDialogs internal constructor(
    val version: String,
    private val shell: MainDialogShell,
    private val currentPosition: (List<Int>) -> Int?,
    private val startPosition: (List<Int>, Int, Boolean) -> Unit,
    private val held: () -> Boolean,
    private val work: () -> MainWork?,
    private val opening: () -> MainWork?,
    private val ownWindows: (MainWork, Boolean) -> Unit,
    private val insertIntoName: (String) -> Unit
) {
    var shown: List<MainScreenDialog> by mutableStateOf(emptyList())
        private set

    private var owners: Map<MainScreenDialog, MainWork> by mutableStateOf(emptyMap())

    val mayOpen: Boolean
        get() = !held() && (work() == null || opening() != null)

    fun isOpen(kind: MainDialog): Boolean = shown.any { it.kind == kind }

    internal fun isOwn(dialog: MainScreenDialog): Boolean {
        val running = work() ?: return false
        return owners[dialog] === running
    }

    val reachable: List<MainScreenDialog>
        get() = if (work() == null) shown else shown.filter(::isOwn)

    fun open(dialog: MainScreenDialog) {
        if (!mayOpen) return
        val replaced = shown.filter { it.kind == dialog.kind }
        cancelAutofill(replaced)
        val secured = isOpen(MainDialog.PASSWORD)
        val owner = opening()
        shown = shown - replaced.toSet() + dialog
        owners = owners - replaced.toSet() + listOfNotNull(owner?.let { dialog to it })
        owner?.let { ownWindows(it, true) }
        if (!secured && dialog.kind == MainDialog.PASSWORD) shell.passwordWindow(true)
        replaced.forEach { ended(it, null) }
    }

    fun showImportWarnings(warnings: List<MainImportWarning>) {
        val lines = warnings.flatMap(::warningLines)
        if (lines.isNotEmpty()) open(MainScreenDialog.ImportWarnings(lines))
    }

    fun close(kind: MainDialog) {
        val closing = shown.filter { it.kind == kind }
        if (closing.isEmpty()) return
        end(closing, null)
    }

    fun exit() {
        if (isOpen(MainDialog.EXIT_APP)) shell.exitApp()
    }

    fun openBatterySettings() {
        if (!isOpen(MainDialog.BATTERY_OPTIMIZATION)) return
        close(MainDialog.BATTERY_OPTIMIZATION)
        shell.openBatterySettings()
    }

    fun openNotificationSettings() {
        if (!isOpen(MainDialog.NOTIFICATIONS)) return
        close(MainDialog.NOTIFICATIONS)
        shell.openNotificationSettings()
    }

    fun openLink(url: String) {
        if (isOpen(MainDialog.ABOUT)) shell.openLink(url)
    }

    fun writeEmail(address: String) {
        if (isOpen(MainDialog.ABOUT)) shell.writeEmail(address)
    }

    fun openPosition(slots: List<Int>, fromMainWindow: Boolean) {
        if (slots.isEmpty()) return
        open(MainScreenDialog.Position(slots, fromMainWindow, currentPosition(slots)))
    }

    fun selectPosition(cell: Int) {
        position()?.selected = cell
    }

    fun acceptPosition() {
        val dialog = position() ?: return
        val target = dialog.selected?.takeIf { dialog.accepted } ?: return
        close(MainDialog.POSITION)
        startPosition(dialog.slots, target, dialog.fromMainWindow)
    }

    fun openTimestamp() = open(MainScreenDialog.Timestamp())

    fun toggleTimestamp(row: Int) {
        val dialog = timestamp() ?: return
        if (row !in dialog.checked.indices) return
        dialog.checked = dialog.checked.mapIndexed { index, checked -> if (index == row) !checked else checked }
    }

    fun acceptTimestamp() {
        val dialog = timestamp()?.takeIf { it.accepted } ?: return
        insertIntoName(dialog.insertion)
        close(MainDialog.TIMESTAMP)
    }

    internal suspend fun askInputPassword(fileName: String, wrong: Boolean, opener: (MainScreenDialog) -> Unit = ::open): String? =
        ask(MainScreenDialog.Password(MainPasswordTitle.ENTER, fileName, if (wrong) MainPasswordError.WRONG else null), opener)

    internal suspend fun askOutputPassword(accepts: (String) -> Boolean, opener: (MainScreenDialog) -> Unit = ::open): String? {
        var error: MainPasswordError? = null
        while (true) {
            val first = ask(MainScreenDialog.Password(MainPasswordTitle.ENTER, null, error), opener) ?: return null
            if (first.isEmpty()) {
                error = MainPasswordError.EMPTY
                continue
            }
            if (!accepts(first)) {
                error = MainPasswordError.UNSUPPORTED
                continue
            }
            val second = ask(MainScreenDialog.Password(MainPasswordTitle.AGAIN, null, null), opener) ?: return null
            if (first == second) return first
            error = MainPasswordError.MISMATCH
        }
    }

    fun acceptPassword() {
        val dialog = password() ?: return
        end(listOf(dialog), dialog.input.text.toString())
    }

    internal val focusedPassword: TextFieldState?
        get() = password()?.takeIf { it.focused }?.input

    fun togglePasswordVisible() {
        val dialog = password() ?: return
        dialog.visible = !dialog.visible
    }

    internal fun passwordChanged() {
        val dialog = password() ?: return
        if (dialog.input.text.isNotEmpty()) dialog.error = null
    }

    internal fun destroyed() = cancelAutofill(shown)

    private suspend fun ask(dialog: MainScreenDialog.Password, opener: (MainScreenDialog) -> Unit): String? {
        opener(dialog)
        if (dialog !in shown) return null
        try {
            return dialog.answer.await()
        } finally {
            if (dialog in shown) end(listOf(dialog), null)
        }
    }

    private fun end(closing: List<MainScreenDialog>, answer: String?) {
        if (answer == null) cancelAutofill(closing)
        val closingOwners = closing.mapNotNull { owners[it] }.distinct()
        shown = shown - closing.toSet()
        owners = owners - closing.toSet()
        closingOwners.filter { owner -> owners.values.none { it === owner } }.forEach { ownWindows(it, false) }
        if (closing.any { it.kind == MainDialog.PASSWORD } && !isOpen(MainDialog.PASSWORD)) shell.passwordWindow(false)
        closing.forEach { ended(it, answer) }
    }

    private fun ended(dialog: MainScreenDialog, answer: String?) {
        if (dialog !is MainScreenDialog.Password) return
        dialog.input.clearText()
        dialog.answer.complete(answer)
    }

    private fun cancelAutofill(closing: List<MainScreenDialog>) {
        closing.forEach { (it as? MainScreenDialog.Password)?.autofillCancel?.invoke() }
    }

    private fun position(): MainScreenDialog.Position? = shown.firstNotNullOfOrNull { it as? MainScreenDialog.Position }

    private fun timestamp(): MainScreenDialog.Timestamp? = shown.firstNotNullOfOrNull { it as? MainScreenDialog.Timestamp }

    private fun password(): MainScreenDialog.Password? = shown.firstNotNullOfOrNull { it as? MainScreenDialog.Password }

    private fun warningLines(warning: MainImportWarning): List<MainWarningLine> = buildList {
        if (warning.skippedPages > 0) add(MainWarningLine(MainWarningKind.SKIPPED_PAGES, warning.name, warning.skippedPages))
        if (warning.missingContent) add(MainWarningLine(MainWarningKind.MISSING_CONTENT, warning.name, 0))
        if (warning.earlierRevision) add(MainWarningLine(MainWarningKind.EARLIER_REVISION, warning.name, 0))
    }
}
