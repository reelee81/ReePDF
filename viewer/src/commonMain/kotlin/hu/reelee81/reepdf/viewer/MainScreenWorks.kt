package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class MainWorkKind(internal val cancellable: Boolean) {
    READING_FILE(true),
    SIGNATURE_IMAGE(true),
    PROFILE_SAVE(false),
    PROFILE_LOAD(false),
    SETTINGS_SAVE(true),
    SETTINGS_LOAD(true),
    MOMENTARY(false)
}

class MainWork internal constructor(val kind: MainWorkKind, private val works: MainScreenWorks) {
    var cancelEnabled by mutableStateOf(kind.cancellable)
        private set

    internal var revealed by mutableStateOf(false)

    internal var job: Job? = null

    internal var stopReveal: (() -> Unit)? = null

    fun cancellable(enabled: Boolean) {
        cancelEnabled = enabled
    }

    fun proceed(start: () -> Unit): Boolean = works.proceed(this, start)

    suspend fun awaitStart(starter: MainStarter) = works.awaitStart(this, starter)

    suspend fun askInputPassword(fileName: String, wrong: Boolean): String? = works.askInputPassword(this, fileName, wrong)

    suspend fun askOutputPassword(accepts: (String) -> Boolean): String? = works.askOutputPassword(this, accepts)
}

class MainScreenWorks internal constructor(
    private val scope: CoroutineScope,
    private val shell: MainStartupShell,
    private val listShell: MainListShell,
    private val screen: MainScreenState
) {
    var current: MainWork? by mutableStateOf(null)
        private set

    private var proceeding: MainWork? = null

    val isWorking: Boolean
        get() = current != null

    val mayStart: Boolean
        get() = !screen.isEnded && screen.operations.busy().startsWork

    val windowShown: Boolean
        get() = current?.revealed == true && screen.dialogs.reachable.isEmpty()

    internal val opening: MainWork?
        get() = proceeding?.takeIf { it === current }

    internal val continues: Boolean
        get() = opening != null

    fun start(kind: MainWorkKind, block: suspend (MainWork) -> Unit): Boolean {
        if (!mayStart) return false
        val work = MainWork(kind, this)
        current = work
        reveal(work)
        work.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block(work)
            } finally {
                end(work)
            }
        }
        return true
    }

    fun startWhenFree(kind: MainWorkKind, block: suspend (MainWork) -> Unit) {
        screen.operations.startWhenFree(MainStarter.RESULT) { start(kind, block) }
    }

    private val mayTakeWaiting: Boolean
        get() = mayStart && screen.operations.busy().takesIncoming && !screen.startup.hasResults

    internal fun takeWaiting() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            do {
                shell.waitingFiles.first { it > 0 }
                if (!mayTakeWaiting) screen.operations.awaitStart(::mayTakeWaiting)
            } while (readWaiting())
        }
    }

    private fun readWaiting(): Boolean {
        var taken = false
        start(MainWorkKind.READING_FILE) { work ->
            val files = shell.takeWaiting() ?: return@start
            taken = true
            shell.readShared(work, files)
        }
        return taken
    }

    fun cancelPressed() {
        val work = current ?: return
        if (!work.cancelEnabled) return
        end(work)
        work.job?.cancel()
    }

    internal fun ownWindowsChanged(work: MainWork, open: Boolean) {
        if (current !== work) return
        hide(work)
        if (!open) reveal(work)
    }

    private fun reveal(work: MainWork) {
        work.stopReveal = listShell.after(ViewerWait.REVEAL_MS) {
            if (current === work) work.revealed = true
        }
    }

    private fun hide(work: MainWork) {
        work.stopReveal?.invoke()
        work.stopReveal = null
        work.revealed = false
    }

    internal fun proceed(work: MainWork, start: () -> Unit): Boolean {
        if (current !== work) return false
        continuing(work, start)
        return true
    }

    internal suspend fun awaitStart(work: MainWork, starter: MainStarter) {
        val operations = screen.operations
        operations.awaitStart { current !== work || continuing(work) { operations.canStart(starter) } }
    }

    internal suspend fun askInputPassword(work: MainWork, fileName: String, wrong: Boolean): String? =
        screen.dialogs.askInputPassword(fileName, wrong) { dialog -> openOwn(work, dialog) }

    internal suspend fun askOutputPassword(work: MainWork, accepts: (String) -> Boolean): String? =
        screen.dialogs.askOutputPassword(accepts) { dialog -> openOwn(work, dialog) }

    private fun openOwn(work: MainWork, dialog: MainScreenDialog) {
        proceed(work) { screen.dialogs.open(dialog) }
    }

    private inline fun <T> continuing(work: MainWork, block: () -> T): T {
        val previous = proceeding
        proceeding = work
        try {
            return block()
        } finally {
            proceeding = previous
        }
    }

    private fun end(work: MainWork) {
        if (current !== work) return
        current = null
        hide(work)
    }
}
