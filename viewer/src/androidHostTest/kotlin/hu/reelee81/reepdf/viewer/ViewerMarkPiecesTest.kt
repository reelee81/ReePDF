package hu.reelee81.reepdf.viewer

import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerMarkPiecesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val document = LabelSheet()
    private val journal = MemoryJournal()
    private val fonts = ViewerTextFonts { weight -> File("../app/src/main/res/font/roboto_${FILES.getValue(weight)}.ttf").readBytes() }
    private val editor = editor(journal)
    private val first = ViewerLabel(floatArrayOf(10f, 10f, 90f, 90f), floatArrayOf(5f, 5f, 95f, 95f))
    private val second = ViewerLabel(floatArrayOf(130f, 10f, 190f, 90f), floatArrayOf(110f, 5f, 195f, 95f))

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun editor(target: ViewerEditJournal): ViewerEditor = ViewerEditor(scope) { }.also { created ->
        created.journal = target
        created.textFonts = fonts
    }

    private fun labeled(labels: List<ViewerLabel>, vararg saved: ViewerSavedMark) {
        document.marks[0] = ViewerPageMarks(saved.toList(), saved.map { it.stream }.distinct().toIntArray(), labels)
        editor.attach(document)
        editor.onVisible(0..0)
        editor.start()
    }

    private fun draw(page: Int, vararg points: Float) {
        editor.selectTool(ViewerEditTool.PEN)
        editor.beginStroke(page, ViewerTextPoint(points[0], points[1]), 1f, 5f)
        for (index in 2 until points.size step 2) editor.extendStroke(ViewerTextPoint(points[index], points[index + 1]))
        editor.endStroke()
    }

    private fun erase(x: Float) {
        editor.selectTool(ViewerEditTool.ERASER)
        editor.beginErase(0, ViewerTextPoint(x, 50f), 3f)
        editor.endErase()
    }

    private fun tapForm(x: Float, y: Float) = editor.tapFormMark(0, ViewerTextPoint(x, y), 200f, 100f, 2f)

    private fun clips(marks: List<ViewerMark>?): List<List<Float>> = marks.orEmpty().map { checkNotNull(it.raised?.clip).toList() }

    @Test
    fun aLineAcrossTwoLabelsShowsWholeWhileItIsDrawnAndThenOnEachLabelOnlyWhatThatLabelShows() {
        labeled(listOf(first, second))
        editor.selectTool(ViewerEditTool.PEN)
        editor.beginStroke(0, ViewerTextPoint(20f, 50f), 1f, 5f)
        editor.extendStroke(ViewerTextPoint(180f, 50f))
        assertNull(checkNotNull(editor.wet).raised)
        editor.endStroke()

        val line = editor.addedMarks(0).single()
        val pieces = editor.shownMarks(0)
        assertEquals(listOf(first.shown.toList(), second.shown.toList()), clips(pieces))
        assertEquals(1, pieces.map { it.raised?.id }.distinct().size)
        for (piece in pieces) assertSame(line.path, piece.path)
        assertEquals(pieces, editor.plan().added[0])
    }

    @Test
    fun aMarkOnlyOnTheEmptyBandBesideALabelIsKeptForItButNeitherShownNorErasable() {
        labeled(listOf(first, second))
        draw(0, 115f, 50f, 125f, 50f)

        val piece = editor.shownMarks(0).single()
        val clip = checkNotNull(piece.raised?.clip)
        assertEquals(second.shown.toList(), clip.toList())
        assertNull(ViewerMarkOrder.seenArea(piece.kind, piece.path, piece.width, clip))
        erase(120f)
        assertEquals(1, editor.addedMarks(0).size)
        assertEquals(listOf(piece), editor.plan().added[0])
    }

    @Test
    fun theEraserTakesAMarkOnlyWhereALabelShowsItAndThenTakesAllOfIt() {
        labeled(listOf(first, second))
        draw(0, 20f, 50f, 180f, 50f)

        erase(120f)
        erase(102f)
        assertEquals(1, editor.addedMarks(0).size)
        erase(150f)
        assertTrue(editor.addedMarks(0).isEmpty())
        assertTrue(editor.shownMarks(0).isEmpty())
    }

    @Test
    fun aMarkOnlyBetweenTheLabelsHasNoPieceButItsStepCanBeUndoneAndTheSaveWritesNothing() {
        labeled(listOf(first, second))
        draw(0, 102f, 30f, 103f, 70f)

        assertTrue(editor.shownMarks(0).isEmpty())
        assertEquals(1, editor.addedMarks(0).size)
        assertTrue(editor.state.hasChanges)
        assertTrue(editor.plan().isEmpty)
        assertTrue(editor.canUndo)
        editor.undo()
        assertTrue(editor.addedMarks(0).isEmpty())
    }

    @Test
    fun theInkNotTheBoxOfAMarkDecidesWhichLabelsItBelongsTo() {
        val page = ViewerSavedPage(0, ViewerPageMarks(emptyList(), IntArray(0), listOf(first, second)))
        val bent = ViewerMark(
            0, ViewerMarkKind.PEN, 0, 2f,
            ViewerMarkPath(
                byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.LINE),
                floatArrayOf(50f, 50f, 93f, 50f, 93f, 1f, 150f, 1f)
            )
        )
        val bands = ViewerMark(
            0, ViewerMarkKind.TEXT_HIGHLIGHT, 0, 0f,
            ViewerMarkPath.quads(floatArrayOf(20f, 40f, 80f, 40f, 80f, 48f, 20f, 48f, 120f, 1f, 180f, 1f, 180f, 4f, 120f, 4f))
        )

        for (mark in listOf(bent, bands)) {
            val box = ViewerSignaturePlacement.box(mark.path, mark.width)
            assertTrue(box[2] > second.own[0] && box[3] > second.own[1])
            assertEquals(listOf(first.shown.toList()), clips(page.piecesOf(mark, null)))
        }
    }

    @Test
    fun theLettersOfATextNotItsTrailingSpacesDecideItsLabelsOnceItsFontHasArrived() {
        var arrived: ViewerTextFonts? = null
        val page = ViewerSavedPage(0, ViewerPageMarks(emptyList(), IntArray(0), listOf(first, second))) { arrived }
        val text = ViewerMarkText.upright("Total     ", 400, ViewerMarkText.DEFAULT_SIZE, 75f, 50f)
        val mark = ViewerTypedPlacement.mark(0, 0, text, fonts.font(400))
        assertTrue(ViewerSignaturePlacement.box(mark.path, 0f)[2] > second.own[0])
        assertTrue(ViewerSignaturePlacement.box(checkNotNull(ViewerMarkOrder.lettersOf(text, fonts)), 0f)[2] < second.own[0])

        assertEquals(listOf(first.shown.toList(), second.shown.toList()), clips(page.piecesOf(mark, null)))
        arrived = fonts
        assertEquals(listOf(first.shown.toList()), clips(page.piecesOf(mark, null)))
    }

    @Test
    fun aMarkReachingLessThanAHundredthOfAPointIntoThePartOfALabelDoesNotBelongToIt() {
        val page = ViewerSavedPage(0, ViewerPageMarks(emptyList(), IntArray(0), listOf(first, second)))
        val verbs = byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.CLOSE)
        fun square(right: Float) = ViewerMark(0, ViewerMarkKind.BOX_SQUARE, 0, 0f, ViewerMarkPath(verbs, floatArrayOf(60f, 40f, right, 40f, right, 60f, 60f, 60f)))

        assertEquals(listOf(first.shown.toList()), clips(page.piecesOf(square(110.005f), null)))
        val reaching = square(110.02f)
        assertEquals(listOf(first.shown.toList(), second.shown.toList()), clips(page.piecesOf(reaching, null)))
        assertSame(page.piecesOf(reaching, null), page.piecesOf(reaching, null))
    }

    @Test
    fun aDraggedMarkShowsWholeAndSettlesIntoTheLabelItLandsOn() {
        labeled(listOf(first, second))
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertTrue(tapForm(50f, 50f))
        assertEquals(listOf(first.shown.toList()), clips(editor.shownMarks(0)))

        assertTrue(editor.grabFramed(0, ViewerTextPoint(50f, 50f), 3f, 1f, 0f))
        editor.dragFramed(ViewerTextPoint(150f, 50f), 200f, 100f)
        assertEquals(listOf(editor.movedFramed), editor.shownMarks(0))
        editor.endFramedDrag()
        assertEquals(listOf(second.shown.toList()), clips(editor.shownMarks(0)))
    }

    @Test
    fun aFormMarkPlacedBetweenTheLabelsCanStillBeDraggedOntoALabelWhileItsFrameShows() {
        labeled(listOf(first, second))
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertTrue(tapForm(102f, 50f))
        assertTrue(editor.shownMarks(0).isEmpty())
        assertNotNull(editor.framed)

        assertTrue(editor.grabFramed(0, ViewerTextPoint(102f, 50f), 3f, 1f, 0f))
        editor.dragFramed(ViewerTextPoint(160f, 50f), 200f, 100f)
        editor.endFramedDrag()
        assertEquals(listOf(second.shown.toList()), clips(editor.shownMarks(0)))
    }

    @Test
    fun aNewMarkShowsWholeFromTheMomentItsFrameIsGrabbedUntilItIsLetGo() {
        labeled(listOf(first, second))
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertTrue(tapForm(92f, 50f))
        val pieces = listOf(first.shown.toList())
        assertEquals(pieces, clips(editor.shownMarks(0)))

        assertTrue(editor.grabFramed(0, ViewerTextPoint(92f, 50f), 3f, 1f, 0f))
        assertEquals(listOf(editor.movedFramed), editor.shownMarks(0))
        editor.cancelGesture()
        assertEquals(pieces, clips(editor.shownMarks(0)))

        val box = checkNotNull(editor.framed).box
        assertTrue(editor.grabFramed(0, ViewerTextPoint(box[2], box[3]), 3f, 1f, 0f))
        assertEquals(listOf(editor.movedFramed), editor.shownMarks(0))
        editor.endFramedDrag()
        assertEquals(pieces, clips(editor.shownMarks(0)))
    }

    @Test
    fun aTapFindsAMarkOnlyWhereItsLabelShowsIt() {
        labeled(listOf(first, second))
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertTrue(tapForm(120f, 50f))
        assertFalse(tapForm(60f, 20f))

        assertTrue(tapForm(120f, 50f))
        assertFalse(tapForm(60f, 20f))
        assertTrue(tapForm(150f, 50f))
        assertFalse(tapForm(60f, 20f))
        assertFalse(tapForm(150f, 50f))
        assertEquals(3, editor.addedMarks(0).size)
    }

    @Test
    fun aSavedMarkRestyledInPlaceKeepsItsOwnSavedCutAndItsId() {
        val placed = ViewerFormMarks.place(ViewerFormSymbol.X, 0x202FB0, 1f, ViewerFormMarks.DEFAULT_SIZE, 0, ViewerTextPoint(36f, 50f), 200f, 100f)
        val cut = floatArrayOf(10f, 10f, 40f, 90f)
        labeled(listOf(first, second), ViewerSavedMark("s", 7, placed.kind, placed.color, placed.width, placed.path, cut))
        editor.selectTool(ViewerEditTool.FORM_MARK)
        assertFalse(tapForm(36f, 50f))

        editor.chooseColor(2)

        val piece = editor.shownMarks(0).single()
        assertEquals("s", piece.raised?.id)
        assertEquals(cut.toList(), checkNotNull(piece.raised?.clip).toList())
    }

    @Test
    fun aNewTextItsLabelCutsKeepsItsPlaceWhenItGetsBolderAndOneOutsideEveryLabelIsPulledBackOntoThePage() {
        fun width(weight: Int) = ViewerTypedLayout.lines(fonts.font(weight), "Total sum")[0].width * ViewerMarkText.DEFAULT_SIZE
        val left = 199.8f - width(400)
        assertTrue(left + width(900) > 200f && left > second.own[0])

        for ((labels, expected) in listOf(listOf(first, second) to left, listOf(first) to 200f - width(900))) {
            labeled(labels)
            editor.selectTool(ViewerEditTool.TEXT)
            editor.tapText(0, ViewerTextPoint(left, 50f), 200f, 100f, 2f)
            editor.typeText("Total sum", 9)
            editor.chooseWidth(ViewerMarkText.WEIGHTS.indexOf(900))
            editor.commitTyping()

            assertEquals(expected, checkNotNull(editor.addedMarks(0).last().text).matrix[4], 0.001f)
        }
    }

    @Test
    fun aPageWithoutLabelsShowsAndWritesEveryMarkWhole() {
        labeled(emptyList())
        draw(0, 20f, 50f, 180f, 50f)

        assertEquals(editor.addedMarks(0), editor.shownMarks(0))
        assertEquals(editor.addedMarks(0), editor.plan().added[0])
    }

    @Test
    fun aMarkShowsWholeUntilTheLabelsOfItsPageArriveAndThenOnlyOnThem() {
        val gate = CompletableDeferred<Unit>()
        document.gate = gate
        labeled(listOf(first, second))
        draw(0, 20f, 50f, 180f, 50f)
        assertEquals(editor.addedMarks(0), editor.shownMarks(0))

        gate.complete(Unit)

        assertEquals(listOf(first.shown.toList(), second.shown.toList()), clips(editor.shownMarks(0)))
    }

    @Test
    fun theSaveFirstLoadsTheLabelsOfEveryPageThatGotAMark() {
        document.marks[1] = ViewerPageMarks(emptyList(), IntArray(0), listOf(first, second))
        labeled(listOf(first))
        draw(1, 20f, 50f, 180f, 50f)
        assertEquals(editor.addedMarks(1), editor.plan().added[1])

        runBlocking { editor.awaitMarks() }

        assertEquals(listOf(first.shown.toList(), second.shown.toList()), clips(editor.plan().added[1]))
    }

    @Test
    fun aMarkRestoredFromTheJournalGetsTheSamePieces() {
        labeled(listOf(first, second))
        draw(0, 20f, 50f, 180f, 50f)
        val drawn = clips(editor.shownMarks(0))

        val next = editor(MemoryJournal())
        next.attach(document)
        next.onVisible(0..0)
        next.resume(RESUME, (journal.read() as ViewerEditJournalRead.Found).restore)

        assertEquals(drawn, clips(next.shownMarks(0)))
        assertEquals(drawn, clips(next.plan().added[0]))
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

    private class LabelSheet : ViewerDocument, ViewerMarkSource {
        val marks = HashMap<Int, ViewerPageMarks>()
        var gate: CompletableDeferred<Unit>? = null

        override val pageCount = 10

        override suspend fun pageMarks(page: Int, blank: Boolean): ViewerPageMarks {
            gate?.await()
            return marks[page] ?: ViewerPageMarks.NONE
        }

        override suspend fun editStreams(edits: Map<Int, ViewerStreamEdit>) = Unit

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

    private companion object {
        const val IDENTITY = "/data/cache/labels.pdf\n1234\n5678"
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
