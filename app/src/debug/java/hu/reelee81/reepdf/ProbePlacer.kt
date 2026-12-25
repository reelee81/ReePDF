package hu.reelee81.reepdf

import android.content.Intent
import hu.reelee81.reepdf.viewer.MainOwnPlacer
import hu.reelee81.reepdf.viewer.SignaturePlacerState

class ProbePlacer(private val screen: MainActivity, private val own: MainOwnPlacer) {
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

    private fun state(): String {
        val state = own.state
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
        if (!own.state.isReady) return "error=ready"
        if (save) own.onSave() else own.onDiscard()
        return "ok=1"
    }

    private fun set(x: String?, y: String?): String {
        val state = own.state
        if (!state.isReady) return "error=ready"
        val xMm = x?.toFloatOrNull() ?: return "error=x"
        val yMm = y?.toFloatOrNull() ?: return "error=y"
        state.resume(xMm, yMm, question = false, spot = null)
        return "ok=1|" + state()
    }

    private fun back() {
        own.onBack()
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
    }
}
