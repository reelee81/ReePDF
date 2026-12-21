package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageMarksTest {
    private fun line(id: String, x: Float, y: Float) =
        PdfMark(id, PdfMarkKind.PEN, 0x112233, 2f, PdfMarkPath.Builder().moveTo(x, y).lineTo(x + 10f, y).build())

    @Test
    fun appendedMarksAreTurnedIntoPageSpace() {
        val toPage = doubleArrayOf(1.0, 0.0, 0.0, -1.0, -5.0, 100.0)
        val data = PdfPageEditData(
            toPage,
            emptyList(),
            listOf(PdfPageEditData.Stream(12, PdfMarkContent.write(listOf(line("a", 10f, 20f)), null))),
            emptyList()
        )

        val marks = data.read()

        val mark = marks.marks.single()
        assertEquals(12, mark.stream)
        assertEquals("a", mark.mark.id)
        assertArrayEquals(floatArrayOf(5f, 80f, 15f, 80f), mark.mark.path.points, 0.001f)
        assertArrayEquals(intArrayOf(12), marks.streams)
        assertSame(toPage, marks.toPage)
    }

    @Test
    fun aLayerMarkIsShownInEveryCellOfItsSource() {
        val inverse = PdfEditProjection.inverse(doubleArrayOf(0.5, 0.0, 0.0, 0.5, 100.0, 0.0))!!
        val layer = "q ".toByteArray() + inverse.joinToString(" ").toByteArray() + " cm\n".toByteArray() +
            PdfMarkContent.write(listOf(line("b", 150f, 50f)), null) + "Q\n".toByteArray()
        val cells = PdfPageEditData.cells(floatArrayOf(0f, 0.5f, 0f, 0f, 0.5f, 100f, 0f, 3f, 0.5f, 0f, 0f, 0.5f, 400f, 0f, 0f, 0.5f, 0f, 0f, 0.5f, 100f, 300f))
        val data = PdfPageEditData(
            PdfMatrix.IDENTITY,
            cells,
            emptyList(),
            listOf(PdfPageEditData.Stream(40, layer, sourceIndex = 0), PdfPageEditData.Stream(41, "q /Fm0 Do Q".toByteArray(), sourceIndex = 3))
        )

        val marks = data.read()

        assertEquals(3, cells.size)
        assertEquals(listOf("b", "b"), marks.marks.map { it.mark.id })
        assertEquals(listOf(40, 40), marks.marks.map { it.stream })
        assertArrayEquals(floatArrayOf(150f, 50f, 160f, 50f), marks.marks[0].mark.path.points, 0.001f)
        assertArrayEquals(floatArrayOf(150f, 350f, 160f, 350f), marks.marks[1].mark.path.points, 0.001f)
        assertEquals(2f, marks.marks[0].mark.width, 0.001f)
        assertArrayEquals(intArrayOf(40, 41), marks.streams)
    }

    @Test
    fun marksAreListedInTheOrderTheyArePaintedTheAppendedOnesAboveEveryLayer() {
        fun stream(number: Int, source: Int, vararg ids: String) =
            PdfPageEditData.Stream(number, PdfMarkContent.write(ids.map { line(it, 10f, 10f) }, null), sourceIndex = source)
        val cells = PdfPageEditData.cells(floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 100f, 0f, 2f, 1f, 0f, 0f, 1f, 200f, 0f))
        fun order(vararg layers: PdfPageEditData.Stream) =
            PdfPageEditData(PdfMatrix.IDENTITY, cells, listOf(stream(7, -1, "n", "o"), stream(8, -1, "p")), layers.toList()).read().marks.map { it.mark.id to it.stream }

        assertEquals(
            listOf("a" to 40, "b" to 40, "c" to 41, "n" to 7, "o" to 7, "p" to 8),
            order(stream(40, 0, "a", "b"), stream(41, 1, "c"))
        )
        assertEquals(
            listOf("a" to 40, "c" to 41, "d" to 41, "x" to 40, "x" to 41, "b" to 40, "e" to 41, "n" to 7, "o" to 7, "p" to 8),
            order(stream(40, 0, "a", "x", "b"), stream(41, 1, "c", "d", "x", "e"))
        )
        assertEquals(
            listOf("c" to 42, "y" to 41, "y" to 42, "x" to 40, "x" to 41, "b" to 40, "n" to 7, "o" to 7, "p" to 8),
            order(stream(40, 0, "x", "b"), stream(41, 1, "y", "x"), stream(42, 2, "c", "y"))
        )
    }

    @Test
    fun aLayerMarkCanOnlyBeHitWhereItsCellAndItsPieceShowIt() {
        val toPage = doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 500.0)
        val cell = doubleArrayOf(0.5, 0.0, 0.0, 0.5, 100.0, 0.0)
        val inverse = PdfEditProjection.inverse(cell)!!
        val piece = "q ".toByteArray() + inverse.joinToString(" ").toByteArray() + " cm\n120 0 60 500 re W n\n".toByteArray() +
            PdfMarkContent.write(listOf(line("c", 150f, 50f)), null) + "Q\n".toByteArray()
        val cells = PdfPageEditData.cells(
            floatArrayOf(0f, 0.5f, 0f, 0f, 0.5f, 100f, 0f),
            floatArrayOf(0f, 0f, 200f, 300f, 100f, 0f, 150f, 120f)
        )
        val data = PdfPageEditData(toPage, cells, emptyList(), listOf(PdfPageEditData.Stream(40, piece, sourceIndex = 0)))

        val clip = data.read().marks.single().clip!!

        assertArrayEquals(floatArrayOf(120f, 380f, 180f, 500f), clip, 0.001f)
    }

    @Test
    fun aMarkHiddenOnItsLabelStandsAtItsMiddleWithoutAnyAreaAlsoWhenOnlyAHairOfItIsLeft() {
        val toPage = doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 500.0)
        val cells = PdfPageEditData.cells(floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f), floatArrayOf(100f, 40f, 100f, 60f, 0f, 0f, 300f, 200f))
        fun clip(left: Double, width: Double, layers: Boolean = true): FloatArray? {
            val content = "q\n$left 40 $width 60 re W n\n".toByteArray() + PdfMarkContent.write(listOf(line("c", 150f, 50f)), null) + "Q\n".toByteArray()
            val stream = PdfPageEditData.Stream(40, content, sourceIndex = 0)
            val data = if (layers) PdfPageEditData(toPage, cells, emptyList(), listOf(stream)) else PdfPageEditData(toPage, cells, listOf(stream), emptyList())
            return data.read().marks.single().clip
        }
        val middle = floatArrayOf(150f, 430f, 150f, 430f)

        assertArrayEquals(middle, clip(20.0, 60.0), 0f)
        assertArrayEquals(middle, clip(199.995, 50.0), 0f)
        assertArrayEquals(floatArrayOf(199.5f, 400f, 200f, 460f), clip(199.5, 50.0), 0.001f)
        assertArrayEquals(floatArrayOf(20f, 400f, 80f, 460f), clip(20.0, 60.0, layers = false), 0.001f)
        assertArrayEquals(floatArrayOf(150f, 430f, 150f, 430f), clip(150.0, 0.0, layers = false), 0.001f)
    }

    @Test
    fun aRecordWithoutAreasLeavesTheMarkHittableEverywhere() {
        val cells = PdfPageEditData.cells(floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f), floatArrayOf(1f, 2f, 3f))
        val layer = PdfMarkContent.write(listOf(line("d", 10f, 10f)), null)
        val data = PdfPageEditData(PdfMatrix.IDENTITY, cells, emptyList(), listOf(PdfPageEditData.Stream(5, layer, sourceIndex = 0)))

        assertNull(cells.single().box)
        assertNull(data.read().marks.single().clip)
    }

    @Test
    fun aCellWithoutAVisibleAreaHidesItsMarksFromTheEraser() {
        val cells = PdfPageEditData.cells(floatArrayOf(0f, 1f, 0f, 0f, 1f, 1000f, 0f), floatArrayOf(0f, 0f, 100f, 100f, 0f, 0f, 100f, 100f))
        val layer = PdfMarkContent.write(listOf(line("e", 10f, 10f)), null)
        val data = PdfPageEditData(PdfMatrix.IDENTITY, cells, emptyList(), listOf(PdfPageEditData.Stream(5, layer, sourceIndex = 0)))

        assertTrue(data.read().marks.single().clip!!.all { it.isNaN() })
    }

    @Test
    fun everyLabelGivesWhatItShowsAndWhatItsPageKeepsInItsCellInPageSpace() {
        val toPage = doubleArrayOf(1.0, 0.0, 0.0, -1.0, 0.0, 300.0)
        val cells = PdfPageEditData.cells(
            floatArrayOf(0f, 1f, 0f, 0f, 1f, 100f, 0f, 1f, 0f, 1f, -1f, 0f, 700f, 0f),
            floatArrayOf(50f, 0f, 100f, 300f, 90f, 0f, 170f, 300f, 0f, 50f, 200f, 250f, 330f, 0f, 390f, 300f),
            floatArrayOf(0f, 0f, 200f, 300f, 50f, 0f, 100f, 300f, 0f, 0f, 200f, 300f, 0f, 50f, 200f, 250f)
        )

        val labels = PdfPageEditData(toPage, cells, emptyList(), emptyList()).read().labels

        assertEquals(2, labels.size)
        assertArrayEquals(floatArrayOf(150f, 0f, 250f, 300f), labels[0].shown, 0.001f)
        assertArrayEquals(floatArrayOf(100f, 0f, 260f, 300f), labels[0].own, 0.001f)
        assertArrayEquals(floatArrayOf(400f, 100f, 650f, 300f), labels[1].shown, 0.001f)
        assertArrayEquals(floatArrayOf(400f, 100f, 700f, 300f), labels[1].own, 0.001f)
    }

    @Test
    fun aLabelWhosePageHasNoCropRecordOnlyKeepsWhatItShowsAndNoAreasMeanNoLabels() {
        val values = floatArrayOf(0f, 1f, 0f, 0f, 1f, 100f, 0f, 1f, 1f, 0f, 0f, 1f, 1000f, 0f)
        val areas = floatArrayOf(50f, 0f, 100f, 300f, 90f, 0f, 170f, 300f, 0f, 0f, 100f, 100f, 0f, 0f, 100f, 100f)

        val label = PdfPageEditData(PdfMatrix.IDENTITY, PdfPageEditData.cells(values, areas), emptyList(), emptyList()).read().labels.single()

        assertArrayEquals(floatArrayOf(150f, 0f, 250f, 300f), label.shown, 0.001f)
        assertArrayEquals(label.shown, label.own, 0f)
        assertTrue(PdfPageEditData(PdfMatrix.IDENTITY, PdfPageEditData.cells(values), emptyList(), emptyList()).read().labels.isEmpty())
        val broken = PdfPageEditData(PdfMatrix.IDENTITY, PdfPageEditData.cells(values, areas, floatArrayOf(1f)), emptyList(), emptyList()).read().labels
        assertArrayEquals(label.shown, broken.single().own, 0f)
    }

    @Test
    fun aStreamEditKeepsBlanksOrDropsMarks() {
        val content = "q 1 0 0 1 0 0 cm\n".toByteArray() + PdfMarkContent.write(listOf(line("a", 0f, 0f), line("b", 1f, 1f)), null) + "Q".toByteArray()

        assertEquals(listOf("b"), PdfMarkContent.read(PdfStreamEdit(false, setOf("a")).applyTo(content)).map { it.mark.id })
        assertEquals(0, PdfStreamEdit(false, setOf("a", "b")).applyTo(content).size)
        assertEquals(0, PdfStreamEdit.BLANK.applyTo(content).size)
        assertArrayEquals(content, PdfStreamEdit.ORIGINAL.applyTo(content))
        assertTrue(PdfStreamEdit.ORIGINAL.isOriginal)
    }
}
