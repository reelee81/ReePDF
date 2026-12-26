package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.SharedFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    internal var reads: IncomingFiles? = null

    val isCancelled: Boolean
        get() = works.current !== this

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

    private val arrived = ArrayDeque<IncomingFiles>()

    private val arrivals = MutableStateFlow(0)

    val waiting: StateFlow<Int> = arrivals.asStateFlow()

    internal val waitingFiles: List<IncomingFiles>
        get() = listOfNotNull(current?.reads) + arrived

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

    fun receive(files: IncomingFiles) {
        arrived += files
        arrivals.value = arrived.size
    }

    private val mayTakeWaiting: Boolean
        get() = mayStart && screen.operations.busy().takesIncoming && !screen.startup.hasResults

    internal fun takeWaiting() {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            while (true) {
                waiting.first { it > 0 }
                if (!mayTakeWaiting) screen.operations.awaitStart(::mayTakeWaiting)
                start(kind(arrived.first())) { work -> read(work, nextWaiting()) }
            }
        }
    }

    private fun kind(files: IncomingFiles): MainWorkKind = when (files) {
        is SharedFiles, is ChosenFile -> MainWorkKind.READING_FILE
        is ChosenSignature -> MainWorkKind.SIGNATURE_IMAGE
        is ChosenSettings -> if (files.saves) MainWorkKind.SETTINGS_SAVE else MainWorkKind.SETTINGS_LOAD
    }

    private suspend fun read(work: MainWork, files: IncomingFiles) {
        work.reads = files
        shell.readFiles(work, files)
    }

    private fun nextWaiting(): IncomingFiles {
        val files = arrived.removeFirst()
        arrivals.value = arrived.size
        return files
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
