package hu.reelee81.reepdf

import hu.reelee81.reepdf.AndroidViewerDocument.Companion.toPdf
import hu.reelee81.reepdf.AndroidViewerDocument.Companion.toViewer
import hu.reelee81.reepdf.pdf.PdfEditProjection
import hu.reelee81.reepdf.pdf.PdfMarkKind
import hu.reelee81.reepdf.pdf.PdfMarkText
import hu.reelee81.reepdf.pdf.PdfPageLabel
import hu.reelee81.reepdf.pdf.PdfPageMarks
import hu.reelee81.reepdf.viewer.ViewerMark
import hu.reelee81.reepdf.viewer.ViewerMarkKind
import hu.reelee81.reepdf.viewer.ViewerMarkPath
import hu.reelee81.reepdf.viewer.ViewerMarkText
import hu.reelee81.reepdf.viewer.ViewerRaisedMark
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidViewerDocumentTest {
    private val box = ViewerMarkPath(
        byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.LINE, ViewerMarkPath.CLOSE),
        floatArrayOf(40f, 60f, 120f, 60f, 120f, 74f, 40f, 74f)
    )

    @Test
    fun aTypedTextGoesToTheFileAndComesBackUnchanged() {
        val text = ViewerMarkText.upright("Árvíztűrő\ntükörfúrógép", 700, 12f, 40f, 60f)
        val mark = ViewerMark(0, ViewerMarkKind.TYPED, 0x202FB0, 0f, box, text)
        for (toPage in listOf(doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 842.0), doubleArrayOf(0.0, 0.5, 0.5, 0.0, 10.0, 20.0))) {
            val toUser = requireNotNull(PdfEditProjection.inverse(toPage))

            val written = mark.toPdf(toUser)
            val back = requireNotNull(written.transformed(toPage).text?.toViewer())

            assertEquals(PdfMarkKind.TYPED, written.kind)
            assertEquals(0x202FB0, written.color)
            assertEquals(text.text, back.text)
            assertEquals(700, back.weight)
            assertEquals(12f, back.size, 1e-4f)
            assertArrayEquals(text.matrix, back.matrix, 1e-4f)
        }
    }

    @Test
    fun theFileSizeOfATextFollowsTheScaleOfThePage() {
        val text = ViewerMarkText.upright("Half", 400, 12f, 10f, 10f)
        val written = ViewerMark(0, ViewerMarkKind.TYPED, 0, 0f, box, text).toPdf(doubleArrayOf(2.0, 0.0, 0.0, -2.0, 0.0, 800.0))

        assertEquals(24f, requireNotNull(written.text).size, 1e-4f)
    }

    @Test
    fun everyKindOfMarkHasItsPairInTheFileAndARectangleComesBackUnchanged() {
        assertEquals(PdfMarkKind.entries.map { it.name }, ViewerMarkKind.entries.map { it.name })
        for (toPage in listOf(doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 842.0), doubleArrayOf(0.0, 0.5, 0.5, 0.0, 10.0, 20.0))) {
            val toUser = requireNotNull(PdfEditProjection.inverse(toPage))

            val written = ViewerMark(0, ViewerMarkKind.BOX_SQUARE, 0x202FB0, 0f, box).toPdf(toUser)
            val back = written.transformed(toPage)

            assertEquals(PdfMarkKind.BOX_SQUARE, written.kind)
            assertEquals(0f, written.width, 0f)
            assertArrayEquals(box.verbs, back.path.verbs)
            assertArrayEquals(box.points, back.path.points, 1e-4f)
        }
    }

    @Test
    fun aRaisedMarkKeepsItsIdAndItsCutInTheFileAndEveryOtherMarkGetsANewId() {
        val toUser = doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 842.0)
        fun written(raised: ViewerRaisedMark?) = ViewerMark(0, ViewerMarkKind.PEN, 0, 2f, box, raised = raised).toPdf(toUser)

        val cut = written(ViewerRaisedMark("k3", floatArrayOf(10f, 20f, 60f, 80f)))
        assertEquals("k3", cut.id)
        assertArrayEquals(doubleArrayOf(10.0, 762.0, 60.0, 822.0), cut.clip, 1e-9)
        val whole = written(ViewerRaisedMark("k4", null))
        assertEquals("k4", whole.id)
        assertNull(whole.clip)
        val (first, second) = written(null) to written(null)
        assertEquals(4, setOf(cut.id, whole.id, first.id, second.id).size)
        assertNull(first.clip)
    }

    @Test
    fun theLabelsOfAPageReachTheEditorAsTheyAre() {
        val shown = floatArrayOf(10f, 20f, 30f, 40f)
        val own = floatArrayOf(0f, 20f, 35f, 40f)

        val marks = PdfPageMarks(doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0), emptyList(), intArrayOf(3), listOf(PdfPageLabel(shown, own))).toViewer()

        assertArrayEquals(intArrayOf(3), marks.streams)
        assertArrayEquals(shown, marks.labels.single().shown, 0f)
        assertArrayEquals(own, marks.labels.single().own, 0f)
        assertEquals(0, PdfPageMarks(doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0), emptyList(), intArrayOf(3)).toViewer().labels.size)
    }

    @Test
    fun aDrawnMarkCarriesNoTextAndAnUnusableTextStaysUneditable() {
        val pen = ViewerMark(0, ViewerMarkKind.PEN, 0, 2f, box).toPdf(doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 842.0))
        assertNull(pen.text)

        val far = PdfMarkText("Far", 400, 12f, doubleArrayOf(1.0, 0.0, 0.0, -1.0, 1e300, 10.0))
        assertNull(far.toViewer())
    }
}
