package hu.reelee81.reepdf

import hu.reelee81.reepdf.viewer.ViewerEditPlan
import hu.reelee81.reepdf.viewer.ViewerEditSaveResult
import hu.reelee81.reepdf.viewer.ViewerState
import hu.reelee81.reepdf.viewer.ViewerWait
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

object ProbeViewerHold {
    private val LIMIT = 60.seconds

    @Volatile
    private var gate: CompletableDeferred<Unit>? = null

    val held: Boolean
        get() = gate != null

    fun holdSave(state: ViewerState): String {
        val real = state.editSaver ?: return "error=saver"
        if (real is HeldSaver) return "error=held"
        state.editSaver = HeldSaver(state, real)
        return "ok=1"
    }

    fun reopen(state: ViewerState, path: String?): String {
        if (path == null) return "error=file"
        if (state.isWaiting || state.layout == null) return "error=busy"
        state.open(ViewerWait.Reason.OPENING, state.currentPage) {
            pass()
            AndroidViewerDocument.open(path)
        }
        return "ok=1"
    }

    fun step(state: ViewerState): String {
        val opened = gate
        if (opened == null) {
            (state.editSaver as? HeldSaver)?.release()
            return "ok=1|was=0"
        }
        opened.complete(Unit)
        return "ok=1|was=1"
    }

    private suspend fun pass() {
        val opened = CompletableDeferred<Unit>()
        gate = opened
        try {
            withTimeoutOrNull(LIMIT) { opened.await() }
        } finally {
            if (gate === opened) gate = null
        }
    }

    private class HeldSaver(
        private val state: ViewerState,
        private val real: suspend (ViewerEditPlan) -> ViewerEditSaveResult
    ) : suspend (ViewerEditPlan) -> ViewerEditSaveResult {
        override suspend fun invoke(plan: ViewerEditPlan): ViewerEditSaveResult = try {
            pass()
            when (val result = real(plan)) {
                is ViewerEditSaveResult.Saved -> ViewerEditSaveResult.Saved {
                    pass()
                    result.opener()
                }
                else -> result
            }
        } finally {
            release()
        }

        fun release() {
            if (state.editSaver === this) state.editSaver = real
        }
    }
}
