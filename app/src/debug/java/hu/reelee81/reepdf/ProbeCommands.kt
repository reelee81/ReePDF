package hu.reelee81.reepdf

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainFields
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.PdfOperationScreen
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.viewer.MainOwnCropper
import hu.reelee81.reepdf.viewer.MainOwnPlacer
import hu.reelee81.reepdf.viewer.MainOwnScreen
import hu.reelee81.reepdf.viewer.MainOwnViewer
import hu.reelee81.reepdf.viewer.MainPanelTags
import hu.reelee81.reepdf.viewer.MainScreenWorks
import hu.reelee81.reepdf.viewer.MainWork
import hu.reelee81.reepdf.viewer.MainWorkKind
import java.io.File
import java.lang.ref.WeakReference
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

class ProbeCommands(private val screen: MainActivity) {
    fun run(intent: Intent): String {
        val first = intent.getStringExtra(FIRST)
        return when (intent.getStringExtra(COMMAND)) {
            "state", "stateBehind" -> state()
            "field" -> field(first, intent.getStringExtra(SECOND).orEmpty())
            "type" -> type(first, intent.getStringExtra(SECOND).orEmpty())
            "edit" -> edit(first, intent.getStringExtra(SECOND).orEmpty(), intent.getStringExtra(START), intent.getStringExtra(END), encoded = false)
            "editEnc" -> edit(first, Uri.decode(intent.getStringExtra(SECOND).orEmpty()), intent.getStringExtra(START), intent.getStringExtra(END), encoded = true)
            "fieldInfo" -> fieldInfo(first, intent.getStringExtra(SECOND)?.toIntOrNull())
            "errorBubble" -> ProbePanels(screen).errorBubble()
            "scrollRoot" -> scrollRoot(first)
            "thumbBox" -> thumbBox(first)
            "done" -> done(first)
            "hold" -> ProbeHold.hold(screen)
            "release" -> ProbeHold.release()
            "workHold" -> workHold(first, intent.getStringExtra(SECOND))
            "recreate", "recreateMain" -> recreate()
            "back" -> {
                back()
                "ok=1"
            }
            "tap" -> tap(first)
            "cell" -> cell(first)
            "cellTap" -> cellTap(first, intent.getStringExtra(SECOND))
            "cellBox" -> cellBox(first, intent.getStringExtra(SECOND))
            "listBox" -> ProbeList(screen).list()
            "scrollerBox" -> ProbeList(screen).scroller()
            "viewBox" -> viewBox(first)
            "tooltip" -> ProbeMain(screen).tooltip()
            "menuClose" -> menuClose()
            "icon" -> iconInfo(first)
            "saveSettings" -> file(first) { screen.operations.settingsTargetChosen(it.toString()) }
            "loadSettings" -> file(first) { screen.operations.settingsFileChosen(it.toString()) }
            "choose" -> file(first) { screen.operations.fileChosen(it.toString()) }
            "chooseSignature" -> file(first) { screen.operations.signatureChosen(it.toString()) }
            in ProbeDialogs.COMMANDS -> ProbeDialogs(screen).run(intent)
            else -> "error=command"
        }
    }

