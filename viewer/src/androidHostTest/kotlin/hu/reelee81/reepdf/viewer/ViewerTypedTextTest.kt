package hu.reelee81.reepdf.viewer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.roundToInt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerTypedTextTest {
    private val fonts = ViewerTextFonts { weight -> File("../app/src/main/res/font/roboto_${FILES.getValue(weight)}.ttf").readBytes() }
    private val regular = fonts.font(400)

    @Test
    fun robotoAdvancesAreTheThousandthsThePdfWriterUses() {
        for ((weight, expected) in ITEXT_SUMS) {
            val font = fonts.font(weight)
            assertEquals("weight $weight", expected, SAMPLE.codePoints().toArray().sumOf { font.advance(it) })
            assertArrayEquals("weight $weight", ITEXT_EACH.getValue(weight), intArrayOf('i'.code, 'W'.code, 'ő'.code, '€'.code, ' '.code, 'Ж'.code).map(font::advance).toIntArray())
            assertEquals(2048, font.unitsPerEm)
            assertEquals(ViewerMarkText.ASCENT, font.ascender / font.unitsPerEm.toFloat(), 0f)
            assertEquals(ViewerMarkText.LINE_HEIGHT, (font.ascender - font.descender + font.lineGap) / font.unitsPerEm.toFloat(), 0f)
        }
        for (codePoint in intArrayOf('ő'.code, 'ű'.code, 'Ő'.code, 'Ű'.code, '–'.code, '€'.code, 'ß'.code, 'Ж'.code, 'Ω'.code)) assertTrue(regular.has(codePoint))
        for (codePoint in intArrayOf(0x4E2D, 0x05D0, 0x0627, 0x1F600, 0x2764, '\t'.code, '\n'.code)) assertFalse(regular.has(codePoint))
    }

    @Test
    fun everyLetterHasTheInkBoxOfItsFontAndASpaceHasNone() {
        fun box(weight: Int, letter: Char) = fonts.font(weight).inkBox(letter.code)?.map { (it * 2048).roundToInt() }

        assertEquals(listOf(50, 0, 1175, 1456), box(400, 'T'))
        assertEquals(listOf(140, -416, 1055, 1102), box(400, 'p'))
        assertEquals(listOf(37, 0, 1254, 1456), box(900, 'T'))
        assertEquals(listOf(161, 0, 1680, 1102), box(100, 'm'))
        assertNull(box(400, ' '))
        assertNull(regular.inkBox(0x4E2D))
    }

    private fun quadBoxes(path: ViewerMarkPath): List<List<Float>> = path.points.toList().chunked(8).map { quad ->
        val xs = quad.filterIndexed { index, _ -> index % 2 == 0 }
        val ys = quad.filterIndexed { index, _ -> index % 2 == 1 }
        listOf(xs.min(), ys.min(), xs.max(), ys.max()).map { (it * 1000).roundToInt() / 1000f }
    }

    @Test
    fun theLettersOfATextAreTheirOwnBoxesAlongItsLinesNotTheLinesThemselves() {
        val text = ViewerMarkText.upright("Tp\n m", 400, 20f, 10f, 100f)
        fun x(units: Int) = units / 2048f * 20f
        val baseline = 100f + ViewerMarkText.ASCENT * 20f
        val after = regular.advance('T'.code) / 1000f * 20f
        val space = regular.advance(' '.code) / 1000f * 20f
        val below = baseline + ViewerMarkText.LINE_HEIGHT * 20f
        val expected = listOf(
            listOf(10f + x(50), baseline - x(1456), 10f + x(1175), baseline),
            listOf(10f + after + x(140), baseline - x(1102), 10f + after + x(1055), baseline + x(416)),
            listOf(10f + space + x(139), below - x(1102), 10f + space + x(1657), below)
        ).map { box -> box.map { (it * 1000).roundToInt() / 1000f } }

        val letters = ViewerTypedPlacement.letters(text, regular)

        assertEquals(expected, quadBoxes(letters))
        assertEquals(List(3) { listOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.CLOSE) }.flatten(), letters.verbs.toList())
        assertSame(text.letters(regular), text.letters(regular))
    }

    @Test
    fun theLettersOfATurnedTextTurnWithIt() {
        val text = ViewerMarkText("T", 400, 20f, floatArrayOf(0f, 1f, -1f, 0f, 200f, 300f))
        val top = ViewerMarkText.ASCENT * 20f

        assertEquals(
            listOf(listOf(200f + top - 1456 / 2048f * 20f, 300f + 50 / 2048f * 20f, 200f + top, 300f + 1175 / 2048f * 20f).map { (it * 1000).roundToInt() / 1000f }),
            quadBoxes(ViewerTypedPlacement.letters(text, regular))
        )
    }

    @Test
    fun typedTextJoinsSplitAccentsAndLeavesOutLettersTheFontLacks() {
        assertEquals("ő A\nB", ViewerTypedLayout.accepted(regular, "ő 中😀\tA\r\nB"))
        assertEquals(6000, ViewerTypedLayout.accepted(regular, "a".repeat(6000)).length)
    }

    @Test
    fun aSoftHyphenBecomesTheHyphenRobotoDrawsForIt() {
        assertEquals("HU-1239", ViewerTypedLayout.accepted(regular, "HU\u00AD1239"))
        for (weight in ViewerMarkText.WEIGHTS) {
            val font = fonts.font(weight)
            assertTrue(font.has(SOFT_HYPHEN))
            assertEquals("weight $weight", font.advance('-'.code), font.advance(SOFT_HYPHEN))
        }
    }

    @Test
    fun aFullBoxCutsOnlyWhatIsAddedAndKeepsItsEnd() {
        val full = "a".repeat(ViewerMarkText.MAX_CHARS - 10) + "0123456789"
        val pasted = full.substring(0, 100) + "x".repeat(50) + full.substring(100)
        val almost = full.substring(3)

        val (text, caret) = ViewerTypedLayout.limited(almost, almost.substring(0, 100) + "x".repeat(50) + almost.substring(100), 150)
        assertEquals(ViewerMarkText.MAX_CHARS, text.length)
        assertTrue(text.endsWith("0123456789"))
        assertEquals("xxx", text.substring(100, 103))
        assertEquals('a', text[103])
        assertEquals(103, caret)

        val (inMiddle, middleCaret) = ViewerTypedLayout.limited(full, pasted, 150)
        assertEquals(full, inMiddle)
        assertEquals(100, middleCaret)
        val (after, afterCaret) = ViewerTypedLayout.limited(full, pasted, pasted.length)
        assertEquals(full, after)
        assertEquals(full.length, afterCaret)
        val (short, shortCaret) = ViewerTypedLayout.limited("shor", "short", 2)
        assertEquals("short", short)
        assertEquals(2, shortCaret)
    }

    @Test
    fun theCaretSpansItsWholeLineAlongTheText() {
        val upright = ViewerMarkText.upright("Fő\nút", 400, 10f, 50f, 100f)
        val line = ViewerMarkText.LINE_HEIGHT * 10f
        val x = 50f + ViewerTypedLayout.lines(regular, "Fő\nút")[1].offsets[1] * 10f

        val (top, bottom) = ViewerTypedLayout.caretLine(regular, upright, 4)
        assertEquals(x, top.x, 0.0001f)
        assertEquals(100f + line, top.y, 0.0001f)
        assertEquals(x, bottom.x, 0.0001f)
        assertEquals(100f + line * 2, bottom.y, 0.0001f)

        val turned = ViewerMarkText("Fő", 400, 10f, floatArrayOf(0f, -1f, -1f, 0f, 120f, 200f))
        val (from, to) = ViewerTypedLayout.caretLine(regular, turned, 0)
        assertEquals(120f, from.x, 0.0001f)
        assertEquals(200f, from.y, 0.0001f)
        assertEquals(120f + line, to.x, 0.0001f)
        assertEquals(200f, to.y, 0.0001f)
    }

    @Test
    fun linesAndCaretsFollowTheAdvances() {
        val lines = ViewerTypedLayout.lines(regular, "Fő\n\nút")

        assertEquals(listOf("Fő", "", "út"), lines.map { it.text })
        assertEquals(listOf(0, 3, 4), lines.map { it.start })
        val f = regular.advance('F'.code) / 1000f
        assertArrayEquals(floatArrayOf(0f, f, f + regular.advance('ő'.code) / 1000f), lines[0].offsets, 0f)
        assertEquals(0f, lines[1].width, 0f)
        val mark = ViewerMarkText.upright("Fő\n\nút", 400, 10f, 50f, 100f)
        val line = ViewerMarkText.LINE_HEIGHT * 10f
        assertEquals(1, ViewerTypedLayout.caretAt(regular, mark, ViewerTextPoint(50f + f * 10f + 0.1f, 101f)))
        assertEquals(3, ViewerTypedLayout.caretAt(regular, mark, ViewerTextPoint(80f, 100f + line * 1.5f)))
        assertEquals(6, ViewerTypedLayout.caretAt(regular, mark, ViewerTextPoint(200f, 100f + line * 9f)))
        assertEquals(4, ViewerTypedLayout.caretAt(regular, mark, ViewerTextPoint(0f, 100f + line * 2.5f)))
        val (firstRow, firstX) = ViewerTypedLayout.caret(regular, mark, 1)
        assertEquals(0, firstRow)
        assertEquals(f, firstX, 0f)
        val (emptyRow, emptyX) = ViewerTypedLayout.caret(regular, mark, 4)
        assertEquals(2, emptyRow)
        assertEquals(0f, emptyX, 0f)
    }

    @Test
    fun theLinesOfATextAreComputedOnceAndGoOnWithItsCopies() {
        val mark = ViewerTypedPlacement.mark(0, 0x202FB0, ViewerMarkText.upright("Smith\n\nJohn", 400, 10f, 40f, 60f), regular)
        val lines = mark.typed.lines(regular)
        val moved = ViewerTypedPlacement.moved(mark, regular, 15f, 25f, 300f, 400f)
        val resized = ViewerTypedPlacement.resized(mark, regular, ViewerTextPoint(200f, 300f), 300f, 400f)
        val recolored = ViewerTypedPlacement.recolored(mark, 0x000000)
        for (changed in listOf(mark, moved, resized, recolored)) assertSame(lines, changed.typed.lines(regular))
        assertTrue(resized.typed.size > mark.typed.size)

        val black = fonts.font(900)
        val bold = ViewerTypedPlacement.reweighted(mark, black, 900, 300f, 400f)
        val edited = ViewerTypedPlacement.edited(mark, regular, "Smith\n\nJane", 300f, 400f)
        assertLines(black, "Smith\n\nJohn", bold)
        assertLines(regular, "Smith\n\nJane", edited)
        assertLines(regular, "Smith\n\nJohn", mark)
    }

    private fun assertLines(font: ViewerTextFont, text: String, mark: ViewerMark) {
        val expected = ViewerTypedLayout.lines(font, text)
        val actual = mark.typed.lines(font)
        assertEquals(text, mark.typed.text)
        assertEquals(expected.map { it.start to it.text }, actual.map { it.start to it.text })
        for ((index, line) in expected.withIndex()) assertArrayEquals(line.offsets, actual[index].offsets, 0f)
    }

    @Test
    fun thePlaceNearestToALetterWithASeparateAccentIsBehindTheAccent() {
        for (weight in ViewerMarkText.WEIGHTS) {
            val font = fonts.font(weight)
            val accents = ('\u0000'..'\uFFFF').filter { it.category in ACCENTS && font.has(it.code) }
            assertTrue('\u0301' in accents)
            for (accent in accents) {
                val name = "weight $weight, accent ${accent.code}"
                val line = ViewerTypedLayout.lines(font, "x = 5\nx$accent = 5")[1]
                assertEquals(name, line.offsets[1], line.offsets[2], 0f)
                for (beside in listOf(-0.01f, 0f, 0.01f)) assertEquals(name, 8, line.caretNear(line.offsets[1] + beside))
                for (at in line.offsets.indices.filter { it != 1 }) assertEquals(name, line.start + at, line.caretNear(line.offsets[at]))
            }
        }
    }

    @Test
    fun aNewTextIsPlacedWithItsFirstLineCenteredOnTheTapAndStaysOnThePage() {
        val placed = ViewerTypedPlacement.placed(0, 0x202FB0, "Smith", 400, 12f, ViewerTextPoint(100f, 200f), regular, 300f, 400f)
        val text = placed.typed

        assertEquals(ViewerMarkKind.TYPED, placed.kind)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f, -1f, 100f, 200f - ViewerMarkText.LINE_HEIGHT * 6f), text.matrix, 0.0001f)
        val width = ViewerTypedLayout.widths(regular, text)[0] * 12f
        assertArrayEquals(floatArrayOf(100f, text.matrix[5], 100f + width, text.matrix[5] + ViewerMarkText.LINE_HEIGHT * 12f), box(placed.path), 0.001f)

        val atEdge = ViewerTypedPlacement.placed(0, 0, "John Smith", 400, 12f, ViewerTextPoint(280f, 395f), regular, 300f, 400f)
        val frame = ViewerTypedPlacement.frame(atEdge.typed, regular)
        assertEquals(300f, frame[2], 0.001f)
        assertEquals(400f, frame[3], 0.001f)
        assertEquals(12f, atEdge.typed.size, 0f)

        val wide = ViewerTypedPlacement.placed(0, 0, "A rather long line ".repeat(4), 400, 12f, ViewerTextPoint(50f, 50f), regular, 300f, 400f)
        val wideFrame = ViewerTypedPlacement.frame(wide.typed, regular)
        assertEquals(0f, wideFrame[0], 0.001f)
        assertEquals(300f, wideFrame[2], 0.01f)
        assertTrue(wide.typed.size < 12f)

        val endless = ViewerTypedPlacement.placed(0, 0, "x".repeat(5000), 400, 12f, ViewerTextPoint(50f, 50f), regular, 300f, 400f)
        assertEquals(ViewerMarkText.MIN_SIZE, endless.typed.size, 0.0001f)
        assertEquals(0f, ViewerTypedPlacement.frame(endless.typed, regular)[0], 0.001f)
    }

    @Test
    fun movingAndResizingKeepTheTextOnThePageAndAtLeastFourPointsHigh() {
        val start = ViewerTypedPlacement.placed(0, 0, "Label\nsecond line", 700, 10f, ViewerTextPoint(100f, 100f), fonts.font(700), 300f, 400f)
        val bold = fonts.font(700)
        val before = ViewerTypedPlacement.frame(start.typed, bold)

        val moved = ViewerTypedPlacement.moved(start, bold, 1000f, -1000f, 300f, 400f)
        val movedFrame = ViewerTypedPlacement.frame(moved.typed, bold)
        assertEquals(300f, movedFrame[2], 0.001f)
        assertEquals(0f, movedFrame[1], 0.001f)

        val grown = ViewerTypedPlacement.resized(start, bold, ViewerTextPoint(before[0] + (before[2] - before[0]) * 2, before[1] + (before[3] - before[1]) * 2), 300f, 400f)
        assertEquals(20f, grown.typed.size, 0.01f)
        assertArrayEquals(floatArrayOf(before[0], before[1]), ViewerTypedPlacement.frame(grown.typed, bold).copyOf(2), 0.001f)

        val shrunk = ViewerTypedPlacement.resized(start, bold, ViewerTextPoint(before[0], before[1]), 300f, 400f)
        assertEquals(ViewerMarkText.MIN_SIZE, shrunk.typed.size, 0.0001f)

        val huge = ViewerTypedPlacement.resized(start, bold, ViewerTextPoint(5000f, 5000f), 300f, 400f)
        val hugeFrame = ViewerTypedPlacement.frame(huge.typed, bold)
        assertTrue(hugeFrame[2] <= 300.01f && hugeFrame[3] <= 400.01f)
        assertTrue(hugeFrame[2] >= 299.99f || hugeFrame[3] >= 399.99f)

        val poster = ViewerTypedPlacement.placed(0, 0, "A", 400, 1000f, ViewerTextPoint(10f, 2000f), regular, 14400f, 14400f)
        val giant = ViewerTypedPlacement.resized(poster, regular, ViewerTextPoint(14400f, 14400f), 14400f, 14400f)
        assertEquals(ViewerMarkText.MAX_SIZE, giant.typed.size, 0.01f)
    }

    @Test
    fun aSmallTextGrownToTheLargestAtOnceEndsAtThePageEdgeHoweverItIsTurned() {
        for ((along, down) in listOf(1f to 0f, 0f to 1f, -1f to 0f, 0f to -1f)) for (place in 0..19) {
            val text = ViewerMarkText("i", 400, 12f, floatArrayOf(along, down, down, -along, 100f + place * 71.37f, 100f + place * 107.73f))
            val grown = ViewerTypedPlacement.resized(ViewerTypedPlacement.mark(0, 0, text, regular), regular, ViewerTextPoint(1e6f, 1e6f), 1684f, 2384f)
            val frame = ViewerTypedPlacement.frame(grown.typed, regular)
            assertEquals("turned $along, $down at $place", 0f, minOf(1684f - frame[2], 2384f - frame[3]), 0.001f)
        }
    }

    @Test
    fun aTurnedTextGrowsFromItsVisibleTopLeftCorner() {
        val turned = ViewerTypedPlacement.mark(0, 0, ViewerMarkText("Top", 400, 10f, floatArrayOf(0f, -1f, -1f, 0f, 120f, 200f)), regular)
        val frame = ViewerTypedPlacement.shown(turned.typed, regular, 300f, 400f)
        assertTrue(frame[1] < ViewerTypedPlacement.frame(turned.typed, regular)[1])

        val grown = ViewerTypedPlacement.resized(turned, regular, ViewerTextPoint(frame[0] + (frame[2] - frame[0]) * 1.5f, frame[1] + (frame[3] - frame[1]) * 1.5f), 300f, 400f)

        assertEquals(15f, grown.typed.size, 0.01f)
        val after = ViewerTypedPlacement.shown(grown.typed, regular, 300f, 400f)
        assertEquals(frame[0], after[0], 0.001f)
        assertEquals(frame[1], after[1], 0.001f)
        assertArrayEquals(floatArrayOf(0f, -1f, -1f, 0f), grown.typed.matrix.copyOf(4), 0f)
    }

    @Test
    fun editingRefitsTheTextAndRecoloringKeepsItsPlace() {
        val start = ViewerTypedPlacement.placed(1, 0, "short", 400, 12f, ViewerTextPoint(250f, 100f), regular, 300f, 400f)

        val longer = ViewerTypedPlacement.edited(start, regular, "short turned much longer", 300f, 400f)
        assertEquals("short turned much longer", longer.typed.text)
        assertEquals(300f, ViewerTypedPlacement.frame(longer.typed, regular)[2], 0.001f)

        val heavier = ViewerTypedPlacement.reweighted(start, fonts.font(900), 900, 300f, 400f)
        assertEquals(900, heavier.typed.weight)

        val red = ViewerTypedPlacement.recolored(start, 0xDD0000)
        assertEquals(0xDD0000, red.color)
        assertSame(start.path, red.path)
        assertSame(start.text, red.text)
    }

    @Test
    fun anOpenBoxIsShownWiderThanItsTextButNotPastThePage() {
        val line = ViewerMarkText.LINE_HEIGHT * 12f
        val empty = ViewerMarkText.upright("", 400, 12f, 40f, 60f)
        assertArrayEquals(floatArrayOf(40f, 60f, 40f, 60f + line), ViewerTypedPlacement.frame(empty, regular), 1e-3f)
        assertArrayEquals(floatArrayOf(40f, 60f, 70f, 60f + line), ViewerTypedPlacement.shown(empty, regular, 300f, 400f), 1e-3f)

        val long = ViewerMarkText.upright("Wide enough text", 400, 12f, 40f, 60f)
        assertArrayEquals(ViewerTypedPlacement.frame(long, regular), ViewerTypedPlacement.shown(long, regular, 300f, 400f), 0f)

        val edge = ViewerMarkText.upright("", 400, 12f, 290f, 60f)
        assertArrayEquals(floatArrayOf(290f, 60f, 300f, 60f + line), ViewerTypedPlacement.shown(edge, regular, 300f, 400f), 1e-3f)
    }

    @Test
    fun theSizeLabelShowsOneDecimalAndGrowsWithTheTextWithinItsLimits() {
        assertEquals("12,0", ViewerTypedLabel.text(12f, ","))
        assertEquals("12,3", ViewerTypedLabel.text(12.34f, ","))
        assertEquals("12.4", ViewerTypedLabel.text(12.35f, "."))
        assertEquals("12,0", ViewerTypedLabel.text(11.96f, ","))
        assertEquals("4,0", ViewerTypedLabel.text(ViewerMarkText.MIN_SIZE, ","))
        assertEquals("2000,0", ViewerTypedLabel.text(ViewerMarkText.MAX_SIZE, ","))

        assertEquals(27f, ViewerTypedLabel.fontSize(12f, 3f, 20f, 60f), 1e-4f)
        assertEquals(54f, ViewerTypedLabel.fontSize(24f, 3f, 20f, 60f), 1e-4f)
        assertEquals(20f, ViewerTypedLabel.fontSize(4f, 1.8f, 20f, 60f), 0f)
        assertEquals(60f, ViewerTypedLabel.fontSize(200f, 3f, 20f, 60f), 0f)
    }

    @Test
    fun theSizeLabelSitsAboveTheFrameUnlessThereIsNoRoom() {
        assertEquals(78f, ViewerTypedLabel.top(100f, 140f, 20f, 2f, 0f), 0f)
        assertEquals(52f, ViewerTypedLabel.top(10f, 50f, 20f, 2f, 0f), 0f)
        assertEquals(142f, ViewerTypedLabel.top(100f, 140f, 20f, 2f, 90f), 0f)
    }

    @Test
    fun typedMarksAndTheOpenTextBoxComeBackFromTheJournal() {
        val first = ViewerTypedPlacement.placed(0, 0x000000, "First\nline", 400, 12f, ViewerTextPoint(40f, 60f), regular, 300f, 400f)
        val second = ViewerTypedPlacement.edited(first, regular, "First, rewritten", 300f, 400f)
        val saved = setOf(ViewerEditSession.SavedRef(1, 9, "k7"))
        val draft = ViewerTypingDraft(ViewerTypedPlacement.edited(second, regular, "First, rewritten!", 300f, 400f), 5, 300f, 400f, setOf(second), saved, changed = true)
        val bytes = journal(
            ViewerEditRecord.Performed(ViewerEditSession.Action.Add(first), IntArray(0)),
            ViewerEditRecord.Performed(ViewerEditSession.Action.Replace(setOf(first), emptySet(), second), intArrayOf(0)),
            ViewerEditRecord.Typing(draft, intArrayOf(1))
        )

        val restore = (read(bytes) as ViewerEditJournalRead.Found).restore

        assertTrue(restore.complete)
        assertEquals(2, restore.actions.size)
        val added = (restore.actions[0] as ViewerEditSession.Action.Add).mark
        val replaced = restore.actions[1] as ViewerEditSession.Action.Replace
        assertSameTyped(first, added)
        assertSame(added, replaced.marks.single())
        assertSameTyped(second, replaced.mark)
        val open = restore.typing!!
        assertSameTyped(draft.mark, open.mark)
        assertEquals(5, open.cursor)
        assertEquals(300f, open.pageWidth, 0f)
        assertEquals(400f, open.pageHeight, 0f)
        assertTrue(open.changed)
        assertSame(replaced.mark, open.editing.single())
        assertEquals(saved, open.saved)
        assertTrue(restore.fits(2))
        assertFalse(restore.fits(1))

        val closed = (read(bytes + ViewerEditJournalFormat.encode(ViewerEditRecord.Typing(null))) as ViewerEditJournalRead.Found).restore
        assertNull(closed.typing)
        assertTrue(closed.complete)
    }

    @Test
    fun aStepOnTheOpenBoxComesBackTogetherWithTheBoxOrNotAtAll() {
        val first = ViewerTypedPlacement.placed(0, 0x000000, "Moved", 400, 12f, ViewerTextPoint(40f, 60f), regular, 300f, 400f)
        val moved = ViewerTypedPlacement.moved(first, regular, 20f, 30f, 300f, 400f)
        val opened = journal(ViewerEditRecord.Typing(ViewerTypingDraft(first, 3, 300f, 400f)))
        val after = ViewerTypingDraft(first, 3, 300f, 400f, setOf(first))
        val step = ViewerEditJournalFormat.encode(ViewerEditRecord.Performed(ViewerEditSession.Action.Add(first), IntArray(0), ViewerEditRecord.Typing(after, intArrayOf(0))))

        val stepped = (read(opened + step) as ViewerEditJournalRead.Found).restore
        assertTrue(stepped.complete)
        val added = (stepped.actions.single() as ViewerEditSession.Action.Add).mark
        assertSameTyped(first, added)
        val open = stepped.typing!!
        assertSame(added, open.editing.single())
        assertFalse(open.isNew)
        assertEquals(3, open.cursor)

        val close = ViewerEditJournalFormat.encode(
            ViewerEditRecord.Performed(ViewerEditSession.Action.Replace(setOf(first), emptySet(), moved), intArrayOf(0), ViewerEditRecord.Typing(null))
        )
        val closed = (read(opened + step + close) as ViewerEditJournalRead.Found).restore
        assertTrue(closed.complete)
        assertEquals(2, closed.actions.size)
        assertSame((closed.actions[0] as ViewerEditSession.Action.Add).mark, (closed.actions[1] as ViewerEditSession.Action.Replace).marks.single())
        assertNull(closed.typing)

        val cut = (read(opened + step.copyOf(step.size - 1)) as ViewerEditJournalRead.Found).restore
        assertFalse(cut.complete)
        assertTrue(cut.actions.isEmpty())
        assertTrue(cut.typing!!.isNew)

        val wrong = ViewerEditJournalFormat.encode(ViewerEditRecord.Performed(ViewerEditSession.Action.Add(first), IntArray(0), ViewerEditRecord.Typing(after, intArrayOf(1))))
        val refused = (read(opened + wrong) as ViewerEditJournalRead.Found).restore
        assertFalse(refused.complete)
        assertTrue(refused.actions.isEmpty())
        assertTrue(refused.typing!!.isNew)
    }

    @Test
    fun aVersionOneJournalIsStillReadAndADamagedTypedStepKeepsTheStepsBeforeIt() {
        val pen = ViewerMark(0, ViewerMarkKind.PEN, 0, 2f, ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(1f, 2f, 3f, 4f)))
        val versionOne = ViewerEditJournalFormat.header(IDENTITY).also { header ->
            header[4] = 1
            val crc = CRC32().apply { update(header, 0, header.size - 4) }.value.toInt()
            for (index in 0 until 4) header[header.size - 4 + index] = (crc ushr (24 - index * 8)).toByte()
        }
        val step = ViewerEditJournalFormat.encode(ViewerEditRecord.Performed(ViewerEditSession.Action.Add(pen), IntArray(0)))

        val old = (read(versionOne + step) as ViewerEditJournalRead.Found).restore
        assertEquals(1, old.actions.size)
        assertTrue(old.complete)

        val typed = ViewerTypedPlacement.placed(0, 0, "broken", 400, 12f, ViewerTextPoint(40f, 60f), regular, 300f, 400f)
        val record = ViewerEditJournalFormat.encode(ViewerEditRecord.Performed(ViewerEditSession.Action.Add(typed), IntArray(0)))
        val weightAt = record.size - 4 - 6 * 4 - 4 - 4
        record[weightAt + 2] = 0x07
        val crc = CRC32().apply { update(record, 0, record.size - 4) }.value.toInt()
        for (index in 0 until 4) record[record.size - 4 + index] = (crc ushr (24 - index * 8)).toByte()

        val damaged = (read(journal(ViewerEditRecord.Performed(ViewerEditSession.Action.Add(pen), IntArray(0))) + record) as ViewerEditJournalRead.Found).restore
        assertEquals(1, damaged.actions.size)
        assertFalse(damaged.complete)
    }

    @Test
    fun theOpenBoxRecordsKeepTheirVersionThreeBytes() {
        val (records, _) = openBox(3)

        assertArrayEquals(journalHeader(3), ViewerEditJournalFormat.header(IDENTITY))
        for ((record, bytes) in records) assertArrayEquals(bytes, ViewerEditJournalFormat.encode(record))
    }

    @Test
    fun versionOneTwoAndThreeJournalsComeBackWithTheirStepsAndTheOpenBox() {
        val pen = ViewerMark(0, ViewerMarkKind.PEN, 0x202FB0, 2f, ViewerMarkPath(byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE), floatArrayOf(1f, 2f, 3f, 4f)))
        val penStep = journalRecord(1) { putMark(pen, 0) }
        assertArrayEquals(penStep, ViewerEditJournalFormat.encode(ViewerEditRecord.Performed(ViewerEditSession.Action.Add(pen), IntArray(0))))

        val one = (read(journalHeader(1) + penStep) as ViewerEditJournalRead.Found).restore
        assertTrue(one.complete)
        assertEquals(1, one.position)
        assertNull(one.typing)
        val drawn = (one.actions.single() as ViewerEditSession.Action.Add).mark
        assertEquals(ViewerMarkKind.PEN, drawn.kind)
        assertEquals(0x202FB0, drawn.color)
        assertEquals(2f, drawn.width, 0f)
        assertArrayEquals(pen.path.verbs, drawn.path.verbs)
        assertArrayEquals(pen.path.points, drawn.path.points, 0f)

        for (version in 2..3) {
            val (records, marks) = openBox(version)
            val (fixed, moved) = marks
            val bytes = records.map { it.second }
            val opened = (read(journalHeader(version) + bytes[0] + bytes[1]) as ViewerEditJournalRead.Found).restore
            assertTrue(opened.complete)
            assertTrue(opened.actions.isEmpty())
            val typing = opened.typing!!
            assertSameTyped(fixed, typing.mark)
            assertEquals(6, typing.cursor)
            assertEquals(6, typing.anchor)
            assertTrue(typing.changed)
            assertTrue(typing.editing.isEmpty())
            assertEquals(setOf(ViewerEditSession.SavedRef(1, 9, "k7")), typing.saved)

            val all = (read(bytes.fold(journalHeader(version)) { joined, record -> joined + record }) as ViewerEditJournalRead.Found).restore
            assertTrue(all.complete)
            assertEquals(2, all.position)
            val first = all.actions[0] as ViewerEditSession.Action.Replace
            val second = all.actions[1] as ViewerEditSession.Action.Replace
            assertTrue(first.marks.isEmpty())
            assertEquals(setOf(ViewerEditSession.SavedRef(1, 9, "k7")), first.saved)
            assertSameTyped(fixed, first.mark)
            assertSame(first.mark, second.marks.single())
            assertTrue(second.saved.isEmpty())
            assertSameTyped(moved, second.mark)
            val open = all.typing!!
            assertSameTyped(moved, open.mark)
            assertEquals(2, open.cursor)
            assertEquals(if (version == 2) 2 else 5, open.anchor)
            assertEquals(version == 3, open.touch)
            assertEquals(300f, open.pageWidth, 0f)
            assertEquals(400f, open.pageHeight, 0f)
            assertFalse(open.changed)
            assertSame(second.mark, open.editing.single())
            assertTrue(open.saved.isEmpty())
        }
    }

    @Test
    fun aSelectionBeyondTheTextIsADamagedRecord() {
        val text = ViewerTypedPlacement.placed(0, 0, "Short", 400, 12f, ViewerTextPoint(40f, 60f), regular, 300f, 400f)
        val inside = ViewerEditRecord.Typing(ViewerTypingDraft(text, 5, 300f, 400f, anchor = 0))
        val beyond = ViewerEditRecord.Typing(ViewerTypingDraft(text, 5, 300f, 400f, anchor = 6))

        val kept = (read(journal(inside)) as ViewerEditJournalRead.Found).restore
        assertTrue(kept.complete)
        assertEquals(0, kept.typing!!.anchor)
        val refused = (read(journal(inside, beyond)) as ViewerEditJournalRead.Found).restore
        assertFalse(refused.complete)
        assertEquals(0, refused.typing!!.anchor)
    }

    @Test
    fun theSelectionIsHighlightedLineByLineAlongTheText() {
        val text = ViewerMarkText.upright("ab\ncd\nef", 400, 10f, 40f, 60f)
        val lines = ViewerTypedLayout.lines(regular, text.text)
        val line = ViewerMarkText.LINE_HEIGHT * 10f
        val b = lines[0].offsets[1] * 10f
        val ab = lines[0].offsets[2] * 10f
        val cd = lines[1].width * 10f
        val e = lines[2].offsets[1] * 10f
        val end = regular.advance(' '.code) / 1000f * 10f
        assertTrue(end > 1f)

        assertArrayEquals(
            floatArrayOf(
                40f + b, 60f, 40f + ab + end, 60f, 40f + ab + end, 60f + line, 40f + b, 60f + line,
                40f, 60f + line, 40f + cd + end, 60f + line, 40f + cd + end, 60f + 2 * line, 40f, 60f + 2 * line,
                40f, 60f + 2 * line, 40f + e, 60f + 2 * line, 40f + e, 60f + 3 * line, 40f, 60f + 3 * line
            ),
            ViewerTypedLayout.selectionQuads(regular, text, 7, 1),
            1e-4f
        )
        assertEquals(0, ViewerTypedLayout.selectionQuads(regular, text, 4, 4).size)
        assertArrayEquals(
            floatArrayOf(40f, 60f, 40f + ab, 60f, 40f + ab, 60f + line, 40f, 60f + line),
            ViewerTypedLayout.selectionQuads(regular, text, 0, 2),
            1e-4f
        )

        assertArrayEquals(
            floatArrayOf(40f + ab, 60f, 40f + ab + end, 60f, 40f + ab + end, 60f + line, 40f + ab, 60f + line),
            ViewerTypedLayout.selectionQuads(regular, text, 2, 3),
            1e-4f
        )
        assertArrayEquals(
            floatArrayOf(40f, 60f + line, 40f + end, 60f + line, 40f + end, 60f + 2 * line, 40f, 60f + 2 * line),
            ViewerTypedLayout.selectionQuads(regular, ViewerMarkText.upright("a\n\nb", 400, 10f, 40f, 60f), 2, 3),
            1e-4f
        )

        val turned = ViewerMarkText("xy", 400, 10f, floatArrayOf(0f, 1f, -1f, 0f, 100f, 100f))
        val x = ViewerTypedLayout.lines(regular, "xy")[0].offsets[1] * 10f
        assertArrayEquals(
            floatArrayOf(100f, 100f, 100f, 100f + x, 100f + line, 100f + x, 100f + line, 100f),
            ViewerTypedLayout.selectionQuads(regular, turned, 0, 1),
            1e-4f
        )
    }

    @Test
    fun thePlanNamesThePagesOfErasedSavedMarks() {
        val session = ViewerEditSession()
        session.perform(ViewerEditSession.Action.Erase(emptySet(), setOf(ViewerEditSession.SavedRef(1, 9, "a"), ViewerEditSession.SavedRef(3, 12, "b"))))

        assertEquals(setOf(1, 3), session.state.plan().erasedPages)

        session.perform(ViewerEditSession.Action.Blank(setOf(3)))
        assertEquals(setOf(1), session.state.plan().erasedPages)
    }

    private fun assertSameTyped(expected: ViewerMark, actual: ViewerMark) {
        assertEquals(expected.page, actual.page)
        assertEquals(expected.kind, actual.kind)
        assertEquals(expected.color, actual.color)
        assertArrayEquals(expected.path.points, actual.path.points, 0f)
        val want = expected.typed
        val got = actual.typed
        assertEquals(want.text, got.text)
        assertEquals(want.weight, got.weight)
        assertEquals(want.size, got.size, 0f)
        assertArrayEquals(want.matrix, got.matrix, 0f)
    }

    private val ViewerMark.typed: ViewerMarkText
        get() = requireNotNull(text)

    private fun box(path: ViewerMarkPath): FloatArray {
        val xs = path.points.filterIndexed { index, _ -> index % 2 == 0 }
        val ys = path.points.filterIndexed { index, _ -> index % 2 == 1 }
        return floatArrayOf(xs.min(), ys.min(), xs.max(), ys.max())
    }

    private fun journal(vararg records: ViewerEditRecord): ByteArray =
        records.fold(ViewerEditJournalFormat.header(IDENTITY)) { bytes, record -> bytes + ViewerEditJournalFormat.encode(record) }

    private fun read(bytes: ByteArray): ViewerEditJournalRead = ViewerEditJournalFormat.read(ByteArrayInputStream(bytes)::read, IDENTITY)

    private fun openBox(version: Int): Pair<List<Pair<ViewerEditRecord, ByteArray>>, Pair<ViewerMark, ViewerMark>> {
        val bold = fonts.font(600)
        val saved = setOf(ViewerEditSession.SavedRef(1, 9, "k7"))
        val start = ViewerTypedPlacement.mark(1, 0x35C369, ViewerMarkText.upright("Saved", 600, 10f, 40f, 60f), bold)
        val fixed = ViewerTypedPlacement.edited(start, bold, "Saved!", 300f, 400f)
        val moved = ViewerTypedPlacement.moved(fixed, bold, 20f, 30f, 300f, 400f)
        val opened = ViewerEditRecord.Typing(ViewerTypingDraft(start, 5, 300f, 400f, saved = saved))
        val typed = ViewerEditRecord.Typing(ViewerTypingDraft(fixed, 6, 300f, 400f, saved = saved, changed = true))
        val placed = ViewerEditRecord.Typing(ViewerTypingDraft(fixed, 6, 300f, 400f, setOf(fixed)), intArrayOf(0))
        val shifted = ViewerEditRecord.Typing(ViewerTypingDraft(moved, 6, 300f, 400f, setOf(moved)), intArrayOf(1))
        val chosen = ViewerEditRecord.Typing(ViewerTypingDraft(moved, 2, 300f, 400f, setOf(moved), anchor = 5, touch = true), intArrayOf(1))
        val fix = ViewerEditRecord.Performed(ViewerEditSession.Action.Replace(emptySet(), saved, fixed), IntArray(0), placed)
        val move = ViewerEditRecord.Performed(ViewerEditSession.Action.Replace(setOf(fixed), emptySet(), moved), intArrayOf(0), shifted)
        val records = listOf(
            opened to journalRecord(11) { putBox(opened, version) },
            typed to journalRecord(11) { putBox(typed, version) },
            fix to journalRecord(12) {
                writeByte(4)
                writeInt(0)
                putSaved(saved)
                putMark(fixed, 6)
                putBox(placed, version)
            },
            move to journalRecord(12) {
                writeByte(4)
                writeInt(1)
                writeInt(0)
                putSaved(emptySet())
                putMark(moved, 6)
                putBox(shifted, version)
            },
            chosen to journalRecord(11) { putBox(chosen, version) }
        )
        return records to (fixed to moved)
    }

    private fun journalHeader(version: Int): ByteArray {
        val name = IDENTITY.encodeToByteArray()
        return checked(ByteBuffer.allocate(9 + name.size).put(byteArrayOf(0x52, 0x45, 0x45, 0x4A)).put(version.toByte()).putInt(name.size).put(name).array())
    }

    private fun journalRecord(type: Int, body: DataOutputStream.() -> Unit): ByteArray {
        val content = ByteArrayOutputStream().also { DataOutputStream(it).body() }.toByteArray()
        return checked(ByteBuffer.allocate(5 + content.size).put(type.toByte()).putInt(content.size).put(content).array())
    }

    private fun checked(bytes: ByteArray): ByteArray =
        bytes + ByteBuffer.allocate(4).putInt(CRC32().apply { update(bytes) }.value.toInt()).array()

    private fun DataOutputStream.putMark(mark: ViewerMark, kindCode: Int) {
        writeInt(mark.page)
        writeByte(kindCode)
        writeInt(mark.color)
        writeFloat(mark.width)
        writeInt(mark.path.verbs.size)
        write(mark.path.verbs)
        writeInt(mark.path.points.size)
        for (value in mark.path.points) writeFloat(value)
        val text = mark.text ?: return
        putString(text.text)
        writeInt(text.weight)
        writeFloat(text.size)
        for (value in text.matrix) writeFloat(value)
    }

    private fun DataOutputStream.putBox(record: ViewerEditRecord.Typing, version: Int) {
        val draft = requireNotNull(record.draft)
        writeByte(1)
        putMark(draft.mark, 6)
        writeInt(draft.cursor)
        if (version >= 3) {
            writeInt(draft.anchor)
            writeByte(if (draft.touch) 1 else 0)
        }
        writeFloat(draft.pageWidth)
        writeFloat(draft.pageHeight)
        writeByte(if (draft.changed) 1 else 0)
        writeInt(record.refs.size)
        for (ref in record.refs) writeInt(ref)
        putSaved(draft.saved)
    }

    private fun DataOutputStream.putSaved(saved: Set<ViewerEditSession.SavedRef>) {
        writeInt(saved.size)
        for ((page, stream, id) in saved) {
            writeInt(page)
            writeInt(stream)
            putString(id)
        }
    }

    private fun DataOutputStream.putString(value: String) {
        val bytes = value.encodeToByteArray()
        writeInt(bytes.size)
        write(bytes)
    }

    @Test
    fun everyWeightIsItsOwnRobotoFileFromThinToBlack() {
        val advances = ViewerMarkText.WEIGHTS.map { fonts.font(it).advance('n'.code) }

        assertEquals(listOf(100, 200, 300, 400, 500, 600, 700, 800, 900), ViewerMarkText.WEIGHTS.toList())
        assertEquals(advances.sorted(), advances)
        assertEquals(ViewerMarkText.WEIGHTS.size, advances.toSet().size)
    }

    @Test
    fun theWeightPanelShowsEachFontsOwnFullName() {
        for (weight in ViewerMarkText.WEIGHTS) {
            val file = File("../app/src/main/res/font/roboto_${FILES.getValue(weight)}.ttf").readBytes()

            assertEquals(fullName(file), ViewerMarkText.weightName(weight))
        }
    }

    private fun fullName(font: ByteArray): String {
        val data = ByteBuffer.wrap(font)
        val tables = data.getShort(4).toInt() and 0xFFFF
        for (table in 0 until tables) {
            val entry = 12 + table * 16
            if (String(font, entry, 4, Charsets.US_ASCII) != "name") continue
            val start = data.getInt(entry + 8)
            val count = data.getShort(start + 2).toInt() and 0xFFFF
            val strings = start + (data.getShort(start + 4).toInt() and 0xFFFF)
            for (record in 0 until count) {
                val at = start + 6 + record * 12
                val platform = data.getShort(at).toInt() and 0xFFFF
                val id = data.getShort(at + 6).toInt() and 0xFFFF
                if (platform != 3 || id != 4) continue
                val length = data.getShort(at + 8).toInt() and 0xFFFF
                val offset = data.getShort(at + 10).toInt() and 0xFFFF
                return String(font, strings + offset, length, Charsets.UTF_16BE)
            }
        }
        throw AssertionError("No full name in the font")
    }

    private companion object {
        const val IDENTITY = "/data/cache/viewer.pdf\n1234\n5678"
        const val SAMPLE = "Árvíztűrő tükörfúrógép ÁRVÍZTŰRŐ 0123456789 .,;:!?-–()€ßЖΩ@"
        const val SOFT_HYPHEN = 0xAD
        val ACCENTS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.ENCLOSING_MARK)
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
        val ITEXT_SUMS = mapOf(400 to 28574, 500 to 29112, 600 to 29338, 700 to 29565, 900 to 30045)
        val ITEXT_EACH = mapOf(
            400 to intArrayOf(243, 887, 570, 562, 248, 907),
            500 to intArrayOf(254, 880, 567, 568, 248, 957),
            600 to intArrayOf(259, 877, 565, 571, 248, 978),
            700 to intArrayOf(264, 875, 564, 573, 248, 999),
            900 to intArrayOf(274, 869, 562, 579, 249, 1042)
        )
    }
}
