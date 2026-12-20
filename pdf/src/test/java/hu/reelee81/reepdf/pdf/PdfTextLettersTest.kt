package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import hu.reelee81.reepdf.core.WordPunctuation
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextLettersTest {
    @Test
    fun theTypedTextBoxTrimsTheSamePunctuationAsThePage() {
        for (code in 0..0xFFFF) {
            if (code in 0xD800..0xDFFF) continue
            assertEquals("U+${code.toString(16)}", PdfTextLetters.trimmed(code), WordPunctuation.trimmed(code.toChar()))
        }
    }

    @Test
    fun theCaretsSitOnTheMidlineAtTheBottomCornersOfTheLetters() {
        val letters = page { line("abc") }

        assertPoint(10f, 106f, letters.before(0))
        assertPoint(22f, 106f, letters.before(2))
        assertPoint(16f, 106f, letters.after(0))
        assertPoint(28f, 106f, letters.after(2))
    }

    @Test
    fun aSlantedLetterKeepsItsCaretsAtItsBottomCorners() {
        val letters = page {
            startLine(1f, 0f, false)
            add('f'.code, Quad(15f, 100f, 21f, 100f, 10f, 112f, 16f, 112f), SIZE, false, null)
            endLine()
        }

        assertPoint(10f, 106f, letters.before(0))
        assertPoint(16f, 106f, letters.after(0))
    }

    @Test
    fun aRightToLeftLetterStartsAtItsRightCorner() {
        val letters = page {
            startLine(1f, 0f, false)
            add(0x5D0, box(10f, 100f, 6f, 12f), SIZE, true, null)
            endLine()
        }

        assertPoint(16f, 106f, letters.before(0))
        assertPoint(10f, 106f, letters.after(0))
    }

    @Test
    fun theCaretsOfALineLieOnTheMidlineOfItsFirstLetter() {
        val letters = page {
            startLine(1f, 0f, false)
            add('k'.code, box(10f, 100f, 5f, 10f), SIZE, false, null)
            add('S'.code, box(15f, 102f, 8f, 16f), SIZE, false, null)
            add('k'.code, box(23f, 110f, 5f, 10f), SIZE, false, null)
            endLine()
        }

        assertPoint(28f, 105f, letters.after(2))
    }

    @Test
    fun aDownwardLineProjectsTheCaretsAlongItsDirection() {
        val letters = page {
            startLine(0f, 1f, false)
            add('a'.code, Quad(112f, 10f, 112f, 16f, 100f, 10f, 100f, 16f), SIZE, false, null)
            add('b'.code, Quad(112f, 16f, 112f, 22f, 100f, 16f, 100f, 22f), SIZE, false, null)
            endLine()
        }

        assertPoint(106f, 10f, letters.before(0))
        assertPoint(106f, 22f, letters.after(1))
    }

    @Test
    fun theTextReplacesControlAndInvalidCodesLikeTheMuPdfCopy() {
        val letters = page {
            startLine(1f, 0f, false)
            for ((index, code) in listOf('A'.code, 0x0D, 0x1F600, 0x110000).withIndex()) {
                add(code, box(10f + index * 6f, 100f, 6f, 12f), SIZE, false, null)
            }
            endLine()
        }

        assertEquals("A�😀�", letters.text(0, 3))
    }

    @Test
    fun aWordEndsAtASpaceAndAtTheEndOfItsLine() {
        val letters = page {
            line("Power- (kW)")
            line("maximum", top = 114f)
        }

        assertEquals("Power", letters.word(37f, 106f, TOLERANCE)?.text)
        assertEquals("kW", letters.word(61f, 106f, TOLERANCE)?.text)
        assertEquals("maximum", letters.word(12f, 120f, TOLERANCE)?.text)
    }

    @Test
    fun aGapWiderThanASpaceSeparatesASignFromTheWord() {
        val letters = page {
            startLine(1f, 0f, false)
            add(0xF8E7, box(67.3f, 104f, 6f, 6f), 6f, false, null)
            "shipping".forEachIndexed { index, char -> add(char.code, box(79.3f + index * 6f, 100f, 6f, 12f), SIZE, false, null) }
            endLine()
        }

        assertEquals(Char(0xF8E7).toString(), letters.word(70f, 107f, TOLERANCE)?.text)
        assertEquals("shipping", letters.word(82f, 106f, TOLERANCE)?.text)
    }

    @Test
    fun onlyAGapWiderThanASpaceSplitsTheLetters() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, null)
            add('b'.code, box(17.7f, 100f, 6f, 12f), SIZE, false, null)
            add('c'.code, box(25.6f, 100f, 6f, 12f), SIZE, false, null)
            endLine()
        }

        assertEquals("ab", letters.word(12f, 106f, TOLERANCE)?.text)
        assertEquals("c", letters.word(28f, 106f, TOLERANCE)?.text)
    }

    @Test
    fun rightToLeftLettersMeasureTheirGapBackwards() {
        val letters = page {
            startLine(1f, 0f, false)
            add(0x5D0, box(40f, 100f, 6f, 12f), SIZE, true, null)
            add(0x5D1, box(34f, 100f, 6f, 12f), SIZE, true, null)
            add(0x5D2, box(10f, 100f, 6f, 12f), SIZE, true, null)
            endLine()
        }

        assertEquals("\u05D0\u05D1", letters.word(42f, 106f, TOLERANCE)?.text)
        assertEquals("\u05D2", letters.word(12f, 106f, TOLERANCE)?.text)
    }

    @Test
    fun theCaretGoesBeforeOrAfterTheNearestLetterByTheHalfUnderTheFinger() {
        val letters = page { line("a bc") }

        assertPoint(10f, 106f, letters.caret(12f, 106f)!!.point)
        assertPoint(16f, 106f, letters.caret(14f, 106f)!!.point)
        assertPoint(22f, 106f, letters.caret(21f, 103f)!!.point)
        assertPoint(34f, 106f, letters.caret(33f, 110f)!!.point)
        assertPoint(34f, 106f, letters.caret(200f, 106f)!!.point)
    }

    @Test
    fun aRightToLeftLetterEndsOnItsLeftHalf() {
        val letters = page {
            startLine(1f, 0f, false)
            add(0x5D0, box(10f, 100f, 6f, 12f), SIZE, true, null)
            endLine()
        }

        assertPoint(10f, 106f, letters.caret(11f, 106f)!!.point)
        assertPoint(16f, 106f, letters.caret(15f, 106f)!!.point)
        assertEquals(listOf(1, 0), listOf(11f, 15f).map { letters.caret(it, 106f)!!.index })
    }

    @Test
    fun aPointBetweenTwoLinesGoesToTheNearerLine() {
        val letters = page {
            line("upper", top = 88f)
            line("lower", top = 102f)
        }

        assertPoint(10f, 94f, letters.caret(12f, 100.8f)!!.point)
        assertPoint(10f, 108f, letters.caret(12f, 101.2f)!!.point)
    }

    @Test
    fun aPointBetweenStaggeredCellsStaysInItsOwnColumn() {
        val letters = page {
            line("Ordinal", left = 58.8f, top = 458.3f, width = 6.27f)
            line("Register", left = 112.9f, top = 451.1f, width = 5.81f)
            line("identity", left = 111.3f, top = 465.5f, width = 6.21f)
            line("Delivery address", left = 170.9f, top = 458.3f, width = 5.59f)
        }

        assertEquals(457.1f, letters.caret(135f, 464f)!!.point.y, 0.001f)
        assertEquals(471.5f, letters.caret(135f, 464.6f)!!.point.y, 0.001f)
    }

    @Test
    fun theCaretIndexIsTheLetterOrTheOneAfterIt() {
        val letters = page { line("abc") }

        assertEquals(0, letters.caret(12f, 106f)!!.index)
        assertEquals(1, letters.caret(14f, 106f)!!.index)
        assertEquals(3, letters.caret(200f, 106f)!!.index)
    }

    @Test
    fun theCaretKnowsTheDirectionAndTheHeightOfItsLine() {
        val letters = page {
            line("abc")
            startLine(0f, -1f, false)
            add('d'.code, Quad(200f, 106f, 200f, 100f, 214f, 106f, 214f, 100f), SIZE, false, null)
            endLine()
            startLine(0.8f, 0.6f, false)
            add('e'.code, Quad(306f, 102f, 314f, 108f, 300f, 110f, 308f, 116f), SIZE, false, null)
            endLine()
            column("あい", left = 400f)
            startLine(1f, 0f, false)
            add('f'.code, box(500f, 100f, 6f, 0.6f), SIZE, false, null)
            endLine()
        }

        assertLine(1f, 0f, SIZE, letters.caret(12f, 106f))
        assertLine(0f, -1f, 14f, letters.caret(207f, 103f))
        assertLine(0.8f, 0.6f, 10f, letters.caret(307f, 109f))
        assertLine(0f, 1f, 10f, letters.caret(405f, 25f))
        assertLine(1f, 0f, 14.04f, letters.caret(503f, 100f))
    }

    @Test
    fun aLaterLineCoveringTheMidlineMovesThePointWithinItsOwnBand() {
        val letters = page {
            label()
            filler()
        }

        val caret = letters.caret(80f, 335f)!!

        assertEquals(335.1f, caret.midline.y, 0.001f)
        assertTrue("${caret.point.y} is not between the two bands", caret.point.y > 332.1f && caret.point.y < 333.2f)
        assertEquals(caret.midline.x, caret.point.x, 0f)
    }

    @Test
    fun anEarlierCoveringLineLeavesThePointOnTheMidline() {
        val letters = page {
            filler()
            label()
        }

        val caret = letters.caret(80f, 335f)!!

        assertSame(caret.midline, caret.point)
    }

    @Test
    fun aLaterLineBesideTheCaretLeavesThePointOnTheMidline() {
        val letters = page {
            label()
            filler(left = 300f)
        }

        val caret = letters.caret(80f, 335f)!!

        assertSame(caret.midline, caret.point)
    }

    @Test
    fun theMuPdfHandlesMustBelongToTheCaretLetter() {
        val letters = page { line("abc") }
        val b = box(16f, 100f, 6f, 12f)
        val handles = Quad(b.ul_x, b.ul_y, b.ur_x, b.ur_y, b.ll_x, b.ll_y, b.ll_x, b.ll_y)
        val end = Point(40f, 106f)

        assertTrue(letters.snapsTo(1, handles, Point(17f, 106f)))
        assertFalse(letters.snapsTo(0, handles, Point(17f, 106f)))
        assertFalse(letters.snapsTo(2, handles, Point(17f, 106f)))
        val last = box(22f, 100f, 6f, 12f)
        val closing = Quad(last.ul_x, last.ul_y, 0f, 0f, last.ll_x, last.ll_y, end.x, end.y)
        assertTrue(letters.snapsTo(3, closing, end))
        assertFalse(letters.snapsTo(3, Quad(last.ul_x, last.ul_y, 0f, 0f, last.ll_x, last.ll_y, 39f, end.y), end))
        assertEquals(1, letters.landing(handles, Point(17f, 106f)))
        assertEquals(3, letters.landing(closing, end))
    }

    @Test
    fun aPlaceIsLookedUpTheWayMuPdfDoesIt() {
        val letters = page {
            line("abc")
            line("light", left = 50f)
            line("ij", top = 130f)
        }

        assertLands(0, letters, 11f, 106f)
        assertLands(1, letters, 14f, 106f)
        assertLands(5, letters, 63f, 101f)
        assertLands(8, letters, 90f, 111f)
        assertLands(0, letters, 11f, 112f)
        assertLands(10, letters, 70f, 136f)
        assertLands(3, letters, 12f, 80f)
        assertLands(8, letters, 12f, 120f)
        assertLands(10, letters, 12f, 160f)
        assertLands(0, page { }, 12f, 106f)
    }

    @Test
    fun betweenTwoLinesOfTheSameRowTheNearerOneIsFound() {
        val letters = page {
            line("abc")
            line("ij", top = 130f)
            line("de", left = 50f)
        }

        assertLands(3, letters, 37f, 106f)
        assertLands(5, letters, 41f, 106f)
        assertLands(5, letters, 39f, 106f)
        assertLands(5, letters, 37f, 112f)
    }

    @Test
    fun besideALineItsOwnRowCountsBeforeTheNearerRows() {
        val letters = page { for ((text, top) in listOf("ab" to 100f, "cd" to 160f, "ef" to 130f)) line(text, top = top) }

        assertLands(2, letters, 60f, 106f)
        assertLands(4, letters, 12f, 122f)
    }

    @Test
    fun aPlaceIsLookedUpAlongTheTurnedAndTheBackwardsLineToo() {
        val upright = page { column("あいう") }
        val tilted = page {
            startLine(0.8f, 0.6f, false)
            for ((x, y) in listOf(0f to 0f, 8f to 6f)) {
                add('e'.code, Quad(106f + x, 92f + y, 114f + x, 98f + y, 100f + x, 100f + y, 108f + x, 106f + y), 10f, false, null)
            }
            endLine()
        }
        val backwards = page {
            startLine(1f, 0f, false)
            for ((index, left) in listOf(22f, 16f, 10f).withIndex()) add(0x5D0 + index, box(left, 100f, 6f, 12f), SIZE, true, null)
            endLine()
        }

        assertLands(1, upright, 105f, 31f)
        assertLands(3, upright, 98f, 31f)
        assertLands(0, upright, 112f, 31f)
        assertLands(1, tilted, 111f, 102f)
        assertLands(2, tilted, 119f, 108f)
        assertLands(0, backwards, 27f, 106f)
        assertLands(2, backwards, 17f, 106f)
        assertLands(3, backwards, 5f, 106f)
    }

    @Test
    fun ofTextPrintedTwiceTheCopyMuPdfTakesIsFound() {
        val twice = page { for (text in listOf("ab", "ab")) line(text) }
        assertLands(2, twice, 10f, 106f)
        assertLands(4, twice, 22f, 106f)

        val partly = page {
            line("band")
            line("nd", left = 22f)
        }
        assertLands(2, partly, 21.99f, 106f)
        assertLands(4, partly, 22f, 106f)
        assertLands(6, partly, 34f, 106f)
        assertLands(1, partly, 15.5f, 106f)

        val bold = page {
            startLine(1f, 0f, false)
            for (left in listOf(10f, 10f, 16f)) add('a'.code, box(left, 100f, 6f, 12f), SIZE, false, null)
            endLine()
        }
        assertLands(0, bold, 10f, 106f)
        assertLands(1, bold, 16f, 106f)
    }

    @Test
    fun whereTheHandlesSayOtherwiseTheLetterOfMuPdfCounts() {
        val letters = page { for (text in listOf("abc", "bc")) line(text) }
        val second = box(16f, 100f, 6f, 12f)

        assertEquals(4, letters.landing(handlesOf(second), Point(10f, 106f)))
        assertEquals(3, letters.landing(handlesOf(box(300f, 100f, 6f, 12f)), Point(10f, 106f)))
        assertEquals(3, letters.landing(null, Point(10f, 106f)))
    }

    @Test
    fun theLettersOfALineShareABoxUntilAWiderGap() {
        val letters = page { row(10f to 6f, 16f to 6f, 27.9f to 6f, 40f to 6f, 46f to 6f) }

        assertBoxes(letters.quads(0, 5), 10f to 33.9f, 40f to 52f)
        assertBoxes(letters.quads(1, 4), 16f to 33.9f, 40f to 46f)
        assertBoxes(letters.quads(2, 2))
        assertBoxes(letters.quads(5, 5))
        assertBoxes(page { }.quads(0, 0))
    }

    @Test
    fun aLetterStandingHigherOrTallerOpensItsOwnBox() {
        for ((top, height, joined) in listOf(Triple(101.1f, 12f, true), Triple(101.3f, 12f, false), Triple(98.7f, 12f, false), Triple(98.7f, 13.3f, false))) {
            for (left in listOf(16f, 4f)) {
                val letters = page {
                    startLine(1f, 0f, false)
                    add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, null)
                    add('b'.code, box(left, top, 6f, height), SIZE, false, null)
                    endLine()
                }

                val quads = letters.quads(0, 2)

                assertEquals("$left $top $height", if (joined) 1 else 2, quads.size)
                val second = quads.last()
                assertEquals(listOf(top, top + height), if (left > 10f) listOf(second.ur_y, second.lr_y) else listOf(second.ul_y, second.ll_y))
            }
        }
    }

    @Test
    fun theGapIsMeasuredAlongTheLineByTheSizeOfTheNextLetter() {
        for ((sizes, count) in listOf(listOf(12f, 8f) to 2, listOf(8f, 12f) to 1)) {
            val letters = page {
                startLine(1f, 0f, false)
                for ((index, size) in sizes.withIndex()) add('a'.code, box(10f + index * 10.5f, 100f, 6f, 12f), size, false, null)
                endLine()
            }
            assertEquals(count, letters.quads(0, 2).size)
        }
        val downwards = page {
            startLine(0f, 1f, false)
            for (top in listOf(10f, 19f)) add('a'.code, Quad(112f, top, 112f, top + 6f, 100f, top, 100f, top + 6f), SIZE, false, null)
            endLine()
        }
        assertEquals(1, downwards.quads(0, 2).size)
    }

    @Test
    fun lettersWrittenBackwardsShareABoxToo() {
        val letters = page { row(28f to 6f, 22f to 6f, 10.1f to 6f, 34f to 6f) }

        assertBoxes(letters.quads(0, 4), 10.1f to 40f)
    }

    @Test
    fun aBoxGoesOnOverTheEndOfALineAndLeavesOutTheLettersWithoutWidth() {
        val letters = page {
            row(10f to 6f, 16f to 0.09f)
            row(16f to 6f)
            row(22f to 0.05f, 60f to 0.09f)
        }

        assertBoxes(letters.quads(0, 5), 10f to 22f)
        assertBoxes(letters.quads(3, 5))
        val turned = page { column("あい") }
        assertEquals(1, turned.quads(0, 2).size)
    }

    @Test
    fun theThinLettersOfSmallPrintAreHighlightedToo() {
        val letters = page { row(10f to 0.9f, 10.9f to 3f, 13.9f to 0.8f, 14.7f to 3f, 17.7f to 0.2f) }

        assertBoxes(letters.quads(0, 5), 10f to 17.9f)
        assertBoxes(letters.quads(0, 1), 10f to 10.9f)
        assertBoxes(letters.quads(4, 5), 17.7f to 17.9f)
        assertRun(floatArrayOf(13.9f, 109.6f, 14.7f, 109.6f, 0f, -1f, 9.6f, 0f), letters.baselines(2, 3, 0f, 0f).runs, 0)
        val shown = letters.highlight(PdfTextAnchor(letters.before(2), 2), PdfTextAnchor(letters.after(2), 3), 0f, 0f)
        assertEquals(listOf(13.9f, 14.7f), listOf(shown.start, shown.end).map { checkNotNull(it).point.x })

        val upright = page {
            startLine(0f, 1f, false)
            add('i'.code, Quad(112f, 20f, 112f, 20.9f, 100f, 20f, 100f, 20.9f), SIZE, false, null)
            endLine()
        }
        assertEquals(1, upright.quads(0, 1).size)
    }

    @Test
    fun aLetterThatEndsBesideTheBoxIsNotDrawnIntoIt() {
        val letters = page { row(10f to 12f, 17f to 5.5f) }

        assertBoxes(letters.quads(0, 2), 10f to 22f, 17f to 22.5f)
    }

    @Test
    fun everyBoxOfAPageIsThereHoweverManyThereAre() {
        val letters = page {
            for (row in 0 until 30) {
                startLine(1f, 0f, false)
                for (column in 0 until 80) add('x'.code, box(10f + column * 5f, row * 14f, 12f, 12f), SIZE, false, Point(10f + column * 5f, row * 14f + 9f))
                endLine()
            }
        }

        val shown = letters.highlight(PdfTextAnchor(letters.before(0), 0), PdfTextAnchor(letters.after(2_399), 2_400), 0f, 0f)

        assertEquals(2_400, letters.quads(0, 2_400).size)
        assertEquals(2_400 * PdfTextHits.RECT_SIZE, shown.rectangles.size)
        assertEquals(417f to 29 * 14f + 11.76f, shown.end!!.corner.let { it.x to it.y })
        assertEquals(listOf(2_400, 0), letters.baselines(0, 2_400, 0f, 0f).run { listOf(count, estimated) })
    }

    private fun PdfTextLetters.Builder.label() {
        startLine(1f, 0f, false)
        "Handling".forEachIndexed { index, char -> add(char.code, box(77f + index * 5f, 332.1f, 5f, 6f), 6f, false, null) }
        endLine()
    }

    private fun PdfTextLetters.Builder.filler(left: Float = 75f) {
        startLine(1f, 0f, false)
        repeat(40) { add(' '.code, box(left + it * 5f, 333.2f, 5f, 10f), 10f, false, null) }
        endLine()
    }

    @Test
    fun theEndsAreTheStartOfTheFirstLineAndTheEndOfTheLast() {
        val letters = page {
            startLine(1f, 0f, false)
            endLine()
            line("first")
            line("middle", top = 120f)
            line("last", top = 140f)
            startLine(1f, 0f, false)
            endLine()
        }

        val (start, end) = letters.ends()!!

        assertPoint(10f, 106f, start)
        assertPoint(34f, 146f, end)
    }

    @Test
    fun aPageWithoutLettersHasNoEndsNoWordAndNoCaret() {
        val letters = page {
            startLine(1f, 0f, false)
            endLine()
        }

        assertEquals(0, letters.size)
        assertNull(letters.ends())
        assertNull(letters.word(10f, 10f, TOLERANCE))
        assertNull(letters.caret(10f, 10f))
    }

    @Test
    fun theLettersOfALargePageAllFitIn() {
        val letters = page {
            for (row in 0 until 100) line("x".repeat(30), top = row * 14f)
        }

        assertEquals(3_000, letters.size)
        assertPoint(190f, 1392f, letters.after(2_999))
    }

    @Test
    fun aRunLiesOnTheBaselineOfItsFirstLetterFromItsStartToItsEnd() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, Point(10f, 109f))
            add('b'.code, box(16f, 100f, 6f, 12f), SIZE, false, Point(16f, 109f))
            endLine()
        }

        val lines = letters.baselines(0, 2, 5f, 50f)

        assertEquals(0, lines.estimated)
        assertRun(floatArrayOf(5f, 59f, 17f, 59f, 0f, -1f, SIZE, 0f), lines.runs, 0)
    }

    @Test
    fun turnedAndMirroredLinesKeepTheirBaselineOnTheSideOfTheirText() {
        val letters = page {
            startLine(0f, 1f, false)
            add('a'.code, Quad(112f, 10f, 112f, 16f, 100f, 10f, 100f, 16f), SIZE, false, Point(103f, 10f))
            add('b'.code, Quad(112f, 16f, 112f, 22f, 100f, 16f, 100f, 22f), SIZE, false, Point(103f, 16f))
            endLine()
            startLine(-1f, 0f, false)
            add('c'.code, Quad(50f, 212f, 44f, 212f, 50f, 200f, 44f, 200f), 10f, false, Point(50f, 203f))
            endLine()
            startLine(1f, 0f, false)
            add('d'.code, Quad(10f, 312f, 16f, 312f, 10f, 300f, 16f, 300f), 8f, false, Point(10f, 302f))
            endLine()
        }

        val lines = letters.baselines(0, 4, 0f, 0f)

        assertEquals(0, lines.estimated)
        assertRun(floatArrayOf(103f, 10f, 103f, 22f, 1f, 0f, SIZE, 0f), lines.runs, 0)
        assertRun(floatArrayOf(50f, 203f, 44f, 203f, 0f, 1f, 10f, 0f), lines.runs, 1)
        assertRun(floatArrayOf(10f, 302f, 16f, 302f, 0f, 1f, 8f, 0f), lines.runs, 2)
    }

    @Test
    fun anUprightColumnRunsDownAlongItsMiddleAndPointsToItsRightSide() {
        val letters = page { column("あいう") }

        val lines = letters.baselines(0, 3, 0f, 0f)

        assertEquals(0, lines.estimated)
        assertRun(floatArrayOf(105f, 20f, 105f, 50f, 1f, 0f, 10f, 1f), lines.runs, 0)
    }

    @Test
    fun anUprightColumnIsOneWordWithItsCaretsDownItsMiddle() {
        val letters = page {
            column("あいう", left = 200f)
            column("えお", left = 185f)
        }

        assertEquals("あいう", letters.word(205f, 35f, TOLERANCE)?.text)
        assertEquals("えお", letters.word(190f, 22f, TOLERANCE)?.text)
        assertPoint(205f, 20f, letters.before(0))
        assertPoint(205f, 50f, letters.after(2))
        assertPoint(205f, 30f, letters.caret(207f, 33f)!!.point)
        assertPoint(205f, 40f, letters.caret(203f, 38f)!!.point)
        assertEquals(2, letters.caret(203f, 38f)!!.index)
        assertPoint(190f, 40f, letters.caret(190f, 45f)!!.point)
    }

    @Test
    fun searchBoxesInAnyOrderFindTheirOwnFirstLetter() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, Point(10f, 109f))
            endLine()
            startLine(1f, 0f, false)
            add('b'.code, box(10f, 120f, 6f, 10f), 9f, false, Point(10f, 128f))
            endLine()
        }

        val rectangles = letters.centered(arrayOf(box(10f, 120f, 6f, 10f), box(10f, 100f, 6f, 12f)), 0f, 0f)

        assertRect(floatArrayOf(10f, 120.57f, 16f, 130.57f), rectangles, 0)
        assertRect(floatArrayOf(10f, 99.76f, 16f, 111.76f), rectangles, 1)
    }

    @Test
    fun ofTwoLettersOnTheSamePlaceTheOneInTheBoxGivesItsSizeAndBaseline() {
        val letters = page {
            startLine(1f, 0f, false)
            add('I'.code, box(10f, 100f, 0.05f, 12f), 4f, false, Point(10f, 104f))
            add('I'.code, box(10f, 100f, 6f, 12f), SIZE, false, Point(10f, 109f))
            endLine()
        }

        val lines = letters.baselines(0, 2, 0f, 0f)
        val shown = letters.highlight(PdfTextAnchor(letters.before(0), 0), PdfTextAnchor(letters.after(1), 2), 0f, 0f)

        assertRun(floatArrayOf(10f, 109f, 16f, 109f, 0f, -1f, SIZE, 0f), lines.runs, 0)
        assertRect(floatArrayOf(10f, 99.76f, 16f, 111.76f), shown.rectangles, 0)
        assertEquals(listOf(1, 1), listOf(lines.count, shown.boxes.size / PdfTextHits.RECT_SIZE))
    }

    @Test
    fun aRunOfALetterWithoutABaselineIsEstimatedFromItsBox() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, null)
            endLine()
        }

        val lines = letters.baselines(0, 1, 0f, 0f)

        assertEquals(1, lines.estimated)
        assertRun(floatArrayOf(10f, 109.6f, 16f, 109.6f, 0f, -1f, 9.6f, 0f), lines.runs, 0)
        assertEquals(0, page {}.baselines(0, 0, 0f, 0f).count)
    }

    @Test
    fun aBoxMovesSoThatItsMiddleSitsOnTheMiddleOfTheLetters() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, Point(10f, 109f))
            add('b'.code, box(16f, 100f, 6f, 12f), SIZE, false, Point(16f, 109f))
            endLine()
        }

        val rectangles = letters.centered(arrayOf(box(10f, 100f, 12f, 12f)), 5f, 50f)

        assertRect(floatArrayOf(5f, 49.76f, 17f, 61.76f), rectangles, 0)
    }

    @Test
    fun aSearchBoxFindsItsLetterByItsMiddleAndATurnedLineMovesAlongItsText() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, Point(10f, 109f))
            endLine()
            startLine(0f, 1f, false)
            add('b'.code, Quad(112f, 10f, 112f, 16f, 100f, 10f, 100f, 16f), SIZE, false, Point(103f, 10f))
            endLine()
        }

        val rectangles = letters.centered(arrayOf(box(10.5f, 100f, 5f, 12f), Quad(112f, 10f, 112f, 16f, 100f, 10f, 100f, 16f)), 0f, 0f)

        assertRect(floatArrayOf(10.5f, 99.76f, 15.5f, 111.76f), rectangles, 0)
        assertRect(floatArrayOf(100.24f, 10f, 112.24f, 16f), rectangles, 1)
    }

    @Test
    fun aFlatBoxGetsAStandardHeightAroundTheMiddleOfTheLetters() {
        val letters = page {
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 0.6f), SIZE, false, Point(10f, 100.6f))
            endLine()
        }

        val rectangles = letters.centered(arrayOf(box(10f, 100f, 6f, 0.6f)), 0f, 0f)

        assertRect(floatArrayOf(10f, 90.34f, 16f, 104.38f), rectangles, 0)
    }

    @Test
    fun uprightColumnsAndLettersWithoutABaselineKeepTheirBoxes() {
        val letters = page {
            column("あいう")
            startLine(1f, 0f, false)
            add('a'.code, box(10f, 100f, 6f, 12f), SIZE, false, null)
            endLine()
        }

        val rectangles = letters.centered(
            arrayOf(Quad(110f, 20f, 110f, 50f, 100f, 20f, 100f, 50f), box(10f, 100f, 6f, 12f), box(300f, 300f, 6f, 12f)),
            0f,
            0f
        )

        assertRect(floatArrayOf(100f, 20f, 110f, 50f), rectangles, 0)
        assertRect(floatArrayOf(10f, 100f, 16f, 112f), rectangles, 1)
        assertRect(floatArrayOf(300f, 300f, 306f, 312f), rectangles, 2)
    }

    private fun PdfTextLetters.centered(quads: Array<Quad>, left: Float, top: Float): FloatArray = hits(arrayOf(quads), left, top).rectangles

    private fun PdfTextLetters.Builder.row(vararg letters: Pair<Float, Float>) {
        startLine(1f, 0f, false)
        for ((left, width) in letters) add('x'.code, box(left, 100f, width, 12f), SIZE, false, null)
        endLine()
    }

    private fun handlesOf(letter: Quad) = Quad(letter.ul_x, letter.ul_y, letter.ur_x, letter.ur_y, letter.ll_x, letter.ll_y, letter.ll_x, letter.ll_y)

    private fun assertLands(expected: Int, letters: PdfTextLetters, x: Float, y: Float) = assertEquals("$x, $y", expected, letters.landing(null, Point(x, y)))

    private fun assertBoxes(quads: Array<Quad>, vararg expected: Pair<Float, Float>) {
        assertEquals(expected.toList(), quads.map { (it.ll_x * 10f).roundToInt() / 10f to (it.lr_x * 10f).roundToInt() / 10f })
        for (quad in quads) assertEquals(listOf(quad.ll_x, quad.lr_x), listOf(quad.ul_x, quad.ur_x))
    }

    private fun assertRect(expected: FloatArray, rectangles: FloatArray, index: Int) {
        val size = PdfTextHits.RECT_SIZE
        assertEquals(expected.toList(), rectangles.copyOfRange(index * size, index * size + size).map { (it * 1000f).roundToInt() / 1000f })
    }

    private fun assertRun(expected: FloatArray, runs: FloatArray, index: Int) {
        val size = PdfTextBaselines.RUN_SIZE
        assertEquals(expected.toList(), runs.copyOfRange(index * size, index * size + size).map { (it * 1000f).roundToInt() / 1000f })
    }

    private fun assertLine(alongX: Float, alongY: Float, height: Float, caret: PdfTextCaret?) {
        assertPoint(alongX, alongY, caret!!.along)
        assertEquals(height, caret.lineHeight, 0.001f)
    }

    private fun assertPoint(x: Float, y: Float, point: Point) {
        assertEquals(x, point.x, 0.001f)
        assertEquals(y, point.y, 0.001f)
    }

    companion object {
        const val SIZE = 12f
        const val TOLERANCE = 2f

        fun box(left: Float, top: Float, width: Float, height: Float) =
            Quad(left, top, left + width, top, left, top + height, left + width, top + height)

        internal fun page(build: PdfTextLetters.Builder.() -> Unit): PdfTextLetters =
            PdfTextLetters.Builder().apply(build).build()

        internal fun PdfTextLetters.Builder.line(text: String, left: Float = 10f, top: Float = 100f, width: Float = 6f) {
            startLine(1f, 0f, false)
            text.forEachIndexed { index, char -> add(char.code, box(left + index * width, top, width, SIZE), SIZE, false, null) }
            endLine()
        }

        internal fun PdfTextLetters.Builder.column(text: String, left: Float = 100f, top: Float = 20f, size: Float = 10f) {
            startLine(0f, 1f, true)
            text.forEachIndexed { index, char ->
                val start = top + index * size
                add(char.code, Quad(left + size, start, left + size, start + size, left, start, left, start + size), size, false, Point(left, start))
            }
            endLine()
        }
    }
}
