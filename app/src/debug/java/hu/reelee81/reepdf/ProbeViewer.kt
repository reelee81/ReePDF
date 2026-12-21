package hu.reelee81.reepdf

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.ViewModelProvider
import hu.reelee81.reepdf.core.LineDirection
import hu.reelee81.reepdf.viewer.ViewerEditQuestion
import hu.reelee81.reepdf.viewer.ViewerEditTool
import hu.reelee81.reepdf.viewer.ViewerFramedMark
import hu.reelee81.reepdf.viewer.ViewerSelection
import hu.reelee81.reepdf.viewer.ViewerState
import hu.reelee81.reepdf.viewer.ViewerTextPoint
import hu.reelee81.reepdf.viewer.ViewerWait
import java.util.Locale
import kotlin.math.roundToInt

class ProbeViewer(private val screen: PdfViewer) {
    private val model: PdfViewerModel
        get() = ViewModelProvider(screen)[PdfViewerModel::class.java]

    fun run(intent: Intent): String {
        val command = intent.getStringExtra(COMMAND)
        val state = model.state ?: return if (command == "viewer") "viewer=1|ready=0" else "error=state"
        val first = intent.getStringExtra(FIRST)
        return when (command) {
            "viewer" -> state(state)
            "vwEdit" -> edit(state)
            "vwStroke" -> stroke(state, first)
            "vwBack" -> {
                back()
                "ok=1"
            }
            "vwClose" -> {
                close()
                "ok=1"
            }
            "vwEraseAll" -> eraseAll(state)
            "vwPad" -> pad(state, first)
            "vwPadDraw" -> padDraw(state)
            "vwPadOk" -> padOk(state)
            "vwDelete" -> delete(state, first)
            "vwDeleteOk" -> deleteOk(state)
            "vwHold" -> ProbeViewerHold.holdSave(state)
            "vwSave" -> save(state)
            "vwReopen" -> ProbeViewerHold.reopen(state, model.file?.absolutePath)
            "vwStep" -> ProbeViewerHold.step(state)
            "vwOrient" -> ProbeWindow.orient(screen, first)
            "vwNight" -> ProbeWindow.night(screen, first)
            "vwSearch" -> search(state)
            "vwPageBox" -> pageBox(state, first)
            "vwFrame" -> frame(state)
            "vwTool" -> tool(state, first, intent.getStringExtra(SECOND))
            "vwTyped" -> ProbeTyped(screen, state).state()
            "vwField" -> ProbeTyped(screen, state).fieldInfo()
            "vwTypedCaret" -> ProbeTyped(screen, state).caret(first)
            "vwTypedMarks" -> ProbeTyped(screen, state).marks()
            "vwType" -> ProbeTyped(screen, state).type(Uri.decode(first.orEmpty()))
            "vwKey" -> ProbeTyped(screen, state).key(first, intent.getStringExtra(SECOND), intent.getStringExtra(THIRD))
            "vwKeyboard" -> ProbeTyped(screen, state).keyboard(first)
            "vwClip" -> ProbeTyped(screen, state).clipboard()
            "vwClipSet" -> ProbeTyped(screen, state).setClipboard(Uri.decode(first.orEmpty()))
            "vwClipClear" -> ProbeTyped(screen, state).clearClipboard()
            else -> "error=command"
        }
    }

    private fun state(state: ViewerState): String {
        val editor = state.editor
        val signatures = editor.signatures
        val pad = signatures.pad
        val wait = when (state.waitReason) {
            ViewerWait.Reason.OPENING -> "opening"
            ViewerWait.Reason.OPENING_EDITED -> "edited"
            ViewerWait.Reason.SAVING_EDITS -> "saving"
            null -> "none"
        }
        val dialogs = listOfNotNull(
            when (editor.question) {
                ViewerEditQuestion.EXIT -> "exitQuestion"
                ViewerEditQuestion.ERASE_ALL -> "eraseAllQuestion"
                null -> null
            },
            pad?.let { "signaturePad" },
            signatures.deleting?.let { "deleteQuestion" },
            "wait".takeIf { state.isWaiting && state.waitRevealed }
        ).joinToString(",").ifEmpty { "none" }
        return (listOf(
            "viewer=1",
            "ready=${flag(state.layout != null && !state.isWaiting)}",
            "editing=${flag(editor.isActive)}",
            "changes=${flag(editor.state.hasChanges)}",
            "tool=${editor.settings.tool.name}",
            "paused=${flag(editor.paused)}",
            "row=${flag(editor.rowOpen)}",
            "panel=${editor.panel?.name ?: "none"}",
            "undo=${flag(editor.canUndo)}",
            "redo=${flag(editor.canRedo)}",
            "search=${flag(state.search.isActive)}",
            "searchText=${Uri.encode(state.search.query).ifEmpty { "-" }}",
            "searchHits=${state.search.total}",
            "sel=${flag(state.selection.isActive)}",
            "selMade=${state.selection.madeCount}",
            "windowFocus=${flag(screen.hasWindowFocus())}",
            "question=${editor.question?.name ?: "none"}",
            "pad=${pad?.slot ?: "none"}",
            "padEmpty=${pad?.let { flag(it.isEmpty) } ?: "-"}",
            "saved=${signatures.saved.joinToString("") { flag(it != null) }}",
            "deleting=${signatures.deleting ?: "none"}",
            "wait=$wait",
            "waitShown=${flag(state.waitRevealed)}",
            "held=${flag(ProbeViewerHold.held)}",
            "dialogs=$dialogs",
            "panels=none"
        ) + place(state) + tools(state) + ProbeWindow.keys(screen)).joinToString("|")
    }

