package hu.reelee81.reepdf

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import hu.reelee81.reepdf.viewer.SignaturePlacerState

class ProbePlacer(private val screen: SignaturePlacer) {
    fun run(intent: Intent): String = when (intent.getStringExtra(COMMAND)) {
        "placer" -> state()
        "placerSave" -> finish(save = true)
        "placerDiscard" -> finish(save = false)
        "placerSet" -> set(intent.getStringExtra(FIRST), intent.getStringExtra(SECOND))
        "placerBack" -> {
            back()
            "ok=1"
        }
        "placerOrient" -> ProbeWindow.orient(screen, intent.getStringExtra(FIRST))
        else -> "error=command"
    }

    private val placer: SignaturePlacerState?
        get() = ViewModelProvider(screen)[SignaturePlacerModel::class.java].state

    private fun state(): String {
        val state = placer ?: return "placer=1|ready=0"
        return (listOf(
            "placer=1",
            "ready=${flag(state.isReady)}",
            "x=${state.xMm}",
            "y=${state.yMm}",
            "asking=${flag(state.asking)}",
            "dialogs=${if (state.asking) "question" else "none"}",
            "panels=none"
        ) + place(state) + ProbeWindow.keys(screen)).joinToString("|")
    }

    private fun place(state: SignaturePlacerState): List<String> {
        val view = state.surface.viewport
        val surface = ProbeSurface.box(screen, view, bottomGap = false)
        return listOf(
            "surface=${ProbeSurface.text(view, surface)}",
            "signBox=${ProbeSurface.onScreen(surface, state.signatureOnScreen())}"
        )
    }

    private fun finish(save: Boolean): String {
        val state = placer ?: return "error=state"
        if (!state.isReady) return "error=ready"
        if (save) screen.onSave() else screen.onDiscard()
        return "ok=1"
    }

    private fun set(x: String?, y: String?): String {
        val state = placer ?: return "error=state"
        if (!state.isReady) return "error=ready"
        val xMm = x?.toFloatOrNull() ?: return "error=x"
        val yMm = y?.toFloatOrNull() ?: return "error=y"
        state.resume(xMm, yMm, question = false, spot = null)
        return "ok=1|" + state()
    }

    private fun back() {
        screen.onBack()
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
    }
}
