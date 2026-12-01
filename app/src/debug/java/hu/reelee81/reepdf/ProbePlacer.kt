package hu.reelee81.reepdf

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import hu.reelee81.reepdf.viewer.SignaturePlacerState

class ProbePlacer(private val screen: SignaturePlacer) {
    fun run(intent: Intent): String = when (intent.getStringExtra(COMMAND)) {
        "placer" -> state()
        "placerSave" -> finish(save = true)
        "placerDiscard" -> finish(save = false)
        else -> "error=command"
    }

    private val placer: SignaturePlacerState?
        get() = ViewModelProvider(screen)[SignaturePlacerModel::class.java].state

    private fun state(): String {
        val state = placer ?: return "placer=1|ready=0"
        return listOf(
            "placer=1",
            "ready=${flag(state.isReady)}",
            "x=${state.xMm}",
            "y=${state.yMm}",
            "asking=${flag(state.asking)}"
        ).joinToString("|")
    }

    private fun finish(save: Boolean): String {
        val state = placer ?: return "error=state"
        if (!state.isReady) return "error=ready"
        if (save) screen.onSave() else screen.onDiscard()
        return "ok=1"
    }

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private companion object {
        const val COMMAND = "k"
    }
}