    private fun state(): String {
        val brain = screen.screen.list
        val pages = brain.count
        val selected = brain.selectedCount
        val chooser = screen.screen.dialogs.isOpen(MainDialog.SIGNATURE_CHOOSER)
        val chooserRows = ProbeDialogs(screen).chooserRows()
        val windows = screen.screen.operations
        val busy = windows.progressShown || PdfOperationScreen.isPending(PdfOperations.of(screen).runner.state.value)
        val panels = ProbePanels(screen)
        val focus = ProbeDialogs(screen).focus() ?: panels.focused()?.let(MainPanelTags::field) ?:
            screen.currentFocus?.id?.takeIf { it != View.NO_ID }?.let(screen.resources::getResourceEntryName)
        val cursor = panels.cursor()
        val errors = ProbePanels.FIELDS.map { (name, field) -> "${name}Err=${clean(panels.error(field))}" }
        val listButtons = brain.buttons
        val buttons = BUTTONS.map { (name, tag) ->
            val flags = when (name) {
                in LIST_PAGE_BUTTONS -> flag(listButtons.hasPages) + flag(false)
                in LIST_SELECTION_BUTTONS -> flag(listButtons.selectionActions) + flag(listButtons.hasSelection)
                else -> flag(panels.enabled(tag)) + flag(false)
            }
            "$name=$flags"
        }
        val operation = PdfOperations.of(screen).runner.state.value
        val progress = windows.operationWindow
        val updating = windows.updateWindow
        val progressText = (progress ?: updating)?.let { clean(it.text) } ?: "-"
        val cancel = progress?.let { flag(it.cancelEnabled) } ?: "-"
        val dialogs = ProbeDialogs(screen).openNames()
        val works = screen.screen.works
        val keepAwake = (screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        val operations = listOf(
            "op=${operationName(operation)}",
            "opKind=${operation.request?.kind?.name ?: "-"}",
            "opPercent=${(operation as? PdfOperationState.Running)?.percent?.toString() ?: "-"}",
            "overlay=${(if (progress != null) 1 else 0) + (if (updating != null) 2 else 0)}",
            "overlayText=$progressText",
            "cancelOn=$cancel",
            "work=${works.current?.kind?.name ?: "-"}",
            "workShown=${flag(works.windowShown)}",
            "workAge=${workAge(works)}",
            "workCancel=${works.current?.let { flag(it.cancelEnabled) } ?: "-"}",
            "lock=${flag(screen.orientationLocked)}",
            "awake=${flag(keepAwake)}",
            "dialogs=$dialogs"
        )
        val list = listOf(
            "allChecked=${flag(listButtons.allSelected)}",
            "posIcon=${brain.mainMark}",
            "dragging=${flag(brain.dragging)}",
            "finger=${flag(screen.hasFinger)}",
            "held=${flag(screen.screen.isHeld)}",
            "away=${flag(screen.screen.away.isOpen)}",
            "awaySeen=${flag(screen.screen.startup.saved(null).awaySeen)}",
            "own=${ownName(screen.screen.own.shown)}"
        ) + ProbeDialogs(screen).positionState()
        return (listOf(
            "main=1",
            "pages=$pages",
            "selected=$selected",
            "busy=${flag(busy)}",
            "chooser=${flag(chooser)}",
            "chooserRows=$chooserRows",
            "rows=${clean(panels.text(MainField.ROWS))}",
            "columns=${clean(panels.text(MainField.COLUMNS))}",
            "margin=${clean(panels.text(MainField.MARGIN))}",
            "x=${clean(panels.text(MainField.X))}",
            "y=${clean(panels.text(MainField.Y))}",
            "name=${clean(panels.text(MainField.NAME))}",
            "nameHint=${clean(screen.screen.fields.hint)}",
            "landscape=${flag(panels.checked(MainPanelTags.LANDSCAPE))}",
            "frame=${flag(panels.checked(MainPanelTags.FRAME))}",
            "password=${flag(panels.checked(MainPanelTags.PASSWORD))}",
            "scale=${screen.screen.fields.scale.ordinal}",
            "focus=${focus ?: "none"}",
            "cursor=$cursor",
            "hold=${flag(ProbeHold.held)}",
            "menuShown=${flag(screen.screen.menu.isOpen)}",
            "menuMark=${flag(screen.screen.menu.notificationsOff)}"
        ) + errors + buttons + list + operations + restored() + ProbeDialogs(screen).state()).joinToString("|")
    }

    private fun restored(): List<String> {
        val spot = screen.listView.spot()
        val first = spot.first ?: MainScreenSaved.NO_POSITION
        val offset = spot.offset
        val built = screen.screen.list.built?.let { config ->
            listOf(
                config.rows,
                config.cols,
                config.marginMm,
                flag(config.isLandscape),
                flag(config.drawFrame),
                flag(config.scaleIndividually),
                flag(config.fitIndividually)
            ).joinToString(",")
        } ?: "-"
        return listOf(
            "built=$built",
            "listFirst=$first",
            "listOffset=$offset",
            "rootScroll=${screen.mainRoot.scrolled}"
        )
    }

    private fun ownName(shown: MainOwnScreen?): String = when (shown) {
        null -> "none"
        is MainOwnViewer -> "viewer"
        is MainOwnCropper -> "cropper"
        is MainOwnPlacer -> "placer"
    }

    private fun operationName(state: PdfOperationState): String = when (state) {
        PdfOperationState.Idle -> "idle"
        is PdfOperationState.Running -> "running"
        is PdfOperationState.Cancelling -> "cancelling"
        is PdfOperationState.Done -> "done"
        is PdfOperationState.Cancelled -> "cancelled"
        is PdfOperationState.Failed -> "failed"
    }

    private fun cell(index: String?): String {
        val probe = ProbeList(screen)
        val node = when (val lookup = probe.cell(index)) {
            is ProbeList.Lookup.Found -> lookup.node
            is ProbeList.Lookup.Missing -> return lookup.reply
        }
        val slot = index?.toIntOrNull() ?: return "error=range"
        val brain = screen.screen.list.cell(slot)
        val texts = probe.texts(node)
        return listOf(
            "ok=1",
            "label=${clean(texts.getOrNull(0))}",
            "size=${clean(texts.getOrNull(1))}",
            "sel=${flag(probe.checked(probe.part(node, "select")))}",
            "pos=${brain.mark}",
            "crop=${flag(brain.cropped)}"
        ).joinToString("|")
    }

    private fun cellTap(index: String?, target: String?): String {
        if (target != OPEN && target !in CELL_TAPS) return "error=tap"
        val probe = ProbeList(screen)
        val node = when (val lookup = probe.cell(index)) {
            is ProbeList.Lookup.Found -> if (target == OPEN) lookup.node else probe.part(lookup.node, target.orEmpty())
            is ProbeList.Lookup.Missing -> return lookup.reply
        }
        return probe.click(node)
    }

    private fun cellBox(index: String?, part: String?): String {
        if (part !in CELL_PARTS) return "error=part"
        val probe = ProbeList(screen)
        val node = when (val lookup = probe.cell(index)) {
            is ProbeList.Lookup.Found -> probe.part(lookup.node, part.orEmpty())
            is ProbeList.Lookup.Missing -> return lookup.reply
        }
        return probe.describe(node)
    }

    private fun viewBox(name: String?): String {
        if (name.isNullOrEmpty()) return "error=name"
        ProbeViews.named(screen.window.decorView, name)?.let { return ProbeViews.describe(it) }
        val probe = ProbeList(screen)
        val hit = probe.named(name) ?: return "error=missing"
        return probe.describe(hit)
    }

    private fun menuClose(): String {
        val menu = screen.screen.menu
        val shown = menu.isOpen
        menu.close()
        return "ok=1|was=${flag(shown)}"
    }

    private fun iconInfo(target: String?): String {
        val list = screen.screen.list
        if (target == "main") return "ok=1|icon=${list.mainMark}"
        val lookup = ProbeList(screen).cell(target)
        if (lookup is ProbeList.Lookup.Missing) return lookup.reply
        val slot = target?.toIntOrNull() ?: return "error=range"
        return "ok=1|icon=${list.cell(slot).mark}"
    }

    private fun field(name: String?, value: String): String {
        val field = ProbePanels.FIELDS[name] ?: return "error=field"
        val panels = ProbePanels(screen)
        if (!panels.usable(field)) return "error=disabled"
        if (!panels.focus(field)) return "error=focus"
        panels.setText(field, MainFields.set(field, value))
        val text = panels.text(field)
        panels.select(field, text.length, text.length)
        panels.done(field)
        return "ok=1|text=${clean(panels.text(field))}"
    }

    private fun type(name: String?, value: String): String {
        val field = ProbePanels.FIELDS[name] ?: return "error=field"
        val panels = ProbePanels(screen)
        if (!panels.usable(field)) return "error=disabled"
        if (!panels.focus(field)) return "error=focus"
        panels.setText(field, MainFields.set(field, value))
        val text = panels.text(field)
        panels.select(field, text.length, text.length)
        return "ok=1|text=${clean(panels.text(field))}|cursor=${screen.screen.fields.selection(field).start}"
    }

    private fun edit(name: String?, value: String, start: String?, end: String?, encoded: Boolean): String {
        val field = ProbePanels.FIELDS[name] ?: return "error=field"
        val panels = ProbePanels(screen)
        if (!panels.usable(field)) return "error=disabled"
        val length = panels.text(field).length
        val from = start?.toIntOrNull() ?: return "error=range"
        val to = end?.toIntOrNull() ?: return "error=range"
        if (from < 0 || to !in from..length) return "error=range"
        if (!panels.focus(field)) return "error=focus"
        if (value.isEmpty()) {
            panels.select(field, to, to)
            while (screen.screen.fields.selection(field).start > from) {
                val before = panels.text(field)
                panels.deleteBack()
                if (panels.text(field) == before) break
            }
        } else {
            panels.select(field, from, to)
            panels.insert(field, value)
        }
        val text = panels.text(field)
        val selection = screen.screen.fields.selection(field)
        val reply = "ok=1|text=${clean(text)}|cursor=${selection.start}"
        return if (encoded) "$reply|enc=${Uri.encode(text)}|selEnd=${selection.end}" else reply
    }

    private fun fieldInfo(name: String?, at: Int?): String {
        val field = ProbePanels.FIELDS[name] ?: return "error=field"
        return ProbePanels(screen).info(field, at)
    }

    private fun scrollRoot(value: String?): String {
        val y = value?.toIntOrNull()?.takeIf { it >= 0 } ?: return "error=value"
        val root = screen.mainRoot
        root.scrollTo(y)
        return "ok=1|rootScroll=${root.scrolled}"
    }

    private fun thumbBox(name: String?): String {
        val tag = SWITCHES[name] ?: return "error=switch"
        val fields = screen.screen.fields
        val position = if (if (tag == MainPanelTags.LANDSCAPE) fields.landscape else fields.frame) 1 else 0
        return ProbePanels(screen).thumbBox(tag, position)
    }

    private fun done(name: String?): String {
        val field = ProbePanels.FIELDS[name] ?: return "error=field"
        val panels = ProbePanels(screen)
        if (panels.focused() != field) return "error=focus"
        panels.done(field)
        return "ok=1|text=${clean(panels.text(field))}"
    }

    private fun workHold(kind: String?, ms: String?): String {
        val work = MainWorkKind.entries.firstOrNull { it.name == kind } ?: return "error=kind"
        val duration = ms?.toLongOrNull()?.takeIf { it >= 0 } ?: return "error=ms"
        val held = duration.coerceAtMost(WORK_LIMIT_MS).milliseconds
        val works = screen.screen.works
        if (!works.start(work) { delay(held) }) return "error=busy"
        heldWork = WeakReference(works.current)
        heldAt = SystemClock.uptimeMillis()
        return "ok=1"
    }

    private fun workAge(works: MainScreenWorks): String {
        val current = works.current ?: return "-"
        return if (current === heldWork?.get()) "${SystemClock.uptimeMillis() - heldAt}" else "-"
    }

    private fun recreate(): String {
        screen.window.decorView.post {
            if (!screen.isFinishing && !screen.isDestroyed) screen.recreate()
        }
        return "ok=1|resumed=${flag(screen === ProbeScreens.main)}|instance=${System.identityHashCode(screen)}"
    }

    private fun back() {
        screen.onBackPressedDispatcher.onBackPressed()
    }

    private fun tap(name: String?): String {
        ProbeDialogs(screen).tap(name)?.let { return it }
        LIST_TAPS[name]?.let { tag -> return ProbeList(screen).let { it.click(it.named(tag)) } }
        val tag = TAPS[name] ?: return "error=tap"
        return ProbePanels(screen).click(tag)
    }

    private fun file(path: String?, action: (Uri) -> Unit): String {
        if (path.isNullOrBlank()) return "error=path"
        action(Uri.fromFile(File(path)))
        return "ok=1"
    }

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private fun clean(text: CharSequence?): String = text?.toString().orEmpty().replace(Regex("[|\"\\n\\r]"), "_")

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
        const val START = "c"
        const val END = "d"
        const val OPEN = "open"
        const val WORK_LIMIT_MS = 30_000L

        var heldWork: WeakReference<MainWork>? = null
        var heldAt = 0L

        val SWITCHES = mapOf(
            "landscape" to MainPanelTags.LANDSCAPE,
            "frame" to MainPanelTags.FRAME
        )

        val TAPS = mapOf(
            "landscape" to MainPanelTags.LANDSCAPE,
            "frame" to MainPanelTags.FRAME,
            "scale" to MainPanelTags.SCALE,
            "password" to MainPanelTags.PASSWORD,
            "saveOne" to MainPanelTags.SAVE_ONE,
            "saveTwo" to MainPanelTags.SAVE_TWO,
            "loadOne" to MainPanelTags.LOAD_ONE,
            "loadTwo" to MainPanelTags.LOAD_TWO,
            "signature" to MainPanelTags.SIGNATURE,
            "emptyPage" to MainPanelTags.EMPTY_PAGE,
            "chooseFile" to MainPanelTags.SELECT_FILE,
            "print" to MainPanelTags.PRINT,
            "save" to MainPanelTags.SAVE,
            "send" to MainPanelTags.SHARE,
            "time" to MainPanelTags.TIMESTAMP
        )

        val LIST_TAPS = mapOf(
            "selectAll" to "all_select",
            "listStart" to "list_start",
            "listEnd" to "list_end",
            "deleteSelected" to "delete_select",
            "rotateSelected" to "rotate_left_select",
            "positionSelected" to "position_select"
        )

        val BUTTONS = listOf(
            "bStart" to "",
            "bBottom" to "",
            "bEmpty" to MainPanelTags.EMPTY_PAGE,
            "bSign" to MainPanelTags.SIGNATURE,
            "bPrint" to MainPanelTags.PRINT,
            "bSave" to MainPanelTags.SAVE,
            "bSend" to MainPanelTags.SHARE,
            "bSelectAll" to "",
            "bDelete" to "",
            "bRotate" to "",
            "bPosition" to ""
        )

        val LIST_PAGE_BUTTONS = setOf("bStart", "bBottom", "bSelectAll")

        val LIST_SELECTION_BUTTONS = setOf("bDelete", "bRotate", "bPosition")

        val CELL_TAPS = setOf("select", "rotate", "delete", "crop", "position")

        val CELL_PARTS = CELL_TAPS + "image"
    }
}
