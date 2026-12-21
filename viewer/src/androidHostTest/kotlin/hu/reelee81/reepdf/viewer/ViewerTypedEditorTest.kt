package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.text.TextRange
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerTypedEditorTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val document = TypedDocument()
    private val journal = MemoryJournal()
    private var fieldHasFocus = true
    private var windowHasFocus by mutableStateOf(false)
    private val fonts = ViewerTextFonts { weight -> File("../app/src/main/res/font/roboto_${FILES.getValue(weight)}.ttf").readBytes() }
    private val editor = editor(journal)

    private fun weight(value: Int): Int = ViewerMarkText.WEIGHTS.indexOf(value)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun editor(target: ViewerEditJournal?): ViewerEditor = ViewerEditor(scope) { }.also { created ->
        created.journal = target
        created.textFonts = fonts
        created.signatures.attach(NoSignatures)
    }

    private fun editing(on: ViewerEditor = editor) {
        on.attach(document)
        on.onVisible(0..1)
        on.start()
        on.selectTool(ViewerEditTool.TEXT)
    }

    private fun tap(x: Float, y: Float, page: Int = 0, on: ViewerEditor = editor) = on.tapText(page, ViewerTextPoint(x, y), 300f, 400f, 2f)

    private fun typed(page: Int = 0, on: ViewerEditor = editor): List<ViewerMark> = on.addedMarks(page).filter { it.kind == ViewerMarkKind.TYPED }

    private val ViewerMark.typed: ViewerMarkText
        get() = requireNotNull(text)

    private fun open(): ViewerTypingDraft = requireNotNull(editor.typing)

    private fun focusWindow(focused: Boolean) {
        windowHasFocus = focused
        Snapshot.sendApplyNotifications()
    }

    private fun shown(): TextRange = TextRange(open().anchor, open().cursor)

    private fun at(text: String, index: Int): ViewerTextPoint {
        val offsets = ViewerTypedLayout.lines(fonts.font(400), text)[0].offsets
        return ViewerTextPoint(50f + (offsets[index] + offsets[index + 1]) / 2 * ViewerMarkText.DEFAULT_SIZE, 100f)
    }

    private fun edge(text: String, index: Int): ViewerTextPoint =
        ViewerTextPoint(50f + ViewerTypedLayout.lines(fonts.font(400), text)[0].offsets[index] * ViewerMarkText.DEFAULT_SIZE, 100f)

    private fun beside(index: Int, linesBelow: Float = 0f): ViewerTextPoint {
        val text = open().mark.typed
        val (top, bottom) = ViewerTypedLayout.caretLine(fonts.font(text.weight), text, index)
        val down = 0.5f + linesBelow
        return ViewerTextPoint(top.x + (bottom.x - top.x) * down, top.y + (bottom.y - top.y) * down)
    }

    private fun stepped(step: ViewerLineStep): Int {
        editor.moveCaretByLine(step, extends = false)
        assertFalse(open().hasSelection)
        return open().cursor
    }

    private fun linked(text: String): ViewerTypedLink = ViewerTypedLink(editor, TextFieldState(text, TextRange(text.length))) { fieldHasFocus }

    private fun ViewerTypedLink.keyed(change: TextFieldBuffer.() -> Unit) = state.edit {
        change()
        with(input) { transformInput() }
    }

    @Test
    fun aTapOpensAnEmptyBoxAndOnlyTheCommitMakesAStep() {
        editing()
        tap(50f, 100f)

        assertTrue(open().isNew)
        assertEquals("", open().mark.typed.text)
        assertEquals(50f, open().mark.typed.matrix[4], 0f)

        editor.typeText("Hello\nWorld", 9)
        assertEquals("Hello\nWorld", open().mark.typed.text)
        assertEquals(9, open().cursor)
        assertFalse(editor.state.canUndo)

        tap(250f, 380f)
        assertNull(editor.typing)
        assertEquals(listOf("Hello\nWorld"), typed().map { it.typed.text })
        assertEquals(0x000000, typed().single().color)
        assertTrue(editor.state.canUndo)
        editor.undo()
        assertTrue(typed().isEmpty())
    }

    @Test
    fun aChangedTextGoesBackToItsPlaceUnderTheOtherMarksWhenItsBoxCloses() {
        fun kinds() = editor.shownMarks(0).map { it.kind }
        editing()
        tap(50f, 100f)
        editor.typeText("Total", 5)
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertTrue(editor.tapFormMark(0, ViewerTextPoint(60f, 100f), 300f, 400f, 2f))
        editor.selectTool(ViewerEditTool.TEXT)
        assertEquals(listOf(ViewerMarkKind.TYPED, ViewerMarkKind.BOX_X), kinds())

        tap(55f, 100f)
        editor.typeText("Total sum", 9)
        assertEquals(listOf(ViewerMarkKind.BOX_X), kinds())
        editor.commitTyping()

        assertEquals(listOf(ViewerMarkKind.TYPED, ViewerMarkKind.BOX_X), kinds())
        assertEquals("Total sum", typed().single().typed.text)
        tap(55f, 100f)
        editor.chooseColor(2)
        editor.commitTyping()
        assertEquals(listOf(ViewerMarkKind.TYPED, ViewerMarkKind.BOX_X), kinds())
        assertEquals(0xDD0000, typed().single().color)
        repeat(2) { editor.undo() }
        assertEquals(listOf(ViewerMarkKind.TYPED, ViewerMarkKind.BOX_X), kinds())
        assertEquals("Total", typed().single().typed.text)
    }

    @Test
    fun aSavedTextCutByItsLabelStaysCutInAnotherLookAndIsWholeOnceItsWordsOrItsPlaceChange() {
        val text = ViewerMarkText.upright("Total sum", 400, 12f, 50f, 93f)
        val label = floatArrayOf(0f, 0f, 70f, 400f)
        val path = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400)).path
        document.marks[0] = ViewerPageMarks(listOf(ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, label, text)), intArrayOf(7))
        fun assertCut(color: Int, weight: Int) {
            val shown = editor.shownMarks(0).single()
            assertEquals("t", shown.raised?.id)
            assertArrayEquals(label, shown.raised?.clip, 0f)
            assertEquals(listOf(color, weight), listOf(shown.color, shown.typed.weight))
        }
        editing()
        tap(55f, 100f)
        editor.chooseColor(2)
        assertTrue(editor.shownMarks(0).isEmpty())
        editor.commitTyping()
        assertCut(0xDD0000, 400)
        tap(55f, 100f)
        editor.chooseWidth(6)
        editor.commitTyping()
        assertCut(0xDD0000, 700)

        tap(55f, 100f)
        editor.typeText("Total", 5)
        editor.commitTyping()
        assertNull(editor.shownMarks(0).single().raised)
        editor.undo()
        assertCut(0xDD0000, 700)

        tap(55f, 100f)
        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 1f, 1f, 0f))
        editor.dragText(ViewerTextPoint(60f, 100f))
        editor.endTextDrag()
        editor.commitTyping()
        assertNull(editor.shownMarks(0).single().raised)
    }

    @Test
    fun aSavedTextStandingAtTwoPlacesChangesAtBothAndOpensWhereItIsTapped() {
        fun piece(stream: Int, size: Float, left: Float, top: Float, label: FloatArray) = ViewerMarkText.upright("Total sum", 400, size, left, top).let { text ->
            ViewerSavedMark("t", stream, ViewerMarkKind.TYPED, 0, 0f, ViewerTypedPlacement.mark(0, 0, text, fonts.font(400)).path, label, text)
        }
        val (left, right) = floatArrayOf(0f, 0f, 70f, 400f) to floatArrayOf(150f, 0f, 300f, 400f)
        document.marks[0] = ViewerPageMarks(listOf(piece(7, 12f, 50f, 93f, left), piece(8, 18f, 140f, 293f, right)), intArrayOf(7, 8))
        editing()
        tap(160f, 300f)
        editor.chooseColor(2)
        editor.chooseWidth(8)
        editor.commitTyping()

        val shown = editor.shownMarks(0)
        assertEquals(listOf("t" to 900, "t" to 900), shown.map { it.raised?.id to it.typed.weight })
        for ((mark, label) in shown.zip(listOf(left, right))) {
            assertArrayEquals(label, mark.raised?.clip, 0f)
            assertArrayEquals(ViewerTypedPlacement.mark(0, 0, mark.typed, fonts.font(900)).path.points, mark.path.points, 0.001f)
        }

        tap(60f, 100f)
        val open = checkNotNull(editor.typing).mark
        assertEquals(listOf(12f, 50f, 93f), listOf(open.typed.size, open.typed.matrix[4], open.typed.matrix[5]))
        assertNull(open.raised)
        typeAndTakeBack("Total sum")
        editor.commitTyping()
        assertEquals(2, editor.undoSteps)
        assertEquals(2, editor.shownMarks(0).size)
        tap(60f, 100f)
        editor.typeText("Total", 5)
        editor.commitTyping()
        assertEquals(listOf(50f), editor.shownMarks(0).map { it.typed.matrix[4] })
        assertEquals(1, editor.addedMarks(0).size)
    }

    private fun saveText(words: String, size: Float, left: Float, label: FloatArray?, weight: Int = 400) {
        val text = ViewerMarkText.upright(words, weight, size, left, 93f)
        val path = ViewerTypedPlacement.mark(0, 0, text, fonts.font(weight)).path
        document.marks[0] = ViewerPageMarks(listOf(ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, label, text)), intArrayOf(7))
    }

    private fun assertWritten(id: String?, weight: Int, size: Float, left: Float) {
        val mark = editor.shownMarks(0).single()
        assertEquals(id, mark.raised?.id)
        assertEquals(weight, mark.typed.weight)
        assertArrayEquals(floatArrayOf(size, left, 93f), floatArrayOf(mark.typed.size, mark.typed.matrix[4], mark.typed.matrix[5]), 0.001f)
    }

    @Test
    fun aTextItsLabelCutsKeepsItsPlaceAndItsSizeInEveryWeightEvenWhereItReachesBeyondThePage() {
        val label = floatArrayOf(10f, 10f, 290f, 390f)
        for ((words, size, left) in listOf(Triple("Total sum of the label", 12f, -40f), Triple("Total sum of the whole label and more", 40f, -200f))) {
            saveText(words, size, left, label)
            editing()
            tap(20f, 100f)
            editor.chooseWidth(weight(700))
            assertEquals(left, open().mark.typed.matrix[4], 0f)
            editor.commitTyping()
            assertWritten("t", 700, size, left)

            tap(20f, 100f)
            editor.beginWidthChoice()
            for (index in ViewerMarkText.WEIGHTS.indices) {
                editor.chooseWidth(index)
                assertEquals(left, open().mark.typed.matrix[4], 0f)
            }
            editor.chooseWidth(weight(300))
            editor.endWidthChoice()
            editor.chooseColor(2)
            editor.chooseWidth(weight(900))
            editor.commitTyping()
            assertWritten("t", 900, size, left)
            assertEquals(4, editor.undoSteps)
            editor.undo()
            assertWritten("t", 300, size, left)
        }
    }

    @Test
    fun aTextThatShowsWholeIsStillPulledBackFromThePageEdgeWhenItGetsHeavier() {
        fun width(weight: Int) = ViewerTypedLayout.lines(fonts.font(weight), "Total sum")[0].width * 12f
        val letters = ViewerSignaturePlacement.box(ViewerTypedPlacement.letters(ViewerMarkText.upright("Total sum", 400, 12f, 0f, 93f), fonts.font(400)), 0f)[2]
        for (beyond in listOf(0f, 0.3f)) {
            saveText("Total sum", 12f, 300f + beyond - letters, floatArrayOf(0f, 0f, 300f, 400f))
            editing()
            tap(280f, 100f)

            editor.chooseWidth(weight(900))
            editor.commitTyping()

            assertWritten(null, 900, 12f, 300f - width(900))
        }
    }

    @Test
    fun aTextOfWhichALighterWeightWouldShowNothingStaysCutWhereItIs() {
        val width = ViewerTypedLayout.lines(fonts.font(900), "Total sum")[0].width * 40f
        saveText("Total sum", 40f, 104f - width, floatArrayOf(100f, 0f, 400f, 400f), weight = 900)
        editing()
        tap(101f, 100f)

        editor.beginWidthChoice()
        editor.chooseWidth(weight(100))
        assertEquals(104f - width, open().mark.typed.matrix[4], 0.001f)
        editor.chooseWidth(weight(800))
        assertEquals(104f - width, open().mark.typed.matrix[4], 0.001f)
        editor.chooseWidth(weight(100))
        editor.endWidthChoice()
        editor.commitTyping()

        assertWritten("t", 100, 40f, 104f - width)
        assertEquals(1, editor.undoSteps)
        editor.undo()
        assertTrue(editor.shownMarks(0).isEmpty())
    }

    @Test
    fun aTextAcrossTwoNeighborLabelsShowsWholeSoAHeavierWeightPullsItBackFromThePageEdge() {
        val words = "Total sum of the label printed on this sheet"
        fun width(weight: Int) = ViewerTypedLayout.lines(fonts.font(weight), words)[0].width * 12f
        val left = 299f - width(400)
        val text = ViewerMarkText.upright(words, 400, 12f, left, 93f)
        val path = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400)).path
        for ((first, second) in listOf(floatArrayOf(0f, 0f, 150f, 400f) to floatArrayOf(150f, 0f, 300f, 400f), floatArrayOf(0f, 0f, 140f, 400f) to floatArrayOf(160f, 0f, 300f, 400f))) {
            val pieces = listOf(ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, first, text), ViewerSavedMark("t", 8, ViewerMarkKind.TYPED, 0, 0f, path, second, text))
            document.marks[0] = ViewerPageMarks(pieces, intArrayOf(7, 8))
            editing()
            tap(left + 60f, 100f)
            assertFalse(open().isNew)

            editor.chooseWidth(weight(900))
            editor.commitTyping()

            if (first[2] == second[0]) {
                assertWritten(null, 900, 12f, 300f - width(900))
            } else {
                assertEquals(listOf("t", "t"), editor.shownMarks(0).map { it.raised?.id })
                assertEquals(listOf(left), editor.shownMarks(0).map { it.typed.matrix[4] }.distinct())
            }
        }
    }

    @Test
    fun aGapBetweenTwoLabelsOnlyBetweenTheWordsOrLinesOfATextCutsNothingSoAHeavierWeightPullsItBackFromThePageEdge() {
        for (words in listOf("Total sum of the label", "Total sum\nof the label printed")) {
            fun width(weight: Int) = ViewerTypedLayout.lines(fonts.font(weight), words).maxOf { it.width } * 12f
            val left = 299f - width(400)
            val text = ViewerMarkText.upright(words, 400, 12f, left, 93f)
            val letters = ViewerMarkHit.flatten(ViewerTypedPlacement.letters(text, fonts.font(400))).map { ViewerSignaturePlacement.box(it, 0f) }
            val (upper, lower) = letters.partition { it[3] < 93f + ViewerMarkText.LINE_HEIGHT * 12f }
            val (first, second) = if (lower.isEmpty()) {
                floatArrayOf(0f, 0f, letters[4][2] + 0.6f, 400f) to floatArrayOf(letters[5][0] - 0.6f, 0f, 300f, 400f)
            } else {
                floatArrayOf(0f, 0f, 300f, upper.maxOf { it[3] } + 0.6f) to floatArrayOf(0f, lower.minOf { it[1] } - 0.6f, 300f, 400f)
            }
            val path = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400)).path
            val pieces = listOf(ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, first, text), ViewerSavedMark("t", 8, ViewerMarkKind.TYPED, 0, 0f, path, second, text))
            document.marks[0] = ViewerPageMarks(pieces, intArrayOf(7, 8))
            editing()
            tap(left + 5f, 100f)
            assertFalse(open().isNew)

            editor.chooseWidth(weight(900))
            editor.commitTyping()

            assertWritten(null, 900, 12f, 300f - width(900))
        }
    }

    @Test
    fun aTextOfWhichOnlyTheEmptyPartOfItsLineReachesIntoItsLabelIsNeitherOpenedNorErasedThere() {
        for ((top, shows) in listOf(105.5f to false, 103.5f to true)) {
            saveText("Total sum", 12f, 50f, floatArrayOf(0f, top, 300f, 400f))
            editing()

            tap(70f, top + 0.5f)
            assertEquals("label from $top", !shows, open().isNew)
            editor.commitTyping()
            editor.selectTool(ViewerEditTool.ERASER)
            editor.beginErase(0, ViewerTextPoint(70f, top + 0.5f), 0.5f)
            editor.endErase()

            assertEquals("label from $top", if (shows) 1 else 0, editor.undoSteps)
        }
    }

    @Test
    fun aLighterWeightThatLeavesOnlyTheEmptyEdgeOfItsLineInItsLabelKeepsTheTextCutWhereItIs() {
        saveText("milk", 40f, 100f, floatArrayOf(0f, 0f, 102.5f, 400f), weight = 900)
        editing()
        tap(101f, 110f)
        assertFalse(open().isNew)

        editor.chooseWidth(weight(100))

        assertEquals(100f, open().mark.typed.matrix[4], 0.001f)
        editor.commitTyping()
        assertWritten("t", 100, 40f, 100f)
    }

    @Test
    fun aTextOfWhichOnlyAHairOfItsLettersShowedStaysWhereItIsWhenAHeavierWeightShowsNoLess() {
        val start = checkNotNull(fonts.font(800).inkBox('m'.code))[0] * 40f
        saveText("milk", 40f, 100f, floatArrayOf(0f, 0f, 100.2f + start, 400f), weight = 800)
        editing()
        tap(101f, 110f)
        assertFalse(open().isNew)

        editor.chooseWidth(weight(900))
        editor.commitTyping()

        assertWritten("t", 900, 40f, 100f)
    }

    @Test
    fun aTextStandingAtTwoPlacesIsCutWhereItIsTappedEvenWhereTheLabelOfItsOtherPlaceLies() {
        val words = "Total sum of the label"
        val text = ViewerMarkText.upright(words, 400, 12f, 300f - ViewerTypedLayout.lines(fonts.font(400), words)[0].width * 12f, 93f)
        val path = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400)).path
        val elsewhere = ViewerMarkText.upright(words, 400, 12f, 150f, 293f)
        val pieces = listOf(
            ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, floatArrayOf(0f, 0f, 280f, 400f), text),
            ViewerSavedMark("t", 8, ViewerMarkKind.TYPED, 0, 0f, ViewerTypedPlacement.mark(0, 0, elsewhere, fonts.font(400)).path, floatArrayOf(280f, 0f, 300f, 400f), elsewhere)
        )
        document.marks[0] = ViewerPageMarks(pieces, intArrayOf(7, 8))
        editing()
        tap(text.matrix[4] + 20f, 100f)
        assertFalse(open().isNew)

        editor.chooseWidth(weight(900))

        assertEquals(text.matrix[4], open().mark.typed.matrix[4], 0f)
    }

    @Test
    fun aRecoloredTextIsNeitherOpenedNorErasedWhereOnlyTheEmptyPartOfItsLineShows() {
        val text = ViewerMarkText.upright("Total sum", 400, 40f, 50f, 93f)
        val path = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400)).path
        val pieces = listOf(
            ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, floatArrayOf(0f, 0f, 300f, 131f), text),
            ViewerSavedMark("t", 8, ViewerMarkKind.TYPED, 0, 0f, path, floatArrayOf(0f, 131f, 300f, 400f), text)
        )
        document.marks[0] = ViewerPageMarks(pieces, intArrayOf(7, 8))
        editing()
        tap(70f, 110f)
        editor.chooseColor(2)
        editor.commitTyping()
        assertEquals(listOf("t", "t"), editor.shownMarks(0).map { it.raised?.id })

        tap(70f, 137f)
        assertTrue(open().isNew)
        editor.commitTyping()
        editor.selectTool(ViewerEditTool.ERASER)
        editor.beginErase(0, ViewerTextPoint(70f, 137f), 0.5f)
        editor.endErase()

        assertEquals(1, editor.undoSteps)
        assertEquals(listOf("t", "t"), editor.shownMarks(0).map { it.raised?.id })
    }

    private fun typeAndTakeBack(words: String) {
        editor.typeText(words + "x", words.length + 1)
        assertTrue(editor.canUndo)
        assertFalse(editor.canRedo)
        editor.typeText(words, words.length)
    }

    @Test
    fun aLetterTypedIntoASavedTextAndTakenBackLeavesNoStepAndNothingToSave() {
        for (label in listOf(null, floatArrayOf(10f, 10f, 70f, 390f))) {
            saveText("Total sum", 12f, 50f, label)
            editing()
            tap(55f, 100f)

            typeAndTakeBack("Total sum")

            assertFalse(editor.canUndo)
            assertEquals(0, editor.undoSteps)
            editor.commitTyping()
            assertEquals(0, editor.undoSteps)
            assertFalse(editor.state.hasChanges)
            assertTrue(editor.shownMarks(0).isEmpty())
            assertTrue(document.edits[7]?.isOriginal != false)
        }
    }

    @Test
    fun aLetterTypedIntoATextOfThisVisitAndTakenBackIsNoStepOfItsOwn() {
        editing()
        tap(50f, 100f)
        editor.typeText("Label", 5)
        editor.commitTyping()
        val placed = typed().single()

        tap(52f, 100f)
        typeAndTakeBack("Label")
        editor.commitTyping()
        assertSame(placed, typed().single())
        assertEquals(1, editor.undoSteps)

        tap(52f, 100f)
        typeAndTakeBack("Label")
        editor.chooseColor(2)
        assertEquals(2, editor.undoSteps)
        typeAndTakeBack("Label")
        assertEquals(2, editor.undoSteps)
        editor.undo()
        assertSame(placed, typed().single())

        tap(52f, 100f)
        typeAndTakeBack("Label")
        assertTrue(editor.canRedo)
        editor.commitTyping()
        editor.redo()
        assertEquals(0xDD0000, typed().single().color)
    }

    @Test
    fun aTextTypedBackInAnotherColorIsAStepAndAHiddenHyphenOfAnOldFileIsNoChangeOfItsOwn() {
        saveText("Total sum", 12f, 50f, null)
        editing()
        tap(55f, 100f)
        editor.typeText("", 0)
        editor.chooseColor(2)
        editor.typeText("Total sum", 9)
        editor.commitTyping()
        assertEquals(1, editor.undoSteps)
        assertEquals(0xDD0000, editor.shownMarks(0).single().color)

        saveText("Total" + 0xAD.toChar() + "sum", 12f, 50f, null)
        editing()
        tap(55f, 100f)
        typeAndTakeBack("Total-sum")
        editor.commitTyping()
        assertEquals(0, editor.undoSteps)
    }

    @Test
    fun aTextTypedBackInAnotherSizeOrWithOtherLettersIsAStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Label", 5)
        editor.commitTyping()

        tap(52f, 100f)
        editor.typeText("Lapel", 5)
        editor.commitTyping()
        assertEquals(2, editor.undoSteps)

        tap(52f, 100f)
        editor.typeText("Lapel ".repeat(30), 5)
        editor.typeText("Lapel", 5)
        assertTrue(open().mark.typed.size < ViewerMarkText.DEFAULT_SIZE)
        editor.commitTyping()
        assertEquals(3, editor.undoSteps)
    }

    @Test
    fun anEmptyBoxLeavesNothingBehind() {
        editing()
        tap(50f, 100f)
        editor.typeText("   \n", 4)
        tap(250f, 380f)

        assertNull(editor.typing)
        assertTrue(typed().isEmpty())
        assertFalse(editor.state.canUndo)
    }

    @Test
    fun lettersTheFontLacksNeverReachTheBoxAndTheCaretFollows() {
        editing()
        tap(50f, 100f)

        editor.typeText("ab😀c\t中", 4)

        assertEquals("abc", open().mark.typed.text)
        assertEquals(2, open().cursor)
        editor.moveCaret(99)
        assertEquals(3, open().cursor)
    }

    @Test
    fun typingIntoAFullBoxKeepsWhatWasThere() {
        editing()
        tap(10f, 10f)
        val full = "a".repeat(ViewerMarkText.MAX_CHARS - 1) + "Z"
        editor.typeText(full, full.length)
        assertEquals(full, open().mark.typed.text)

        editor.typeText(full.substring(0, 20) + "new" + full.substring(20), 23)

        assertEquals(full, open().mark.typed.text)
        assertEquals(20, open().cursor)
    }

    @Test
    fun aTapInsideTheOpenBoxOnlyMovesTheCaret() {
        editing()
        tap(50f, 100f)
        editor.typeText("Caret", 5)
        val text = open().mark.typed

        editor.placeCaret(0, ViewerTextPoint(50.5f, 100f))
        assertEquals(0, open().cursor)
        editor.placeCaret(1, ViewerTextPoint(200f, 100f))
        assertEquals(0, open().cursor)
        assertSame(text, open().mark.typed)
        editor.placeCaret(0, ViewerTextPoint(200f, 100f))
        assertEquals(5, open().cursor)
        assertTrue(open().isNew)
    }

    @Test
    fun aTapInTheOpenBoxFrameOnlyPutsTheCaretThereAndTakesTheSelectionAway() {
        editing()
        tap(50f, 100f)
        editor.typeText("Caret here", 10)
        editor.selectText(0, at("Caret here", 7))
        editor.endSelecting()
        assertTrue(open().touch)
        val text = open().mark.typed
        val point = ViewerTextPoint(50f + ViewerTypedLayout.lines(fonts.font(400), text.text)[0].offsets[5] * text.size, 100f)
        val writes = journal.snapshots.size

        assertTrue(editor.grabText(0, point, 10f, 2f, 4f))
        assertSame(open().mark, editor.draggedText)
        editor.cancelGesture()
        editor.placeCaret(0, point)

        assertNull(editor.draggedText)
        assertEquals(TextRange(5), shown())
        assertFalse(open().touch)
        assertSame(text, open().mark.typed)
        assertTrue(open().isNew)
        assertFalse(editor.state.canUndo)
        assertEquals(writes + 1, journal.snapshots.size)
    }

    @Test
    fun aLongPressInTheOpenBoxSelectsTheWordAndTheJournalWaitsForTheRelease() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        val writes = journal.snapshots.size

        editor.selectText(0, at("Hello world", 7))
        assertEquals(TextRange(6, 11), shown())
        assertTrue(open().touch)
        editor.dragSelection(0, edge("Hello world", 2))
        assertEquals(TextRange(11, 2), shown())
        editor.dragSelection(0, at("Hello world", 8))
        assertEquals(TextRange(6, 11), shown())
        editor.dragSelection(0, edge("Hello world", 2))
        assertEquals(writes, journal.snapshots.size)

        editor.endSelecting()
        assertEquals(writes + 1, journal.snapshots.size)
        val back = requireNotNull(resumed().typing)
        assertEquals(11, back.anchor)
        assertEquals(2, back.cursor)
        assertTrue(back.touch)
        assertFalse(editor.state.canUndo)
    }

    @Test
    fun aLongPressOnASpaceAfterTheLineOrInAnEmptyBoxPutsOnlyTheCaret() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hi there", 8)

        editor.selectText(0, at("Hi there", 2))
        assertFalse(open().hasSelection)
        assertTrue(open().cursor in 2..3)
        assertTrue(open().touch)
        editor.selectText(0, edge("Hi there", 8).let { ViewerTextPoint(it.x + 5f, it.y) })
        assertEquals(TextRange(8), shown())
        assertTrue(open().touch)
        editor.endSelecting()
        tap(250f, 380f)

        tap(50f, 300f)
        editor.selectText(0, ViewerTextPoint(55f, 300f))
        assertEquals(TextRange(0), shown())
        assertTrue(open().touch)
        assertTrue(open().isNew)
    }

    @Test
    fun aLongPressWithoutAnOpenBoxOpensTheTextOrPlacesANewBoxAndWithOneItOnlyCloses() {
        editing()
        tap(50f, 100f)
        editor.typeText("first second", 12)
        tap(250f, 380f)
        val placed = typed().single()

        editor.longPressText(0, at("first second", 8), 300f, 400f, 2f)
        assertSame(placed, open().editing.single())
        assertEquals(TextRange(6, 12), shown())
        assertTrue(open().touch)
        editor.endSelecting()

        editor.longPressText(0, ViewerTextPoint(150f, 300f), 300f, 400f, 2f)
        assertNull(editor.typing)
        assertEquals(listOf("first second"), typed().map { it.typed.text })

        editor.longPressText(0, ViewerTextPoint(150f, 300f), 300f, 400f, 2f)
        assertTrue(open().isNew)
        assertEquals("", open().mark.typed.text)
        assertEquals(TextRange(0), shown())
        assertTrue(open().touch)
        editor.endSelecting()
        assertTrue(requireNotNull(resumed().typing).touch)
    }

    @Test
    fun aHandleDragMovesOnlyItsOwnEndAndTheEndsMayCross() {
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        editor.selectText(0, at("one two three", 5))
        editor.endSelecting()
        assertEquals(TextRange(4, 7), shown())
        val writes = journal.snapshots.size

        editor.beginHandleDrag(ViewerSelection.Handle.END)
        editor.dragSelection(0, edge("one two three", 13))
        assertEquals(TextRange(4, 13), shown())
        editor.dragSelection(0, edge("one two three", 0))
        assertEquals(TextRange(4, 0), shown())
        assertEquals(writes, journal.snapshots.size)
        editor.endSelecting()
        assertEquals(writes + 1, journal.snapshots.size)

        editor.beginHandleDrag(ViewerSelection.Handle.START)
        editor.dragSelection(0, edge("one two three", 8))
        assertEquals(TextRange(4, 8), shown())
        assertTrue(open().touch)
        editor.endSelecting()
        assertFalse(editor.state.canUndo)
    }

    @Test
    fun aCaretAFingerPlacedHasAHandleUntilTheTextChangesOrASelectionIsTakenAway() {
        editing()
        tap(50f, 100f)
        editor.placeCaret(0, ViewerTextPoint(55f, 100f))
        assertFalse(editor.showsCaretHandle)
        editor.typeText(HELLO, 11)
        assertFalse(editor.showsCaretHandle)

        val keeping = listOf(
            { editor.moveCaret(2) },
            { editor.moveCaretByLine(ViewerLineStep.LAST, extends = false) },
            { editor.pasteTyped("中\t") },
            { editor.leaveTouch() },
            { editor.chooseColor(2) },
            { editor.chooseWidth(weight(700)) },
            {
                editor.moveCaret(4, anchor = 1)
                assertFalse(editor.showsCaretHandle)
                editor.moveCaret(4)
            },
            {
                editor.selectAllTyped()
                assertFalse(editor.showsCaretHandle)
                editor.copyTyped()
            }
        )
        val taking = listOf(
            { editor.typeText("Hello worlds", 12) },
            { editor.pasteTyped("x") },
            {
                editor.selectAllTyped()
                editor.deselectTyped()
            },
            {
                editor.selectText(0, at(HELLO, 7))
                editor.endSelecting()
                editor.copyTyped()
            },
            {
                editor.selectText(0, at(HELLO, 7))
                editor.endSelecting()
                editor.cutTyped()
            }
        )
        for ((changes, left) in listOf(keeping to true, taking to false)) {
            for ((at, change) in changes.withIndex()) {
                editor.typeText(HELLO, 11)
                editor.placeCaret(0, at(HELLO, 3))
                assertTrue(editor.showsCaretHandle)
                change()
                assertFalse(open().hasSelection)
                assertEquals("change $at", left, editor.showsCaretHandle)
            }
        }
        editor.commitTyping()
        assertFalse(editor.showsCaretHandle)
    }

    @Test
    fun aTextOpenedByATapHasTheHandleAtOnceAndALongPressBringsItOnlyAtTheRelease() {
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        tap(250f, 380f)
        tap(52f, 100f)
        assertTrue(editor.showsCaretHandle)
        tap(250f, 380f)

        editor.longPressText(0, at(HELLO, 5), 300f, 400f, 2f)
        assertFalse(open().hasSelection)
        assertFalse(editor.showsCaretHandle)
        editor.endSelecting()
        assertTrue(editor.showsCaretHandle)
        assertTrue(open().touch)

        editor.selectText(0, at(HELLO, 5))
        editor.dragSelection(0, edge(HELLO, 11))
        editor.endSelecting()
        assertTrue(editor.showsTypedHandles)
        assertFalse(editor.showsCaretHandle)
        editor.commitTyping()

        editor.longPressText(0, at(HELLO, 7), 300f, 400f, 2f)
        editor.endSelecting()
        assertEquals(TextRange(6, 11), shown())
        editor.moveCaret(8)
        assertTrue(editor.showsCaret)
        assertFalse(editor.showsCaretHandle)
    }

    @Test
    fun whileTheBoxIsDraggedNeitherTheCaretNorItsHandleIsShown() {
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        editor.placeCaret(0, at(HELLO, 3))
        for (corner in listOf(false, true)) {
            val frame = ViewerTypedPlacement.shown(open().mark.typed, fonts.font(400), 300f, 400f)
            val start = if (corner) ViewerTextPoint(frame[2] + 4f, frame[3] + 4f) else ViewerTextPoint(frame[0] + 5f, frame[1] + 5f)
            assertTrue(editor.grabText(0, start, 10f, 2f, 4f))
            assertEquals(corner, editor.grabsCorner)
            assertTrue(editor.showsCaret && editor.showsCaretHandle)
            editor.dragText(ViewerTextPoint(start.x + 20f, start.y + 20f))
            assertFalse(editor.showsCaret || editor.showsCaretHandle)
            editor.endTextDrag()
            assertTrue(editor.showsCaret && editor.showsCaretHandle)
        }
    }

    @Test
    fun aTapOnTheHandleOfTheCaretOpensTheMenuAndTheNextOneClosesIt() {
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        val typed = open()
        editor.tapCaretHandle()
        assertSame(typed, open())

        editor.placeCaret(0, edge(HELLO, 7))
        val reveals = editor.caretReveals
        for (shows in listOf(true, false, true)) {
            editor.tapCaretHandle()
            assertEquals(shows, open().touch)
            assertEquals(TextRange(7), shown())
            assertTrue(editor.showsCaretHandle)
            assertEquals(shows, requireNotNull(resumed().typing).touch)
            assertTrue(resumed().showsCaret)
            assertFalse(resumed().showsCaretHandle)
        }
        assertEquals(reveals, editor.caretReveals)
        editor.pasteTyped("arm w")
        assertEquals("Hello warm world", open().mark.typed.text)
        assertFalse(open().touch)
    }

    @Test
    fun theBoxFollowsTheFocusOfItsWindowAsATextFieldDoes() {
        scope.launch { editor.followWindow { windowHasFocus } }
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        editor.placeCaret(0, edge(HELLO, 7))
        editor.tapCaretHandle()
        assertTrue(editor.showsCaret && editor.showsCaretHandle)
        focusWindow(true)
        assertTrue(editor.showsCaret && editor.showsCaretHandle)

        val typed = open()
        val writes = journal.snapshots.size
        val reveals = editor.caretReveals
        focusWindow(false)
        assertFalse(editor.showsCaret || editor.showsCaretHandle)
        focusWindow(true)
        assertTrue(editor.showsCaret)
        assertFalse(editor.showsCaretHandle)
        assertSame(typed, open())
        assertTrue(open().touch)
        assertEquals(writes, journal.snapshots.size)
        assertEquals(reveals, editor.caretReveals)

        editor.placeCaret(0, edge(HELLO, 7))
        assertTrue(editor.showsCaretHandle)
        assertFalse(open().touch)

        editor.selectText(0, at(HELLO, 7))
        editor.endSelecting()
        val selected = open()
        assertTrue(editor.showsTypedHandles)
        focusWindow(false)
        assertFalse(editor.showsTypedHandles)
        focusWindow(true)
        assertTrue(editor.showsTypedHandles)
        assertSame(selected, open())

        editor.placeCaret(0, edge(HELLO, 7))
        val restored = (ViewerEditJournalFormat.read(ByteArrayInputStream(journal.bytes)::read, IDENTITY) as ViewerEditJournalRead.Found).restore
        editor.attach(document)
        editor.resume(RESUME, restored)
        assertTrue(editor.showsCaret)
        assertFalse(editor.showsCaretHandle)
    }

    @Test
    fun aFingerHoldingTheSelectionLetsItGoWhenTheWindowLosesTheFocus() {
        scope.launch { editor.followWindow { windowHasFocus } }
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        for (handle in listOf(null) + ViewerSelection.Handle.entries) {
            focusWindow(true)
            val onCaret = handle == ViewerSelection.Handle.CARET
            if (onCaret) editor.placeCaret(0, edge("one two three", 5)) else editor.selectText(0, at("one two three", 5))
            if (handle != null) {
                editor.endSelecting()
                editor.beginHandleDrag(handle)
            }
            editor.dragSelection(0, edge("one two three", 8))
            val held = shown()
            val writes = journal.snapshots.size
            val reveals = editor.caretReveals
            assertTrue(editor.holdsSelection)

            focusWindow(false)
            assertFalse(editor.holdsSelection)
            editor.dragSelection(0, edge("one two three", 13))
            editor.endSelecting()
            assertEquals(held, shown())
            assertEquals(writes + 1, journal.snapshots.size)
            assertEquals(held, requireNotNull(resumed().typing).let { TextRange(it.anchor, it.cursor) })
            assertEquals(if (onCaret) reveals + 1 else reveals, editor.caretReveals)
        }
    }

    @Test
    fun aBoxBeingMovedAndAWeightBeingChosenDoNotNoticeTheWindowLosingTheFocus() {
        scope.launch { editor.followWindow { windowHasFocus } }
        focusWindow(true)
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        editor.placeCaret(0, at(HELLO, 3))
        val before = open().mark.typed.matrix[4]
        assertTrue(editor.grabText(0, ViewerTextPoint(60f, 100f), 1f, 2f, 1f))
        editor.dragText(ViewerTextPoint(70f, 100f))
        focusWindow(false)
        editor.dragText(ViewerTextPoint(90f, 100f))
        editor.endTextDrag()
        assertEquals(before + 30f, open().mark.typed.matrix[4], 0.001f)
        assertEquals(2, editor.undoSteps)

        focusWindow(true)
        editor.placeCaret(0, ViewerTextPoint(90f, 100f))
        editor.beginWidthChoice()
        editor.chooseWidth(weight(700))
        focusWindow(false)
        editor.chooseWidth(weight(900))
        editor.endWidthChoice()
        assertEquals(900, open().mark.typed.weight)
        assertEquals(3, editor.undoSteps)
    }

    @Test
    fun theCaretBlinksOnlyWithTheFocusOfTheWindowAndIsSeenAtOnceWhenItComesBack() {
        val scheduler = TestCoroutineScheduler()
        val blinking = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
        var now = 0
        val seen = ArrayList<Pair<Int, Boolean>>()
        fun settle() = repeat(3) {
            scheduler.runCurrent()
            Snapshot.sendApplyNotifications()
        }
        fun wait(millis: Int) {
            settle()
            repeat(millis / 100) {
                now += 100
                scheduler.advanceTimeBy(100.milliseconds)
                settle()
            }
        }
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        focusWindow(true)
        blinking.launch { editor.followWindow { windowHasFocus } }
        blinking.launch { blinkCaret(editor) { seen += now to it } }
        wait(700)
        focusWindow(false)
        wait(2_000)
        focusWindow(true)
        wait(600)
        editor.commitTyping()
        wait(2_000)
        blinking.cancel()
        assertEquals(listOf(0 to true, 500 to false, 700 to true, 2_700 to true, 3_200 to false, 3_300 to true), seen)
    }

    @Test
    fun onlyAHandleThatIsShownCanBeHeld() {
        editing()
        tap(50f, 100f)
        editor.typeText(HELLO, 11)
        fun held() = ViewerSelection.Handle.entries.filter { handle ->
            editor.beginHandleDrag(handle)
            editor.holdsSelection.also { editor.endSelecting() }
        }
        assertTrue(held().isEmpty())
        editor.placeCaret(0, edge(HELLO, 7))
        assertEquals(listOf(ViewerSelection.Handle.CARET), held())
        editor.moveCaret(4, anchor = 1)
        assertTrue(held().isEmpty())
        editor.selectAllTyped()
        assertEquals(SELECTION_HANDLES, held().toSet())
    }

    @Test
    fun theHandleOfTheCaretMovesOnlyTheCaretAndLeavesTheMenuAsItWas() {
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        for (menu in listOf(false, true)) {
            editor.placeCaret(0, edge("one two three", 2))
            if (menu) editor.tapCaretHandle()
            val reveals = editor.caretReveals
            val writes = journal.snapshots.size

            editor.beginHandleDrag(ViewerSelection.Handle.CARET)
            for (index in listOf(9, 0, 13)) {
                editor.dragSelection(0, edge("one two three", index))
                assertEquals(TextRange(index), shown())
                assertTrue(editor.holdsCaret && editor.showsCaretHandle)
            }
            editor.dragSelection(1, edge("one two three", 4))
            assertEquals(TextRange(13), shown())
            assertEquals(writes, journal.snapshots.size)
            assertEquals(reveals, editor.caretReveals)
            editor.endSelecting()

            assertFalse(editor.holdsSelection || editor.holdsCaret)
            assertEquals(writes + 1, journal.snapshots.size)
            assertEquals(menu, open().touch)
            assertEquals(reveals + 1, editor.caretReveals)
        }
        assertFalse(editor.state.canUndo)
    }

    @Test
    fun theCaretIsFollowedAfterTypingKeysTapsAndTheBarButNeverWhileAFingerHoldsTheSelection() {
        editing()
        var reveals = editor.caretReveals
        tap(50f, 100f)
        assertEquals(++reveals, editor.caretReveals)
        editor.typeText("one two three", 13)
        assertEquals(++reveals, editor.caretReveals)

        editor.selectText(0, at("one two three", 5))
        editor.dragSelection(0, edge("one two three", 13))
        editor.dragSelection(0, edge("one two three", 0))
        editor.endSelecting()
        editor.beginHandleDrag(ViewerSelection.Handle.START)
        editor.dragSelection(0, edge("one two three", 8))
        editor.endSelecting()
        assertEquals(TextRange(7, 8), shown())
        assertEquals(reveals, editor.caretReveals)

        editor.moveCaret(2)
        assertEquals(++reveals, editor.caretReveals)
        editor.selectAllTyped()
        assertEquals(++reveals, editor.caretReveals)
        tap(52f, 100f)
        assertEquals(++reveals, editor.caretReveals)
        editor.commitTyping()
        assertEquals(reveals, editor.caretReveals)

        editor.longPressText(0, at("one two three", 5), 300f, 400f, 2f)
        assertEquals(++reveals, editor.caretReveals)
        editor.dragSelection(0, edge("one two three", 13))
        editor.endSelecting()
        assertEquals(TextRange(4, 13), shown())
        assertEquals(reveals, editor.caretReveals)
        assertEquals(1, resumed().caretReveals)
    }

    @Test
    fun anyOtherChangeOfTheBoxEndsTheFingersHoldSoItNeverSelectsPlacesTheTextNoLongerHas() {
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        val link = linked("one two three")
        val field = link.state
        val others = listOf(
            { editor.typeText("one", 3) },
            { editor.moveCaret(1) },
            { editor.selectAllTyped() },
            { editor.leaveTouch() },
            { editor.chooseColor(2) },
            { editor.chooseWidth(weight(700)) }
        )

        for (other in others) {
            editor.typeText("one two three", 13)
            editor.selectAllTyped()
            editor.beginHandleDrag(ViewerSelection.Handle.START)
            editor.dragSelection(0, edge("one two three", 4))
            assertTrue(editor.holdsSelection)
            assertEquals(TextRange(13, 4), shown())
            val writes = journal.snapshots.size

            other()
            assertFalse(editor.holdsSelection)
            assertTrue(journal.snapshots.size > writes)
            val left = shown()
            val text = open().mark.typed.text
            val written = journal.snapshots.size

            editor.dragSelection(0, edge("one two three", 1))
            editor.endSelecting()
            assertEquals(left, shown())
            assertEquals(written, journal.snapshots.size)
            link.show()
            assertEquals(text, field.text.toString())
            assertEquals(left, field.selection)
            assertEquals(text, requireNotNull(resumed().typing).mark.typed.text)
        }
    }

    @Test
    fun aFieldThatHasNotCaughtUpWithTheBoxNeverTakesTheChangeOfTheBoxBack() {
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        val link = linked("one two three")

        editor.selectAllTyped()
        editor.beginHandleDrag(ViewerSelection.Handle.END)
        editor.dragSelection(0, edge("one two three", 9))
        link.show()
        link.follow()
        editor.dragSelection(0, edge("one two three", 11))
        editor.endSelecting()
        link.follow()
        assertEquals(TextRange(0, 11), shown())
        assertTrue(open().touch)
        link.show()
        link.follow()
        assertEquals(TextRange(0, 11), shown())
        assertEquals(TextRange(0, 11), link.state.selection)
        assertTrue(open().touch)

        link.keyed {
            append("!")
            selection = TextRange(14)
        }
        editor.placeCaret(0, edge("one two three", 2))
        link.follow()
        assertEquals("one two three!", open().mark.typed.text)
        assertEquals(TextRange(2), shown())
        link.show()
        assertEquals(TextRange(2), link.state.selection)
    }

    @Test
    fun aSelectionLeavesNothingInTheUndoHistoryOfTheField() {
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        val link = linked("one two three")
        val field = link.state

        editor.selectText(0, at("one two three", 5))
        for (index in 8..13) {
            editor.dragSelection(0, edge("one two three", index))
            link.show()
            assertEquals(TextRange(4, index), field.selection)
        }
        editor.endSelecting()
        editor.placeCaret(0, edge("one two three", 2))
        link.show()
        link.keyed { selection = TextRange(0, 3) }
        assertFalse(field.undoState.canUndo)

        assertEquals("one", editor.cutTyped())
        link.show()
        assertEquals(" two three", field.text.toString())
        field.undoState.undo()
        assertEquals("one two three", field.text.toString())
        assertFalse(field.undoState.canUndo)
        link.follow()
        assertEquals("one two three", open().mark.typed.text)
    }

    @Test
    fun whateverWaitsForTheReleaseGoesOnOnlyWhenNoFingerHoldsTheSelection() {
        var done = 0
        fun waits(): Job = scope.launch {
            editor.awaitSelectionRelease()
            done++
        }
        editing()
        tap(50f, 100f)
        editor.typeText("one two three", 13)
        waits()
        assertEquals(1, done)

        editor.selectText(0, at("one two three", 5))
        waits()
        editor.dragSelection(0, edge("one two three", 13))
        Snapshot.sendApplyNotifications()
        assertEquals(1, done)
        editor.endSelecting()
        Snapshot.sendApplyNotifications()
        assertEquals(2, done)

        editor.beginHandleDrag(ViewerSelection.Handle.START)
        waits()
        assertEquals(2, done)
        editor.commitTyping()
        Snapshot.sendApplyNotifications()
        assertEquals(3, done)
    }

    @Test
    fun aStepUpOrDownGoesToThePlaceOnThePageNearestToTheCaretInEveryWeight() {
        val narrow = "Fill it till ő is ill, 11.1"
        val wide = "MAMMOTH & WAGON (2026) WWW"
        editing()
        tap(10f, 100f)
        editor.typeText("$narrow\n$wide", 0)

        for (value in ViewerMarkText.WEIGHTS) {
            editor.chooseWidth(weight(value))
            val (upper, lower) = ViewerTypedLayout.lines(fonts.font(value), "$narrow\n$wide")
            for ((from, to, step) in listOf(Triple(upper, lower, ViewerLineStep.DOWN), Triple(lower, upper, ViewerLineStep.UP))) {
                for (index in from.offsets.indices) {
                    editor.moveCaret(from.start + index)
                    val x = from.offsets[index]
                    val landed = to.offsets[stepped(step) - to.start]
                    assertEquals("weight $value, $step from $index", to.offsets.minOf { abs(it - x) }, abs(landed - x), 0f)
                }
            }
        }
    }

    @Test
    fun theColumnIsKeptAcrossShorterLines() {
        editing()
        tap(50f, 100f)
        editor.typeText("0123456789\n01\n\n0123456789", 8)

        assertEquals(listOf(13, 14, 23), List(3) { stepped(ViewerLineStep.DOWN) })
        assertEquals(listOf(14, 13, 8), List(3) { stepped(ViewerLineStep.UP) })
        assertEquals(23, stepped(ViewerLineStep.LAST))
        assertEquals(23, stepped(ViewerLineStep.LAST))
        assertEquals(8, stepped(ViewerLineStep.FIRST))
        assertEquals(13, stepped(ViewerLineStep.DOWN))
        assertEquals(23, stepped(ViewerLineStep.LAST))
    }

    @Test
    fun whateverElseMovesTheCaretStartsANewColumn() {
        val text = "0123456789\n01\n0123456789"
        editing()
        tap(50f, 100f)
        val others = listOf(
            { editor.placeCaret(0, beside(11)) } to 14,
            { editor.moveCaret(12) } to 15,
            { editor.typeText("0123456789\n017\n0123456789", 14) } to 18,
            { editor.typeText("0123456789\n01\n\n0123456789", 14) } to 15,
            { editor.pasteTyped("77") } to 20,
            {
                editor.selectText(0, beside(12))
                editor.endSelecting()
            } to 16
        )

        for ((at, other) in others.withIndex()) {
            editor.typeText(text, 8)
            assertEquals(13, stepped(ViewerLineStep.DOWN))
            assertEquals(22, stepped(ViewerLineStep.DOWN))
            assertEquals(13, stepped(ViewerLineStep.UP))
            other.first()
            assertEquals("change $at", other.second, stepped(ViewerLineStep.DOWN))
        }
    }

    @Test
    fun aTapWhereTheCaretAlreadyStandsStartsANewColumnToo() {
        editing()
        tap(50f, 100f)
        editor.typeText("0123456789\n01\n0123456789", 8)
        editor.placeCaret(0, beside(8))
        val besideTheShortLine = beside(8, linesBelow = 1f)

        assertEquals(13, stepped(ViewerLineStep.DOWN))
        val before = open()
        tap(besideTheShortLine.x, besideTheShortLine.y)
        assertSame(before, open())
        assertEquals(16, stepped(ViewerLineStep.DOWN))

        editor.moveCaret(8)
        assertEquals(13, stepped(ViewerLineStep.DOWN))
        editor.beginHandleDrag(ViewerSelection.Handle.CARET)
        editor.dragSelection(0, beside(13))
        editor.endSelecting()
        assertEquals(13, open().cursor)
        assertEquals(16, stepped(ViewerLineStep.DOWN))
    }

    @Test
    fun theCaretAndTheSelectionNeverPartALetterFromItsSeparateAccent() {
        editing()
        tap(50f, 100f)
        editor.typeText("x = 5\nx\u0303 = 5\nx = 5", 1)

        assertEquals(listOf(8, 14), List(2) { stepped(ViewerLineStep.DOWN) })
        assertEquals(8, stepped(ViewerLineStep.UP))
        editor.placeCaret(0, beside(6))
        assertEquals(6, open().cursor)
        editor.placeCaret(0, beside(7))
        assertEquals(8, open().cursor)

        editor.selectAllTyped()
        editor.beginHandleDrag(ViewerSelection.Handle.END)
        editor.dragSelection(0, beside(7))
        editor.endSelecting()
        assertEquals("x = 5\nx\u0303", editor.copyTyped())
    }

    @Test
    fun aStepOutOfTheTextGoesToItsEndAndForgetsTheColumn() {
        editing()
        tap(50f, 100f)
        editor.typeText("0123456789\n0123456789", 5)

        assertEquals(0, stepped(ViewerLineStep.UP))
        assertEquals(11, stepped(ViewerLineStep.DOWN))
        editor.moveCaret(16)
        assertEquals(21, stepped(ViewerLineStep.DOWN))
        assertEquals(10, stepped(ViewerLineStep.UP))
    }

    @Test
    fun aStepWithShiftMovesOnlyTheCaretEndOfTheSelection() {
        editing()
        tap(50f, 100f)
        editor.typeText("0123456789\n0123456789\n0123456789", 3)
        fun extended(step: ViewerLineStep): TextRange {
            editor.moveCaretByLine(step, extends = true)
            return shown()
        }

        assertEquals(TextRange(3, 14), extended(ViewerLineStep.DOWN))
        assertEquals(TextRange(3, 25), extended(ViewerLineStep.DOWN))
        assertEquals(TextRange(3, 32), extended(ViewerLineStep.DOWN))
        assertEquals(TextRange(3, 10), extended(ViewerLineStep.FIRST))
        assertEquals(TextRange(3, 0), extended(ViewerLineStep.UP))
        assertEquals(TextRange(3, 22), extended(ViewerLineStep.LAST))
        assertEquals(11, stepped(ViewerLineStep.UP))
    }

    @Test
    fun aStepOntoAShorterLineGoesBehindItsTrailingSpacesLikeATap() {
        editing()
        tap(10f, 100f)
        editor.typeText("Smith  \nA longer second line", 28)
        val tapped = ViewerTypedLayout.caretAt(fonts.font(400), open().mark.typed, beside(28, linesBelow = -1f))

        assertEquals(7, tapped)
        assertEquals(tapped, stepped(ViewerLineStep.UP))
    }

    @Test
    fun aStepThatGoesNowhereWritesNothingAndKeepsTheTouch() {
        editing()
        tap(50f, 100f)
        editor.typeText("one two", 7)
        editor.selectAllTyped()
        val writes = journal.snapshots.size
        val before = open()

        editor.moveCaretByLine(ViewerLineStep.DOWN, extends = true)
        editor.moveCaretByLine(ViewerLineStep.LAST, extends = true)

        assertSame(before, open())
        assertTrue(open().touch)
        assertEquals(writes, journal.snapshots.size)
    }

    @Test
    fun aStepStartsFromTheLatestChangeOfTheFieldAndOfTheBoxAndTheFieldFollowsAtOnce() {
        editing()
        tap(50f, 100f)
        editor.typeText("0123456789\n0123456789", 3)
        val link = linked("0123456789\n0123456789")
        val field = link.state

        link.step(ViewerLineStep.DOWN, extends = false)
        assertEquals(TextRange(14), shown())
        assertEquals(TextRange(14), field.selection)

        editor.placeCaret(0, beside(6))
        link.step(ViewerLineStep.DOWN, extends = true)
        assertEquals(TextRange(6, 17), shown())
        assertEquals(TextRange(6, 17), field.selection)

        field.edit {
            replace(0, 2, "")
            selection = TextRange(4)
        }
        link.step(ViewerLineStep.DOWN, extends = false)
        assertEquals("23456789\n0123456789", open().mark.typed.text)
        assertEquals(TextRange(13), shown())
        assertEquals(TextRange(13), field.selection)
        link.follow()
        assertEquals(TextRange(13), shown())
        link.step(ViewerLineStep.UP, extends = false)
        assertEquals(TextRange(4), field.selection)
    }

    @Test
    fun copyGivesTheSelectedTextAndClosesTheSelectionAtItsEnd() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        editor.selectText(0, at("Hello world", 1))
        editor.endSelecting()
        val writes = journal.snapshots.size

        assertEquals("Hello", editor.copyTyped())
        assertEquals(TextRange(5), shown())
        assertFalse(open().touch)
        assertEquals("Hello world", open().mark.typed.text)
        assertEquals(writes + 1, journal.snapshots.size)
        assertNull(editor.copyTyped())
        assertNull(editor.cutTyped())
    }

    @Test
    fun theSelectedTextIsReadForAnotherAppWithoutTouchingTheBox() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        assertNull(open().selectedText)
        editor.selectText(0, at("Hello world", 8))
        editor.endSelecting()
        val before = open()
        val writes = journal.snapshots.size

        assertEquals("world", before.selectedText)
        assertEquals("world", before.copy(anchor = before.cursor, cursor = before.anchor).selectedText)
        assertSame(before, open())
        assertEquals(writes, journal.snapshots.size)
    }

    @Test
    fun cutPasteAndSelectAllWorkInsideOneTypingStepOfTheBox() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        tap(250f, 380f)
        tap(52f, 100f)
        editor.selectText(0, at("Hello world", 8))
        editor.endSelecting()

        assertEquals("world", editor.cutTyped())
        assertEquals("Hello ", open().mark.typed.text)
        assertEquals(TextRange(6), shown())
        assertFalse(open().touch)
        editor.pasteTyped("there")
        assertEquals("Hello there", open().mark.typed.text)
        assertEquals(TextRange(11), shown())

        editor.selectAllTyped()
        assertEquals(TextRange(0, 11), shown())
        assertTrue(open().touch)
        editor.pasteTyped("A\r\nB中\tC")
        assertEquals("A\nBC", open().mark.typed.text)
        assertEquals(TextRange(4), shown())
        assertFalse(open().touch)
        tap(250f, 380f)

        assertEquals(listOf("A\nBC"), typed().map { it.typed.text })
        editor.undo()
        assertEquals(listOf("Hello world"), typed().map { it.typed.text })
    }

    @Test
    fun aPasteKeepsTheBoxWithinItsLimitAndALetterlessPasteOnlyTakesTheTouchAway() {
        editing()
        tap(10f, 10f)
        val long = "a".repeat(ViewerMarkText.MAX_CHARS - 10)
        editor.typeText(long, long.length)
        editor.pasteTyped("b".repeat(20))
        assertEquals(long + "b".repeat(10), open().mark.typed.text)
        assertEquals(TextRange(ViewerMarkText.MAX_CHARS), shown())

        tap(250f, 380f)

        editor.longPressText(0, ViewerTextPoint(150f, 300f), 300f, 400f, 2f)
        editor.endSelecting()
        val before = open()
        assertTrue(before.touch)
        editor.pasteTyped("中\t")
        assertSame(before.mark, open().mark)
        assertEquals(TextRange(0), shown())
        assertFalse(open().touch)
    }

    @Test
    fun aCopyShortcutTakesOnlyTheTouchAway() {
        editing()
        tap(50f, 100f)
        editor.typeText("Keys", 4)
        editor.selectAllTyped()
        val writes = journal.snapshots.size

        editor.leaveTouch()
        assertEquals(TextRange(0, 4), shown())
        assertFalse(open().touch)
        editor.leaveTouch()
        assertEquals(writes + 1, journal.snapshots.size)
    }

    @Test
    fun closingOrCancellingDuringASelectionDragWritesTheJournalAtOnce() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hold on", 7)
        val writes = journal.snapshots.size

        editor.selectText(0, at("Hold on", 1))
        editor.cancelGesture()
        assertEquals(writes + 1, journal.snapshots.size)
        assertEquals(TextRange(0, 4), requireNotNull(resumed().typing).let { TextRange(it.anchor, it.cursor) })

        editor.selectText(0, at("Hold on", 5))
        editor.commitTyping()
        assertNull(resumed().typing)
        assertEquals(listOf("Hold on"), typed().map { it.typed.text })
        editor.endSelecting()
        assertNull(resumed().typing)
    }

    @Test
    fun aTapOnAnotherTextOnlyClosesTheOpenBoxAndTheNextTapOpensItWithTheCaretThere() {
        editing()
        tap(50f, 100f)
        editor.typeText("first", 5)
        tap(250f, 380f)
        tap(50f, 200f)
        editor.typeText("second", 6)
        tap(250f, 380f)
        tap(52f, 100f)
        assertEquals("first", open().mark.typed.text)
        val x = 50f + ViewerTypedLayout.lines(fonts.font(400), "second")[0].offsets[3] * ViewerMarkText.DEFAULT_SIZE

        tap(x, 200f)
        assertNull(editor.typing)
        assertEquals(listOf("first", "second"), typed().map { it.typed.text })

        tap(x, 200f)
        assertEquals("second", open().mark.typed.text)
        assertEquals(3, open().cursor)
        editor.undo()
        editor.undo()
        assertTrue(typed().isEmpty())
        assertFalse(editor.canUndo)
    }

    @Test
    fun everythingTypedIntoOneBoxIsOneStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello", 5)
        editor.typeText("Hello world", 11)
        editor.moveCaret(5)
        editor.typeText("Hello, world", 6)
        editor.typeText("Hello", 5)
        editor.typeText("Help", 4)
        assertFalse(editor.state.canUndo)
        tap(250f, 380f)
        assertEquals(listOf("Help"), typed().map { it.typed.text })

        tap(52f, 100f)
        editor.typeText("Help me", 7)
        editor.moveCaret(0)
        editor.typeText("me", 0)
        editor.typeText("Help us", 7)
        tap(250f, 380f)
        assertEquals(listOf("Help us"), typed().map { it.typed.text })

        editor.undo()
        assertEquals(listOf("Help"), typed().map { it.typed.text })
        editor.undo()
        assertTrue(typed().isEmpty())
        assertFalse(editor.canUndo)
    }

    @Test
    fun everySelectionChangeOfTheOpenBoxIsWrittenToTheJournalAndIsNoStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Journal", 7)
        val writes = journal.snapshots.size

        editor.moveCaret(3)
        editor.moveCaret(3)
        editor.moveCaret(99)
        editor.moveCaret(1, anchor = 4)
        editor.moveCaret(1, anchor = 4)

        assertEquals(writes + 3, journal.snapshots.size)
        val back = requireNotNull(resumed().typing)
        assertEquals(4, back.anchor)
        assertEquals(1, back.cursor)
        assertFalse(back.touch)
        assertFalse(editor.state.canUndo)

        editor.placeCaret(0, ViewerTextPoint(50.5f, 100f))
        assertEquals(writes + 4, journal.snapshots.size)
        assertFalse(open().hasSelection)
        assertEquals(0, open().cursor)
    }

    @Test
    fun theHiddenFieldSelectionIsTheBoxSelectionBothWays() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        val link = linked("Hello world")
        val field = link.state

        link.keyed { selection = TextRange(0, 11) }
        assertEquals(0, open().anchor)
        assertEquals(11, open().cursor)
        link.show()
        assertEquals(TextRange(0, 11), field.selection)

        link.keyed { selection = TextRange(11, 6) }
        assertEquals(11, open().anchor)
        assertEquals(6, open().cursor)

        link.keyed {
            replace(6, 11, "there")
            selection = TextRange(11)
        }
        assertEquals("Hello there", open().mark.typed.text)
        assertFalse(open().hasSelection)
        assertEquals(11, open().cursor)

        editor.moveCaret(5, anchor = 0)
        link.show()
        assertEquals(TextRange(0, 5), field.selection)
        link.keyed {
            replace(0, 5, "Howdy")
            selection = TextRange(5)
        }
        assertEquals("Howdy there", open().mark.typed.text)
        assertEquals(TextRange(5), shown())

        link.keyed { selection = TextRange(2, 4) }
        editor.placeCaret(0, ViewerTextPoint(50.5f, 100f))
        link.show()
        assertEquals(TextRange(0), field.selection)
        assertFalse(editor.state.canUndo)
        tap(250f, 380f)
        assertEquals(listOf("Howdy there"), typed().map { it.typed.text })
        editor.undo()
        assertTrue(typed().isEmpty())
    }

    @Test
    fun aFieldChangeTheTransformationNeverSawStillReachesTheBox() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        val link = linked("Hello world")
        val field = link.state

        field.edit {
            replace(5, 11, "")
            selection = TextRange(5)
        }
        link.follow()
        assertEquals("Hello", open().mark.typed.text)
        assertEquals(5, open().cursor)

        field.edit {
            append("\t中!")
            selection = TextRange(8)
        }
        link.follow()
        assertEquals("Hello!", open().mark.typed.text)
        assertEquals("Hello!", field.text.toString())
        assertEquals(TextRange(6), field.selection)

        field.edit { selection = TextRange(0, 6) }
        link.follow()
        assertEquals(TextRange(0, 6), shown())
        assertEquals(TextRange(0, 6), field.selection)

        editor.commitTyping()
        field.edit {
            append("?")
            selection = TextRange(7)
        }
        link.follow()
        assertEquals("Hello!?", field.text.toString())
        assertEquals(listOf("Hello!"), typed().map { it.typed.text })
    }

    @Test
    fun typingReplacesTheSelectionAndLettersTheFontLacksMoveItsEnds() {
        editing()
        tap(50f, 100f)
        editor.typeText("bold", 4)
        val link = linked("bold")
        val field = link.state

        link.keyed { selection = TextRange(1, 3) }
        link.keyed {
            replace(1, 3, "中an")
            selection = TextRange(4)
        }
        assertEquals("band", open().mark.typed.text)
        assertEquals(TextRange(3), shown())
        assertEquals("band", field.text.toString())
        assertEquals(TextRange(3), field.selection)

        link.keyed {
            replace(0, 0, "中")
            selection = TextRange(1, 5)
        }
        assertEquals("band", open().mark.typed.text)
        assertEquals(TextRange(0, 4), shown())
        assertEquals("band", field.text.toString())
        assertEquals(TextRange(0, 4), field.selection)
    }

    @Test
    fun aSelectionStaysThroughAColorAWeightAndAMoveAndMakesNoStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Selected", 8)
        tap(250f, 380f)
        tap(52f, 100f)

        editor.moveCaret(6, anchor = 2)
        editor.chooseColor(2)
        editor.chooseWidth(weight(700))
        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.endTextDrag()

        assertEquals(TextRange(2, 6), shown())
        tap(250f, 380f)
        var steps = 0
        while (editor.canUndo) {
            editor.undo()
            steps++
        }
        assertEquals(4, steps)
    }

    @Test
    fun aTouchedSelectionComesBackAndEveryFieldChangeOrTapTakesTheTouchAway() {
        editing()
        tap(50f, 100f)
        editor.typeText("Touched", 7)
        val touched = journal.bytes + ViewerEditJournalFormat.encode(ViewerEditRecord.Typing(open().copy(anchor = 0, cursor = 3, touch = true)))

        val back = resumed(touched)
        val box = requireNotNull(back.typing)
        assertTrue(box.touch)
        assertEquals(0, box.anchor)
        assertEquals(3, box.cursor)
        back.moveCaret(3, anchor = 0)
        assertFalse(requireNotNull(back.typing).touch)
        assertEquals(0, requireNotNull(back.typing).anchor)

        val tapped = resumed(touched)
        tapped.placeCaret(0, ViewerTextPoint(50.5f, 100f))
        assertFalse(requireNotNull(tapped.typing).touch)
        assertFalse(requireNotNull(tapped.typing).hasSelection)

        val typedOver = resumed(touched)
        typedOver.typeText("Cached", 2)
        assertFalse(requireNotNull(typedOver.typing).touch)
        assertEquals("Cached", requireNotNull(typedOver.typing).mark.typed.text)

        val closed = resumed(touched)
        closed.commitTyping()
        assertNull(closed.typing)
    }

    @Test
    fun theFieldLosingItsFocusTakesNothingFromTheSelectionOfTheBox() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hello world", 11)
        val link = linked("Hello world")
        editor.selectText(0, at("Hello world", 2))
        editor.endSelecting()
        link.show()
        val kept = journal.bytes.size

        fieldHasFocus = false
        link.keyed { selection = TextRange(5) }
        link.follow()
        assertEquals(TextRange(0, 5), shown())
        assertTrue(open().touch)
        assertEquals(TextRange(0, 5), link.state.selection)
        assertEquals(kept, journal.bytes.size)

        link.keyed {
            replace(0, 5, "Howdy")
            selection = TextRange(5)
        }
        assertEquals("Howdy world", open().mark.typed.text)

        fieldHasFocus = true
        link.keyed { selection = TextRange(0, 5) }
        link.keyed { selection = TextRange(5) }
        assertEquals(TextRange(5), shown())
    }

    @Test
    fun aKeystrokeTheBoxRefusesIsTakenBackInTheField() {
        editing()
        tap(50f, 100f)
        editor.typeText("Hi", 2)
        val link = linked("Hi")
        val field = link.state

        link.keyed {
            append("中")
            selection = TextRange(3)
        }
        assertEquals("Hi", field.text.toString())
        assertEquals(TextRange(2), field.selection)
        assertEquals("Hi", open().mark.typed.text)

        editor.commitTyping()
        link.keyed {
            append("!")
            selection = TextRange(3)
        }
        assertEquals("Hi", field.text.toString())
        assertEquals(TextRange(2), field.selection)
        assertEquals(listOf("Hi"), typed().map { it.typed.text })
    }

    @Test
    fun undoIsOfferedForAnOpenBoxThatWouldMakeAStep() {
        editing()
        tap(50f, 100f)
        assertFalse(editor.canUndo)
        editor.typeText("Undo me", 7)
        assertTrue(editor.canUndo)
        assertFalse(editor.state.canUndo)
        tap(250f, 380f)
        editor.undo()
        assertTrue(editor.canRedo)

        tap(50f, 200f)
        assertTrue(editor.canRedo)
        editor.typeText("x", 1)
        assertFalse(editor.canRedo)
        editor.undo()
        assertNull(editor.typing)
        assertEquals(listOf<String>(), typed().map { it.typed.text })
    }

    @Test
    fun aDragThatEndsWhereItStartedMakesNoStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Still", 5)
        tap(250f, 380f)
        tap(52f, 100f)

        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.dragText(ViewerTextPoint(55f, 100f))
        editor.endTextDrag()

        assertFalse(open().changed)
        editor.undo()
        assertTrue(typed().isEmpty())
    }

    @Test
    fun dragsThatThePageEdgeOrTheSizeLimitsStopMakeNoStep() {
        editing()
        tap(137.37f, 211.13f)
        editor.typeText("Edge", 4)
        tap(250f, 380f)
        tap(139f, 211.13f)

        repeat(2) {
            val frame = ViewerTypedPlacement.shown(open().mark.typed, fonts.font(400), 300f, 400f)
            val middle = ViewerTextPoint((frame[0] + frame[2]) / 2, (frame[1] + frame[3]) / 2)
            assertTrue(editor.grabText(0, middle, 1f, 2f, 4f))
            editor.dragText(ViewerTextPoint(middle.x + 300f, middle.y + 400f))
            editor.endTextDrag()
        }
        for (reach in listOf(100f, -1000f, -1000f)) {
            val frame = ViewerTypedPlacement.shown(open().mark.typed, fonts.font(400), 300f, 400f)
            assertTrue(editor.grabText(0, ViewerTextPoint(frame[2] + 4f, frame[3] + 4f), 10f, 2f, 4f))
            editor.dragText(ViewerTextPoint(frame[2] + 4f + reach, frame[3] + 4f + reach))
            editor.endTextDrag()
        }
        editor.commitTyping()

        var steps = 0
        while (editor.canUndo) {
            editor.undo()
            steps++
        }
        assertEquals(3, steps)
    }

    private fun ViewerEditor.push(corner: Boolean, reach: Float): ViewerMark {
        val text = requireNotNull(typing).mark.typed
        val frame = ViewerTypedPlacement.shown(text, fonts.font(400), 595f, 842f)
        val start = if (corner) ViewerTextPoint(frame[2], frame[3]) else ViewerTextPoint((frame[0] + frame[2]) / 2, (frame[1] + frame[3]) / 2)
        assertTrue(grabText(0, start, 0.5f, 0.5f, 0f))
        assertEquals(corner, grabsCorner)
        dragText(ViewerTextPoint(start.x + reach, start.y + reach))
        endTextDrag()
        return requireNotNull(typing).mark
    }

    private fun opened(at: ViewerTextPoint, words: String? = null): ViewerEditor = editor(null).also { on ->
        editing(on)
        on.tapText(0, at, 595f, 842f, 2f)
        words?.let { on.typeText(it, it.length) }
    }

    private fun assertOnlyTheFirstPushCounts(case: String, opened: () -> ViewerEditor) {
        for ((corner, reach) in listOf(true to 2000f, true to -2000f, false to 2000f, false to -2000f)) {
            val on = opened()
            val pushed = on.push(corner, reach)
            val steps = on.undoSteps
            repeat(2) { assertSame("$case, corner $corner, reach $reach", pushed, on.push(corner, reach)) }
            assertEquals(steps, on.undoSteps)
        }
    }

    @Test
    fun onlyTheFirstPushAgainstAPageEdgeOrASizeLimitIsAStepWhereverTheTextStood() {
        for (words in listOf("Total sum", "i")) for (place in 0..12) {
            assertOnlyTheFirstPushCounts("$words at $place") { opened(ViewerTextPoint(50f + place * 1.07f, 50f + place * 1.83f), words) }
        }
    }

    @Test
    fun onlyTheFirstPushAgainstAPageEdgeIsAStepForASavedTextOfATurnedLabelToo() {
        val font = fonts.font(400)
        for ((along, down) in listOf(0f to 1f, -1f to 0f, 0f to -1f)) for (place in 0..5) {
            val text = ViewerMarkText("Total sum", 400, 12f, floatArrayOf(along, down, down, -along, 200f + place * 17.07f, 300f + place * 31.83f))
            val path = ViewerTypedPlacement.mark(0, 0, text, font).path
            document.marks[0] = ViewerPageMarks(listOf(ViewerSavedMark("t", 7, ViewerMarkKind.TYPED, 0, 0f, path, null, text)), intArrayOf(7))
            val (left, top, right, bottom) = ViewerTypedPlacement.frame(text, font)
            assertOnlyTheFirstPushCounts("turned $along, $down at $place") { opened(ViewerTextPoint((left + right) / 2, (top + bottom) / 2)) }
        }
    }

    @Test
    fun aDragOfOneScreenPixelAtTheLargestZoomStillMovesAndResizesEveryBoxTheEmptyOneToo() {
        for (words in listOf("", "i", "Total sum", "long ".repeat(12))) for (corner in listOf(true, false)) {
            val on = opened(ViewerTextPoint(50f, 50f), words)
            assertNotSame("$words, corner $corner", requireNotNull(on.typing).mark, on.push(corner, 1 / ViewerViewport.MAX_ZOOM))
        }
    }

    @Test
    fun retouchingATextEditsItAndEveryChangeIsItsOwnStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Label", 5)
        tap(250f, 380f)
        val placed = typed().single()

        tap(52f, 100f)
        assertSame(placed, open().editing.single())
        assertTrue(typed().isEmpty())
        assertTrue(open().cursor in 0..1)

        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.endTextDrag()
        assertEquals(70f, open().mark.typed.matrix[4], 0.001f)

        editor.chooseColor(2)
        assertEquals(0xDD0000, open().mark.color)
        editor.chooseWidth(weight(700))
        assertEquals(700, open().mark.typed.weight)
        editor.typeText("Label 2", 7)
        tap(250f, 380f)

        assertEquals(listOf("Label 2"), typed().map { it.typed.text })
        assertEquals(700, typed().single().typed.weight)
        editor.undo()
        assertEquals("Label", typed().single().typed.text)
        assertEquals(700, typed().single().typed.weight)
        editor.undo()
        assertEquals(400, typed().single().typed.weight)
        assertEquals(0xDD0000, typed().single().color)
        editor.undo()
        assertEquals(0x000000, typed().single().color)
        assertEquals(70f, typed().single().typed.matrix[4], 0.001f)
        editor.undo()
        assertEquals(50f, typed().single().typed.matrix[4], 0.001f)
        editor.undo()
        assertTrue(typed().isEmpty())
    }

    @Test
    fun resizingAnOpenBoxIsAStepAndTheNextTextStartsAtTheDefaultSize() {
        editing()
        tap(50f, 100f)
        editor.typeText("Bigger", 6)
        val text = open().mark.typed
        val frame = ViewerTypedPlacement.shown(text, fonts.font(400), 300f, 400f)

        assertTrue(editor.grabText(0, ViewerTextPoint(frame[2] + 4f, frame[3] + 4f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(frame[2] + 4f + (frame[2] - frame[0]), frame[3] + 4f + (frame[3] - frame[1])))
        editor.endTextDrag()

        assertEquals(24f, open().mark.typed.size, 0.01f)
        assertEquals(1, open().editing.size)
        assertTrue(editor.state.canUndo)
        tap(280f, 390f)
        assertEquals(24f, typed().single().typed.size, 0.01f)
        tap(150f, 200f)
        assertEquals(ViewerMarkText.DEFAULT_SIZE, open().mark.typed.size, 0f)
    }

    @Test
    fun everyNewTextStartsAtTheDefaultSize() {
        val text = ViewerMarkText.upright("Large", 400, 40f, 40f, 60f)
        val mark = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400))
        document.marks[0] = ViewerPageMarks(listOf(ViewerSavedMark("m", 7, ViewerMarkKind.TYPED, 0, 0f, mark.path, null, text)), intArrayOf(7))
        editing()

        tap(42f, 62f)
        assertEquals(40f, open().mark.typed.size, 0.01f)
        tap(250f, 380f)

        tap(10f, 200f)
        assertEquals(ViewerMarkText.DEFAULT_SIZE, open().mark.typed.size, 0f)
        val line = "fitted ".repeat(12)
        editor.typeText(line, line.length)
        assertTrue(open().mark.typed.size < ViewerMarkText.DEFAULT_SIZE)
        tap(250f, 380f)

        tap(50f, 300f)
        assertEquals(ViewerMarkText.DEFAULT_SIZE, open().mark.typed.size, 0f)
    }

    @Test
    fun anEmptyBoxIsTouchedAndResizedByItsWiderFrame() {
        editing()
        tap(50f, 100f)
        val shown = ViewerTypedPlacement.shown(open().mark.typed, fonts.font(400), 300f, 400f)
        val width = shown[2] - shown[0]
        val height = shown[3] - shown[1]
        assertEquals(30f, width, 1e-3f)

        tap(shown[2] - 2f, (shown[1] + shown[3]) / 2)
        assertTrue(editor.typing != null)

        assertTrue(editor.grabText(0, ViewerTextPoint(shown[2] + 4f, shown[3] + 4f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(shown[2] + 4f + width, shown[3] + 4f))
        editor.endTextDrag()

        val expected = 12f * (2 * width * width + height * height) / (width * width + height * height)
        assertEquals(expected, open().mark.typed.size, 0.01f)
    }

    @Test
    fun aTouchedTextBecomesTheRememberedColorAndWeightAndThePanelsShowIt() {
        editing()
        tap(50f, 100f)
        editor.typeText("apple", 5)
        tap(250f, 380f)
        tap(50f, 200f)
        editor.typeText("pear", 4)
        tap(250f, 380f)
        tap(52f, 100f)
        editor.chooseWidth(weight(900))
        editor.chooseColor(2)
        tap(250f, 380f)
        editor.undo()
        editor.undo()

        assertEquals(400, typed().first().typed.weight)
        assertEquals(weight(900), editor.shownWidthIndex(ViewerEditTool.TEXT))
        assertEquals(2, editor.shownColorIndex(ViewerEditTool.TEXT))
        assertEquals(0xDD0000, editor.shownColor(ViewerEditTool.TEXT))

        tap(52f, 200f)
        assertEquals(weight(400), editor.settings.textWeight)
        assertEquals(0, editor.settings.textColor)
        assertEquals(weight(400), editor.shownWidthIndex(ViewerEditTool.TEXT))
        assertEquals(0, editor.shownColorIndex(ViewerEditTool.TEXT))
        assertEquals(0x000000, editor.shownColor(ViewerEditTool.TEXT))
        assertEquals(editor.settings.widthIndex(ViewerEditTool.PEN), editor.shownWidthIndex(ViewerEditTool.PEN))
        editor.chooseWidth(weight(700))
        editor.chooseColor(1)
        tap(250f, 380f)
        assertEquals(weight(700), editor.shownWidthIndex(ViewerEditTool.TEXT))
        assertEquals(1, editor.shownColorIndex(ViewerEditTool.TEXT))

        tap(52f, 100f)
        tap(250f, 380f)
        assertEquals(weight(400), editor.settings.textWeight)
        assertEquals(0, editor.settings.textColor)

        tap(50f, 300f)
        assertEquals(400, open().mark.typed.weight)
        assertEquals(0x000000, open().mark.color)
    }

    @Test
    fun aWeightDragAcrossSeveralStopsIsOneStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Drag", 4)
        tap(250f, 380f)
        tap(52f, 100f)

        editor.beginWidthChoice()
        for (index in weight(500)..weight(900)) editor.chooseWidth(index)
        assertEquals(900, open().mark.typed.weight)
        editor.endWidthChoice()
        tap(250f, 380f)

        assertEquals(900, typed().single().typed.weight)
        editor.undo()
        assertEquals(400, typed().single().typed.weight)
        editor.undo()
        assertTrue(typed().isEmpty())
    }

    @Test
    fun aChangeMadeWhileTheWeightSliderIsHeldIsKeptAndTheWeightBeforeItIsItsOwnStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Slide", 5)
        tap(250f, 380f)
        tap(52f, 100f)

        editor.beginWidthChoice()
        editor.chooseWidth(weight(500))
        editor.chooseWidth(weight(700))
        editor.typeText("Slider", 6)
        assertEquals(700, open().mark.typed.weight)
        editor.chooseWidth(weight(800))
        editor.moveCaret(2, anchor = 1)
        editor.chooseWidth(weight(900))
        assertEquals("Slider", open().mark.typed.text)
        assertEquals(TextRange(1, 2), shown())
        editor.endWidthChoice()
        assertEquals("Slider", open().mark.typed.text)
        tap(250f, 380f)

        assertTypedStepsBack("Slider" to 900, "Slider" to 800, "Slider" to 700, "Slide" to 700, "Slide" to 400)
        assertTrue(typed().isEmpty())
        assertFalse(editor.canUndo)
        assertEveryStopKeepsOneText()
    }

    @Test
    fun closingTheBoxWhileTheWeightSliderIsHeldKeepsTheWeightAsItsOwnStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Slide", 5)

        editor.beginWidthChoice()
        editor.chooseWidth(weight(700))
        editor.commitTyping()
        editor.chooseWidth(weight(800))
        editor.endWidthChoice()

        assertNull(editor.typing)
        assertTypedStepsBack("Slide" to 700, "Slide" to 400)
        assertTrue(typed().isEmpty())
    }

    private fun assertTypedStepsBack(vararg steps: Pair<String, Int>) {
        for ((text, weight) in steps) {
            assertEquals(text, typed().single().typed.text)
            assertEquals(weight, typed().single().typed.weight)
            editor.undo()
        }
    }

    @Test
    fun theFirstMoveOfANewTextIsItsOwnStepAfterTheTextIsPlaced() {
        editing()
        tap(50f, 100f)
        editor.typeText("Moved", 5)

        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.endTextDrag()
        assertFalse(open().isNew)
        assertFalse(open().changed)
        assertEquals(70f, open().mark.typed.matrix[4], 0.001f)

        editor.undo()
        assertNull(editor.typing)
        assertEquals(listOf("Moved"), typed().map { it.typed.text })
        assertEquals(50f, typed().single().typed.matrix[4], 0.001f)
        editor.undo()
        assertTrue(typed().isEmpty())
        editor.redo()
        assertEquals(50f, typed().single().typed.matrix[4], 0.001f)
        editor.redo()
        assertEquals(70f, typed().single().typed.matrix[4], 0.001f)
        assertEveryStopKeepsOneText()
    }

    @Test
    fun theFirstColorWeightOrSizeOfANewTextIsItsOwnStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Red", 3)
        editor.chooseColor(2)
        tap(250f, 380f)
        editor.undo()
        assertEquals(0x000000, typed().single().color)
        editor.undo()
        assertTrue(typed().isEmpty())

        tap(50f, 200f)
        editor.typeText("Bold", 4)
        editor.chooseWidth(weight(700))
        tap(250f, 380f)
        editor.undo()
        assertEquals(400, typed().single().typed.weight)
        editor.undo()
        assertTrue(typed().isEmpty())

        tap(50f, 300f)
        editor.typeText("Big", 3)
        val frame = ViewerTypedPlacement.shown(open().mark.typed, fonts.font(open().mark.typed.weight), 300f, 400f)
        assertTrue(editor.grabText(0, ViewerTextPoint(frame[2] + 4f, frame[3] + 4f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(frame[2] + 4f + (frame[2] - frame[0]), frame[3] + 4f + (frame[3] - frame[1])))
        editor.endTextDrag()
        tap(250f, 380f)
        assertEquals(24f, typed().single().typed.size, 0.01f)
        editor.undo()
        assertEquals(ViewerMarkText.DEFAULT_SIZE, typed().single().typed.size, 0f)
        editor.undo()
        assertTrue(typed().isEmpty())
        assertEveryStopKeepsOneText()
    }

    @Test
    fun aWeightDragFromTheFirstToTheLastStopOnANewTextIsOneStepAfterThePlacing() {
        editing()
        editor.chooseWidth(weight(800))
        tap(50f, 100f)
        editor.typeText("Slide", 5)

        editor.beginWidthChoice()
        for (index in weight(800) downTo 0) editor.chooseWidth(index)
        for (index in ViewerMarkText.WEIGHTS.indices) editor.chooseWidth(index)
        editor.endWidthChoice()
        assertEquals(900, open().mark.typed.weight)
        tap(250f, 380f)

        editor.undo()
        assertEquals(800, typed().single().typed.weight)
        editor.undo()
        assertTrue(typed().isEmpty())
        assertFalse(editor.canUndo)
        editor.redo()
        editor.redo()
        assertEquals(900, typed().single().typed.weight)
        assertFalse(editor.canRedo)
    }

    @Test
    fun textTypedIntoATouchedTextBeforeItIsMovedIsItsOwnStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Label", 5)
        tap(250f, 380f)
        tap(52f, 100f)
        editor.typeText("Label 2", 7)

        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.endTextDrag()
        tap(250f, 380f)

        assertEquals(70f, typed().single().typed.matrix[4], 0.001f)
        editor.undo()
        assertEquals("Label 2", typed().single().typed.text)
        assertEquals(50f, typed().single().typed.matrix[4], 0.001f)
        editor.undo()
        assertEquals("Label", typed().single().typed.text)
        editor.undo()
        assertTrue(typed().isEmpty())
        assertEveryStopKeepsOneText()
    }

    @Test
    fun aWeightDragBackToWhereItStartedMakesNoStep() {
        editing()
        tap(50f, 100f)
        editor.typeText("Back", 4)
        tap(250f, 380f)
        tap(52f, 100f)

        editor.beginWidthChoice()
        editor.chooseWidth(weight(700))
        editor.chooseWidth(weight(400))
        editor.endWidthChoice()

        assertFalse(open().changed)
        assertEquals(400, open().mark.typed.weight)
        tap(250f, 380f)
        editor.undo()
        assertTrue(typed().isEmpty())
    }

    @Test
    fun clearingAnExistingTextErasesIt() {
        editing()
        tap(50f, 100f)
        editor.typeText("erase me", 8)
        tap(250f, 380f)

        tap(52f, 100f)
        editor.typeText("", 0)
        tap(250f, 380f)

        assertTrue(typed().isEmpty())
        editor.undo()
        assertEquals("erase me", typed().single().typed.text)
    }

    @Test
    fun aColorOrWeightChosenWithoutAnOpenBoxOnlyChangesTheNextText() {
        editing()
        tap(50f, 100f)
        editor.typeText("first", 5)
        tap(250f, 380f)

        editor.chooseColor(1)
        editor.chooseWidth(weight(900))
        tap(50f, 200f)
        editor.typeText("second", 6)
        tap(250f, 380f)

        val (first, second) = typed()
        assertEquals(0x000000, first.color)
        assertEquals(400, first.typed.weight)
        assertEquals(0x202FB0, second.color)
        assertEquals(900, second.typed.weight)
        assertEquals(1, editor.settings.textColor)
        assertEquals(weight(900), editor.settings.textWeight)
    }

    @Test
    fun aSavedTextIsEditedInPlaceOfEveryCopy() {
        val text = ViewerMarkText.upright("Saved", 600, 10f, 40f, 60f)
        val mark = ViewerTypedPlacement.mark(0, 0x35C369, text, fonts.font(600))
        document.marks[0] = ViewerPageMarks(
            listOf(7, 8).map { stream -> ViewerSavedMark("t", stream, ViewerMarkKind.TYPED, mark.color, 0f, mark.path, null, text) },
            intArrayOf(7, 8)
        )
        editing()

        tap(42f, 62f)
        assertEquals(setOf(ViewerEditSession.SavedRef(0, 7, "t"), ViewerEditSession.SavedRef(0, 8, "t")), open().saved)
        assertEquals(setOf(7, 8), document.edits.keys)
        editor.typeText("Saved, fixed", 12)
        tap(250f, 380f)

        val plan = editor.plan()
        assertEquals(mapOf(7 to setOf("t"), 8 to setOf("t")), plan.erased)
        assertEquals(setOf(0), plan.erasedPages)
        assertEquals("Saved, fixed", plan.added.getValue(0).single().typed.text)
        assertEquals(0x35C369, plan.added.getValue(0).single().color)
        assertEquals(600, plan.added.getValue(0).single().typed.weight)
    }

    @Test
    fun anUntouchedSavedTextComesBackWhenItsBoxCloses() {
        val text = ViewerMarkText.upright("Stays", 400, 10f, 40f, 60f)
        val mark = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400))
        document.marks[0] = ViewerPageMarks(listOf(ViewerSavedMark("m", 7, ViewerMarkKind.TYPED, 0, 0f, mark.path, null, text)), intArrayOf(7))
        editing()

        tap(42f, 62f)
        assertEquals(ViewerStreamEdit(false, setOf("m")), document.edits[7])
        tap(250f, 380f)

        assertEquals(ViewerStreamEdit.ORIGINAL, document.edits[7])
        assertTrue(editor.plan().isEmpty)
        assertFalse(editor.state.canUndo)
    }

    @Test
    fun aSoftHyphenIsAHyphenInTheBoxPastedOrSavedEarlier() {
        val text = ViewerMarkText.upright("HU\u00AD1239", 400, 10f, 40f, 60f)
        val mark = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400))
        document.marks[0] = ViewerPageMarks(listOf(ViewerSavedMark("m", 7, ViewerMarkKind.TYPED, 0, 0f, mark.path, null, text)), intArrayOf(7))
        editing()

        tap(42f, 62f)
        assertEquals("HU-1239", open().mark.typed.text)
        tap(250f, 380f)
        assertTrue(editor.plan().isEmpty)

        tap(50f, 200f)
        editor.pasteTyped("HU\u00AD7030")
        assertEquals("HU-7030", open().mark.typed.text)
        assertEquals(7, open().cursor)
    }

    @Test
    fun aSoftHyphenThatAnOlderJournalKeptComesBackAsAHyphen() {
        val font = fonts.font(400)
        val placed = ViewerTypedPlacement.mark(0, 0, ViewerMarkText.upright("HU\u00AD1239", 400, 10f, 40f, 60f), font)
        val reopened = ViewerTypedPlacement.edited(placed, font, "HU\u00AD1239 HU\u00AD7030", 300f, 400f)
        val older = listOf(
            ViewerEditRecord.Performed(ViewerEditSession.Action.Add(placed), IntArray(0)),
            ViewerEditRecord.Typing(ViewerTypingDraft(reopened, 11, 300f, 400f, editing = setOf(placed), changed = true, anchor = 8), intArrayOf(0))
        ).fold(ViewerEditJournalFormat.header(IDENTITY)) { bytes, record -> bytes + ViewerEditJournalFormat.encode(record) }

        val next = resumed(older)
        val box = requireNotNull(next.typing)
        assertEquals("HU-1239 HU-7030", box.mark.typed.text)
        assertEquals(TextRange(8, 11), TextRange(box.anchor, box.cursor))
        assertEquals("HU-1239", box.editing.single().typed.text)

        next.commitTyping()
        assertEquals(listOf("HU-1239 HU-7030"), typed(on = next).map { it.typed.text })
        next.undo()
        assertEquals(listOf("HU-1239"), typed(on = next).map { it.typed.text })
        val again = resumed((next.journal as MemoryJournal).bytes)
        assertEquals(listOf("HU-1239"), typed(on = again).map { it.typed.text })
        again.redo()
        assertEquals(listOf("HU-1239 HU-7030"), typed(on = again).map { it.typed.text })
    }

    @Test
    fun aToolChangeAPauseOrAnUndoClosesTheOpenBox() {
        editing()
        tap(50f, 100f)
        editor.typeText("tool change", 11)
        editor.selectTool(ViewerEditTool.PEN)
        assertNull(editor.typing)
        assertEquals(1, typed().size)

        editor.selectTool(ViewerEditTool.TEXT)
        tap(50f, 200f)
        editor.typeText("pause", 5)
        editor.togglePause()
        assertNull(editor.typing)
        assertEquals(2, typed().size)
        editor.togglePause()

        tap(50f, 300f)
        editor.typeText("undo", 4)
        editor.undo()
        assertNull(editor.typing)
        assertEquals(2, typed().size)
    }

    @Test
    fun theOpenBoxComesBackAfterTheViewerIsRecreated() {
        editing()
        tap(50f, 100f)
        editor.typeText("Done", 4)
        tap(250f, 380f)
        tap(52f, 100f)
        editor.typeText("Done soon", 3)

        val next = resumed()

        val draft = requireNotNull(next.typing)
        assertEquals("Done soon", draft.mark.typed.text)
        assertEquals(3, draft.cursor)
        assertTrue(draft.changed)
        assertSame(next.state.added.getValue(0).single(), draft.editing.single())
        assertTrue(typed(on = next).isEmpty())
        next.commitTyping()
        assertEquals(listOf("Done soon"), typed(on = next).map { it.typed.text })
        next.undo()
        assertEquals(listOf("Done"), typed(on = next).map { it.typed.text })
    }

    @Test
    fun aNewBoxStillBeingTypedComesBackAndAClosedOneDoesNot() {
        editing()
        tap(50f, 100f)
        editor.typeText("Half done", 9)

        val reopened = requireNotNull(resumed().typing)
        assertTrue(reopened.isNew)
        assertEquals("Half done", reopened.mark.typed.text)

        editor.commitTyping()
        assertNull(resumed().typing)
    }

    @Test
    fun manyKeystrokesCompactTheJournal() {
        editing()
        tap(50f, 100f)
        val words = StringBuilder()
        repeat(400) { index ->
            words.append("word$index ")
            editor.typeText(words.toString(), words.length)
        }
        assertTrue(journal.rewrites > 0)
        assertTrue(journal.bytes.size < 64 * 1024 * 2)
        assertEquals(words.toString(), requireNotNull(resumed().typing).mark.typed.text)
    }

    @Test
    fun aStopAfterAnyJournalWriteNeverPutsATextOnThePageTwice() {
        editing()
        tap(50f, 100f)
        editor.typeText("Once", 4)
        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.endTextDrag()
        editor.chooseColor(2)
        editor.typeText("Once more", 9)
        tap(250f, 380f)

        assertEquals(listOf("Once more"), typed().map { it.typed.text })
        assertEveryStopKeepsOneText()
    }

    @Test
    fun aCompactionRightAfterAStepOnTheOpenBoxKeepsTheBoxAsItIsAfterTheStep() {
        editing()
        editor.selectTool(ViewerEditTool.PEN)
        editor.beginStroke(1, ViewerTextPoint(10f, 10f), 0.5f, 2f)
        for (index in 1..4000) editor.extendStroke(ViewerTextPoint(10f + index % 200, 10f + index % 2 * 5f + index / 200 * 7f))
        editor.endStroke()
        editor.undo()
        editor.selectTool(ViewerEditTool.TEXT)
        tap(50f, 100f)
        editor.typeText("Kept", 4)
        val rewrites = journal.rewrites

        assertTrue(editor.grabText(0, ViewerTextPoint(55f, 100f), 10f, 2f, 4f))
        editor.dragText(ViewerTextPoint(75f, 130f))
        editor.endTextDrag()

        assertEquals(rewrites + 1, journal.rewrites)
        assertEveryStopKeepsOneText()
        val box = requireNotNull(resumed().typing)
        assertFalse(box.isNew)
        assertEquals(70f, box.mark.typed.matrix[4], 0.001f)
    }

    private fun assertEveryStopKeepsOneText() {
        for (bytes in journal.snapshots) {
            val next = resumed(bytes)
            next.commitTyping()
            assertTrue(typed(on = next).size <= 1)
        }
    }

    private fun resumed(bytes: ByteArray = journal.bytes): ViewerEditor {
        val restored = (ViewerEditJournalFormat.read(ByteArrayInputStream(bytes)::read, IDENTITY) as ViewerEditJournalRead.Found).restore
        assertTrue(restored.complete)
        return editor(MemoryJournal()).also { next ->
            next.attach(document)
            next.onVisible(0..1)
            next.resume(RESUME, restored)
        }
    }

    private class MemoryJournal : ViewerEditJournal {
        private val header = ViewerEditJournalFormat.header(IDENTITY)
        var bytes = ByteArray(0)
        var rewrites = 0
        val snapshots = ArrayList<ByteArray>()

        override fun append(record: ViewerEditRecord) {
            if (bytes.isEmpty()) bytes = header
            bytes += ViewerEditJournalFormat.encode(record)
            snapshots += bytes
        }

        override fun rewrite(records: List<ViewerEditRecord>) {
            bytes = records.fold(header) { written, record -> written + ViewerEditJournalFormat.encode(record) }
            rewrites++
            snapshots += bytes
        }

        override fun discard() {
            bytes = ByteArray(0)
        }
    }

    private object NoSignatures : ViewerSignatureStore {
        override suspend fun read(slot: Int): ViewerSignature? = null

        override suspend fun write(slot: Int, signature: ViewerSignature) = Unit

        override suspend fun delete(slot: Int) = Unit
    }

    private class TypedDocument : ViewerDocument, ViewerMarkSource {
        val marks = HashMap<Int, ViewerPageMarks>()
        val edits = HashMap<Int, ViewerStreamEdit>()

        override val pageCount = 2

        override suspend fun pageMarks(page: Int, blank: Boolean): ViewerPageMarks = marks[page] ?: ViewerPageMarks.NONE

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) {
            this.edits.putAll(edits)
        }

        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { 300f }, FloatArray(pageCount) { 400f })

        override suspend fun render(page: Int, zoom: Float, left: Int, top: Int, width: Int, height: Int) = ViewerRender.Aborted

        override suspend fun renderTiles(tiles: List<ViewerTile>) = ViewerTilesRender.Aborted

        override fun release(image: ViewerImage) = Unit

        override fun trimMemory() = Unit

        override fun close() = Unit

        override suspend fun search(page: Int, query: String) = ViewerTextHits.NONE

        override suspend fun count(page: Int, query: String) = 0

        override fun releaseCount() = Unit

        override suspend fun word(page: Int, point: ViewerTextPoint, tolerance: Float): ViewerTextSpan? = null

        override suspend fun caret(page: Int, point: ViewerTextPoint) = uprightCaret(point)

        override suspend fun highlight(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = ViewerTextHighlight.NONE

        override suspend fun baselines(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = FloatArray(0)

        override suspend fun copy(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = ""

        override suspend fun text(page: Int) = ""
    }

    private companion object {
        const val IDENTITY = "/data/cache/viewer.pdf\n1234\n5678"
        const val HELLO = "Hello world"
        val FILES = mapOf(
            100 to "thin",
            200 to "extralight",
            300 to "light",
            400 to "regular",
            500 to "medium",
            600 to "semibold",
            700 to "bold",
            800 to "extrabold",
            900 to "black"
        )
        val RESUME = ViewerResume(null, editing = true, paused = false, panel = null, rowOpen = false, question = null, deleting = null, saving = false)
    }
}
