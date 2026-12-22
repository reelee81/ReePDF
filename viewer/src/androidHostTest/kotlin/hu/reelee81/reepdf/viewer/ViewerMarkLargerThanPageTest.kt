package hu.reelee81.reepdf.viewer

import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerMarkLargerThanPageTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val document = OneLabelPages()
    private val journal = MemoryJournal()
    private val fonts = ViewerTextFonts { weight -> File("src/androidMain/res/font/roboto_${FILES.getValue(weight)}.ttf").readBytes() }
    private val regular = fonts.font(400)
    private val editor = editor(journal)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun editor(target: ViewerEditJournal): ViewerEditor = ViewerEditor(scope) { }.also { created ->
        created.journal = target
        created.textFonts = fonts
    }

    private fun sheets(tool: ViewerEditTool, first: List<ViewerSavedMark>, second: List<ViewerSavedMark> = emptyList()) {
        for ((page, marks) in listOf(first, second).withIndex()) {
            document.marks[page] = ViewerPageMarks(marks, marks.map { it.stream }.distinct().toIntArray(), listOf(LABEL))
        }
        editor.attach(document)
        editor.onVisible(0..1)
        editor.start()
        editor.selectTool(tool)
    }

    private fun line(page: Int, x0: Float, y0: Float, x1: Float, y1: Float) = ViewerSavedMark(
        "s", STREAM + page, ViewerMarkKind.SIGNATURE, BLUE, 2f,
        ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(x0, y0, x1, y1)), PAGE
    )

    private fun formMark(symbol: ViewerFormSymbol, left: Float, top: Float = FORM_TOP, side: Float = SIDE): ViewerSavedMark {
        val placed = ViewerFormMarks.place(symbol, BLUE, 1f, side, 0, ViewerTextPoint(side, side), 2 * side, 2 * side)
        val points = placed.path.points
        val shifted = FloatArray(points.size) { points[it] + if (it % 2 == 0) left - side / 2 else top - side / 2 }
        return ViewerSavedMark("f", STREAM, placed.kind, placed.color, placed.width, ViewerMarkPath(placed.path.verbs, shifted), PAGE)
    }

    private fun rectangle(left: Float, right: Float, bottom: Float = 60f, top: Float = 40f) = ViewerSavedMark(
        "r", STREAM, ViewerMarkKind.BOX_SQUARE, BLUE, 0f,
        ViewerMarkPath(ViewerFormMarks.shape(ViewerFormSymbol.SQUARE).verbs, floatArrayOf(left, top, right, top, right, bottom, left, bottom)), PAGE
    )

    private fun typed(words: String, size: Float, left: Float): ViewerSavedMark {
        val text = ViewerMarkText.upright(words, 400, size, left, TOP)
        return ViewerSavedMark("t", STREAM, ViewerMarkKind.TYPED, 0, 0f, ViewerTypedPlacement.mark(0, 0, text, regular).path, PAGE, text)
    }

    private fun widthOf(words: String, size: Float): Float = ViewerTypedLayout.lines(regular, words)[0].width * size

    private fun middleOf(box: FloatArray) = ViewerTextPoint((max(box[0], 0f) + min(box[2], WIDTH)) / 2, (max(box[1], 0f) + min(box[3], HEIGHT)) / 2)

    private fun bodyOf(mark: ViewerMark?): FloatArray = ViewerFramedMark(checkNotNull(mark), emptySet()).body

    private fun assertBody(case: String, expected: List<Float>, mark: ViewerMark?) = assertArrayEquals(case, expected.toFloatArray(), bodyOf(mark), 0.001f)

    private fun assertText(case: String, expected: List<Float>, mark: ViewerMark?) {
        val text = checkNotNull(checkNotNull(mark).text)
        assertArrayEquals(case, expected.toFloatArray(), floatArrayOf(text.matrix[4], text.matrix[5], text.size), 0.001f)
    }

    private fun open(): ViewerTypingDraft = checkNotNull(editor.typing)

    private fun framed(tool: ViewerEditTool, saved: ViewerSavedMark): ViewerTextPoint {
        sheets(tool, listOf(saved))
        val at = middleOf(ViewerFramedMark.boxOf(ViewerMark(0, saved.kind, saved.color, saved.width, saved.path)))
        if (tool == ViewerEditTool.SIGNATURE) editor.tapSignature(0, at, WIDTH, HEIGHT, 2f) else assertFalse(editor.tapFormMark(0, at, WIDTH, HEIGHT, 2f))
        assertNotNull(editor.framed)
        return at
    }

    private fun pull(from: ViewerTextPoint, to: ViewerTextPoint) {
        assertTrue(editor.grabFramed(0, from, 3f, 1f, 0f))
        editor.dragFramed(to, WIDTH, HEIGHT)
        editor.endFramedDrag()
    }

    private fun assertMoved(case: String, tool: ViewerEditTool, saved: ViewerSavedMark, by: Pair<Float, Float>, expected: List<Float>) {
        val at = framed(tool, saved)
        pull(at, ViewerTextPoint(at.x + by.first, at.y + by.second))

        assertBody(case, expected, editor.framed?.mark)
        assertEquals(case, 1, editor.undoSteps)
        editor.undo()
        assertTrue(case, editor.addedMarks(0).isEmpty())
        assertTrue(case, editor.plan().erased.isEmpty())
        assertTrue(case, document.edits.getValue(STREAM).isOriginal)
        editor.redo()
        assertBody(case, expected, editor.addedMarks(0).single())
    }

    @Test
    fun aSignatureLargerThanThePageShrinksIntoItAroundTheGrabbedPointAtTheFirstMoveKeepingItsShape() {
        val wide = WIDTH / 162f
        val beyond = listOf(0f, 55f - 11f * wide, WIDTH, 55f + 11f * wide)
        assertMoved("wider", ViewerEditTool.SIGNATURE, line(0, 20f, 40f, 180f, 60f), 10f to 5f, beyond)
        assertMoved("beyond the left edge", ViewerEditTool.SIGNATURE, line(0, -80f, 40f, 80f, 60f), 10f to 5f, beyond)
        val tall = HEIGHT / 242f
        assertMoved("taller", ViewerEditTool.SIGNATURE, line(0, 40f, 20f, 60f, 260f), 5f to 10f, listOf(55f - 11f * tall, 0f, 55f + 11f * tall, HEIGHT))
        val both = HEIGHT / 282f
        assertMoved("wider and taller", ViewerEditTool.SIGNATURE, line(0, 10f, 10f, 190f, 290f), 30f to -20f, listOf(WIDTH - 182f * both, 0f, WIDTH, HEIGHT))
        val hair = WIDTH / 100.02f
        assertMoved("wider by a fiftieth", ViewerEditTool.SIGNATURE, line(0, 1f, 40f, 99.02f, 60f), 10f to 5f, listOf(0f, 55f - 11f * hair, WIDTH, 55f + 11f * hair))
    }

    @Test
    fun theGrabbedPointOfALargerMarkStaysUnderTheFingerWhereThePageLetsIt() {
        sheets(ViewerEditTool.SIGNATURE, listOf(line(0, 20f, 40f, 180f, 60f)))
        val at = ViewerTextPoint(59.5f, 45f)
        editor.tapSignature(0, at, WIDTH, HEIGHT, 2f)
        pull(at, ViewerTextPoint(at.x + 10f, at.y + 5f))

        val wide = WIDTH / 162f
        assertBody("off its middle", listOf(0f, 50f - 6f * wide, WIDTH, 50f + 16f * wide), editor.framed?.mark)

        val inside = openText(WORDS, 12f, 20f)
        assertTrue(editor.grabText(0, inside, 1f, 2f, 0f))
        val start = ViewerTextPoint(inside.x + 2f, TOP + 3f)
        editor.startTextDragAt(start)
        editor.dragText(ViewerTextPoint(start.x + 10f, start.y + 5f))
        editor.endTextDrag()
        val fit = WIDTH / widthOf(WORDS, 12f)
        assertText("text off its middle", listOf(0f, TOP + 3f - 3f * fit + 5f, 12f * fit), open().mark)
    }

    @Test
    fun everyFormMarkAndARectangleLargerThanThePageShrinkIntoItAtTheFirstMoveKeepingTheirShapeAndLineWidth() {
        for (symbol in ViewerFormSymbol.entries - ViewerFormSymbol.SQUARE) {
            assertMoved(symbol.name, ViewerEditTool.FORM_MARK, formMark(symbol, 20f), 10f to 5f, listOf(0f, 25f, WIDTH, 125f))
            if (!symbol.kind.fills) assertEquals(symbol.name, 1f, ViewerFormMarks.width(editor.addedMarks(0).single()), 0.001f)
        }
        assertMoved("square", ViewerEditTool.FORM_MARK, formMark(ViewerFormSymbol.SQUARE, 20f), 10f to 5f, listOf(0f, 25f, WIDTH, 125f))
        assertMoved("rectangle", ViewerEditTool.FORM_MARK, rectangle(20f, 180f), 10f to 5f, listOf(0f, 48.75f, WIDTH, 61.25f))
    }

    private fun pulledOnATinyPage(tool: ViewerEditTool, saved: ViewerSavedMark, side: Float): FloatArray {
        sheets(tool, listOf(saved))
        val at = ViewerTextPoint(side / 2, side / 2)
        if (tool == ViewerEditTool.SIGNATURE) editor.tapSignature(0, at, side, side, 2f) else assertFalse(editor.tapFormMark(0, at, side, side, 2f))
        assertTrue(editor.grabFramed(0, at, 3f, 1f, 0f))
        editor.dragFramed(at, side, side)
        editor.endFramedDrag()
        return bodyOf(editor.framed?.mark)
    }

    @Test
    fun theShrinkStopsAtTheSmallestSignatureOrFormMarkOnATinierPageButARectangleMayGetThinnerThanItsThinnestSide() {
        val least = ViewerSignaturePlacement.MIN_SIDE / 28f
        val signature = pulledOnATinyPage(ViewerEditTool.SIGNATURE, line(0, 2f, 4f, 28f, 6f), 10f)
        assertArrayEquals(floatArrayOf(0f, 5f - 2f * least, ViewerSignaturePlacement.MIN_SIDE, 5f + 2f * least), signature, 0.001f)
        val x = pulledOnATinyPage(ViewerEditTool.FORM_MARK, formMark(ViewerFormSymbol.X, 0f, 0f, 12f), 3f)
        assertArrayEquals(floatArrayOf(0f, 0f, ViewerFormMarks.MIN_SIZE, ViewerFormMarks.MIN_SIZE), x, 0.001f)
        assertMoved("thin rectangle", ViewerEditTool.FORM_MARK, rectangle(20f, 180f, 42f), 10f to 5f, listOf(0f, 45.375f, WIDTH, 46.625f))
    }

    @Test
    fun aMarkLargerThanThePageButSmallerThanItsSmallestSizeIsNeverEnlarged() {
        val signature = pulledOnATinyPage(ViewerEditTool.SIGNATURE, line(0, 1f, 4f, 11f, 6f), 10f)
        assertArrayEquals(floatArrayOf(0f, 3f, 12f, 7f), signature, 0.001f)
        assertEquals(0, editor.undoSteps)
        assertTextMoved("below the smallest size", LONG, 3f, 20f, listOf(0f, TOP + 5f, 3f))
    }

    @Test
    fun aMarkAsLargeAsThePageOrLargerByLessThanAHundredthOfAPointKeepsItsSizeWhenMoved() {
        assertMoved("as wide", ViewerEditTool.SIGNATURE, line(0, 1f, 40f, 99f, 60f), 10f to 5f, listOf(0f, 44f, 100f, 66f))
        assertMoved("a hair wider", ViewerEditTool.SIGNATURE, line(0, 1f, 40f, 99.005f, 60f), 10f to 5f, listOf(0f, 44f, 100.005f, 66f))
        assertMoved("as tall", ViewerEditTool.SIGNATURE, line(0, 40f, 1f, 60f, 139f), 5f to 10f, listOf(44f, 0f, 66f, 140f))
    }

    @Test
    fun theMoveOfALargerSavedMarkIsWrittenAndComesBackFromTheJournalWhileTheOtherPageKeepsItsPiece() {
        sheets(ViewerEditTool.SIGNATURE, listOf(line(0, 20f, 40f, 180f, 60f)), listOf(line(1, -80f, 40f, 80f, 60f)))
        val at = ViewerTextPoint(59.5f, 50f)
        editor.tapSignature(0, at, WIDTH, HEIGHT, 2f)
        pull(at, ViewerTextPoint(at.x + 10f, at.y + 5f))

        val wide = WIDTH / 162f
        val moved = listOf(0f, 55f - 11f * wide, WIDTH, 55f + 11f * wide)
        val plan = editor.plan()
        assertEquals(mapOf(STREAM to setOf("s")), plan.erased)
        val (page, written) = plan.added.entries.single()
        assertEquals(0, page)
        assertBody("written", moved, written.single())
        assertArrayEquals(PAGE, checkNotNull(written.single().raised?.clip), 0f)
        assertEquals(setOf(STREAM), document.edits.keys)

        val restored = editor(MemoryJournal())
        restored.attach(document)
        restored.onVisible(0..1)
        restored.resume(RESUME, (journal.read() as ViewerEditJournalRead.Found).restore)
        assertBody("restored", moved, restored.addedMarks(0).single())
        assertEquals(plan.erased, restored.plan().erased)
    }

    @Test
    fun theShrinkShowsWhileALargerFramedMarkIsHeldButAGrabWithoutAMoveOrACancelledDragChangesNothing() {
        val at = framed(ViewerEditTool.SIGNATURE, line(0, 20f, 40f, 180f, 60f))
        val original = editor.framed

        assertTrue(editor.grabFramed(0, at, 3f, 1f, 0f))
        editor.endFramedDrag()
        assertTrue(editor.grabFramed(0, at, 3f, 1f, 0f))
        editor.dragFramed(at, WIDTH, HEIGHT)
        val wide = WIDTH / 162f
        assertBody("held", listOf(0f, 50f - 11f * wide, WIDTH, 50f + 11f * wide), editor.movedFramed)
        editor.cancelGesture()

        assertSame(original, editor.framed)
        assertNull(editor.movedFramed)
        assertTrue(editor.addedMarks(0).isEmpty())
        assertFalse(editor.canUndo)
        assertTrue(editor.plan().erased.isEmpty())
        assertTrue(document.edits.getValue(STREAM).isOriginal)
    }

    @Test
    fun theShrinkShowsWhileALargerTextBoxIsHeldButAGrabWithoutAMoveOrACancelledDragChangesNothing() {
        val inside = openText(WORDS, 12f, 20f)
        val draft = open()
        assertTrue(editor.grabText(0, inside, 1f, 2f, 0f))
        editor.endTextDrag()
        assertTrue(editor.grabText(0, inside, 1f, 2f, 0f))
        editor.dragText(inside)
        val fit = WIDTH / widthOf(WORDS, 12f)
        assertText("held", listOf(0f, inside.y - (inside.y - TOP) * fit, 12f * fit), editor.draggedText)
        editor.cancelGesture()

        assertSame(draft, editor.typing)
        assertNull(editor.draggedText)
        assertFalse(editor.canUndo)
    }

    private fun assertCornerPulled(case: String, tool: ViewerEditTool, saved: ViewerSavedMark, by: Pair<Float, Float>, expected: List<Float>, steps: Int = 1) {
        framed(tool, saved)
        val box = checkNotNull(editor.framed).box

        assertTrue(case, editor.grabFramed(0, ViewerTextPoint(box[2], box[3]), 3f, 1f, 0f))
        assertEquals(case, ViewerFrameGrip.CORNER, editor.framedGrip)
        editor.dragFramed(ViewerTextPoint(box[2] + by.first, box[3] + by.second), WIDTH, HEIGHT)
        editor.endFramedDrag()

        assertBody(case, expected, editor.framed?.mark)
        assertEquals(case, steps, editor.undoSteps)
    }

    @Test
    fun theCornerOfALargerSignatureFormMarkOrRectangleFirstShrinksItIntoThePageAroundTheHandleAndResizesItFromThere() {
        val signature = line(0, -80f, 40f, 80f, 60f)
        val wide = WIDTH / 162f
        assertCornerPulled("signature", ViewerEditTool.SIGNATURE, signature, -25f to -5.5f * wide, listOf(0f, 61f - 22f * wide, 75f, 61f - 5.5f * wide))
        assertCornerPulled("grown signature", ViewerEditTool.SIGNATURE, signature, 50f to 50f, listOf(0f, 61f - 22f * wide, WIDTH, 61f))
        assertCornerPulled("X", ViewerEditTool.FORM_MARK, formMark(ViewerFormSymbol.X, -60f), -25f to -25f, listOf(0f, 30f, 75f, 105f))
        assertCornerPulled("rectangle", ViewerEditTool.FORM_MARK, rectangle(-80f, 80f), -25f to -3.125f, listOf(0f, 47.875f, 75f, 57.25f))
    }

    private fun stretched(saved: ViewerSavedMark, grip: ViewerFrameGrip, from: ViewerTextPoint, to: ViewerTextPoint): ViewerMark? {
        framed(ViewerEditTool.FORM_MARK, saved)
        assertTrue(editor.grabFramed(0, from, 3f, 1f, 0f))
        assertEquals(grip, editor.framedGrip)
        editor.dragFramed(to, WIDTH, HEIGHT)
        editor.endFramedDrag()
        return editor.framed?.mark
    }

    @Test
    fun theSideHandlesOfALargerRectangleFirstShrinkItIntoThePageAroundTheHandleAndThenStretchOnlyTheirOwnSide() {
        val thicker = stretched(rectangle(20f, 180f), ViewerFrameGrip.HEIGHT, ViewerTextPoint(19f, 61f), ViewerTextPoint(19f, 71f))
        assertBody("thicker", listOf(0f, 47.875f, WIDTH, 70.375f), thicker)
        val narrower = stretched(rectangle(-80f, 80f), ViewerFrameGrip.WIDTH, ViewerTextPoint(81f, 39f), ViewerTextPoint(71f, 39f))
        assertBody("narrower", listOf(0f, 39.625f, 90f, 52.125f), narrower)
        val wider = stretched(rectangle(-80f, 80f), ViewerFrameGrip.WIDTH, ViewerTextPoint(81f, 39f), ViewerTextPoint(131f, 39f))
        assertBody("wider", listOf(0f, 39.625f, WIDTH, 52.125f), wider)
    }

    @Test
    fun theCornerOfAThinRectangleShrunkBelowItsThinnestSideNeverGrowsItBeyondThePage() {
        val inside = listOf(0f, 41.125f, WIDTH, 42.375f)
        assertCornerPulled("smaller", ViewerEditTool.FORM_MARK, rectangle(-80f, 80f, 42f), -25f to -0.3f, inside)
        assertCornerPulled("larger", ViewerEditTool.FORM_MARK, rectangle(-80f, 80f, 42f), 50f to 50f, inside)
    }

    @Test
    fun aMarkSmallerThanItsSmallestSizeGrowsByItsHandleAtMostToThePageEdge() {
        assertCornerPulled("signature", ViewerEditTool.SIGNATURE, line(0, 90f, 130f, 98f, 130f), 6f to 4f, listOf(89f, 129f, WIDTH, 131.2f))
        val thin = stretched(rectangle(20f, 80f, 139.6f, 138.6f), ViewerFrameGrip.HEIGHT, ViewerTextPoint(19.5f, 139.9f), ViewerTextPoint(19.5f, 145f))
        assertBody("rectangle side", listOf(20f, 138.6f, 80f, HEIGHT), thin)
        assertTextCornerPulled("text", "Total", 3f, 92f, 5f to 5f, listOf(92f, TOP, 3f * (WIDTH - 92f) / widthOf("Total", 3f)))
    }

    @Test
    fun aMarkReachingBeyondThePageEdgeNeverGrowsByItsCornerNorShrinksBelowItsSmallestSize() {
        assertCornerPulled("signature", ViewerEditTool.SIGNATURE, line(0, 94f, 130f, 100.5f, 130f), 5f to 5f, listOf(93f, 129f, 101.5f, 131f), steps = 0)
        assertCornerPulled("square", ViewerEditTool.FORM_MARK, rectangle(98.5f, 108.5f, 70f, 60f), 5f to 5f, listOf(98.5f, 60f, 100.5f, 62f))
    }

    private fun openText(words: String, size: Float, left: Float, tapped: String = words): ViewerTextPoint {
        sheets(ViewerEditTool.TEXT, listOf(typed(words, size, left)))
        val at = middleOf(ViewerTypedPlacement.frame(ViewerMarkText.upright(tapped, 400, size, left, TOP), regular))
        editor.tapText(0, at, WIDTH, HEIGHT, 2f)
        assertNotNull(editor.typing)
        return at
    }

    private fun assertTextMoved(case: String, words: String, size: Float, left: Float, expected: List<Float>) {
        val at = openText(words, size, left)
        assertTrue(case, editor.grabText(0, at, 1f, 2f, 0f))
        editor.dragText(ViewerTextPoint(at.x + 10f, at.y + 5f))
        editor.endTextDrag()

        assertText(case, expected, open().mark)
        editor.commitTyping()
        assertEquals(case, 1, editor.undoSteps)
        editor.undo()
        assertTrue(case, editor.addedMarks(0).isEmpty())
        assertTrue(case, editor.plan().erased.isEmpty())
        assertTrue(case, document.edits.getValue(STREAM).isOriginal)
        editor.redo()
        assertText(case, expected, editor.addedMarks(0).single())
    }

    @Test
    fun aLargerTextBoxShrinksIntoThePageAroundTheGrabbedPointAtTheFirstMove() {
        val width = widthOf(WORDS, 12f)
        assertTrue(width > WIDTH + 20f && width < WIDTH + 80f)

        val fit = WIDTH / width
        val middle = TOP + ViewerMarkText.LINE_HEIGHT * 12f / 2
        val moved = listOf(0f, middle - (middle - TOP) * fit + 5f, 12f * fit)
        assertTextMoved("wider", WORDS, 12f, 20f, moved)
        assertTextMoved("beyond the left edge", WORDS, 12f, 20f - WIDTH, moved)
        val lines = ViewerMarkText.LINE_HEIGHT * 12f * 12
        val tall = HEIGHT / lines
        val column = widthOf("Total", 12f)
        assertTextMoved("taller", TALL, 12f, 20f, listOf(30f + column / 2 * (1 - tall), 0f, 12f * tall))
        assertTextMoved("wider and taller", BLOCK, 12f, 20f, listOf(0f, HEIGHT - lines * fit, 12f * fit))
    }

    @Test
    fun aTextStillWiderThanThePageAtTheSmallestSizeStopsThereWithItsLeftEdgeOnThePageEdge() {
        assertTrue(widthOf(LONG, ViewerMarkText.MIN_SIZE) > WIDTH + 20f)

        assertTextMoved("smallest", LONG, ViewerMarkText.MIN_SIZE, 20f, listOf(0f, TOP + 5f, ViewerMarkText.MIN_SIZE))
        val middle = TOP + ViewerMarkText.LINE_HEIGHT * 6f / 2
        val shrunk = middle - (middle - TOP) * ViewerMarkText.MIN_SIZE / 6f + 5f
        assertTextMoved("shrunk to the smallest", LONG, 6f, 20f, listOf(0f, shrunk, ViewerMarkText.MIN_SIZE))
    }

    @Test
    fun aTextWiderThanThePageByLessThanAHundredthOfAPointKeepsItsSizeWhenMovedButOneAFiftiethWiderShrinks() {
        val width = widthOf(WORDS, 12f)
        for ((case, over, kept) in listOf(Triple("a hair wider", 0.005f, true), Triple("a fiftieth wider", 0.02f, false))) {
            val at = openText(WORDS, 12f * (WIDTH + over) / width, 0f)
            assertTrue(case, editor.grabText(0, at, 1f, 2f, 0f))
            editor.dragText(ViewerTextPoint(at.x + 10f, at.y + 5f))
            editor.endTextDrag()

            val (left, _, right, _) = ViewerTypedPlacement.frame(checkNotNull(open().mark.text), regular)
            assertEquals(case, 0f, left, 0.001f)
            assertEquals(case, if (kept) WIDTH + over else WIDTH, right, 0.001f)
        }
    }

    @Test
    fun theMoveOfALargerSavedTextIsWrittenAndComesBackFromTheJournal() {
        val at = openText(WORDS, 12f, 20f)
        assertTrue(editor.grabText(0, at, 1f, 2f, 0f))
        editor.dragText(ViewerTextPoint(at.x + 10f, at.y + 5f))
        editor.endTextDrag()
        editor.commitTyping()

        val fit = WIDTH / widthOf(WORDS, 12f)
        val moved = listOf(0f, at.y - (at.y - TOP) * fit + 5f, 12f * fit)
        val plan = editor.plan()
        assertEquals(mapOf(STREAM to setOf("t")), plan.erased)
        assertText("written", moved, plan.added.getValue(0).single())

        val restored = editor(MemoryJournal())
        restored.attach(document)
        restored.onVisible(0..1)
        restored.resume(RESUME, (journal.read() as ViewerEditJournalRead.Found).restore)
        assertText("restored", moved, restored.addedMarks(0).single())
        assertEquals(plan.erased, restored.plan().erased)
    }

    private fun assertTextCornerPulled(case: String, words: String, size: Float, left: Float, by: Pair<Float, Float>, expected: List<Float>) {
        openText(words, size, left)
        val (_, _, right, bottom) = ViewerTypedPlacement.shown(checkNotNull(open().mark.text), regular, WIDTH, HEIGHT)

        assertTrue(case, editor.grabText(0, ViewerTextPoint(right, bottom), 1f, 2f, 0f))
        assertTrue(case, editor.grabsCorner)
        editor.dragText(ViewerTextPoint(right + by.first, bottom + by.second))
        editor.endTextDrag()

        assertText(case, expected, open().mark)
        assertEquals(case, 1, editor.undoSteps)
    }

    @Test
    fun theCornerOfALargerTextBoxFirstShrinksItIntoThePageAroundTheHandleAndResizesItFromThere() {
        val fit = WIDTH / widthOf(WORDS, 12f)
        val line = ViewerMarkText.LINE_HEIGHT * 12f
        val top = TOP + line - line * fit
        assertTextCornerPulled("smaller", WORDS, 12f, 20f - WIDTH, -25f to -0.25f * line * fit, listOf(0f, top, 9f * fit))
        assertTextCornerPulled("grown", WORDS, 12f, 20f - WIDTH, 50f to 50f, listOf(0f, top, 12f * fit))
        assertEquals(WIDTH, ViewerTypedPlacement.frame(checkNotNull(open().mark.text), regular)[2], 0.001f)
    }

    @Test
    fun typingIntoALargerTextFitsItToThePageAroundItsTopLeftCornerButNeverBelowFourPoints() {
        val longer = "$WORDS!"
        for (left in listOf(20f, 20f - WIDTH)) {
            openText(WORDS, 12f, left)
            editor.typeText(longer, longer.length)

            assertText("$left", listOf(0f, TOP, 12f * WIDTH / widthOf(longer, 12f)), open().mark)
            assertEquals("$left", WIDTH, ViewerTypedPlacement.frame(checkNotNull(open().mark.text), regular)[2], 0.001f)
        }

        openText(WORDS, 12f, 20f)
        editor.typeText(LONG, LONG.length)
        assertText("endless", listOf(0f, TOP, ViewerMarkText.MIN_SIZE), open().mark)
        assertTrue(ViewerTypedPlacement.frame(checkNotNull(open().mark.text), regular)[2] > WIDTH)
    }

    @Test
    fun aTextBelowFourPointsWiderThanThePageKeepsItsSizeWhenTypedIntoOrMadeBolderWithItsLeftEdgeOnThePageEdge() {
        val longer = "$LONG!"
        assertTrue(widthOf(LONG, 3f) > WIDTH)
        openText(LONG, 3f, 20f)
        editor.typeText(longer, longer.length)
        assertText("typed", listOf(0f, TOP, 3f), open().mark)

        val spaced = "Total" + " ".repeat(200)
        assertTrue(widthOf(spaced, 3f) > WIDTH)
        openText(spaced, 3f, 20f, "Total")
        editor.chooseWidth(ViewerMarkText.WEIGHTS.indexOf(700))
        assertText("bolder", listOf(0f, TOP, 3f), open().mark)
        assertEquals(700, checkNotNull(open().mark.text).weight)
    }

    @Test
    fun anotherLookLeavesALargerMarkWhereItIsAndAsLargeAsItIs() {
        framed(ViewerEditTool.FORM_MARK, formMark(ViewerFormSymbol.X, 20f))
        editor.chooseColor(2)
        editor.chooseFormSymbol(ViewerFormSymbol.CHECK)
        editor.chooseWidth(3)
        assertBody("X", listOf(20f, 10f, 140f, 130f), editor.framed?.mark)
        assertEquals(3, editor.undoSteps)

        framed(ViewerEditTool.FORM_MARK, rectangle(20f, 180f))
        editor.chooseColor(2)
        assertBody("rectangle", listOf(20f, 40f, 180f, 60f), editor.framed?.mark)
        assertEquals(1, editor.undoSteps)

        openText(WORDS, 12f, 20f)
        editor.chooseColor(2)
        editor.chooseWidth(ViewerMarkText.WEIGHTS.indexOf(700))
        assertText("text", listOf(20f, TOP, 12f), open().mark)
        assertEquals(700, checkNotNull(open().mark.text).weight)
        assertEquals(2, editor.undoSteps)
    }

    private class MemoryJournal : ViewerEditJournal {
        private val header = ViewerEditJournalFormat.header(IDENTITY)
        var bytes = ByteArray(0)

        override fun append(record: ViewerEditRecord) {
            if (bytes.isEmpty()) bytes = header
            bytes += ViewerEditJournalFormat.encode(record)
        }

        override fun rewrite(records: List<ViewerEditRecord>) {
            bytes = records.fold(header) { written, record -> written + ViewerEditJournalFormat.encode(record) }
        }

        override fun discard() {
            bytes = ByteArray(0)
        }

        fun read(): ViewerEditJournalRead = ViewerEditJournalFormat.read(ByteArrayInputStream(bytes)::read, IDENTITY)
    }

    private class OneLabelPages : ViewerDocument, ViewerMarkSource {
        val marks = HashMap<Int, ViewerPageMarks>()
        val edits = HashMap<Int, ViewerStreamEdit>()

        override val pageCount = 2

        override suspend fun pageMarks(page: Int, blank: Boolean): ViewerPageMarks = marks[page] ?: ViewerPageMarks.NONE

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) {
            this.edits.putAll(edits)
        }

        override suspend fun pageSizes() = ViewerPageSizes(FloatArray(pageCount) { WIDTH }, FloatArray(pageCount) { HEIGHT })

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

    private companion object {
        const val WIDTH = 100f
        const val HEIGHT = 140f
        const val SIDE = 120f
        const val FORM_TOP = 10f
        const val TOP = 50f
        const val STREAM = 7
        const val BLUE = 0x202FB0
        const val WORDS = "Total sum of the whole label"
        const val LONG = "$WORDS and then some more words to read and some more"
        const val IDENTITY = "/data/cache/sheets.pdf\n1234\n5678"
        val PAGE = floatArrayOf(0f, 0f, WIDTH, HEIGHT)
        val TALL = List(12) { "Total" }.joinToString("\n")
        val BLOCK = List(12) { WORDS }.joinToString("\n")
        val LABEL = ViewerLabel(PAGE, PAGE)
        val RESUME = ViewerResume(null, editing = true, paused = false, panel = null, rowOpen = false, question = null, deleting = null, saving = false)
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
    }
}
