package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainOwnScreens internal constructor(
    private val scope: CoroutineScope,
    private val shell: MainOwnShell,
    private val messages: MainScreenShell,
    private val work: MainOperationShell,
    private val listShell: MainListShell,
    private val screen: MainScreenState
) {
    private var stopPause: (() -> Unit)? = null

    var shown: MainOwnScreen? by mutableStateOf(null)
        private set

    var wasOpen by mutableStateOf(false)
        private set

    var switches = 0
        private set

    val isOpen: Boolean
        get() = shown != null

    val pausesTouch: Boolean
        get() = stopPause != null

    fun openViewer(request: MainViewerRequest) = open { jobs -> MainOwnViewer(this, shell, jobs, request, saved = null) }

    fun openCropper(slot: Int) {
        if (!screen.operations.canStart(MainStarter.USER)) return
        val list = screen.list
        val start = list.cropperStart(slot) ?: return
        val request = MainCropperRequest(list.group(slot), start)
        open { jobs -> MainOwnCropper(this, shell, jobs, request, saved = null) }
    }

    fun openPlacer(request: MainPlacerRequest) = open { jobs -> MainOwnPlacer(this, shell, jobs, request, saved = null) }

    fun trimMemory() {
        shown?.trimMemory()
    }

    internal fun restore(saved: MainOwnSaved) = open { jobs ->
        when (saved) {
            is MainOwnSaved.Viewer -> MainOwnViewer(this, shell, jobs, saved.request, saved)
            is MainOwnSaved.Cropper -> MainOwnCropper(this, shell, jobs, saved.request, saved)
            is MainOwnSaved.Placer -> MainOwnPlacer(this, shell, jobs, saved.request, saved)
        }
    }

    internal fun back() {
        val open = shown ?: return
        if (!open.handleBack()) close(open)
    }

    internal fun close(closing: MainOwnScreen) {
        if (shown !== closing) return
        shell.leaveFields()
        closing.forget()
        end(closing)
        show(null)
        shell.switched(null)
        pauseTouch()
        screen.ownClosed { closing.deliver(screen.startup, work) }
    }

    internal fun destroyed() {
        shown?.let(::end)
    }

    private fun open(create: (CoroutineScope) -> MainOwnScreen) {
        if (screen.isEnded || screen.isAway) return
        val opened = create(CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job])))
        show(opened)
        wasOpen = true
        shell.leaveFields()
        screen.ownOpened()
        shell.switched(opened)
        pauseTouch()
        opened.scope.launch { opened.waitingFiles.follow(screen.works.waiting) { close(opened) } }
        opened.scope.launch {
            messages.tell(snapshotFlow { opened.failure }.filterNotNull().first())
            close(opened)
        }
    }

    private fun show(next: MainOwnScreen?) {
        shown = next
        switches++
    }

    private fun end(ending: MainOwnScreen) {
        ending.release()
        ending.scope.cancel()
    }

    private fun pauseTouch() {
        stopPause?.invoke()
        stopPause = listShell.after(TOUCH_PAUSE_MS) { stopPause = null }
    }

    companion object {
        const val TOUCH_PAUSE_MS = 300L
    }
}
