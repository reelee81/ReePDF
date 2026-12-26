package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.snapshots.Snapshot
import hu.reelee81.reepdf.core.ChosenFile
import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.IncomingFiles
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenWaitingWalkTest {
    @Test
    fun aFileComesInAloneInItsOrderAndAfterTheResultOfAnotherWindow() {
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

    private class Walk(private val random: Random, private val name: String, private val reached: MutableMap<String, Int>) {
        private val scheduler = TestCoroutineScheduler()
        private val calls = mutableListOf<String>()
        private val runner = FakeRunner(calls)
        private val work = FakeWork(runner, calls)
        private val startupShell = FakeStartup(calls)
        private val signatureShell = FakeSignatureShell(calls)
        private val ownShell = FakeOwnShell(calls)
        private val listShell = FakeListShell(calls)
        private var scope = newScope()
        private var state = brain()
        private val story = mutableListOf<String>()
        private val arrived = mutableListOf<String>()
        private val read = mutableListOf<String>()
        private val signatures = mutableListOf<String>()
        private val dropped = mutableListOf<String>()
        private var wasThere = false
        private val results = mutableListOf<String>()
        private val hides = random.nextInt(3) == 0
        private var windowOpen = false
        private var own: Own? = null
        private var windowStarted = false
        private var finger = false
        private var begun = 0
        private var lateAnswers = 0
        private var pages = 0
        private var typed: Int? = null
        private var typedAt = 0
        private var leftUnder: Int? = null
        private lateinit var kept: MainWindowSaved
        private var keptReads = 0

        private class Own(val page: String) {
            var edited = false
            var changed = false
            var due = false
        }

        fun walk() {
            startupShell.reads = ::take
            startupShell.arraysArrive(null)
            startupShell.viewerStarts = { state.operations.start(PdfOperationKind.VIEWER_EDIT, MainStarter.RESULT, work::launch) }
            work.delivers = { kind -> if (kind == PdfOperationKind.OPEN) open(Own("page${++pages}")) { openViewer(MainViewerRequest(it, it, 0)) } }
            signatureShell.sizes[SIGNATURE] = MainImageSize(300, 100)
            ownShell.saves = { "edit$pages" }
            ownShell.leaves = ::leaveField
            state.fields.loadCurrent()
            if (random.nextBoolean()) share()
            state.restore(null)
            show()
            repeat(STEPS) {
                when (next()) {
                    SHARE -> share()
                    1 -> press("rotate") { state.operations.rotate(0) }
                    2 -> press("profile") {
                        state.fields.loadProfile(SettingsProfile.ONE)
                        if (state.works.current?.kind == MainWorkKind.PROFILE_LOAD) typed = null
                    }
                    3, 8, 9 -> press("window") { openWindow() }
                    COVER -> if (windowOpen && windowStarted) cover()
                    CLOSE -> if (windowOpen) closeWindow()
                    END -> endOperation()
                    RELOADED -> reloaded()
                    10 -> if (own == null) press("finger") { if (finger) lift() else touch() }
                    HOME -> if (!windowOpen) homeOrBack()
                    12, 13 -> press("page") { state.operations.start(PdfOperationKind.OPEN, MainStarter.USER, work::launch) }
                    14 -> press("cropper") { if (isFree()) open(Own("cropper")) { openCropper(0) } }
                    15 -> press("placer") { if (isFree()) open(Own("placer")) { openPlacer(PLACER) } }
                    CHANGE -> if (windowStarted) own?.let(::change)
                    LEAVE -> if (windowStarted) own?.let(::leave)
                    AGAIN -> if (random.nextBoolean()) press("started again") { startedAgain() } else if (lateAnswers > 0) lateAnswer()
                    RECREATE -> recreate()
                    NUMBER -> press("number") { if (isFree()) type() }
                    CANCEL -> if (windowStarted) cancelCopying()
                    else -> elapse(random.nextLong(1_200))
                }
                check()
            }
            finish()
        }

        private fun next(): Int = when {
            own?.edited == true && !windowStarted && random.nextBoolean() -> SHARE
            own != null && random.nextBoolean() -> ABOVE.random(random)
            windowOpen && random.nextInt(3) == 0 -> if (windowStarted) UNDER.random(random) else RECREATE
            windowOpen && random.nextBoolean() -> CLOSE
            isReading() && random.nextBoolean() -> LEFT.random(random)
            !windowStarted && read.size > keptReads && !isReading() && random.nextBoolean() -> RECREATE
            isRunning() && random.nextBoolean() -> END
            work.pendingReloads > 0 && random.nextBoolean() -> RELOADED
            else -> random.nextInt(EVENTS)
        }

        fun close() = scope.cancel()

        private fun newScope() = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))

        private fun brain() = MainScreenState(
            scope, Settings, Profiles, Shell, runner, work, startupShell, MainOperationBackup(), FakeDialogShell(calls), signatureShell, ownShell,
            listShell, FakeRenderer(calls), "3.64"
        )

        private suspend fun take(reading: MainWork, files: IncomingFiles) {
            val file = files.name
            expect(
                "$file is read alone",
                listOf(false, false, false, false),
                listOf(state.startup.hasResults, isRunning(), state.isHeld, state.operations.progressShown)
            )
            read += file
            if (files is ChosenSignature) {
                copy(reading, files)
                return
            }
            pass()
            if (files is ChosenSettings) return
            reading.awaitStart(MainStarter.INCOMING)
            reading.proceed { state.operations.start(PdfOperationKind.IMPORT, MainStarter.INCOMING, work::launch) }
        }

        private suspend fun copy(copying: MainWork, image: ChosenSignature) {
            var added = false
            wasThere = image.name in signatures
            try {
                pass()
                added = !image.again || image.name !in signatures
                if (added) signatures += image.name else reach("a signature is copied again although it is there")
                pass()
            } catch (e: CancellationException) {
                if (added && copying.isCancelled) signatures -= image.name
                throw e
            }
        }

        private suspend fun pass() {
            if (random.nextBoolean()) delay(random.nextLong(1_000).milliseconds)
        }

        private fun cancelCopying() {
            val copying = state.works.current?.takeIf { it.kind == MainWorkKind.SIGNATURE_IMAGE } ?: return
            story += "cancel the copying"
            reach("a copying is cancelled")
            state.works.cancelPressed()
            expect("the copying is over", true, copying.isCancelled)
            settle()
            expect("a cancelled signature stays only if it was there before", wasThere, read.last() in signatures)
            if (!wasThere) dropped += read.last()
        }

        private fun share() {
            story += "share"
            arrived += "file${arrived.size}"
            own?.due = true
            state.works.share(arrived.last())
            settle()
            if (!windowStarted) keep()
        }

        private fun chooseSettings() {
            val settings = ChosenSettings("settings${arrived.size}", saves = random.nextBoolean())
            story += "choose settings"
            arrived += settings.name
            state.works.receive(settings)
            reach("a settings file is chosen")
        }

        private fun chooseSignature() {
            val image = ChosenSignature("image${arrived.size}", again = false)
            story += "choose a signature"
            arrived += image.name
            state.works.receive(image)
            reach("a signature is chosen")
        }

        private fun choose() {
            val file = ChosenFile("file${arrived.size}")
            story += "choose"
            arrived += file.name
            state.works.receive(file)
            reach("a file is chosen")
        }

        private fun press(name: String, action: () -> Unit) {
            if (!windowStarted) return
            story += name
            action()
            settle()
        }

        private fun isFree() = state.operations.canStart(MainStarter.USER)

        private fun type() {
            leaveField()
            val number = random.nextInt(2, 100)
            if (!isFree() || state.fields.rows == "$number") return
            state.fields.onFocus(MainField.ROWS, focused = true)
            state.fields.enter(MainField.ROWS, "$number")
            typed = number
            typedAt = work.started.size
            when (random.nextInt(4)) {
                0 -> leaveField()
                1 -> open(Own("cropper")) { openCropper(0) }
                2 -> open(Own("placer")) { openPlacer(PLACER) }
                else -> Unit
            }
        }

        private fun isBuilt(): Boolean = typed.let { number ->
            number == null || work.started.drop(typedAt).any { !MainOperations.isOutput(it.kind) && it.layout.rows == number }
        }

        private fun leaveField() {
            state.fields.focused?.let { state.fields.onFocus(it, focused = false) }
        }

        private fun open(opened: Own, start: MainOwnScreens.(String) -> Unit) {
            story += "open ${opened.page}"
            leftUnder = typed.takeIf { state.fields.focused != null }
            if (leftUnder != null) reach("a number is left at an opening")
            own = opened
            begun = busyCalls()
            state.own.start(opened.page)
            checkNotNull(state.own.shown).let(::lay)
            opened.due = state.works.waiting.value > 0
            if (opened.due) reach("an own screen gives way at once")
        }

        private fun decide(above: Own) {
            above.due = false
            if (above.changed) reach("a share waits behind an own screen") else gone(above)
        }

        private fun lay(shown: MainOwnScreen) = when (shown) {
            is MainOwnViewer -> shown.state.onSize(1_080, 2_000, 16.0)
            is MainOwnCropper -> shown.state.surface.onSize(1_080, 2_000, 16.0)
            is MainOwnPlacer -> shown.state.surface.onSize(1_080, 2_000, 16.0)
        }

        private fun change(above: Own) {
            story += "change ${above.page}"
            when (val shown = state.own.shown) {
                is MainOwnViewer -> {
                    if (above.changed && random.nextBoolean()) {
                        shown.state.saveEdits()
                        above.edited = true
                        above.changed = false
                        reach("an edit is saved")
                    } else {
                        shown.state.startEditing()
                        shown.state.editor.draw()
                        above.changed = true
                    }
                }
                is MainOwnCropper -> {
                    shown.state.resume(0.1f, 0.2f, 0.7f, 0.8f, all = false, question = false, spot = null)
                    above.changed = true
                }
                is MainOwnPlacer -> {
                    shown.state.resume(30f, 40f, question = false, spot = null)
                    above.changed = true
                }
                null -> Unit
            }
            settle()
        }

        private fun leave(above: Own) {
            story += "leave ${above.page}"
            when (val shown = state.own.shown) {
                is MainOwnViewer -> {
                    if (above.changed) shown.state.editor.discard()
                    repeat(2) { if (state.own.isOpen) state.back() }
                }
                is MainOwnCropper -> if (above.changed) shown.onSave() else state.back()
                is MainOwnPlacer -> if (above.changed) shown.onSave() else state.back()
                null -> Unit
            }
            if (above.changed && above.page == "cropper") results += "launch CROP"
            if (above.changed && above.page == "placer") results += "sign $SIGNATURE"
            gone(above)
            settle()
        }

        private fun gone(above: Own) {
            story += "${above.page} is gone"
            own = null
            if (above.edited) {
                results += above.page.replace("page", "viewer edit")
                reach(if (windowStarted) "an edit goes on" else "an edit goes on in the background")
            }
            expect("the own screen closes", false, state.own.isOpen)
        }

        private fun openWindow() {
            if (state.refusesInput || state.operations.progressShown) return
            windowOpen = state.away.open { startupShell.covered = !hides }
            expect("the window opens", true, windowOpen)
            begun = busyCalls()
        }

        private fun cover() {
            story += "cover"
            hide()
        }

        private fun closeWindow() {
            val answers = hides || random.nextInt(4) > 0
            story += "close, answer: $answers"
            windowOpen = false
            startupShell.covered = false
            if (!windowStarted) {
                windowStarted = true
                state.started()
            }
            if (answers) {
                state.away.answered()
                if (random.nextInt(4) > 0) {
                    if (random.nextInt(5) == 0) chooseSettings() else if (random.nextBoolean()) chooseSignature() else choose()
                }
            } else if (random.nextBoolean()) {
                lateAnswers++
            }
            state.resumed()
            settle()
        }

        private fun lateAnswer() {
            story += "late answer"
            lateAnswers--
            state.away.answered()
            settle()
        }

        private fun startedAgain() {
            if (windowOpen) reach(if (hides) "a new start under a hidden window" else "a new start under a window")
            state.paused()
            state.resumed()
        }

        private fun show() {
            windowStarted = true
            state.started()
            state.operations.onState(runner.state.value)
            state.resumed()
            settle()
        }

        private fun hide() {
            windowStarted = false
            finger = false
            state.paused()
            state.stopped()
            keep()
        }

        private fun keep() {
            kept = state.saved(null).readBack()
            keptReads = if (isReading()) read.size - 1 else read.size
        }

        private fun homeOrBack() {
            story += "home $windowStarted"
            if (windowStarted) hide() else show()
            settle()
        }

        private fun recreate() {
            val reads = isReading()
            if (windowStarted || isRunning() || (state.works.isWorking && !reads) || lateAnswers > 0) return
            story += "recreate"
            if (reads) {
                reach(
                    when {
                        read.last().startsWith("file") -> "a recreation during a reading"
                        read.last().startsWith("signature") -> "a recreation while a signature is copied"
                        "settings" in read.last() -> "a recreation while a settings file is used"
                        else -> "a recreation while a chosen file is read"
                    }
                )
            } else if (read.size > keptReads) {
                reach(if ("settings" in read.last()) "a recreation after a settings file was used in the background" else "a recreation after a signature was copied in the background")
            }
            while (read.size > keptReads) read.removeAt(read.lastIndex)
            reach(if (own != null) "a recreation under an own screen" else "a recreation")
            if (!state.isRestored) reach("a second recreation under an own screen")
            if (windowOpen && hides) reach("a recreation under a hidden window")
            if (leftUnder != null && leftUnder == typed && !isBuilt()) reach("a recreation while a number waits")
            val drawn = own?.changed == true
            ownShell.edits = if (drawn) ViewerEditJournalRead.Found(ViewerEditRestore(listOf(STROKE), 1, null, complete = true)) else ViewerEditJournalRead.None
            state.destroyed(finishing = false, newest = true)
            scope.cancel()
            scope = newScope()
            state = brain()
            state.fields.loadCurrent()
            state.restore(kept)
            state.own.shown?.let(::lay)
            own?.due = state.works.waiting.value > 0
            if (random.nextBoolean()) {
                state.started()
                state.resumed()
                hide()
                settle()
            } else {
                show()
            }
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
            when (random.nextInt(if (windowStarted) 6 else 5)) {
                0 -> runner.fail(IllegalStateException("broken"))
                1 -> runner.finish(FakeResult(MainApplied(PageArrays(IntArray(0), IntArray(0), emptyMap()), 5, null, emptyList(), cleared = false, pageSizes = null)))
                5 -> {
                    state.operations.cancelPressed()
                    runner.cancelled()
                }
                else -> runner.finish(FakeResult(null))
            }
            settle()
        }

        private fun reloaded() {
            if (work.pendingReloads == 0) return
            story += "reloaded"
            work.releaseReload()
            settle()
        }

        private fun elapse(ms: Long) {
            story += "elapse $ms"
            val free = windowStarted && isFree() && state.fields.focused == null
            scheduler.advanceTimeBy(ms.milliseconds)
            settle()
            listShell.advance(ms)
            settle()
            if (free && ms > RETRY_MS) expect("the number $typed is built on a free screen", true, isBuilt())
        }

        private fun settle() {
            if (windowStarted) state.operations.onState(runner.state.value)
            repeat(3) {
                Snapshot.sendApplyNotifications()
                scheduler.runCurrent()
            }
            own?.takeIf { it.due }?.let(::decide)
        }

        private fun check() {
            settle()
            expect("the order of the files", arrived.take(read.size), read)
            expect("every start succeeds", work.started.size, calls.count { it.startsWith("start ") })
            expect("the screen knows whether a window is open", windowOpen, state.away.isOpen)
            expect("the screen knows whether an own screen is open", own != null, state.own.isOpen)
            expect("one thing is above the main screen", false, windowOpen && own != null)
            if (windowOpen || own != null) expect("nothing begins under a window", begun, busyCalls())
        }

        private fun finish() {
            story += "finish"
            if (windowOpen) closeWindow()
            if (!windowStarted) homeOrBack()
            if (finger) lift()
            leaveField()
            repeat(2 * arrived.size + results.size + 6) {
                check()
                endOperation()
                check()
                own?.let(::leave)
                while (work.pendingReloads > 0) reloaded()
                elapse(1_500)
            }
            expect("every file came in", arrived, read)
            expect("every signature is there once", arrived.filter { it.startsWith("signature") && it !in dropped }, signatures)
            expect("the last number $typed is built", true, isBuilt())
            expect("every result came in", results, calls.filter { call -> RESULTS.any(call::startsWith) }.map { it.removeSuffix(" RESULT") })
        }

        private fun reach(event: String) {
            reached[event] = (reached[event] ?: 0) + 1
        }

        private fun isRunning(): Boolean = runner.state.value !is PdfOperationState.Idle

        private fun isReading(): Boolean = state.works.current?.kind in READS

        private fun busyCalls(): Int = calls.count { call -> BUSY.any(call::startsWith) }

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
        const val STEPS = 150
        const val LEAST = 20
        const val RETRY_MS = 500L
        const val EVENTS = 23
        const val SHARE = 0
        const val COVER = 4
        const val CLOSE = 5
        const val END = 6
        const val RELOADED = 7
        const val HOME = 11
        const val CHANGE = 16
        const val LEAVE = 17
        const val AGAIN = 18
        const val ELAPSE = 19
        const val RECREATE = 20
        const val NUMBER = 21
        const val CANCEL = 22
        val ABOVE = listOf(HOME, HOME, CHANGE, CHANGE, CHANGE, LEAVE, RECREATE, RECREATE)
        val UNDER = listOf(AGAIN, COVER)
        val LEFT = listOf(HOME, RECREATE, CANCEL, ELAPSE, ELAPSE)
        const val SIGNATURE = "/files/Signatures/sign_label.png"
        val BUSY = listOf("launch ", "read ", "viewer ", "sign ")
        val RESULTS = listOf("launch CROP", "viewer ", "sign ")
        val REACHED = listOf(
            "a share waits behind an own screen", "an own screen gives way at once", "an edit is saved", "an edit goes on",
            "an edit goes on in the background", "a recreation", "a recreation under an own screen", "a second recreation under an own screen",
            "a recreation during a reading", "a number is left at an opening", "a recreation while a number waits", "a file is chosen",
            "a recreation while a chosen file is read", "a signature is chosen", "a copying is cancelled", "a recreation while a signature is copied",
            "a recreation after a signature was copied in the background", "a signature is copied again although it is there",
            "a settings file is chosen", "a new start under a window", "a new start under a hidden window", "a recreation under a hidden window"
        )
        val READS = setOf(MainWorkKind.READING_FILE, MainWorkKind.SIGNATURE_IMAGE, MainWorkKind.SETTINGS_SAVE, MainWorkKind.SETTINGS_LOAD)
        val STROKE = ViewerEditSession.Action.Add(
            ViewerMark(0, ViewerMarkKind.PEN, 0, 2f, ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(10f, 10f, 50f, 10f)))
        )
        val PLACER = MainPlacerRequest(
            group = 0,
            path = SIGNATURE,
            pageWidthMm = 210f,
            pageHeightMm = 297f,
            signatureWidthMm = 50f,
            signatureHeightMm = 20f,
            maxXMm = 150f,
            maxYMm = 270f,
            startXMm = 10f,
            startYMm = 10f,
            dpiIndex = 0,
            scanEffect = false,
            grayscale = false
        )

        fun ViewerEditor.draw() {
            beginStroke(0, ViewerTextPoint(10f, 10f), 1f, 5f)
            extendStroke(ViewerTextPoint(50f, 10f))
            endStroke()
        }
    }
}