    private fun place(state: ViewerState): List<String> {
        val view = state.viewport
        val surface = ProbeSurface.box(screen, view, state.bottomGap)
        val page = state.currentPage
        return listOf(
            "surface=${ProbeSurface.text(view, surface)}",
            "curPage=$page",
            "pageBox=${ProbeSurface.onScreen(surface, pageRect(state, page))}",
            "zoom=${state.resumeState().spot?.zoom?.let { "%.3f".format(Locale.ROOT, it) } ?: "-"}",
            "selStart=${pageHandle(state, ViewerSelection.Handle.START)}",
            "selEnd=${pageHandle(state, ViewerSelection.Handle.END)}",
            "selTurn=${listOf(state.selection.startHandle(), state.selection.endHandle()).joinToString(",") { turn(it?.along) }}"
        )
    }

    fun drawnHandles(): String {
        val state = model.state ?: return "-"
        return ViewerSelection.Handle.entries.map { handle(state, it) }.filter { it != "-" }.joinToString(";").ifEmpty { "-" }
    }

    private fun pageHandle(state: ViewerState, kind: ViewerSelection.Handle): String = if (state.editor.isActive) "-" else handle(state, kind)

    private fun handle(state: ViewerState, kind: ViewerSelection.Handle): String {
        val surface = ProbeSurface.box(screen, state.viewport, state.bottomGap) ?: return "-"
        val center = state.handleCenter(kind, HANDLE_RADIUS_DP * screen.resources.displayMetrics.density) ?: return "-"
        return "${surface.left + center.x.roundToInt()},${surface.top + center.y.roundToInt()}"
    }

    private fun tools(state: ViewerState): List<String> {
        val settings = state.editor.settings
        val pad = state.editor.signatures.pad
        return listOf(
            "color=#%06X".format(Locale.ROOT, settings.color(settings.swatchTool) and 0xFFFFFF),
            "mark=${settings.formSymbol.name}",
            "underline=${settings.underlineStyle.name}",
            "padStrokes=${pad?.strokes?.size ?: "-"}",
            "padWidth=${pad?.width ?: "-"}"
        )
    }

    private fun pageRect(state: ViewerState, page: Int): Rect? {
        val pages = state.layout ?: return null
        if (page !in 0 until pages.pageCount) return null
        return state.screenRect(page, Rect(0f, 0f, pages.width(page).toFloat(), pages.height(page).toFloat()))
    }

    private fun pageBox(state: ViewerState, page: String?): String {
        val index = page?.toIntOrNull() ?: return "error=page"
        val view = state.viewport ?: return "error=ready"
        val surface = ProbeSurface.box(screen, view, state.bottomGap) ?: return "error=surface"
        val shown = pageRect(state, index) ?: return "error=page"
        return "ok=1|box=${ProbeSurface.onScreen(surface, shown)}"
    }

    private fun frame(state: ViewerState): String {
        val editor = state.editor
        val framed = editor.framed
        val page = framed?.mark?.page ?: state.currentPage
        val shown = framed?.box?.let { state.screenRect(page, Rect(it[0], it[1], it[2], it[3])) }
        val surface = ProbeSurface.box(screen, state.viewport, state.bottomGap)
        return listOf(
            "ok=1",
            "framed=${flag(framed != null)}",
            "page=$page",
            "kind=${framed?.mark?.kind?.name ?: "-"}",
            "color=${framed?.mark?.let { "#%06X".format(Locale.ROOT, it.color and 0xFFFFFF) } ?: "-"}",
            "points=${framed?.body?.let(::points) ?: "-"}",
            "frame=${framed?.box?.let(::points) ?: "-"}",
            "box=${ProbeSurface.onScreen(surface, shown)}",
            "added=${editor.addedMarks(page).joinToString(";") { "${it.kind.name}@${points(ViewerFramedMark.boxOf(it))}" }.ifEmpty { "-" }}",
            "undo=${editor.undoSteps}",
            "density=${"%.4f".format(Locale.ROOT, screen.resources.displayMetrics.density)}",
            "scale=${state.viewport?.zoom?.let { "%.4f".format(Locale.ROOT, it) } ?: "-"}"
        ).joinToString("|")
    }

    private fun points(box: FloatArray): String = box.joinToString(",") { "%.3f".format(Locale.ROOT, it) }

    private fun edit(state: ViewerState): String {
        if (state.layout == null || state.isWaiting) return "error=ready"
        state.startEditing()
        return if (state.editor.isActive) "ok=1" else "error=refused"
    }

