package hu.reelee81.reepdf.operations

import androidx.compose.ui.graphics.ImageBitmap
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainProgressText
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationResult
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.core.SavedPages
import hu.reelee81.reepdf.viewer.MainApplied
import hu.reelee81.reepdf.viewer.MainArraysRead
import hu.reelee81.reepdf.viewer.MainListCells
import hu.reelee81.reepdf.viewer.MainListShell
import hu.reelee81.reepdf.viewer.MainListSpot
import hu.reelee81.reepdf.viewer.MainOperationCommon
import hu.reelee81.reepdf.viewer.MainOperationShell
import hu.reelee81.reepdf.viewer.MainProgressReading
import hu.reelee81.reepdf.viewer.MainReload
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainScreenProfiles
import hu.reelee81.reepdf.viewer.MainScreenSettings
import hu.reelee81.reepdf.viewer.MainScreenShell
import hu.reelee81.reepdf.viewer.MainScreenState
import hu.reelee81.reepdf.viewer.MainSignatureCommon
import hu.reelee81.reepdf.viewer.MainSignatureShell
import hu.reelee81.reepdf.viewer.MainStart
import hu.reelee81.reepdf.viewer.MainStarter
import hu.reelee81.reepdf.viewer.MainStartupCommon
import hu.reelee81.reepdf.viewer.MainStartupShell
import hu.reelee81.reepdf.viewer.MainThumbnailRenderer
import hu.reelee81.reepdf.viewer.MainWindowSaved
import java.io.File
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundWalkTest {
    @Test
    fun everyEndingIsTakenOverOnceByAShownScreenAndTheServiceLastsAsLongAsItsOperation() {
        val reached = HashMap<String, Int>()
        for (seed in 1..SEEDS) {
            val walk = Walk(Random(seed), "seed $seed", reached)
            try {
                walk.walk()
            } finally {
                walk.close()
            }
        }
        for (event in REACHED) assertTrue("$event happened ${reached[event]} times", (reached[event] ?: 0) >= LEAST)
    }

    private enum class Phase { RUNNING, CANCELLING, ENDED, FOLLOWED }

    private enum class Ending { CHANGED, UNCHANGED, FAILED, CANCELLED }

    private enum class Refill { FOLLOWS, UPDATES, QUIET }

    private object Changed : PdfOperationResult

    private class Operation(val kind: PdfOperationKind) {
        val work = CompletableDeferred<Ending>()
        val cleanup = CompletableDeferred<Unit>()
        var phase = Phase.RUNNING
        var ending = Ending.CANCELLED
        var isDue = false
        var isHeld = false
        var isCovered: Boolean? = false
        var isDiscarded = false

        val isBusy: Boolean
            get() = phase == Phase.RUNNING || phase == Phase.CANCELLING
    }

    private class Reading(val refill: Refill) {
        var isRead = false
        var isDue = false
        var isUnsure = false
    }

    private class Timer(val at: Long, val block: () -> Unit)

    private class Disk(private val scope: CoroutineScope) {
        private val tasks = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        var pages = 0

        init {
            scope.launch { for (task in tasks) task() }
        }

        fun clear(ready: suspend () -> Boolean) {
            tasks.trySend { if (ready()) pages = 0 }
        }

        suspend fun awaitIdle() {
            val done = CompletableDeferred<Unit>()
            tasks.trySend { done.complete(Unit) }
            done.await()
        }

        fun close() = scope.cancel()
    }

    private class Walk(private val random: Random, private val name: String, private val reached: MutableMap<String, Int>) {
        private val scheduler = TestCoroutineScheduler()
        private val main = StandardTestDispatcher(scheduler)
        private val service = FakeService()
        private var now = 0L
        private val host = OperationHost(WorkFolder(File("cache")), main, service, { now }) { _, _, _ -> }
        private val story = mutableListOf<String>()
        private val outcomes = mutableListOf<String>()
        private val expectedOutcomes = mutableListOf<String>()
        private val strays = mutableListOf<String>()
        private val disk = Disk(CoroutineScope(SupervisorJob() + main))
        private var pages = 0
        private var operation: Operation? = null
        private var reading: Reading? = null
        private var isDrawing = false
        private var drawingSince = 0L
        private var front: Phone
        private var gone: Phone? = null

        init {
            service.runner = host.runner
            front = Phone()
        }

        fun walk() {
            begin(front, saved = null)
            show()
            repeat(STEPS) {
                step()
                if (random.nextInt(3) > 0) check()
            }
            finish()
        }

        fun close() {
            gone?.close()
            front.close()
            disk.close()
        }

        private fun step() {
            when (next()) {
                START -> start()
                END -> end()
                CANCEL -> cancel()
                CLEANED -> cleaned()
                READ -> read()
                DRAW -> if (isDrawing) draw() else drawSlowly()
                HOME -> if (front.isStarted) hide() else show()
                RECREATE -> recreate()
                EXIT -> exitAndStart()
                SWEEP -> sweepAndStart()
                LONG -> elapse(6_000)
                else -> elapse(random.nextLong(1_200))
            }
        }

        private fun next(): Int = when {
            operation?.isBusy == true && random.nextInt(3) == 0 -> if (operation?.phase == Phase.RUNNING) END else CLEANED
            reading?.isRead == false && random.nextInt(3) == 0 -> READ
            operation == null && random.nextInt(3) == 0 -> START
            !front.isStarted && random.nextInt(4) == 0 -> RECREATE
            else -> COMMON.random(random)
        }

        private fun start() {
            if (!front.isStarted || operation != null || reading != null) return
            settle()
            val kind = KINDS.random(random)
            val brain = front.brain
            story += "start $kind"
            operation = Operation(kind)
            when (kind) {
                PdfOperationKind.ROTATION -> if (brain.list.count > 0) brain.operations.rotate(0)
                PdfOperationKind.EMPTY_PAGE -> brain.operations.emptyPage()
                else -> brain.operations.start(kind, MainStarter.USER, front::launch)
            }
            if (kind == PdfOperationKind.ROTATION && brain.list.count == 0) operation = null
            front.sawBusy = operation
            expect("the operation starts", operation != null, host.runner.state.value.isBusy)
        }

        private fun end() {
            val current = operation?.takeIf { it.phase == Phase.RUNNING && !it.isDue } ?: return
            current.ending = ENDINGS.random(random)
            story += "end ${current.ending}"
            current.isDue = true
            current.work.complete(current.ending)
        }

        private fun cancel() {
            if (!front.isStarted) return
            settle()
            val current = operation ?: return
            if (random.nextBoolean()) end()
            when (current.phase) {
                Phase.RUNNING -> {
                    story += "cancel"
                    reach("a cancelled operation")
                    current.phase = Phase.CANCELLING
                    current.isDue = false
                    front.brain.operations.cancelPressed()
                }
                Phase.FOLLOWED -> {
                    story += "cancel late"
                    reach("a cancel after the end")
                    front.brain.operations.cancelPressed()
                }
                else -> Unit
            }
        }

        private fun cleaned() {
            val current = operation?.takeIf { it.phase == Phase.CANCELLING && !it.isDue } ?: return
            story += "cleaned"
            current.isDue = true
            current.ending = Ending.CANCELLED
            current.cleanup.complete(Unit)
        }

        private fun read() {
            val current = reading?.takeIf { !it.isRead && !it.isDue } ?: return
            val cells = front.reads.removeFirstOrNull() ?: return
            story += "read"
            current.isDue = true
            cells.complete(MainListCells(disk.pages, null, null, 595f, 842f))
        }

        private fun drawSlowly() {
            if (reading?.isRead == true) return
            story += "draw slowly"
            isDrawing = true
            drawingSince = now
        }

        private fun draw() {
            story += "drawn"
            isDrawing = false
            elapse(WATCH_MS)
        }

        private fun show() {
            story += "show"
            front.start()
            front.resume()
            front.attach()
        }

        private fun hide() {
            story += "hide"
            if (operation?.isDue == true) reach("an end on its way at a hide")
            front.pause()
            if (random.nextBoolean()) settle()
            if (operation?.phase == Phase.FOLLOWED) reach("a hide while the list is read again")
            front.stop()
            reading?.let { if (it.refill != Refill.FOLLOWS) it.isUnsure = it.isRead || it.isDue }
        }

        private fun recreate() {
            if (front.isStarted) return
            val background = random.nextInt(3) == 0
            story += if (background) "recreate in the background" else "recreate"
            val saved = front.saved
            leave(front, finishing = false, newest = true)
            left(if (background) "a recreation in the background" else "a recreation")
            val next = Phone()
            begin(next, saved)
            front = next
            if (background) {
                next.start()
                next.resume()
                next.pause()
                next.stop()
            } else {
                show()
            }
        }

        private fun exitAndStart() {
            if (!front.isStarted) return
            story += "exit and start"
            val leaving = front
            leaving.isEnding = true
            leaving.pause()
            if (random.nextBoolean()) settle()
            val next = Phone()
            discarded("an exit")
            begin(next, saved = null)
            front = next
            show()
            if (random.nextBoolean()) settle(leaving)
            if (random.nextInt(3) == 0) startAtOnce()
            leaving.stop()
            if (random.nextBoolean()) settle(leaving)
            leave(leaving, finishing = true, newest = false)
        }

        private fun startAtOnce() {
            settle()
            if (operation != null) return
            read()
            settle()
            if (reading != null) return
            reach("an operation started before the earlier screen is gone")
            start()
        }

        private fun leave(phone: Phone, finishing: Boolean, newest: Boolean) {
            phone.leave(finishing, newest)
            gone?.close()
            gone = phone
        }

        private fun sweepAndStart() {
            story += "sweep"
            if (front.isStarted) hide()
            val busy = operation?.isBusy == true
            leave(front, finishing = true, newest = true)
            left("a swept away screen")
            if (busy) operation?.let(::cancelledByTheScreen)
            settle()
            if (random.nextBoolean()) {
                cleaned()
                settle()
            }
            checkService()
            if (random.nextBoolean()) elapse(random.nextLong(1_200))
            discarded("a start after a sweep")
            val next = Phone()
            begin(next, saved = null)
            front = next
            show()
        }

        private fun left(event: String) {
            reading = null
            val current = operation ?: return reach(event)
            reach("$event during ${current.phase}")
            if (current.isDiscarded) reach("$event before a discarded operation has ended")
            if (current.phase == Phase.FOLLOWED) {
                current.phase = Phase.ENDED
                current.isHeld = false
            }
        }

        private fun discarded(event: String) {
            reading = null
            val current = operation ?: return reach(event)
            reach("$event during ${current.phase}")
            if (current.isDiscarded) reach("$event before the operation of an earlier screen has ended")
            if (current.isBusy) {
                cancelledByTheScreen(current)
                current.isDiscarded = true
            } else {
                operation = null
            }
        }

        private fun cancelledByTheScreen(current: Operation) {
            if (current.phase == Phase.RUNNING) current.isDue = false
            current.phase = Phase.CANCELLING
        }

        private fun begin(phone: Phone, saved: MainWindowSaved?) {
            phone.awaits = operation != null
            if (saved == null) pages = 0
            phone.create(saved)
            if (operation == null) reading = Reading(if (saved == null) Refill.QUIET else Refill.UPDATES)
        }

        private fun elapse(ms: Long) {
            story += "elapse $ms"
            val end = now + ms
            while (now < end) {
                val step = minOf(end - now, 50L)
                now += step
                scheduler.advanceTimeBy(step.milliseconds)
                settle()
            }
            if (ms >= WATCH_MS) over()
            if (isDrawing && now - drawingSince > SLOW_MS) draw()
        }

        private fun over() {
            val current = reading ?: return
            if (current.isRead && !current.isDue && (!isDrawing || (!front.isStarted && current.refill != Refill.FOLLOWS))) finished(current)
        }

        private fun settle(leaving: Phone) {
            leaving.settle()
            settle()
        }

        private fun settle() {
            gone?.settle()
            front.settle()
            happen()
            front.isJustShown = false
        }

        private fun happen() {
            val current = operation
            if (current?.isBusy == true && !current.isDue && front.isStarted) front.sawBusy = current
            val meetsTheScreen = current?.isDue == true && front.isJustShown
            if (current != null && current.isDue) {
                current.isDue = false
                current.phase = Phase.ENDED
                current.isHeld = front.isStarted
                if (current.ending == Ending.CHANGED && current.kind != PdfOperationKind.PRINT) pages = PAGES
                if (!front.isStarted) reach("an end in the background: ${current.ending}") else if (front.isEnding) reach("an end while its screen is leaving")
            }
            if (current?.phase == Phase.ENDED && front.isStarted && !front.isEnding) taken(current, meetsTheScreen)
            val refill = reading ?: return
            if (!refill.isDue) return
            refill.isDue = false
            refill.isRead = true
            if (pages == 0 || !front.isStarted || !isDrawing) finished(refill)
        }

        private fun taken(current: Operation, meetsTheScreen: Boolean) {
            val awaits = front.awaits
            front.awaits = false
            if (current.isDiscarded) {
                operation = null
                return
            }
            if (!current.isHeld) reach("an end taken over on the return")
            current.isCovered = if (front.sawBusy === current || current.ending == Ending.CANCELLED) true else false.takeUnless { meetsTheScreen }
            if (current.isCovered == false) reach("an end taken over by a screen that never saw its operation")
            when {
                current.ending == Ending.FAILED -> expectedOutcomes += "failed"
                current.ending == Ending.CANCELLED -> Unit
                current.kind == PdfOperationKind.PRINT -> expectedOutcomes += "print"
                current.ending == Ending.UNCHANGED && current.kind == PdfOperationKind.EMPTY_PAGE -> expectedOutcomes += "no page"
            }
            val refill = when {
                current.ending == Ending.CANCELLED || (current.ending == Ending.CHANGED && current.kind != PdfOperationKind.PRINT) -> Refill.FOLLOWS
                current.ending == Ending.FAILED && current.kind == PdfOperationKind.EMPTY_PAGE -> Refill.UPDATES
                awaits -> Refill.QUIET
                else -> null
            }
            reading = refill?.let(::Reading)
            if (refill == Refill.FOLLOWS) current.phase = Phase.FOLLOWED else operation = null
        }

        private fun finished(refill: Reading) {
            reading = null
            if (refill.refill != Refill.FOLLOWS) return
            if (!front.isStarted) reach("a list read again in the background")
            operation = null
        }

        private fun check() {
            settle()
            val refill = reading
            if (refill?.isUnsure == true && !front.brain.list.reloading && !front.brain.operations.progressShown) finished(refill)
            expect("the operation is busy", operation?.isBusy == true, host.runner.state.value.isBusy)
            expect("the list is read", if (reading?.isRead == false) 1 else 0, front.reads.size)
            expect("the outcomes", expectedOutcomes, outcomes)
            if (operation == null) expect("the files are there", pages, disk.pages)
            if (operation == null && reading == null) expect("the pages are listed", pages, front.brain.list.count)
            if (front.isStarted) {
                val current = operation
                val covered = if (current == null) reading?.refill == Refill.UPDATES else if (current.isBusy) true else current.isCovered
                if (covered != null) expect("a window covers the screen", covered, front.brain.operations.progressShown)
            }
            expect("a screen is shown", front.isStarted, host.runner.screenShown)
            expect("a tick or a word from where nothing is shown", emptyList<String>(), strays)
            checkService()
        }

        private fun checkService() {
            val current = operation
            val expected = when {
                current == null -> if (reading?.refill == Refill.UPDATES) null else false
                current.isBusy -> true
                current.phase == Phase.ENDED -> false
                else -> if (current.isHeld) true else null
            }
            if (expected != null) expect("the service runs", expected, service.isRunning)
        }

        private fun finish() {
            story += "finish"
            if (!front.isStarted) show()
            repeat(4) {
                check()
                end()
                cleaned()
                check()
                read()
                check()
                draw()
            }
            check()
            expect("nothing is left", listOf(null, null), listOf(operation, reading))
            expect("the runner is idle", PdfOperationState.Idle, host.runner.state.value)
            expect("the screen is free", true, front.brain.operations.busy().takesIncoming)
            checkService()
        }

        private fun reach(event: String) {
            reached[event] = (reached[event] ?: 0) + 1
        }

        private fun expect(what: String, expected: Any?, actual: Any?) {
            if (expected != actual) assertEquals("$name, $what after ${story.joinToString()}", expected, actual)
        }

        private inner class Phone {
            private val scope = CoroutineScope(SupervisorJob() + main)
            private val timers = mutableListOf<Timer>()
            private val posted = mutableListOf<() -> Unit>()
            private var isAttached = false
            private val operations: ScreenOperations =
                ScreenOperations(host, FakePlatform(emptyMap()), File("signatures"), {}, Bench.withoutMuPdf()) { brain }

            val reads = ArrayDeque<CompletableDeferred<MainListCells>>()
            val brain: MainScreenState by lazy {
                MainScreenState(
                    scope, Settings, Profiles, Shell(), HostRunner(host.runner), Engine(), Startup(), host.stateBackup, QuietDialogs,
                    object : MainSignatureShell, MainSignatureCommon by operations {
                        override fun pickNew() = Unit
                    },
                    QuietOwnShell { throw UnsupportedOperationException() }, Listing(), Renderer(), "3.68"
                )
            }
            var isStarted = false
                private set
            var isEnding = false
            private var isGone = false
            var awaits = false
            var sawBusy: Operation? = null
            var isJustShown = false
            var saved: MainWindowSaved? = null
                private set

            fun create(saved: MainWindowSaved?) {
                if (saved == null) brain.operations.freshStart()
                brain.fields.loadCurrent()
                brain.restore(saved)
            }

            fun start() {
                isStarted = true
                isJustShown = true
                brain.started()
            }

            fun resume() {
                post { service.returned(brain.operations) }
                brain.resumed()
            }

            fun attach() {
                isAttached = true
                posted.forEach { it() }
                posted.clear()
            }

            fun pause() = brain.paused()

            fun stop() {
                brain.stopped()
                isStarted = false
                saved = brain.saved(null)
            }

            fun leave(finishing: Boolean, newest: Boolean) {
                scope.cancel()
                isEnding = true
                brain.destroyed(finishing, newest)
                isGone = true
            }

            fun close() = scope.cancel()

            fun settle() {
                do scheduler.runCurrent() while (runTimers())
            }

            fun launch(start: MainStart): Long? {
                val launched = checkNotNull(operation)
                return host.runner.start(start.kind, start.message, onCancelled = { launched.cleanup.await() }) {
                    disk.awaitIdle()
                    when (launched.work.await()) {
                        Ending.CHANGED -> Changed.also { if (start.kind != PdfOperationKind.PRINT) disk.pages = PAGES }
                        Ending.FAILED -> throw IllegalStateException("broken")
                        else -> null
                    }
                }
            }

            private fun runTimers(): Boolean {
                val due = timers.filter { it.at <= now }
                for (timer in due) if (timers.remove(timer)) timer.block()
                return due.isNotEmpty()
            }

            private fun post(block: () -> Unit) {
                if (isAttached) block() else posted += block
            }

            private inner class Engine : MainOperationShell, MainOperationCommon by operations {
                override val workingText = "Working"
                override val updatingText = "Updating"
                override val hasSourceParts = true

                override fun text(text: MainProgressText): String = text.name

                override fun showNotification(message: String, percent: Int) {
                    if (isGone) strays += "show $message $percent"
                    if (isAttached) service.show(message) else post { if (brain.operations.progressShown) service.show(message) }
                }

                override fun hideNotification() {
                    if (isGone) strays += "hide"
                    service.hide()
                }

                override fun readProgress(): MainProgressReading {
                    if (isGone || !brain.operations.progressShown) strays += "tick"
                    return operations.readProgress()
                }

                override fun launchChange(start: MainStart): Long? = launch(start)

                override fun changeOf(result: PdfOperationResult?): MainApplied? =
                    if (result === Changed) MainApplied(ARRAYS, 5, null, emptyList(), cleared = false, pageSizes = null) else null

                override suspend fun readCells(reload: MainReload, per: Int, layout: NupConfig): MainListCells {
                    disk.awaitIdle()
                    val cells = CompletableDeferred<MainListCells>()
                    reads += cells
                    return cells.await()
                }

                override fun dropCancelCopies() = Unit

                override fun clearWorkspace() = Unit

                override fun clearAll() = disk.clear { true }

                override fun cleanupOutput() = Unit

                override fun cleanupLeftovers() = Unit

                override suspend fun readArrays() = MainArraysRead(null, workspaceLeft = disk.pages > 0)

                override fun deliver(kind: PdfOperationKind?, result: PdfOperationResult?) {
                    outcomes += "print"
                }
            }

            private inner class Startup : MainStartupShell, MainStartupCommon by operations {
                override val ending: Boolean
                    get() = isEnding
                override val covered = false

                override fun scrollRoot(y: Int) = Unit

                override suspend fun readSavedPages(): SavedPages? = null

                override fun abandonWorkspace(ready: suspend () -> Boolean) = disk.clear(ready)
            }

            private inner class Shell : MainScreenShell {
                override val templates = FileNameTemplates("Label_1_", "Label_2_")
                override val languages = listOf(templates)
                override val hasWorkFile = true

                override fun clearFocus(fields: List<MainField>) = Unit

                override fun chooseFile() = Unit

                override fun tell(message: MainScreenMessage) {
                    outcomes += if (message is MainScreenMessage.OperationFailed) "failed" else "no page"
                }
            }

            private inner class Listing : MainListShell {
                override val now: Long
                    get() = this@Walk.now

                override fun spot() = MainListSpot(0, 0)

                override fun visible(): IntRange? = if (brain.list.count == 0) null else 0 until brain.list.count

                override fun removedAll(count: Int) = Unit

                override fun inserted(count: Int) = Unit

                override fun removed(slots: List<Int>) = Unit

                override fun changed(slots: IntRange) = Unit

                override fun scrollTo(first: Int, offset: Int) = Unit

                override fun later(block: () -> Unit) {
                    after(0, block)
                }

                override fun after(delayMs: Long, block: () -> Unit): () -> Unit {
                    val timer = Timer(now + delayMs, block)
                    timers += timer
                    return { timers -= timer }
                }

                override fun watchLayout(laidOut: () -> Boolean): () -> Unit {
                    later { laidOut() }
                    return {}
                }

                override fun redraw() = Unit

                override fun arrived(key: String, image: ImageBitmap) = Unit

                override fun thumbnailsReset() = Unit
            }
        }

        private inner class Renderer : MainThumbnailRenderer {
            override fun request(key: String, page: Int) = Unit

            override fun isPending(key: String): Boolean = isDrawing

            override fun hasFailed(key: String): Boolean = !isDrawing

            override fun image(key: String): ImageBitmap? = null

            override fun retainOnly(keys: Set<String>) = Unit

            override fun focus(keys: List<String>) = Unit

            override fun cancelAll() = Unit

            override fun closeDocuments() = Unit

            override fun clear() = Unit

            override fun shutdown() = Unit
        }
    }

    private object Settings : MainScreenSettings {
        private val store = object : SettingsStore {
            override fun text(key: String): String? = null

            override fun number(key: String): Int? = null

            override fun flag(key: String): Boolean? = null

            override fun write(values: Map<String, SettingsValue>) = Unit
        }

        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private object Profiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = MainValues()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        const val SEEDS = 1_000
        const val STEPS = 120
        const val LEAST = 20
        const val PAGES = 4
        const val WATCH_MS = 500L
        const val SLOW_MS = 8_000L
        const val START = 0
        const val END = 1
        const val CANCEL = 2
        const val CLEANED = 3
        const val READ = 4
        const val DRAW = 5
        const val HOME = 6
        const val RECREATE = 7
        const val EXIT = 8
        const val SWEEP = 9
        const val ELAPSE = 10
        const val LONG = 11
        val COMMON = listOf(START, START, END, CANCEL, CLEANED, READ, DRAW, HOME, HOME, HOME, RECREATE, EXIT, SWEEP, ELAPSE, ELAPSE, LONG)
        val KINDS = listOf(PdfOperationKind.ROTATION, PdfOperationKind.EMPTY_PAGE, PdfOperationKind.PRINT)
        val ENDINGS = listOf(Ending.CHANGED, Ending.CHANGED, Ending.UNCHANGED, Ending.FAILED)
        val ARRAYS = PageArrays(IntArray(PAGES), IntArray(PAGES) { 5 }, emptyMap())
        val REACHED = listOf(
            "a cancelled operation", "a cancel after the end", "an end on its way at a hide", "a hide while the list is read again",
            "an end in the background: CHANGED", "an end in the background: UNCHANGED", "an end in the background: FAILED",
            "an end in the background: CANCELLED", "an end taken over on the return", "a list read again in the background",
            "a recreation", "a recreation during RUNNING", "a recreation during CANCELLING", "a recreation during ENDED", "a recreation during FOLLOWED",
            "a recreation in the background during RUNNING", "a recreation in the background during ENDED",
            "a recreation before a discarded operation has ended", "a recreation in the background before a discarded operation has ended",
            "an exit during RUNNING",
            "an exit during CANCELLING", "an exit during ENDED", "an exit during FOLLOWED", "an end while its screen is leaving",
            "an exit before the operation of an earlier screen has ended", "a swept away screen during RUNNING", "a swept away screen during FOLLOWED",
            "a start after a sweep during CANCELLING", "a start after a sweep during ENDED",
            "an operation started before the earlier screen is gone"
        )
    }
}
