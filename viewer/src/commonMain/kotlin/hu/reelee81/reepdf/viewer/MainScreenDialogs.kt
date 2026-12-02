package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainPages

interface MainDialogShell {
    val version: String
    fun showLayer(shown: Boolean)
    fun exitApp()
    fun openBatterySettings()
    fun openNotificationSettings()
    fun openLink(url: String)
    fun writeEmail(address: String)
}

class MainImportWarning(val name: String, val skippedPages: Int, val missingContent: Boolean, val earlierRevision: Boolean)

enum class MainWarningKind {
    SKIPPED_PAGES,
    MISSING_CONTENT,
    EARLIER_REVISION
}

class MainWarningLine(val kind: MainWarningKind, val name: String, val pages: Int)

sealed class MainScreenDialog(val kind: MainDialog) {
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
}

class MainScreenDialogs internal constructor(
    private val shell: MainDialogShell,
    private val currentPosition: (List<Int>) -> Int?,
    private val startPosition: (List<Int>, Int, Boolean) -> Unit
) {
    var shown: List<MainScreenDialog> by mutableStateOf(emptyList())
        private set

    val version: String
        get() = shell.version

    fun isOpen(kind: MainDialog): Boolean = shown.any { it.kind == kind }

    fun open(dialog: MainScreenDialog) {
        shown = shown.filter { it.kind != dialog.kind } + dialog
        shell.showLayer(true)
    }

    fun showImportWarnings(warnings: List<MainImportWarning>) {
        val lines = warnings.flatMap(::warningLines)
        if (lines.isNotEmpty()) open(MainScreenDialog.ImportWarnings(lines))
    }

    fun close(kind: MainDialog) {
        if (!isOpen(kind)) return
        shown = shown.filter { it.kind != kind }
        if (shown.isEmpty()) shell.showLayer(false)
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

    private fun position(): MainScreenDialog.Position? = shown.firstNotNullOfOrNull { it as? MainScreenDialog.Position }

    private fun warningLines(warning: MainImportWarning): List<MainWarningLine> = buildList {
        if (warning.skippedPages > 0) add(MainWarningLine(MainWarningKind.SKIPPED_PAGES, warning.name, warning.skippedPages))
        if (warning.missingContent) add(MainWarningLine(MainWarningKind.MISSING_CONTENT, warning.name, 0))
        if (warning.earlierRevision) add(MainWarningLine(MainWarningKind.EARLIER_REVISION, warning.name, 0))
    }
}
