package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainScreenSaved
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.core.SharedFiles
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Test

class MainScreenWaitingWalkTest {
    @Test
    fun aSharedFileComesInAloneInItsOrderAndAfterTheResultOfAnotherWindow() {
        for (seed in 1..SEEDS) {
            val walk = Walk(Random(seed), "seed $seed")
            try {
                walk.walk()
            } finally {
                walk.close()
            }
        }
    }

    private class Walk(private val random: Random, private val name: String) {
        private val scheduler = TestCoroutineScheduler()
        private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
        private val calls = mutableListOf<String>()
        private val runner = FakeRunner(calls)
        private val work = FakeWork(runner, calls)
        private val startupShell = FakeStartup(calls)
        private val listShell = FakeListShell(calls)
        private val state = MainScreenState(
            scope, Settings, Profiles, Shell, runner, work, startupShell, MainOperationBackup(), FakeDialogShell(calls), FakeSignatureShell(calls),
            listShell, FakeRenderer(calls), "3.63"
        )
        private val operations = state.operations
        private val story = mutableListOf<String>()
        private val shared = mutableListOf<String>()
        private val read = mutableListOf<String>()
        private val edited = mutableListOf<String>()
        private var windowOpen = false
        private var finger = false
        private var opened = 0
        private var lateAnswers = 0

