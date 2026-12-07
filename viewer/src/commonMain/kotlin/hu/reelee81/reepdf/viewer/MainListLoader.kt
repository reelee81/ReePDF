package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.ProgressMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

internal class MainListLoader(
    private val scope: CoroutineScope,
    private val screen: MainScreenState,
    private val work: MainOperationShell,
    private val shell: MainScreenShell,
    private val listShell: MainListShell,
    private val backup: MainOperationBackup,
    private val ending: () -> Boolean
) {
    private var generation = 0L
    private var readers = 0

    val reading: Boolean
        get() = readers > 0

    internal fun reload(reload: MainReload, heading: MainListSpot, onStarted: (() -> Unit)?) {
        val run = Run(++generation, reload.thumbnailsFrom, heading, onStarted)
        screen.operations.reloadStarted(reload.thumbnailsFrom)
        run.holdsUnlock = work.holdUnlock()
        clear()
        val list = screen.list
        list.reloadStarted()
        val per = list.per
        val layout = list.mapping
        readers++
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                run.load(reload, per, layout)
            } finally {
                readers--
            }
        }
    }

    internal fun drop() {
        generation++
    }

    internal fun clear() {
        val list = screen.list
        val shown = list.count
        list.clear()
        if (shown > 0) listShell.removedAll(shown)
    }

    private inner class Run(
        private val id: Long,
        private val from: Int?,
        private val heading: MainListSpot,
        private val onStarted: (() -> Unit)?
    ) {
        var holdsUnlock = false
        private var released = false
        private var range: IntRange? = null
        private val pending = LinkedHashSet<String>()
        private var waited = 0
        private var start = from
        private var lastPending = Int.MAX_VALUE
        private var lastProgressAt = 0L
        private var stopTimeout: (() -> Unit)? = null
        private var stopWatchdog: (() -> Unit)? = null
        private var unwatch: (() -> Unit)? = null

        private val current: Boolean
            get() = id == generation

        suspend fun load(reload: MainReload, per: Int, layout: NupConfig) {
            val list = screen.list
            val cells = work.readCells(reload, per, layout)
            if (!list.loadedWithArrays(cells) { current }) {
                release()
                return
            }
            if (cells.groups == 0) {
                list.reached(heading)
                shell.showButtons()
                release()
                return
            }
            listShell.inserted(cells.groups)
            listShell.later(::show)
            shell.showButtons()
        }

        private fun show() {
            val list = screen.list
            heading.first?.let { listShell.scrollTo(it, heading.offset) }
            heading.selected?.let { selected ->
                for (slot in list.restoreSelection(selected)) listShell.changed(slot..slot)
                shell.showButtons()
            }
            list.reached(heading)

            stopTimeout = listShell.after(TIMEOUT_MS) {
                if (!ending() && !released && current) release()
            }
            lastProgressAt = listShell.now
            stopWatchdog = listShell.after(WATCHDOG_MS, ::watch)
            unwatch = listShell.watchLayout(::laidOut) ?: run {
                release()
                null
            }
        }

        private fun watch() {
            if (ending() || released) return
            if (!current) {
                release()
                return
            }
            val now = listShell.now
            val range = range
            if (range == null) {
                listShell.redraw()
            } else {
                dropReady()
                count()
                if (pending.isEmpty()) {
                    release()
                    return
                }
                if (pending.size < lastPending) {
                    lastPending = pending.size
                    lastProgressAt = now
                }
                screen.thumbnails.prefetch(range)
            }
            if (now - lastProgressAt >= STALL_MS) {
                release()
                return
            }
            stopWatchdog = listShell.after(WATCHDOG_MS, ::watch)
        }

        private fun laidOut(): Boolean {
            if (released) return true
            if (!current) {
                release()
                return true
            }
            val shown = listShell.visible() ?: return false
            unwatch = null

            listShell.changed(shown)

            val thumbnails = screen.thumbnails
            val window = thumbnails.window(shown.first, shown.last)
            if (window.isEmpty()) {
                release()
                return true
            }
            range = window
            thumbnails.prefetch(window)

            pending.clear()
            for (slot in window) pending += thumbnails.key(slot)
            dropReady()
            if (pending.isEmpty()) {
                release()
                return true
            }
            waited = pending.size
            start = from?.let { ProgressMath.thumbnailPhaseStart(it, screen.operations.percentShown) }
            count()

            thumbnails.arrived = ::arrived

            dropReady()
            count()
            if (pending.isEmpty()) release()
            return true
        }

        private fun arrived(key: String) {
            if (released || !current) return
            if (!pending.remove(key)) return
            count()
            if (pending.isEmpty()) listShell.later(::release)
        }

        private fun dropReady() {
            val thumbnails = screen.thumbnails
            pending.removeAll(thumbnails::isReady)
        }

        private fun count() {
            val from = start ?: return
            if (waited == 0 || !current) return
            screen.operations.thumbnailsCounted(ProgressMath.thumbnailPercent(from, waited, waited - pending.size))
        }

        private fun release() {
            if (released) return
            released = true
            stopWaiting()
            if (!current) return

            val operations = screen.operations
            operations.reloadReleased(from)
            if (holdsUnlock) work.endUnlockHold()

            operations.disableCancel()
            backup.clear()
            if (holdsUnlock) work.unlockIfAsked()

            onStarted?.invoke()

            listShell.later {
                if (!operations.operationShown && !operations.cancelRestoring) work.dropCancelCopies()
            }
            listShell.later {
                if (!ending()) work.maybeRecreate()
            }
        }

        private fun stopWaiting() {
            unwatch?.invoke()
            unwatch = null
            stopTimeout?.invoke()
            stopTimeout = null
            stopWatchdog?.invoke()
            stopWatchdog = null
            if (current) screen.thumbnails.arrived = null
            pending.clear()
        }
    }

    private companion object {
        const val WATCHDOG_MS = 500L
        const val STALL_MS = 15_000L
        const val TIMEOUT_MS = 10 * 60 * 1000L
    }
}
