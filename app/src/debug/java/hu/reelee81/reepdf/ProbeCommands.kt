package hu.reelee81.reepdf

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inspector.WindowInspector
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.PdfOperationScreen
import hu.reelee81.reepdf.core.PdfOperationState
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
            "fieldInfo" -> fieldInfo(first)
            "errorBubble" -> errorBubble()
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
            "tooltip" -> ProbeViews.tooltip()
            "menuClose" -> menuClose()
            "icon" -> iconInfo(first)
            "saveXml" -> file(first, screen::writeSettingsXml)
            "loadXml" -> file(first, screen::readSettingsXml)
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
        val busy = windows.progressShown || PdfOperationScreen.isPending(PdfOperations.runner(screen).state.value)
        val focus = ProbeDialogs(screen).focus() ?: screen.currentFocus?.id?.takeIf { it != View.NO_ID }?.let(screen.resources::getResourceEntryName)
        val cursor = (screen.currentFocus as? EditText)?.selectionStart ?: -1
        val errors = FIELDS.map { (name, id) -> "${name}Err=${clean(screen.findViewById<EditText>(id).error)}" }
        val listButtons = brain.buttons
        val buttons = BUTTONS.map { (name, id) ->
            val flags = when (name) {
                in LIST_PAGE_BUTTONS -> flag(listButtons.hasPages) + flag(false)
                in LIST_SELECTION_BUTTONS -> flag(listButtons.selectionActions) + flag(listButtons.hasSelection)
                else -> button(id)
            }
            "$name=$flags"
        }
        val operation = PdfOperations.runner(screen).state.value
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
            "held=${flag(screen.screen.isHeld)}"
        ) + ProbeDialogs(screen).positionState()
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
            "menuShown=${flag(screen.findViewById<Toolbar>(R.id.toolbar)?.isOverflowMenuShowing == true)}",
            "instance=${System.identityHashCode(screen)}"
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
            "rootScroll=${screen.findViewById<View>(R.id.root_scroll).scrollY}"
        )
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
        return probe.named(name)?.let(probe::describe) ?: "error=missing"
    }

    private fun menuClose(): String {
        val toolbar = screen.findViewById<Toolbar>(R.id.toolbar) ?: return "error=toolbar"
        val shown = toolbar.isOverflowMenuShowing
        toolbar.hideOverflowMenu()
        return "ok=1|was=${flag(shown)}"
    }

    private fun button(id: Int): String {
        val view = screen.findViewById<View>(id)
        return flag(view.isEnabled) + flag(view.isActivated)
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
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        if (!focus(edit)) return "error=focus"
        edit.setText(value)
        edit.setSelection(edit.length())
        edit.onEditorAction(EditorInfo.IME_ACTION_DONE)
        return "ok=1|text=${clean(edit.text)}"
    }

    private fun type(name: String?, value: String): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        if (!focus(edit)) return "error=focus"
        edit.setText(value)
        edit.setSelection(edit.length())
        return "ok=1|text=${clean(edit.text)}|cursor=${edit.selectionStart}"
    }

    private fun edit(name: String?, value: String, start: String?, end: String?, encoded: Boolean): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isShown || !edit.isEnabled) return "error=disabled"
        val text = edit.text
        val from = start?.toIntOrNull() ?: return "error=range"
        val to = end?.toIntOrNull() ?: return "error=range"
        if (from < 0 || to !in from..text.length) return "error=range"
        if (!focus(edit)) return "error=focus"
        edit.setSelection(to)
        text.replace(from, to, value)
        val reply = "ok=1|text=${clean(edit.text)}|cursor=${edit.selectionStart}"
        return if (encoded) "$reply|enc=${Uri.encode(edit.text.toString())}|selEnd=${edit.selectionEnd}" else reply
    }

    private fun fieldInfo(name: String?): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        return listOf(
            "ok=1",
            "text=${clean(edit.text)}",
            "enc=${Uri.encode(edit.text.toString())}",
            "hint=${clean(edit.hint)}",
            "selStart=${edit.selectionStart}",
            "selEnd=${edit.selectionEnd}",
            "focused=${flag(edit.isFocused)}",
            "error=${clean(edit.error)}",
            "lines=${edit.lineCount}",
            "textSpan=${textSpan(edit)}",
            ProbeViews.describe(edit).removePrefix("ok=1|")
        ).joinToString("|")
    }

    private fun textSpan(edit: EditText): String {
        val layout = edit.layout ?: return "-"
        if (edit.text.isEmpty()) return "-"
        val at = IntArray(2).also(edit::getLocationOnScreen)
        val left = at[0] + edit.totalPaddingLeft - edit.scrollX
        return "${left + layout.getLineLeft(0).toInt()},${left + layout.getLineRight(0).toInt()}"
    }

    private fun errorBubble(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "error=api"
        val edits = FIELDS.mapValues { (_, id) -> screen.findViewById<EditText>(id) }
        val errors = edits.values.mapNotNull { it.error?.toString() }.toSet()
        if (errors.isEmpty()) return "ok=1|shown=0"
        val decor = screen.window.decorView
        val bubble = WindowInspector.getGlobalWindowViews()
            .filter { it !== decor }
            .firstNotNullOfOrNull { shownText(it, errors) } ?: return "ok=1|shown=0"
        val at = IntArray(2).also(bubble::getLocationOnScreen)
        val root = bubble.rootView
        val window = IntArray(2).also(root::getLocationOnScreen)
        return listOf(
            "ok=1",
            "shown=1",
            "focused=${edits.entries.firstOrNull { it.value.isFocused }?.key ?: "-"}",
            "text=${clean(bubble.text)}",
            "box=${at[0]},${at[1]},${at[0] + bubble.width},${at[1] + bubble.height}",
            "window=${window[0]},${window[1]},${window[0] + root.width},${window[1] + root.height}"
        ).joinToString("|")
    }

    private fun shownText(view: View, texts: Set<String>): TextView? = when (view) {
        is TextView -> view.takeIf { it.isShown && it.text.toString() in texts }
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { shownText(view.getChildAt(it), texts) }
        else -> null
    }

    private fun scrollRoot(value: String?): String {
        val y = value?.toIntOrNull()?.takeIf { it >= 0 } ?: return "error=value"
        val root = screen.findViewById<View>(R.id.root_scroll)
        root.scrollTo(0, y)
        return "ok=1|rootScroll=${root.scrollY}"
    }

    private fun thumbBox(name: String?): String {
        val id = SWITCHES[name] ?: return "error=switch"
        val switch = screen.findViewById<SwitchCompat>(id)
        val thumb = switch.thumbDrawable?.bounds ?: return "error=thumb"
        val track = switch.trackDrawable?.bounds ?: return "error=track"
        val at = IntArray(2).also(switch::getLocationOnScreen)
        return listOf(
            "ok=1",
            "thumb=${at[0] + thumb.left},${at[1] + thumb.top},${at[0] + thumb.right},${at[1] + thumb.bottom}",
            "track=${at[0] + track.left},${at[1] + track.top},${at[0] + track.right},${at[1] + track.bottom}",
            "checked=${flag(switch.isChecked)}"
        ).joinToString("|")
    }

    private fun focus(edit: EditText): Boolean {
        edit.requestFocus()
        return edit.isFocused
    }

    private fun done(name: String?): String {
        val id = FIELDS[name] ?: return "error=field"
        val edit = screen.findViewById<EditText>(id)
        if (!edit.isFocused) return "error=focus"
        edit.onEditorAction(EditorInfo.IME_ACTION_DONE)
        return "ok=1|text=${clean(edit.text)}"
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
        val id = TAPS[name] ?: return "error=tap"
        val view = screen.findViewById<View>(id) ?: return "error=missing"
        if (!view.isShown || !view.isEnabled) return "error=disabled"
        view.performClick()
        return "ok=1"
    }

    private fun file(path: String?, action: (Uri) -> Unit): String {
        if (path.isNullOrBlank()) return "error=path"
        action(Uri.fromFile(File(path)))
        return "ok=1"
    }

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
        const val OPEN = "open"
        const val WORK_LIMIT_MS = 30_000L

        var heldWork: WeakReference<MainWork>? = null
        var heldAt = 0L

        val FIELDS = mapOf(
            "rows" to R.id.number_of_rows,
            "columns" to R.id.number_of_columns,
            "margin" to R.id.margin,
            "x" to R.id.signature_position_x,
            "y" to R.id.signature_position_y,
            "name" to R.id.file_name
        )

        val SWITCHES = mapOf(
            "landscape" to R.id.landscape,
            "frame" to R.id.drawframe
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
            "signature" to R.id.add_signature,
            "emptyPage" to R.id.empty_page,
            "print" to R.id.print_pdf,
            "save" to R.id.save_pdf_file,
            "send" to R.id.send_pdf,
            "time" to R.id.add_time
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
            "bStart" to View.NO_ID,
            "bBottom" to View.NO_ID,
            "bEmpty" to R.id.empty_page,
            "bSign" to R.id.add_signature,
            "bPrint" to R.id.print_pdf,
            "bSave" to R.id.save_pdf_file,
            "bSend" to R.id.send_pdf,
            "bSelectAll" to View.NO_ID,
            "bDelete" to View.NO_ID,
            "bRotate" to View.NO_ID,
            "bPosition" to View.NO_ID
        )

        val LIST_PAGE_BUTTONS = setOf("bStart", "bBottom", "bSelectAll")

        val LIST_SELECTION_BUTTONS = setOf("bDelete", "bRotate", "bPosition")

        val CELL_TAPS = setOf("select", "rotate", "delete", "crop", "position")

        val CELL_PARTS = CELL_TAPS + "image"
    }
}