        fun walk() {
            startupShell.reads = ::import
            startupShell.viewerStarts = { operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
            work.delivers = { kind -> if (kind == PdfOperationKind.OPEN) windowOpens() }
            state.fields.loadCurrent()
            if (random.nextBoolean()) share()
            if (random.nextBoolean()) {
                state.startup.restore(null)
            } else {
                edited += "viewer edit0"
                state.startup.restore(recreatedAfterAnEdit())
                startupShell.arraysArrive(null)
            }
            state.started()
            state.resumed()
            repeat(STEPS) {
                when (random.nextInt(16)) {
                    0 -> share()
                    1 -> press("rotate") { operations.rotate(0) }
                    2 -> press("profile") { state.fields.loadProfile(SettingsProfile.ONE) }
                    3, 4 -> press("window") { openWindow() }
                    5 -> if (windowOpen && state.isStarted) cover()
                    6, 7 -> if (windowOpen) closeWindow()
                    8 -> endOperation()
                    9 -> reloaded()
                    10 -> press("finger") { if (finger) lift() else touch() }
                    11 -> if (!windowOpen) homeOrBack()
                    12 -> press("page") { operations.start(PdfOperationKind.OPEN, MainStarter.USER, work::launch) }
                    13 -> press("started again") { startedAgain() }
                    14 -> if (lateAnswers > 0) lateAnswer()
                    else -> elapse(random.nextLong(1_200))
                }
                check()
            }
            finish()
        }

        fun close() = scope.cancel()

        private fun recreatedAfterAnEdit() = MainScreenSaved(
            spot = null,
            selection = null,
            built = null,
            savePath = null,
            saveName = null,
            placer = null,
            crop = null,
            viewerResult = "edit0",
            fields = null,
            away = false
        )

        private suspend fun import(reading: MainWork, files: SharedFiles) {
            val file = files.single.orEmpty()
            expect("$file is read alone", listOf(false, false, false, false), listOf(state.startup.hasResults, isRunning(), state.isHeld, operations.progressShown))
            read += file
            if (random.nextBoolean()) delay(random.nextLong(1_000).milliseconds)
            reading.awaitStart(MainStarter.INCOMING)
            reading.proceed { operations.start(PdfOperationKind.IMPORT, MainStarter.INCOMING, work::launch) }
        }

        private fun share() {
            story += "share"
            shared += "file${shared.size}"
            startupShell.share(shared.last())
            scheduler.runCurrent()
        }

        private fun press(name: String, action: () -> Unit) {
            if (!state.isStarted) return
            story += name
            action()
            scheduler.runCurrent()
        }

        private fun openWindow() {
            if (!state.refusesInput && !operations.progressShown) windowOpens()
        }

        private fun windowOpens() {
            windowOpen = state.away.open {}
            startupShell.covered = windowOpen
            expect("the window opens", true, windowOpen)
            opened = busyCalls().size
        }

        private fun cover() {
            story += "cover"
            leave()
        }

        private fun closeWindow() {
            val answers = random.nextInt(4) > 0
            val edits = answers && state.startup.done && random.nextBoolean()
            story += "close, answer: $answers, edits: $edits"
            if (!state.isStarted) state.started()
            windowOpen = false
            startupShell.covered = false
            if (answers) state.away.answered() else if (random.nextBoolean()) lateAnswers++
            if (edits) {
                edited += "viewer edit${edited.size}"
                state.startup.viewerArrived(edited.last().substringAfter(' '))
                expect("the result comes in at once", listOf(edited.last(), "launch VIEWER_EDIT"), busyCalls().takeLast(2))
            }
            state.resumed()
            scheduler.runCurrent()
        }

        private fun lateAnswer() {
            story += "late answer"
            lateAnswers--
            state.away.answered()
            scheduler.runCurrent()
        }

        private fun startedAgain() {
            state.paused()
            state.resumed()
        }

        private fun leave() {
            state.paused()
            state.stopped()
        }

        private fun homeOrBack() {
            story += "home ${state.isStarted}"
            if (state.isStarted) {
                leave()
                finger = false
            } else {
                state.started()
                operations.onState(runner.state.value)
                state.resumed()
            }
            scheduler.runCurrent()
        }

        private fun touch() {
            finger = true
            state.fingerDown()
        }

        private fun lift() {
            finger = false
            state.fingerUp()
        }

        private fun endOperation() {
            if (!isRunning()) return
            story += "end"
            when (random.nextInt(4)) {
                0 -> runner.finish(FakeResult(null))
                1 -> runner.fail(IllegalStateException("broken"))
                2 -> {
                    operations.cancelPressed()
                    runner.cancelled()
                }
                else -> runner.finish(FakeResult(MainApplied(PageArrays(IntArray(0), IntArray(0), emptyMap()), 5, null, emptyList(), cleared = false, pageSizes = null)))
            }
            scheduler.runCurrent()
        }

        private fun reloaded() {
            if (work.pendingReloads == 0) return
            story += "reloaded"
            work.releaseReload()
            scheduler.runCurrent()
        }

        private fun elapse(ms: Long) {
            story += "elapse $ms"
            scheduler.advanceTimeBy(ms.milliseconds)
            scheduler.runCurrent()
            listShell.advance(ms)
        }

        private fun check() {
            if (state.isStarted) operations.onState(runner.state.value)
            scheduler.runCurrent()
            expect("the order of the files", shared.take(read.size), read)
            expect("every start succeeds", work.started.size, calls.count { it.startsWith("start ") })
            expect("the screen knows whether a window is open", windowOpen, state.away.isOpen)
            if (windowOpen) expect("nothing begins under a window", opened, busyCalls().size)
        }

        private fun finish() {
            story += "finish"
            if (windowOpen) closeWindow()
            if (!state.isStarted) homeOrBack()
            if (finger) lift()
            repeat(2 * shared.size + 4) {
                check()
                endOperation()
                check()
                if (windowOpen) closeWindow()
                while (work.pendingReloads > 0) reloaded()
                elapse(1_500)
            }
            expect("every shared file came in", shared, read)
            expect("every result came in", edited, calls.filter { it.startsWith("viewer ") })
        }

        private fun isRunning(): Boolean = runner.state.value !is PdfOperationState.Idle

        private fun busyCalls(): List<String> = calls.filter { call -> BUSY.any(call::startsWith) }

        private fun expect(what: String, expected: Any?, actual: Any?) {
            if (expected != actual) assertEquals("$name, $what after ${story.joinToString()}", expected, actual)
        }
    }

    private object Shell : MainScreenShell {
        override val templates = FileNameTemplates("Label_1_", "Label_2_")
        override val languages = listOf(templates)
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit
    }

    private object Settings : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = MemorySettings().locked(block)
    }

    private object Profiles : MainScreenProfiles {
        override suspend fun loadEditor() = delay(700.milliseconds)

        override suspend fun read(profile: SettingsProfile): MainValues = MainValues()

        override suspend fun save(values: Map<String, SettingsValue>) = Unit

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private companion object {
        const val SEEDS = 1_000
        const val STEPS = 80
        val BUSY = listOf("launch ", "read ", "viewer ")
    }
}
