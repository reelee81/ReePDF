package hu.reelee81.reepdf

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import hu.reelee81.reepdf.viewer.PageCropperState

class ProbeCropper(private val screen: PageCropper) {
    fun run(intent: Intent): String = when (intent.getStringExtra(COMMAND)) {
        "cropper" -> state()
        "cropperSet" -> set(intent.getStringExtra(FIRST), intent.getStringExtra(SECOND))
        "cropperSave" -> save()
        "cropperBack" -> {
            back()
            "ok=1"
        }
        "cropperDiscard" -> discard()
        "cropperOrient" -> ProbeWindow.orient(screen, intent.getStringExtra(FIRST))
        else -> "error=command"
    }

    private val cropper: PageCropperState?
        get() = ViewModelProvider(screen)[PageCropperModel::class.java].state

    private fun state(): String {
        val state = cropper ?: return "cropper=1|ready=0"
        val frame = state.frame
        return (listOf(
            "cropper=1",
            "ready=${flag(state.isReady)}",
            "frame=${frame.left},${frame.top},${frame.right},${frame.bottom}",
            "all=${flag(state.allPages)}",
            "asking=${flag(state.asking)}",
            "dialogs=${if (state.asking) "question" else "none"}",
            "panels=none",
            "page=${state.pageOnScreen()?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "-"}",
            "view=${state.surface.viewport?.let { "${it.width},${it.height}" } ?: "-"}"
        ) + place(state) + ProbeWindow.keys(screen)).joinToString("|")
    }

    private fun place(state: PageCropperState): List<String> {
        val view = state.surface.viewport
        val surface = ProbeSurface.box(screen, view, bottomGap = false)
        return listOf(
            "surface=${ProbeSurface.text(view, surface)}",
            "frameBox=${ProbeSurface.onScreen(surface, state.frameOnScreen())}"
        )
    }

    private fun set(frame: String?, all: String?): String {
        val state = cropper ?: return "error=state"
        if (!state.isReady) return "error=ready"
        val values = frame?.split(',')?.mapNotNull(String::toFloatOrNull)?.takeIf { it.size == 4 } ?: return "error=frame"
        state.resume(values[0], values[1], values[2], values[3], all = all == "1", question = false, spot = null)
        return "ok=1|" + state()
    }

    private fun save(): String {
        val state = cropper ?: return "error=state"
        if (!state.isReady) return "error=ready"
        screen.onSave()
        return "ok=1"
    }

    private fun back() {
        screen.onBack()
    }

    private fun discard(): String {
        if (cropper?.isReady != true) return "error=ready"
        screen.onDiscard()
        return "ok=1"
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
    }
}