    private fun tool(state: ViewerState, name: String?, panel: String?): String {
        val editor = state.editor
        val tool = ViewerEditTool.entries.firstOrNull { it.name == name } ?: return "error=tool"
        if (!editor.isActive) return "error=editing"
        editor.selectTool(tool)
        if (editor.settings.tool != tool) return "error=refused"
        if (panel == PANEL) {
            if (!editor.rowOpen) editor.tapGroup()
            editor.tapTool(tool)
        }
        return "ok=1|tool=${tool.name}"
    }

    private fun stroke(state: ViewerState, where: String?): String {
        val editor = state.editor
        if (!editor.isActive) return "error=editing"
        val points = when (where) {
            null -> STROKE
            CENTER -> centered(state) ?: return "error=ready"
            else -> return "error=where"
        }
        editor.selectTool(ViewerEditTool.PEN)
        editor.beginStroke(0, points.first(), STROKE_STEP, STROKE_STEP)
        points.drop(1).forEach(editor::extendStroke)
        editor.endStroke()
        return "ok=1|changes=${flag(editor.state.hasChanges)}"
    }

    private fun centered(state: ViewerState): List<ViewerTextPoint>? {
        val pages = state.layout ?: return null
        val dx = (pages.width(0) / 2).toFloat() - (STROKE.minOf { it.x } + STROKE.maxOf { it.x }) / 2
        val dy = (pages.height(0) / 2).toFloat() - (STROKE.minOf { it.y } + STROKE.maxOf { it.y }) / 2
        return STROKE.map { ViewerTextPoint(it.x + dx, it.y + dy) }
    }

    private fun back() {
        screen.onBack()
    }

    private fun close() {
        screen.finish()
    }

    private fun eraseAll(state: ViewerState): String {
        if (!state.editor.isActive) return "error=editing"
        state.editor.closePanel()
        state.editor.question = ViewerEditQuestion.ERASE_ALL
        return "ok=1"
    }

    private fun pad(state: ViewerState, slot: String?): String {
        val chosen = slot?.toIntOrNull() ?: return "error=slot"
        state.editor.openSignaturePad(chosen)
        return if (state.editor.signatures.pad?.slot == chosen) "ok=1" else "error=refused"
    }

    private fun padDraw(state: ViewerState): String {
        val pad = state.editor.signatures.pad ?: return "error=pad"
        val (x, y) = PAD_STROKE.first()
        pad.begin(x, y, PAD_STEP)
        PAD_STROKE.drop(1).dropLast(1).forEach { (px, py) -> pad.extend(px, py) }
        PAD_STROKE.last().let { (px, py) -> pad.end(px, py) }
        return "ok=1|empty=${flag(pad.isEmpty)}"
    }

    private fun padOk(state: ViewerState): String {
        val slot = state.editor.signatures.pad?.slot ?: return "error=pad"
        state.editor.confirmSignaturePad()
        return if (state.editor.signatures.saved.getOrNull(slot) != null) "ok=1" else "error=refused"
    }

    private fun delete(state: ViewerState, slot: String?): String {
        val chosen = slot?.toIntOrNull() ?: return "error=slot"
        state.editor.signatures.askDelete(chosen)
        return if (state.editor.signatures.deleting == chosen) "ok=1" else "error=refused"
    }

    private fun deleteOk(state: ViewerState): String {
        if (state.editor.signatures.deleting == null) return "error=closed"
        state.editor.signatures.confirmDelete()
        return "ok=1"
    }

    private fun search(state: ViewerState): String {
        if (state.layout == null || state.isWaiting) return "error=ready"
        state.startSearch()
        return if (state.search.isActive) "ok=1" else "error=refused"
    }

    private fun save(state: ViewerState): String {
        if (!state.editor.isActive || state.isWaiting) return "error=ready"
        state.saveEdits()
        return "ok=1"
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    companion object {
        fun turn(along: LineDirection?): String = along?.let { "%.1f".format(Locale.ROOT, it.degrees) } ?: "-"

        private const val COMMAND = "k"
        private const val FIRST = "a"
        private const val SECOND = "b"
        private const val THIRD = "c"
        private const val CENTER = "center"
        private const val PANEL = "panel"
        private const val STROKE_STEP = 1f
        private const val PAD_STEP = 0.002f
        private const val HANDLE_RADIUS_DP = 12f
        private val STROKE = listOf(
            ViewerTextPoint(90f, 120f),
            ViewerTextPoint(150f, 90f),
            ViewerTextPoint(210f, 150f),
            ViewerTextPoint(270f, 95f),
            ViewerTextPoint(330f, 140f)
        )
        private val PAD_STROKE = listOf(
            0.10f to 0.25f,
            0.20f to 0.10f,
            0.30f to 0.30f,
            0.42f to 0.12f,
            0.55f to 0.28f,
            0.68f to 0.10f,
            0.80f to 0.30f,
            0.90f to 0.18f
        )
    }
}
