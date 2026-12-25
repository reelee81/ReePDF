package hu.reelee81.reepdf

import android.content.Intent
import hu.reelee81.reepdf.viewer.MainOwnCropper
import hu.reelee81.reepdf.viewer.PageCropperState

class ProbeCropper(private val screen: MainActivity, private val own: MainOwnCropper) {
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

    private fun state(): String {
        val state = own.state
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
        val state = own.state
        if (!state.isReady) return "error=ready"
        val values = frame?.split(',')?.mapNotNull(String::toFloatOrNull)?.takeIf { it.size == 4 } ?: return "error=frame"
        state.resume(values[0], values[1], values[2], values[3], all = all == "1", question = false, spot = null)
        return "ok=1|" + state()
    }

    private fun save(): String {
        if (!own.state.isReady) return "error=ready"
        own.onSave()
        return "ok=1"
    }

    private fun back() {
        own.onBack()
    }

    private fun discard(): String {
        if (!own.state.isReady) return "error=ready"
        own.onDiscard()
        return "ok=1"
    }

    private fun flag(value: Boolean): String = ProbeWindow.flag(value)

    private companion object {
        const val COMMAND = "k"
        const val FIRST = "a"
        const val SECOND = "b"
    }
}
