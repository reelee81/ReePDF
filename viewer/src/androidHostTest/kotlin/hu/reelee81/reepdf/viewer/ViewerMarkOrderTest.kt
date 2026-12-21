package hu.reelee81.reepdf.viewer

import kotlin.math.roundToLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerMarkOrderTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val editor = ViewerEditor(scope) { }
    private val document = SavedMarks()
    private var lastStream = 90

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun path(vararg points: Float) =
        ViewerMarkPath(ByteArray(points.size / 2) { if (it == 0) ViewerMarkPath.MOVE else ViewerMarkPath.LINE }, points)

    private fun line(id: String, from: Float, to: Float, y: Float, stream: Int = 7, clip: FloatArray? = null) =
        ViewerSavedMark(id, stream, ViewerMarkKind.PEN, 0x000000, 2f, path(from, y, to, y), clip)

    private fun rectangle(left: Float, top: Float, right: Float, bottom: Float) =
        ViewerMarkPath(ViewerFormMarks.shape(ViewerFormSymbol.SQUARE).verbs, floatArrayOf(left, top, right, top, right, bottom, left, bottom))

    private fun cover(stream: Int = 7, clip: FloatArray? = null) =
        ViewerSavedMark("cover", stream, ViewerMarkKind.BOX_SQUARE, 0xFFFFFF, 0f, rectangle(10f, 20f, 50f, 40f), clip)

    private fun saved(vararg marks: ViewerSavedMark, page: Int = 0) {
        document.marks[page] = ViewerPageMarks(marks.toList(), marks.map { it.stream }.distinct().toIntArray())
    }

    private fun editing() {
        editor.attach(document)
        editor.onVisible(0..0)
        editor.start()
        editor.selectTool(ViewerEditTool.FORM_MARK)
    }

    private fun tap(x: Float, y: Float) = editor.tapFormMark(0, ViewerTextPoint(x, y), 200f, 100f, 2f)

    private fun grab(x: Float, y: Float) = assertTrue(editor.grabFramed(0, ViewerTextPoint(x, y), 3f, 1f, 0f))

    private fun dragTo(x: Float, y: Float) = editor.dragFramed(ViewerTextPoint(x, y), 200f, 100f)

    private fun drawOver() {
        editor.selectTool(ViewerEditTool.PEN)
        editor.beginStroke(0, ViewerTextPoint(20f, 30f), 1f, 5f)
        editor.extendStroke(ViewerTextPoint(45f, 30f))
        editor.endStroke()
        editor.selectTool(ViewerEditTool.FORM_MARK)
    }

    private fun name(mark: ViewerMark) = mark.raised?.id ?: mark.kind.name

    private fun assertShown(vararg names: String) = assertEquals(names.toList(), editor.shownMarks(0).map(::name))

    private fun assertHidden(vararg ids: String, stream: Int = 7) =
        assertEquals(ids.toSet(), document.applied[stream]?.erased.orEmpty())

    private fun savedAndOpenedAgain() {
        val plan = editor.plan()
        val stream = ++lastStream
        val left = document.marks.getValue(0).marks.filter { it.id !in plan.erased[it.stream].orEmpty() }
        val written = plan.added[0].orEmpty().mapIndexed { index, mark ->
            ViewerSavedMark(mark.raised?.id ?: "n$stream$index", stream, mark.kind, mark.color, mark.width, mark.path, mark.raised?.clip, mark.text)
        }
        saved(*(left + written).toTypedArray())
        editing()
    }

    private fun assertPlanned(erased: Set<String>, vararg names: String) {
        assertEquals(names.toList(), editor.plan().added[0].orEmpty().map(::name))
        assertEquals(erased, editor.plan().erased[7].orEmpty())
    }

    @Test
    fun aChangedMarkStaysUnderWhatWasDrawnOnItAlsoWhileItIsDraggedAndInTheFile() {
        editing()
        for (symbol in ViewerFormSymbol.entries) {
            editor.chooseFormSymbol(symbol)
            assertTrue(tap(30f, 30f))
            val placed = checkNotNull(editor.framed).mark
            drawOver()
            val stroke = editor.addedMarks(0).last()
            assertFalse(tap(30f, 34f))
            grab(30f, 30f)
            dragTo(38f, 31f)
            assertEquals(listOf(editor.movedFramed, stroke), editor.shownMarks(0))
            editor.endFramedDrag()
            val moved = checkNotNull(editor.framed).mark
            assertEquals(listOf(moved, stroke), editor.addedMarks(0))
            assertEquals(listOf(moved, stroke), editor.plan().added[0])
            editor.chooseColor(if (moved.color == 0xFFFFFF) 2 else 21)
            editor.chooseFormSymbol(if (symbol == ViewerFormSymbol.X) ViewerFormSymbol.SQUARE else ViewerFormSymbol.X)
            assertSame(symbol.name, stroke, editor.addedMarks(0).last())
            repeat(3) { editor.undo() }
            assertEquals(listOf(placed, stroke), editor.shownMarks(0))
            repeat(2) { editor.undo() }
            assertFalse(editor.canUndo)
        }
        assertTrue(document.edits.isEmpty())
    }

    @Test
    fun aMarkPreviewedWithAnotherWidthKeepsItsPlaceToo() {
        editing()
        assertTrue(tap(30f, 30f))
        drawOver()
        tap(30f, 34f)

        editor.beginWidthChoice()
        editor.chooseWidth(4)

        assertShown("BOX_X", "PEN")
        assertEquals(2.5f, editor.shownMarks(0).first().width, 0.001f)
        editor.endWidthChoice()
        assertShown("BOX_X", "PEN")
    }

    @Test
    fun aMarkStaysDrawnFromTheMomentTheFingerTakesItUntilItMoves() {
        saved(cover(), line("text", 20f, 45f, 30f))
        editing()
        tap(150f, 80f)
        val placed = editor.framed?.mark
        grab(150f, 80f)
        assertEquals(listOf(placed), editor.shownMarks(0))
        editor.cancelGesture()
        editor.beginWidthChoice()
        assertEquals(listOf(placed), editor.shownMarks(0))
        editor.endWidthChoice()
        editor.releaseFramed()

        tap(12f, 38f)
        grab(12f, 38f)
        assertShown("BOX_SQUARE", "text", "BOX_X")
        editor.cancelGesture()
        assertShown("text", "BOX_X")
        editor.chooseColor(2)
        val changed = editor.framed?.mark
        grab(12f, 38f)
        assertShown("BOX_SQUARE", "text", "BOX_X")
        assertSame(changed, editor.shownMarks(0).first())
        editor.endFramedDrag()
        assertSame(changed, editor.shownMarks(0).first())
        assertEquals(2, editor.undoSteps)
    }

    @Test
    fun savedMarksAboveAChangedSavedOneAreRaisedWithItOnlyWhereTheyMeetButAllOfThemAreWrittenAboveIt() {
        saved(line("under", 12f, 30f, 25f), cover(), line("text", 20f, 90f, 30f), line("far", 120f, 160f, 80f), line("chained", 80f, 85f, 31f), line("beside", 100f, 130f, 30f))
        editing()
        assertFalse(tap(12f, 38f))
        assertShown()
        assertHidden()

        grab(51f, 19f)
        dragTo(56f, 19f)

        assertShown("BOX_SQUARE", "text", "chained")
        assertSame(editor.movedFramed, editor.shownMarks(0).first())
        assertHidden("cover", "text", "chained")
        editor.endFramedDrag()
        assertShown("BOX_SQUARE", "text", "chained")
        assertPlanned(setOf("cover", "text", "far", "chained", "beside"), "BOX_SQUARE", "text", "far", "chained", "beside")
        assertEquals(setOf(0), editor.plan().erasedPages)
        assertEquals(1, document.edits.size)
        assertNull(editor.shownMarks(0)[1].raised?.clip)
        assertArrayEquals(floatArrayOf(20f, 30f, 90f, 30f), editor.shownMarks(0)[1].path.points, 0f)
    }

    @Test
    fun marksThatNeverMetKeepTheirOrderWhenTheirPageIsSavedInBetween() {
        saved(cover(), line("text", 120f, 145f, 30f))
        editing()
        for (color in 2..4) {
            tap(12f, 38f)
            editor.chooseColor(color)
            assertShown("BOX_SQUARE")
            savedAndOpenedAgain()
            assertShown()
        }

        tap(12f, 38f)
        grab(12f, 38f)
        dragTo(112f, 38f)

        assertShown("BOX_SQUARE", "text")
        editor.endFramedDrag()
        savedAndOpenedAgain()
        assertEquals("text", document.marks.getValue(0).marks.last().id)
    }

    @Test
    fun aMarkAcrossTwoLabelsKeepsItsOnePlaceWhenOnlyItsPieceOnOneLabelIsRaised() {
        val first = floatArrayOf(0f, 0f, 60f, 100f)
        val second = floatArrayOf(60f, 0f, 200f, 100f)
        val cross = ViewerFormMarks.place(ViewerFormSymbol.X, 0x202FB0, 1f, 36f, 0, ViewerTextPoint(58f, 30f), 200f, 100f)
        fun piece(stream: Int, clip: FloatArray) = ViewerSavedMark("cross", stream, cross.kind, cross.color, cross.width, cross.path, clip)
        saved(cover(stream = 40, clip = first), piece(40, first), piece(41, second), line("over", 62f, 90f, 30f, stream = 41, clip = second))
        editing()
        tap(12f, 38f)
        editor.chooseColor(2)
        assertShown("cover", "cross")
        assertEquals(mapOf(40 to setOf("cover", "cross"), 41 to setOf("cross", "over")), editor.plan().erased)
        savedAndOpenedAgain()

        tap(70f, 30f)
        assertEquals(ViewerMarkKind.BOX_X, editor.framed?.mark?.kind)
        editor.chooseColor(3)

        assertShown("cross", "cross", "over")
        val plan = editor.plan()
        assertEquals(listOf("cross", "cross", "over"), plan.added[0]?.map(::name))
        assertEquals(mapOf(lastStream to setOf("cross", "over")), plan.erased)
    }

    @Test
    fun undoingTheChangeLeavesNothingToSaveAndLeavingTheEditorGivesThePageItsMarksBack() {
        saved(cover(), line("text", 20f, 45f, 30f))
        editing()
        tap(12f, 38f)
        editor.chooseColor(2)
        assertShown("BOX_SQUARE", "text")
        assertHidden("cover", "text")

        editor.undo()

        assertFalse(editor.state.hasChanges)
        assertTrue(editor.plan().isEmpty)
        assertShown("text")
        assertHidden("text")
        editor.redo()
        assertPlanned(setOf("cover", "text"), "BOX_SQUARE", "text")
        editor.discard()
        assertHidden()
    }

    @Test
    fun aSavedMarkReachedByADragIsRaisedThenAndStaysSo() {
        saved(cover(), line("text", 100f, 130f, 30f))
        editing()
        tap(30f, 30f)
        grab(30f, 30f)
        dragTo(35f, 30f)
        assertShown("BOX_SQUARE")
        assertHidden("cover")

        dragTo(115f, 30f)
        assertShown("BOX_SQUARE", "text")
        assertHidden("cover", "text")
        dragTo(35f, 30f)
        assertShown("BOX_SQUARE", "text")
        editor.endFramedDrag()

        assertShown("BOX_SQUARE", "text")
        assertEquals(2, document.edits.size)
    }

    @Test
    fun aCancelledDragPutsTheSavedMarkBackUnderTheRaisedOnes() {
        saved(cover(), line("text", 20f, 45f, 30f))
        editing()
        tap(12f, 38f)
        grab(51f, 19f)
        dragTo(60f, 19f)
        assertShown("BOX_SQUARE", "text")

        editor.cancelGesture()

        assertShown("text")
        assertHidden("text")
        assertTrue(editor.plan().isEmpty)
    }

    @Test
    fun newMarksDrawnOnASavedOneStayAboveItWhenItChanges() {
        saved(cover())
        editing()
        drawOver()
        tap(12f, 38f)

        editor.chooseColor(2)

        assertShown("BOX_SQUARE", "PEN")
        assertPlanned(setOf("cover"), "BOX_SQUARE", "PEN")
        tap(150f, 80f)
        tap(150f, 80f)
        assertShown("BOX_SQUARE", "PEN", "BOX_SQUARE")
    }

    @Test
    fun twoChangedSavedMarksKeepTheirOwnOrderWhicheverChangesFirst() {
        val upper = ViewerSavedMark("upper", 7, ViewerMarkKind.BOX_SQUARE, 0xDD0000, 0f, rectangle(40f, 30f, 80f, 60f))
        saved(cover(), line("between", 30f, 60f, 35f), upper)
        editing()
        tap(70f, 50f)
        editor.chooseColor(1)
        assertShown("BOX_SQUARE")
        editor.releaseFramed()
        tap(12f, 22f)
        editor.chooseColor(2)

        assertShown("BOX_SQUARE", "between", "BOX_SQUARE")
        assertEquals(listOf(0xDD0000, 0x202FB0), editor.shownMarks(0).filter { it.raised == null }.map { it.color })
        assertPlanned(setOf("cover", "between", "upper"), "BOX_SQUARE", "between", "BOX_SQUARE")
    }

    @Test
    fun theTopmostMarkIsTheOneTakenUnderTheFinger() {
        val cross = ViewerFormMarks.place(ViewerFormSymbol.X, 0x202FB0, 1f, 12f, 0, ViewerTextPoint(30f, 30f), 200f, 100f)
        saved(cover(), ViewerSavedMark("cross", 7, cross.kind, cross.color, cross.width, cross.path))
        editing()
        tap(46f, 38f)
        assertEquals(ViewerMarkKind.BOX_SQUARE, editor.framed?.mark?.kind)
        editor.chooseColor(2)
        assertShown("BOX_SQUARE", "cross")
        editor.releaseFramed()

        tap(30f, 30f)
        assertEquals(ViewerMarkKind.BOX_X, editor.framed?.mark?.kind)
        editor.chooseColor(3)
        assertShown("BOX_SQUARE", "BOX_X")
        editor.releaseFramed()
        tap(30f, 30f)
        assertEquals(ViewerMarkKind.BOX_X, editor.framed?.mark?.kind)
        editor.releaseFramed()
        tap(46f, 38f)
        assertEquals(ViewerMarkKind.BOX_SQUARE, editor.framed?.mark?.kind)
    }

    @Test
    fun aRaisedMarkIsErasedLikeTheOthersAndErasingTheChangedOneLeavesTheRestAsItWas() {
        saved(cover(), line("text", 20f, 90f, 30f), line("second", 20f, 45f, 35f))
        editing()
        tap(12f, 38f)
        editor.chooseColor(2)
        editor.selectTool(ViewerEditTool.ERASER)

        editor.beginErase(0, ViewerTextPoint(85f, 30f), 2f)
        assertShown("BOX_SQUARE", "second")
        editor.endErase()
        assertPlanned(setOf("cover", "text", "second"), "BOX_SQUARE", "second")

        editor.beginErase(0, ViewerTextPoint(12f, 22f), 1f)
        assertShown("second")
        editor.endErase()
        assertShown("second")
        assertPlanned(setOf("cover", "text"))
    }

    @Test
    fun aMarkCutByItsLabelIsRaisedCutTheSameWayAndItsPieceOnAnotherLabelStaysWhereItIs() {
        val first = floatArrayOf(0f, 0f, 60f, 100f)
        val second = floatArrayOf(60f, 0f, 200f, 100f)
        saved(
            cover(stream = 40, clip = first), line("across", 20f, 90f, 30f, stream = 40, clip = first), line("inside", 20f, 45f, 35f, stream = 40, clip = first),
            line("inside", 20f, 45f, 35f, stream = 40, clip = FloatArray(4) { Float.NaN }),
            line("across", 20f, 90f, 30f, stream = 41, clip = second), line("unseen", 20f, 45f, 25f, stream = 41, clip = FloatArray(4) { Float.NaN }),
            line("outside", 13f, 19f, 25f, stream = 41, clip = floatArrayOf(25f, 0f, 200f, 100f))
        )
        editing()
        tap(12f, 38f)

        editor.chooseColor(2)

        assertShown("cover", "across", "inside")
        assertHidden("cover", "across", "inside", stream = 40)
        assertHidden(stream = 41)
        for (mark in editor.shownMarks(0).drop(1)) assertArrayEquals(first, checkNotNull(mark.raised).clip, 0f)
        val plan = editor.plan()
        assertEquals(mapOf(40 to setOf("cover", "across", "inside"), 41 to setOf("across", "outside")), plan.erased)
        val written = plan.added[0].orEmpty()
        assertEquals(listOf("cover", "across", "inside", "across", "outside"), written.map(::name))
        assertArrayEquals(second, written[3].raised?.clip, 0f)
    }

    @Test
    fun aRecoloredMarkStaysCutByItsLabelAndAMovedOneIsWholeAgain() {
        val label = floatArrayOf(0f, 0f, 40f, 100f)
        saved(
            cover(stream = 40, clip = label), line("text", 20f, 38f, 30f, stream = 40, clip = label),
            line("beside", 45f, 90f, 25f, stream = 41, clip = floatArrayOf(40f, 0f, 200f, 100f))
        )
        editing()
        tap(12f, 38f)
        editor.chooseColor(2)

        assertShown("cover", "text")
        val recolored = editor.shownMarks(0).first()
        assertEquals(0xDD0000, recolored.color)
        assertArrayEquals(label, recolored.raised?.clip, 0f)
        assertArrayEquals(rectangle(10f, 20f, 50f, 40f).points, recolored.path.points, 0f)
        assertEquals(listOf("cover", "text", "beside"), editor.plan().added[0]?.map(::name))
        assertEquals(mapOf(40 to setOf("cover", "text"), 41 to setOf("beside")), editor.plan().erased)

        editor.releaseFramed()
        editor.selectTool(ViewerEditTool.ERASER)
        editor.beginErase(0, ViewerTextPoint(47f, 25f), 2f)
        editor.endErase()
        assertShown("cover", "text")
        assertEquals(setOf("beside"), editor.plan().erased[41])
        editor.undo()
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertEquals(1, editor.undoSteps)
        assertTrue(tap(47f, 22f))
        editor.undo()

        assertFalse(tap(12f, 38f))
        grab(12f, 38f)
        assertShown("cover", "text")
        dragTo(13f, 38f)
        assertShown("BOX_SQUARE", "text", "beside")
        assertArrayEquals(rectangle(11f, 20f, 51f, 40f).points, editor.shownMarks(0).first().path.points, 0.001f)
        editor.endFramedDrag()
        assertShown("BOX_SQUARE", "text", "beside")
        editor.undo()
        assertShown("cover", "text", "beside")
        editor.undo()
        assertShown("text", "beside")
    }

    @Test
    fun anotherWidthOrSymbolKeepsTheCutEvenWhereNothingOfTheNewSymbolShows() {
        val label = floatArrayOf(0f, 0f, 40f, 100f)
        val cross = ViewerFormMarks.place(ViewerFormSymbol.X, 0x202FB0, 1f, 12f, 0, ViewerTextPoint(40f, 60f), 200f, 100f)
        val long = ViewerSavedMark("long", 40, ViewerMarkKind.BOX_SQUARE, 0, 0f, rectangle(10f, 20f, 90f, 30f), label)
        saved(ViewerSavedMark("cross", 40, cross.kind, cross.color, cross.width, cross.path, label), long)
        editing()
        tap(38f, 60f)
        editor.beginWidthChoice()
        assertShown("cross")
        editor.chooseWidth(4)
        assertShown("cross")
        assertEquals(2.5f, editor.shownMarks(0).single().width, 0.001f)
        editor.endWidthChoice()
        for (symbol in listOf(ViewerFormSymbol.CHECK, ViewerFormSymbol.SQUARE, ViewerFormSymbol.X)) {
            editor.chooseFormSymbol(symbol)
            assertShown("cross")
            assertEquals(symbol.kind, editor.shownMarks(0).single().kind)
            assertArrayEquals(label, editor.shownMarks(0).single().raised?.clip, 0f)
        }
        editor.releaseFramed()

        tap(12f, 22f)
        editor.chooseFormSymbol(ViewerFormSymbol.DOT)
        assertEquals(listOf("long", "cross"), editor.shownMarks(0).map(::name).sortedDescending())
        assertArrayEquals(label, editor.shownMarks(0).single { it.kind == ViewerMarkKind.BOX_DOT }.raised?.clip, 0f)
        assertArrayEquals(floatArrayOf(44f, 19f, 56f, 31f), editor.framed?.box, 0.001f)
    }

    private fun cut(symbol: ViewerFormSymbol, size: Float, x: Float, y: Float, clip: FloatArray?, id: String = "x", stream: Int = 40, width: Float = 1f, page: Float = 200f): ViewerSavedMark {
        val placed = ViewerFormMarks.place(symbol, 0x202FB0, width, size, 0, ViewerTextPoint(x, y), page, page)
        val written = FloatArray(placed.path.points.size) { ((placed.path.points[it] * 1000.0).roundToLong() / 1000.0).toFloat() }
        return ViewerSavedMark(id, stream, placed.kind, placed.color, placed.width, ViewerMarkPath(placed.path.verbs, written), clip)
    }

    @Test
    fun aCutMarkStaysCutWhileOtherSymbolsAreTriedAndItsOwnIsTakenBackAlsoOnALargePage() {
        val refs = setOf(ViewerEditSession.SavedRef(0, 40, "x"))
        for (page in listOf(600f, 3400f)) for (step in 0 until 24) for (symbol in ViewerFormSymbol.entries) {
            val (x, y) = page / 4 + step * 7.137f to page - 40f - step * 3.391f
            fun savedWith(edge: Float) = ViewerSavedPage(0, ViewerPageMarks(listOf(cut(symbol, 12f + step, x, y, floatArrayOf(0f, 0f, edge, page), page = page)), intArrayOf(40)))
            val half = savedWith(x)
            val stored = half.marks.single()
            val hair = savedWith(ViewerSignaturePlacement.box(stored.path, stored.width)[0] + 0.3f)
            var mark = ViewerMark(0, stored.kind, stored.color, stored.width, stored.path)
            for (next in ViewerFormSymbol.entries + symbol) {
                mark = ViewerFormMarks.restyled(mark, next, 0, 1f)
                assertEquals("$page $step $symbol $next", "x", half.piecesOf(mark, refs).single().raised?.id)
            }
            assertEquals("$page $step $symbol", "x", hair.piecesOf(mark, refs).single().raised?.id)
        }
    }

    @Test
    fun aCutRectangleTurnedIntoAnotherSymbolAndIntoASquareAgainStaysCut() {
        val label = floatArrayOf(0f, 0f, 45f, 100f)
        saved(ViewerSavedMark("long", 40, ViewerMarkKind.BOX_SQUARE, 0, 0f, rectangle(10f, 20f, 70f, 40f), label))
        editing()
        tap(12f, 22f)

        for (symbol in listOf(ViewerFormSymbol.X, ViewerFormSymbol.SQUARE)) {
            editor.chooseFormSymbol(symbol)
            assertShown("long")
            assertEquals(symbol.kind, editor.shownMarks(0).single().kind)
            assertArrayEquals(label, editor.shownMarks(0).single().raised?.clip, 0f)
        }
        assertArrayEquals(rectangle(30f, 20f, 50f, 40f).points, editor.shownMarks(0).single().path.points, 0.001f)
    }

    private fun assertFrame(left: Float, top: Float, right: Float, bottom: Float) =
        assertArrayEquals(floatArrayOf(left, top, right, bottom), editor.framed?.box, 0.01f)

    @Test
    fun aMarkOfWhichOnlyAHairWouldShowInAnotherLookStaysCutWhereItIsUntilItIsUndone() {
        saved(cut(ViewerFormSymbol.X, 12f, 40f, 30f, floatArrayOf(0f, 0f, 37.3f, 50f)), line("text", 20f, 36f, 30f, stream = 41, clip = floatArrayOf(0f, 0f, 37.3f, 50f)))
        editing()
        tap(36f, 34f)
        assertFrame(34f, 24f, 46f, 36f)

        editor.chooseFormSymbol(ViewerFormSymbol.DOT)

        assertShown("x", "text")
        assertFrame(34f, 24f, 46f, 36f)
        assertEquals(listOf("x", "text"), editor.plan().added[0]?.map(::name))
        editor.chooseFormSymbol(ViewerFormSymbol.SQUARE)
        assertShown("x", "text")
        assertEquals(ViewerMarkKind.BOX_SQUARE, editor.shownMarks(0).first().kind)
        assertFrame(34f, 24f, 46f, 36f)
        repeat(2) { editor.undo() }
        assertShown("text")
        assertTrue(editor.plan().isEmpty)
    }

    @Test
    fun aMarkOfWhichOnlyAHairShowedBeforeStaysCutInAnotherLook() {
        saved(
            cut(ViewerFormSymbol.X, 12f, 40f, 80f, floatArrayOf(0f, 50f, 36.5f, 100f), id = "hair"),
            cut(ViewerFormSymbol.X, 6f, 140f, 30f, floatArrayOf(100f, 0f, 140f, 50f), id = "thin", width = 0.5f)
        )
        editing()
        tap(36f, 80f)
        editor.chooseColor(2)
        assertShown("hair")

        editor.releaseFramed()
        tap(138f, 30f)
        editor.chooseFormSymbol(ViewerFormSymbol.DASH)
        assertShown("hair", "thin")
        assertEquals(0.25f, editor.shownMarks(0).last().width, 0.001f)
    }

    @Test
    fun aMarkCutAtTheCornerOfItsLabelStaysThereInEveryNewSymbolEvenWhereNoInkOfItShows() {
        val corner = floatArrayOf(0f, 0f, 37f, 37f)
        saved(cut(ViewerFormSymbol.X, 20f, 40f, 40f, corner))
        editing()
        tap(36f, 36f)
        for (symbol in listOf(ViewerFormSymbol.DASH, ViewerFormSymbol.CHECK, ViewerFormSymbol.SQUARE)) {
            editor.chooseFormSymbol(symbol)
            assertShown("x")
            assertEquals(symbol.kind, editor.shownMarks(0).single().kind)
            assertArrayEquals(corner, editor.shownMarks(0).single().raised?.clip, 0f)
            assertFrame(30f, 30f, 50f, 50f)
        }
        repeat(3) { editor.undo() }
        assertShown()
        assertFalse(tap(36f, 36f))
    }

    @Test
    fun aNewSymbolOfWhichNothingShowsKeepsEveryMarkAboveItAboveItWhenSaved() {
        val corner = floatArrayOf(0f, 0f, 37f, 37f)
        saved(cut(ViewerFormSymbol.X, 20f, 40f, 40f, corner), line("line", 20f, 36f, 32f, stream = 41, clip = corner))
        editing()
        tap(36f, 36f)

        editor.chooseFormSymbol(ViewerFormSymbol.DASH)

        assertEquals(listOf("x", "line"), editor.plan().added[0]?.map(::name))
        assertEquals(mapOf(40 to setOf("x"), 41 to setOf("line")), editor.plan().erased)
    }

    @Test
    fun aThinnerLineThatLeavesNothingToSeeKeepsTheMarkCutWhereItIsWhileTheSliderIsHeldAndAfter() {
        saved(cut(ViewerFormSymbol.X, 48f, 100f, 50f, floatArrayOf(0f, 0f, 83f, 100f), width = 2.5f))
        editing()
        tap(82f, 50f)
        editor.beginWidthChoice()
        assertShown("x")

        editor.chooseWidth(0)
        assertShown("x")
        assertArrayEquals(floatArrayOf(76f, 26f, 124f, 74f), ViewerFramedMark.boxOf(checkNotNull(editor.movedFramed)), 0.01f)
        editor.chooseWidth(4)
        assertShown("x")
        editor.chooseWidth(0)
        editor.endWidthChoice()

        assertShown("x")
        assertFrame(76f, 26f, 124f, 74f)
        assertEquals(1, editor.undoSteps)
    }

    @Test
    fun aMarkLargerThanWhatShowsOfItsLabelKeepsItsPlaceInANewSymbolThatShowsNothingThere() {
        val label = floatArrayOf(56f, 6f, 66f, 12f)
        for (symbol in listOf(ViewerFormSymbol.CHECK, ViewerFormSymbol.DOT)) {
            saved(ViewerSavedMark("cover", 40, ViewerMarkKind.BOX_SQUARE, 0, 0f, rectangle(55f, 5f, 145f, 95f), label))
            editing()
            assertFalse(tap(60f, 9f))

            editor.chooseFormSymbol(symbol)

            assertShown("cover")
            assertEquals(symbol.kind, editor.shownMarks(0).single().kind)
            val box = checkNotNull(editor.framed).box
            assertEquals("$symbol", 100f, (box[0] + box[2]) / 2, 0.01f)
            assertEquals("$symbol", 50f, (box[1] + box[3]) / 2, 0.01f)
            editor.undo()
            assertShown()
        }
    }

    @Test
    fun aMarkBetweenTwoLabelsStaysBetweenThemInANewSymbolThatShowsInNeither() {
        val (left, right) = floatArrayOf(0f, 0f, 76f, 100f) to floatArrayOf(110f, 0f, 200f, 100f)
        fun piece(stream: Int, clip: FloatArray) = cut(ViewerFormSymbol.X, 60f, 92f, 50f, clip, stream = stream)
        saved(piece(40, left), piece(41, right), piece(42, floatArrayOf(61f, 50f, 61f, 50f)), piece(43, floatArrayOf(60f, 0f, 126f, 26f)))
        editing()
        tap(75f, 50f)

        editor.chooseFormSymbol(ViewerFormSymbol.DOT)

        assertShown("x", "x", "x", "x")
        assertFrame(62f, 20f, 122f, 80f)
        assertEquals((40..43).associateWith { setOf("x") }, editor.plan().erased)
    }

    @Test
    fun aMarkTappedWhereItCameIntoSightOnlyInAnotherLookStaysThereInANewSymbol() {
        val (left, right) = floatArrayOf(0f, 0f, 37f, 100f) to floatArrayOf(155f, 30f, 200f, 100f)
        saved(
            cut(ViewerFormSymbol.X, 12f, 40f, 30f, left), cut(ViewerFormSymbol.X, 12f, 150f, 30f, right, stream = 41),
            cut(ViewerFormSymbol.X, 12f, 150f, 30f, floatArrayOf(146f, 28f, 146f, 28f), stream = 42)
        )
        editing()
        assertTrue(tap(154f, 30f))
        editor.undo()
        tap(36f, 30f)
        editor.chooseFormSymbol(ViewerFormSymbol.DASH)
        assertShown("x", "x", "x")
        editor.releaseFramed()
        assertFalse(tap(155.4f, 31f))
        assertFrame(144f, 24f, 156f, 36f)

        editor.chooseFormSymbol(ViewerFormSymbol.DOT)

        assertShown("x", "x", "x")
        assertFrame(144f, 24f, 156f, 36f)
    }

    @Test
    fun aMarkThatShowsOnAnotherLabelInItsNewLookStaysWhereItIs() {
        val (left, right) = floatArrayOf(0f, 0f, 57f, 100f) to floatArrayOf(60f, 0f, 200f, 100f)
        saved(cut(ViewerFormSymbol.X, 60f, 74f, 50f, left), cut(ViewerFormSymbol.X, 60f, 74f, 50f, right, stream = 41))
        editing()
        tap(56f, 70f)

        editor.chooseFormSymbol(ViewerFormSymbol.DOT)

        assertShown("x", "x")
        assertFrame(44f, 20f, 104f, 80f)
    }

    @Test
    fun aPieceThatACropHidesIsWrittenWithItsMarkSoItKeepsItsPlaceAndItsNewLookThroughEverySave() {
        val first = floatArrayOf(0f, 0f, 60f, 100f)
        for (hidden in listOf(floatArrayOf(130f, 0f, 200f, 100f), floatArrayOf(130f, 50f, 130f, 50f))) {
            fun cross(stream: Int, clip: FloatArray) = cut(ViewerFormSymbol.X, 36f, 58f, 30f, clip, id = "cross", stream = stream)
            saved(cover(stream = 40, clip = first), cross(40, first), cross(41, hidden))
            editing()
            tap(12f, 22f)
            editor.chooseColor(2)
            assertShown("cover", "cross")
            assertEquals(listOf("cover", "cross", "cross"), editor.plan().added[0]?.map(::name))
            assertEquals(mapOf(40 to setOf("cover", "cross"), 41 to setOf("cross")), editor.plan().erased)
            savedAndOpenedAgain()

            tap(55f, 30f)
            assertEquals(ViewerMarkKind.BOX_X, editor.framed?.mark?.kind)
            editor.chooseColor(3)
            assertEquals(listOf("cross", "cross"), editor.plan().added[0]?.map(::name))
            editor.releaseFramed()
            tap(12f, 22f)
            editor.chooseColor(4)
            assertEquals(listOf("cover", "cross", "cross"), editor.shownMarks(0).map(::name))
            savedAndOpenedAgain()

            val written = document.marks.getValue(0).marks
            assertEquals(listOf("cover", "cross", "cross"), written.map { it.id })
            assertEquals(listOf(0x00854C, 0x00854C), written.drop(1).map { it.color })
            assertArrayEquals(hidden, written.last().clip, 0f)
            tap(12f, 22f)
            editor.chooseColor(5)
            assertShown("cover", "cross", "cross")
            savedAndOpenedAgain()
            assertEquals(listOf(0x00854C, 0x00854C), document.marks.getValue(0).marks.drop(1).map { it.color })
        }
    }

    @Test
    fun aChangedMarkStandingAtTwoPlacesIsFramedAndMovedWhereItIsTapped() {
        val (left, right) = floatArrayOf(0f, 0f, 42f, 100f) to floatArrayOf(148f, 0f, 200f, 100f)
        saved(cut(ViewerFormSymbol.X, 12f, 40f, 30f, left), cut(ViewerFormSymbol.X, 24f, 150f, 70f, right, stream = 41))
        editing()
        tap(152f, 70f)
        editor.chooseColor(2)
        editor.releaseFramed()

        assertFalse(tap(38f, 30f))
        assertArrayEquals(floatArrayOf(34f, 24f, 46f, 36f), editor.framed?.box, 0.01f)
        editor.chooseColor(3)
        assertShown("x", "x")
        assertEquals(listOf(0x00854C), editor.shownMarks(0).map { it.color }.distinct())
        editor.beginWidthChoice()
        editor.chooseWidth(3)
        assertArrayEquals(floatArrayOf(2f, 4f), editor.shownMarks(0).map { it.width }.toFloatArray(), 0.001f)
        editor.endWidthChoice()
        grab(38f, 30f)
        dragTo(48f, 40f)
        assertShown("BOX_X")
        editor.endFramedDrag()

        assertArrayEquals(floatArrayOf(44f, 34f, 56f, 46f), editor.framed?.box, 0.01f)
        assertEquals(1, editor.addedMarks(0).size)
        editor.undo()
        assertShown("x", "x")
        assertEquals(3, editor.undoSteps)
    }

    @Test
    fun aMarkThatItsCutHidesWholeIsNeitherTakenNorErasedByAFingerBesideIt() {
        val label = floatArrayOf(0f, 0f, 55f, 100f)
        saved(
            cover(clip = label), cut(ViewerFormSymbol.DOT, 40f, 70f, 30f, label, id = "dot", stream = 7),
            line("line", 56f, 90f, 60f, clip = label), line("shown", 50f, 90f, 80f, clip = label)
        )
        editing()
        assertFalse(tap(48f, 30f))
        assertEquals(ViewerMarkKind.BOX_SQUARE, editor.framed?.mark?.kind)
        editor.chooseColor(2)
        editor.releaseFramed()
        assertTrue(tap(54f, 14f))
        editor.undo()

        editor.selectTool(ViewerEditTool.ERASER)
        editor.beginErase(0, ViewerTextPoint(54.5f, 60f), 2f)
        editor.endErase()
        assertEquals(1, editor.undoSteps)
        editor.beginErase(0, ViewerTextPoint(54.5f, 80f), 2f)
        editor.endErase()
        assertEquals(2, editor.undoSteps)
        assertEquals(listOf("cover", "dot", "line"), editor.plan().added[0]?.map(::name))
    }

    @Test
    fun aMarkWhoseFrameReachesIntoItsLabelButItsInkDoesNotIsNotTaken() {
        val corner = floatArrayOf(0f, 0f, 37f, 37f)
        saved(
            cover(clip = corner), cut(ViewerFormSymbol.CHECK, 20f, 40f, 40f, corner, id = "check", stream = 7),
            cut(ViewerFormSymbol.DOT, 12f, 43f, 24f, floatArrayOf(0f, 0f, 40.008f, 37f), id = "sliver", stream = 7)
        )
        editing()
        assertFalse(tap(36f, 36f))
        assertEquals(ViewerMarkKind.BOX_SQUARE, editor.framed?.mark?.kind)
        editor.releaseFramed()
        assertFalse(tap(39f, 24f))
        assertEquals(ViewerMarkKind.BOX_SQUARE, editor.framed?.mark?.kind)
    }

    @Test
    fun theEraserTakesAMarkOnlyWhereItsInkShowsNotWhereItRunsHiddenBesideTheEdge() {
        val label = floatArrayOf(0f, 0f, 55f, 100f)
        saved(
            ViewerSavedMark("run", 7, ViewerMarkKind.PEN, 0, 2f, path(30f, 10f, 58f, 20f, 58f, 90f), label),
            ViewerSavedMark("long", 7, ViewerMarkKind.BOX_SQUARE, 0, 0f, rectangle(57f, 60f, 90f, 64f), floatArrayOf(0f, 0f, 60f, 100f))
        )
        editing()
        editor.selectTool(ViewerEditTool.ERASER)
        fun erase(x: Float, y: Float) {
            editor.beginErase(0, ViewerTextPoint(x, y), 5f)
            editor.endErase()
        }
        erase(54f, 80f)
        assertFalse(editor.canUndo)
        erase(54f, 22f)
        assertEquals(setOf("run"), editor.plan().erased[7])
        erase(64f, 58f)
        assertEquals(setOf("run", "long"), editor.plan().erased[7])
        repeat(2) { editor.undo() }

        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertFalse(tap(58f, 62f))
        editor.chooseColor(2)
        editor.selectTool(ViewerEditTool.ERASER)
        erase(64.5f, 67f)
        assertShown("long")
        erase(63f, 62f)
        assertShown()
    }

    @Test
    fun theHiddenPieceOfAChangedMarkIsNotTakenWhereNothingShowsOfIt() {
        saved(cut(ViewerFormSymbol.X, 12f, 40f, 30f, floatArrayOf(0f, 0f, 42f, 100f)), cut(ViewerFormSymbol.X, 12f, 150f, 70f, floatArrayOf(155.5f, 0f, 200f, 100f), stream = 41))
        editing()
        tap(38f, 30f)
        editor.chooseColor(2)
        editor.releaseFramed()

        assertTrue(tap(157f, 70f))
        editor.undo()
        editor.selectTool(ViewerEditTool.ERASER)
        editor.beginErase(0, ViewerTextPoint(155.5f, 66f), 3f)
        editor.endErase()
        assertEquals(1, editor.undoSteps)
    }

    @Test
    fun aRecoloredMarkAcrossLabelsKeepsEveryPieceWithItsOwnSizeAndCut() {
        val clips = listOf(floatArrayOf(0f, 0f, 60f, 100f), floatArrayOf(60f, 0f, 120f, 100f), floatArrayOf(120f, 0f, 200f, 100f))
        val marks = listOf(58f to 12f, 66f to 24f, 70f to 12f).map { (x, size) ->
            ViewerFormMarks.place(ViewerFormSymbol.X, 0x202FB0, 1f, size, 0, ViewerTextPoint(x, 50f), 200f, 100f)
        }
        val pieces = marks.mapIndexed { index, mark -> ViewerSavedMark("x", 40 + index, mark.kind, mark.color, mark.width, mark.path, clips[index]) }
        val empty = ViewerSavedMark("x", 43, marks[0].kind, 0, 1f, marks[0].path, FloatArray(4) { Float.NaN })
        saved(*(pieces + empty).toTypedArray())
        editing()
        tap(70f, 50f)

        editor.chooseColor(2)
        editor.chooseWidth(3)

        val shown = editor.shownMarks(0)
        assertShown("x", "x", "x")
        assertEquals(listOf(0xDD0000), shown.map { it.color }.distinct())
        for ((index, mark) in shown.withIndex()) {
            assertArrayEquals(clips[index], mark.raised?.clip, 0f)
            assertArrayEquals(marks[index].path.points, mark.path.points, 0f)
            assertEquals(marks[index].width * 2f, mark.width, 0.001f)
        }
        assertEquals((40..43).associateWith { setOf("x") }, editor.plan().erased)
    }

    @Test
    fun typedTextIsRaisedAsTextAndOneThatCannotBeWrittenAgainStaysWhereItIs() {
        val text = ViewerMarkText.upright("Total", 400, 12f, 20f, 22f)
        saved(
            cover(), ViewerSavedMark("typed", 7, ViewerMarkKind.TYPED, 0, 0f, rectangle(20f, 22f, 45f, 36f), text = text),
            ViewerSavedMark("broken", 7, ViewerMarkKind.TYPED, 0, 0f, rectangle(20f, 22f, 45f, 36f))
        )
        editing()
        tap(12f, 38f)

        editor.chooseColor(2)

        assertShown("BOX_SQUARE", "typed")
        assertSame(text, editor.shownMarks(0).last().text)
        assertHidden("cover", "typed")
    }

    @Test
    fun editsOnASavedMarkRestoredForAPageOutOfSightKeepItsPlaceOnceThatPageIsRead() {
        saved(cover(), line("text", 20f, 45f, 30f), page = 3)
        val gate = CompletableDeferred<Unit>()
        document.gate = gate
        val changed = ViewerMark(3, ViewerMarkKind.BOX_SQUARE, 0xDD0000, 0f, rectangle(10f, 20f, 60f, 40f))
        val step = ViewerEditSession.Action.Replace(emptySet(), setOf(ViewerEditSession.SavedRef(3, 7, "cover")), changed)
        editor.attach(document)
        editor.onVisible(0..0)
        editor.resume(
            ViewerResume(null, editing = true, paused = false, panel = null, rowOpen = false, question = null, deleting = null, saving = false),
            ViewerEditRestore(listOf(step), 1, null, true)
        )
        var ready = false
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            editor.awaitMarks()
            ready = true
        }
        assertFalse(ready)
        assertEquals(listOf(changed), editor.plan().added[3])

        gate.complete(Unit)

        assertTrue(ready)
        assertEquals(listOf("BOX_SQUARE", "text"), editor.plan().added[3].orEmpty().map(::name))
        assertEquals(setOf("cover", "text"), editor.plan().erased[7])
        assertEquals(setOf("cover", "text"), document.applied[7]?.erased)
    }

    @Test
    fun aMarkThatTookAnUnknownPlaceStandsAboveTheSavedOnesAndUnderTheNewOnes() {
        val stray = ViewerMark(0, ViewerMarkKind.PEN, 1, 2f, path(1f, 1f, 2f, 2f))
        val lower = ViewerMark(0, ViewerMarkKind.PEN, 2, 2f, path(1f, 1f, 2f, 2f))
        val fresh = ViewerMark(0, ViewerMarkKind.PEN, 3, 2f, path(1f, 1f, 2f, 2f))
        val page = ViewerSavedPage(0, ViewerPageMarks(listOf(line("a", 1f, 2f, 1f), line("b", 1f, 2f, 1f), line("c", 1f, 2f, 1f, stream = 8)), intArrayOf(7, 8)))
        val places = mapOf(stray to setOf(ViewerEditSession.SavedRef(0, 9, "gone")), lower to setOf(ViewerEditSession.SavedRef(0, 8, "c"), ViewerEditSession.SavedRef(0, 7, "b")))
        val order = ArrayList<String>()

        ViewerMarkOrder.fromTheBottom(page, listOf(stray, lower, fresh), places, onSaved = { order += it.ref.id }, onAdded = { mark, _ -> order += mark.color.toString() })

        assertEquals(listOf("a", "2", "b", "c", "1", "3"), order)
        order.clear()
        ViewerMarkOrder.fromTheBottom(null, listOf(stray, lower, fresh), places, onSaved = { order += it.ref.id }, onAdded = { mark, _ -> order += mark.color.toString() })
        assertEquals(listOf("1", "2", "3"), order)
    }

    private class SavedMarks : ViewerDocument, ViewerMarkSource {
        val marks = HashMap<Int, ViewerPageMarks>()
        val edits = mutableListOf<Map<Int, ViewerStreamEdit>>()
        val applied = HashMap<Int, ViewerStreamEdit>()
        var gate: CompletableDeferred<Unit>? = null

        override val pageCount = 10

        override suspend fun pageMarks(page: Int, blank: Boolean): ViewerPageMarks {
            if (page != 0) gate?.await()
            return marks[page] ?: ViewerPageMarks.NONE
        }

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) {
            this.edits += edits
            applied += edits
        }

        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { 200f }, FloatArray(pageCount) { 100f })

        override suspend fun render(page: Int, zoom: Float, left: Int, top: Int, width: Int, height: Int) = ViewerRender.Aborted

        override suspend fun renderTiles(tiles: List<ViewerTile>) = ViewerTilesRender.Aborted

        override fun release(image: ViewerImage) = Unit

        override fun trimMemory() = Unit

        override fun close() = Unit

        override suspend fun search(page: Int, query: String) = ViewerTextHits(FloatArray(0), IntArray(1))

        override suspend fun count(page: Int, query: String) = 0

        override fun releaseCount() = Unit

        override suspend fun word(page: Int, point: ViewerTextPoint, tolerance: Float): ViewerTextSpan? = null

        override suspend fun caret(page: Int, point: ViewerTextPoint): ViewerTextCaret? = null

        override suspend fun highlight(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = ViewerTextHighlight(FloatArray(0), null, null)

        override suspend fun baselines(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = FloatArray(0)

        override suspend fun copy(page: Int, from: ViewerTextPoint?, to: ViewerTextPoint?) = ""

        override suspend fun text(page: Int) = ""
    }
}
