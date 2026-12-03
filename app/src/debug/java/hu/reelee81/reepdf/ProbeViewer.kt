package hu.reelee81.reepdf

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import hu.reelee81.reepdf.viewer.ViewerEditQuestion
import hu.reelee81.reepdf.viewer.ViewerEditTool
import hu.reelee81.reepdf.viewer.ViewerState
import hu.reelee81.reepdf.viewer.ViewerTextPoint
import hu.reelee81.reepdf.viewer.ViewerWait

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
            "vwStroke" -> stroke(state)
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
            "vwSearch" -> search(state)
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
        ) + ProbeWindow.keys(screen)).joinToString("|")
    }

    private fun edit(state: ViewerState): String {
        if (state.layout == null || state.isWaiting) return "error=ready"
        state.startEditing()
        return if (state.editor.isActive) "ok=1" else "error=refused"
    }

    private fun stroke(state: ViewerState): String {
        val editor = state.editor
        if (!editor.isActive) return "error=editing"
        editor.selectTool(ViewerEditTool.PEN)
        editor.beginStroke(0, STROKE.first(), STROKE_STEP, STROKE_STEP)
        STROKE.drop(1).forEach(editor::extendStroke)
        editor.endStroke()
        return "ok=1|changes=${flag(editor.state.hasChanges)}"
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

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val STROKE_STEP = 1f
        const val PAD_STEP = 0.002f
        val STROKE = listOf(
            ViewerTextPoint(90f, 120f),
            ViewerTextPoint(150f, 90f),
            ViewerTextPoint(210f, 150f),
            ViewerTextPoint(270f, 95f),
            ViewerTextPoint(330f, 140f)
        )
        val PAD_STROKE = listOf(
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
