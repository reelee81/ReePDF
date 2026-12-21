package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.font.PdfFontFactory
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.geom.Vector
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.StampingProperties
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import com.itextpdf.kernel.pdf.canvas.parser.EventType
import com.itextpdf.kernel.pdf.canvas.parser.PdfCanvasProcessor
import com.itextpdf.kernel.pdf.canvas.parser.data.IEventData
import com.itextpdf.kernel.pdf.canvas.parser.data.PathRenderInfo
import com.itextpdf.kernel.pdf.canvas.parser.listener.IEventListener
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject
import hu.reelee81.reepdf.core.NupArea
import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.NupCellArea
import hu.reelee81.reepdf.core.NupCellLayout
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.NupGeometry
import hu.reelee81.reepdf.core.PdfCropRect
import java.io.File
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfProjectionAreaTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var dir: File
    private var saves = 0
    private val scaled = NupConfig(2, 2, 5, isLandscape = false, drawFrame = false, scaleIndividually = true, fitIndividually = false)
    private val fitted = NupConfig(2, 2, 5, isLandscape = false, drawFrame = false, scaleIndividually = true, fitIndividually = true)
    private val middle = PdfCropRect(0.25f, 0.25f, 0.75f, 0.75f)
    private val middleBox = NupArea(74.5, 105.0, 223.5, 315.0)
    private val content = Rectangle(60f, 150f, 140f, 172f)
    private val clip = Regex("""q\n((?:[-0-9.]+ ){6})cm\n((?:[-0-9.]+ ){4})re W n""")
    private val innerClip = Regex("""q\n((?:[-0-9.]+ ){4})re W n""")
    private val sideBySide = NupConfig(1, 2, 5, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false)
    private val westHalf = PdfCropRect(0.5f, 0f, 1f, 1f)
    private val wholeA6 = NupArea(0.0, 0.0, 298.0, 420.0)
    private val wholeA4 = NupArea(0.0, 0.0, 595.0, 842.0)

    @Before
    fun setUp() {
        dir = temp.newFolder()
        File(dir, "source_temp").mkdirs()
        sources(PageSize.A6, 4)
    }

    @Test
    fun aMarkOnOneLabelReachesOnlyThatLabelsSource() {
        build(scaled)
        val area = areas()[1]

        assertEquals(1, project(save(pen("p", area.left + 10, mid(area), area.right - 10, mid(area)))))

        assertEquals(listOf("p"), layerIds(1))
        for (index in listOf(0, 2, 3)) {
            assertNull("source $index got a layer", layer(index))
            assertNull("source $index got a content form", contentForm(index))
        }
    }

    @Test
    fun aNeighborsMarkStaysAwayWhenACroppedLabelGetsItsWholePageBack() {
        build(scaled, mapOf(0 to middle))
        val area = areas()[1]

        project(save(pen("p", area.left + 2, mid(area), (area.left + area.right) / 2, mid(area))))
        build(scaled)

        assertNull(layer(0))
        assertEquals(listOf("p"), layerIds(1))
        assertEquals(listOf("p"), sheetMarkIds())
    }

    @Test
    fun aMarkLeavingItsCroppedLabelReachesTheEdgeOfItsWholePageAfterTheCropIsReset() {
        build(scaled, mapOf(0 to middle))
        val area = areas()[0]

        project(save(pen("p", (area.left + area.right) / 2, mid(area), area.right + 40, mid(area))))
        build(scaled)

        assertEquals(listOf("p"), layerIds(0))
        assertArea(wholeA6, sourceClips(0).single())
        val end = PdfMarkContent.read(layer(0)!!).single().mark.path.points[2]
        assertTrue("$end", end > middleBox.right + 15 && end < 298)
    }

    @Test
    fun aMarkFromALabelAcrossACroppedNeighborReachesBothPageEdgesOnceEachPageStandsAlone() {
        sources(PageSize.A4, 2)
        build(sideBySide, mapOf(1 to westHalf), IntArray(2))
        val (first, second) = areas()
        val cutHalf = NupCellArea.mapped(NupBox(0f, 0f, 297.5f, 842f), cells()[1].matrix)!!
        val y = mid(second)
        assertTrue(cutHalf.left < first.right - 30 && second.left - cells()[1].slot!!.x > 40)

        assertEquals(2, project(save(pen("p", first.left + 30, y, second.right - 30, y))))

        for (index in 0..1) {
            assertEquals(listOf("p"), layerIds(index))
            assertArea(wholeA4, sourceClips(index).single())
        }
        val onFirst = PdfMarkContent.read(layer(0)!!).single().mark.path.points
        val onSecond = PdfMarkContent.read(layer(1)!!).single().mark.path.points
        assertTrue("${onFirst[2]}", onFirst[2] > 595)
        assertTrue("${onSecond[0]}", onSecond[0] < 0)
        build(NupConfig(1, 1, 5, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false), rotation = IntArray(2))
        val alone = sheetMarks(1).single() to sheetMarks(2).single()
        assertTrue(alone.first.mark.path.points[2] > alone.first.clip!![2] + 100)
        assertTrue(alone.second.mark.path.points[0] < alone.second.clip!![0] - 100)
    }

    @Test
    fun theEditorsPiecesOfAMarkAcrossACroppedNeighborGoWholeToBothPagesWithoutTheirOwnCut() {
        sources(PageSize.A4, 2)
        build(sideBySide, mapOf(1 to westHalf), IntArray(2))
        val (first, second) = areas()
        val y = mid(second)
        val line = pen("p", first.left + 30, y, second.right - 30, y)

        assertEquals(2, project(save(piece(line, first), piece(line, second))))

        for (index in 0..1) {
            assertEquals(listOf("p"), layerIds(index))
            assertArea(wholeA4, sourceClips(index).single())
            assertArea(wholeA4, storedClip(index))
        }
    }

    @Test
    fun aNewPieceCutOtherwiseThanItsLabelShowsKeepsItsOwnCut() {
        build(scaled, mapOf(0 to middle))
        val area = areas()[0]
        val half = NupArea(area.left, area.bottom, (area.left + area.right) / 2, area.top)

        project(save(piece(pen("p", area.left + 10, mid(area), area.right - 10, mid(area)), half)))

        assertArea(wholeA6, sourceClips(0).single())
        assertArea(NupArea(74.5, 105.0, 149.0, 315.0), storedClip(0))
    }

    @Test
    fun theEditorsPiecesSavedAndProjectedAgainAndAgainKeepTheSheetDepthAndNoCutOfTheirOwn() {
        sources(PageSize.A4, 2)
        val crops = mapOf(1 to westHalf)
        build(sideBySide, crops, IntArray(2))
        var depthAfterFirst = -1
        for (round in 0 until 6) {
            val (first, second) = areas()
            val line = pen("r$round", first.left + 30, mid(second) + round * 5, second.right - 30, mid(second) + round * 5)
            project(save(piece(line, first), piece(line, second)))
            build(sideBySide, crops, IntArray(2))
            val depth = maxDepth(nup())
            if (round == 0) depthAfterFirst = depth else assertEquals("round $round", depthAfterFirst, depth)
        }

        for (index in 0..1) {
            assertEquals(List(6) { "r$it" }, layerIds(index))
            val clips = sourceClips(index)
            assertEquals(6, clips.size)
            for (area in clips) assertArea(wholeA4, area)
            assertTrue(innerClip.findAll(String(layer(index)!!, Charsets.ISO_8859_1)).none())
        }
    }

    @Test
    fun aMarkOnlyOnTheEmptyBandOverACutPartGoesHiddenToItsPage() {
        sources(PageSize.A4, 2)
        build(sideBySide, mapOf(1 to westHalf), IntArray(2))
        val second = areas()[1]
        val x = (cells()[1].slot!!.x + second.left) / 2

        assertEquals(1, project(save(pen("p", x, mid(second) - 30, x, mid(second) + 30))))

        assertNull(layer(0))
        assertEquals(listOf("p"), layerIds(1))
        assertArea(wholeA4, sourceClips(1).single())
        val point = PdfMarkContent.read(layer(1)!!).single().mark.path.points[0]
        assertTrue("$point", point > 0 && point < 297.5)
    }

    @Test
    fun marksBetweenTheLabelsOrOnALabelOverItsNeighborsCutPartReachNoOtherPage() {
        sources(PageSize.A4, 2)
        build(sideBySide, mapOf(1 to westHalf), IntArray(2))
        val (first, second) = areas()
        val cutHalf = NupCellArea.mapped(NupBox(0f, 0f, 297.5f, 842f), cells()[1].matrix)!!
        val between = (first.right + cells()[1].slot!!.x) / 2
        val over = first.right - 20
        assertTrue(cutHalf.left < over - 10)

        assertEquals(
            1,
            project(save(pen("g", between, mid(second) - 30, between, mid(second) + 30), pen("o", over, mid(first) - 30, over, mid(first) + 30)))
        )

        assertEquals(listOf("o"), layerIds(0))
        assertNull(layer(1))
    }

    @Test
    fun everyQuarterTurnOfALabelCutOnOneSideKeepsItsWholePage() {
        val rotation = intArrayOf(1, 2, 3, 0)
        build(scaled, (0..3).associateWith { westHalf }, rotation)
        val marks = areas().mapIndexed { index, area ->
            pen("m$index", area.left + 10, mid(area), (area.left + area.right) / 2, mid(area) + 15)
        }

        assertEquals(4, project(save(*marks.toTypedArray())))

        for (index in 0..3) {
            assertEquals(listOf("m$index"), layerIds(index))
            assertArea(wholeA6, sourceClips(index).single())
        }
    }

    @Test
    fun repeatedEditsOnCroppedLabelsKeepTheSheetDepthAndEveryMarkOnItsOwnLabel() {
        val crops = (0..3).associateWith { middle }
        build(scaled, crops)
        var depthAfterFirst = -1
        for (round in 0 until 8) {
            val area = areas()[round % 4]
            project(save(pen("r$round", area.left + 10, mid(area) + round, area.right - 10, mid(area) + round)))
            build(scaled, crops)
            val depth = maxDepth(nup())
            if (round == 0) depthAfterFirst = depth else assertEquals("round $round", depthAfterFirst, depth)
        }

        for (index in 0..3) {
            assertEquals(listOf("r$index", "r${index + 4}"), layerIds(index))
            val clips = sourceClips(index)
            assertEquals(2, clips.size)
            for (area in clips) assertArea(wholeA6, area)
        }
    }

    @Test
    fun aMarkOnAnEnlargedLabelIsDrawnExactlyWhereItWasDrawnAfterTheProjection() {
        build(scaled, mapOf(0 to middle))
        val area = areas()[0]
        val drawn = doubleArrayOf(area.left + 20, mid(area), area.right - 20, mid(area) + 30)

        project(save(pen("p", drawn[0], drawn[1], drawn[2], drawn[3])))
        build(scaled, mapOf(0 to middle))

        val stroked = strokedPaths()
        assertEquals(1, stroked.size)
        for (index in drawn.indices) assertEquals("coordinate $index", drawn[index], stroked.single()[index], 0.01)
    }

    @Test
    fun aMarkAcrossTwoLabelsGivesEachLabelItsOwnPiece() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2

        assertEquals(2, project(save(pen("p", left.left + 20, y, right.right - 20, y))))

        assertEquals(listOf("p"), layerIds(0))
        assertEquals(listOf("p"), layerIds(1))
        assertNull(layer(2))
        assertNull(layer(3))
        for (index in 0..1) assertArea(NupArea(0.0, 0.0, 298.0, 420.0), sourceClips(index).single())
    }

    @Test
    fun aPieceWrittenAgainCutToItsLabelComesBackOnlyThereHoweverFarItsWholePathReaches() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2
        project(save(pen("p", left.left + 20, y, right.right - 20, y)))
        build(scaled)
        val before = sheetMarks()
        val depth = maxDepth(nup())
        assertEquals(listOf("p", "p"), before.map { it.mark.id })

        val layers = listOf(layer(0), layer(1))
        repeat(3) {
            val piece = sheetMarks().first()
            assertEquals(1, change(listOf(again(piece)), piece))
            build(scaled)
        }

        for (index in 0..1) assertArrayEquals(layers[index], layer(index))
        assertEquals(listOf("p"), layerIds(0))
        assertEquals(listOf("p"), layerIds(1))
        assertEquals(depth, maxDepth(nup()))
        for ((was, now) in before.zip(sheetMarks())) {
            assertArrayEquals(was.mark.path.points, now.mark.path.points, 0.01f)
            assertArrayEquals(was.clip, now.clip, 0.01f)
        }
    }

    @Test
    fun aPieceWrittenAgainLeavesNoTraceOnTheNextLabelWhoseBorderItsRoundedCutCrosses() {
        build(NupConfig(1, 1, 0, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false))
        project(write(PdfMarkSave.Plan(added = mapOf(1 to listOf(pen("p", 100.0, 421.0, 300.0, 421.0))))))
        build(NupConfig(3, 3, 0, isLandscape = false, drawFrame = false, scaleIndividually = true, fitIndividually = false))
        val own = layer(1)
        val piece = sheetMarks().single()
        val edited = changed(listOf(again(piece)), piece)
        val cut = PdfDocument(PdfReader(edited)).use { pdf ->
            val page = pdf.getPage(1)
            checkNotNull(PdfMarkContent.read(page.getContentStream(page.contentStreamCount - 1).bytes).single().clip)
        }
        assertTrue("${cut[0]}", cut[0] < areas()[0].right)

        assertEquals(1, project(edited))

        assertNull(layer(0))
        assertNull(contentForm(0))
        assertArrayEquals(own, layer(1))
    }

    @Test
    fun aMarkWrittenAgainIsNotLostWhenItsLabelNoLongerHasTheOriginal() {
        build(scaled)
        val area = areas()[0]
        project(save(pen("t", area.left + 5, mid(area), area.right + 40, mid(area))))
        build(scaled)
        val line = sheetMarks().first()
        val edited = changed(listOf(again(line)), line)
        project(saveStreams(mapOf(line.stream to PdfStreamEdit(false, setOf("t")))))
        assertNull(layer(0))

        assertEquals(1, project(edited))

        assertEquals(listOf("t"), layerIds(0))
        build(scaled)
        val back = sheetMarks().first()
        assertArrayEquals(line.mark.path.points, back.mark.path.points, 0.01f)
        assertArrayEquals(line.clip, back.clip, 0.01f)
    }

    @Test
    fun anUntouchedMarkKeepsThePartACropHidesWhenAMarkUnderItChanges() {
        build(scaled)
        val area = areas()[0]
        val y = mid(area)
        project(save(square("a", area.left + 90, y - 20, area.right - 90, y + 20), pen("t", area.left + 5, y, area.right - 5, y)))
        build(scaled)
        val drawn = sheetMarks().last()
        val own = segment(0, "t")
        build(scaled, mapOf(0 to middle))
        val (square, line) = sheetMarks()
        assertTrue(line.mark.path.points[0] < line.clip!![0] - 50 && line.mark.path.points[2] > line.clip[2] + 50)

        assertEquals(1, change(listOf(recolored("b", square)), square, line, written = listOf(line)))

        assertEquals(listOf("b", "t"), layerIds(0))
        assertEquals(own, segment(0, "t"))
        build(scaled)
        val (under, over) = sheetMarks()
        assertArrayEquals(drawn.clip, over.clip, 0.001f)
        assertArrayEquals(drawn.mark.path.points, over.mark.path.points, 0f)
        assertArrayEquals(drawn.clip, under.clip, 0.001f)
    }

    @Test
    fun changedMarksTakeTheirPlacesAmongTheUntouchedOnesOfTheirLabelAndErasedOnesAreGone() {
        build(scaled)
        val area = areas()[0]
        val y = mid(area)
        val (left, right) = area.left + 90 to area.right - 90
        project(
            save(
                square("a", left, y - 20, right, y + 20), pen("h", area.left + 2, area.bottom + 5, area.left + 30, area.bottom + 5), pen("t", left + 5, y, right - 5, y),
                pen("e", left + 5, y + 9, right - 5, y + 9), pen("u", left + 5, y + 30, right - 5, y + 30)
            )
        )
        val own = listOf("h", "t", "u").associateWith { segment(0, it) }
        build(scaled, mapOf(0 to middle))
        val (square, hidden, line, erased, upper) = sheetMarks()
        assertTrue(hidden.mark.path.points[2] < hidden.clip!![0] - 5)

        assertEquals(1, change(listOf(recolored("b", square)), square, line, erased, upper, written = listOf(line, upper)))
        assertEquals(listOf("h", "b", "t", "u"), layerIds(0))
        for ((id, content) in own) assertEquals(id, content, segment(0, id))

        build(scaled, mapOf(0 to middle))
        val (_, again, kept, last) = sheetMarks()
        val next = areas()[1]
        val added = listOf(recolored("c", again), again(kept), recolored("v", last), pen("n", left, y, right, y), pen("m", next.left + 9, y, next.right - 9, y))
        assertEquals(2, change(added, again, kept, last))
        assertEquals(listOf("h", "c", "t", "v", "n"), layerIds(0))
        assertEquals(listOf("m"), layerIds(1))
        for (id in listOf("h", "t")) assertEquals(id, own[id], segment(0, id))
        build(scaled)
        assertEquals(listOf("h", "c", "t", "v", "n", "m"), sheetMarkIds())
    }

    @Test
    fun aRestyledMarkKeepsItsPlaceAndThePartACropHides() {
        build(scaled)
        val area = areas()[0]
        val y = mid(area)
        val lines = listOf("a", "t", "u").mapIndexed { index, id -> pen(id, area.left + 5, y + index * 4, area.right - 5, y + index * 4) }
        project(save(*lines.toTypedArray()))
        build(scaled)
        val drawn = sheetMarks()[1]
        val own = listOf("a", "u").associateWith { segment(0, it) }
        val looks = listOf(0x202FB0 to 1, 0x202FB0 to 2, 0x202FB0 to 1).map { (color, times) -> { piece: PdfPageMark -> restyled(piece, color, times) } }
        for ((round, look) in looks.withIndex()) {
            build(scaled, mapOf(0 to middle))
            val (_, line, upper) = sheetMarks()
            val last = segment(0, "t")
            assertEquals(1, change(listOf(look(line), again(upper)), line, upper))
            assertEquals(listOf("a", "t", "u"), layerIds(0))
            for ((id, content) in own) assertEquals(id, content, segment(0, id))
            assertEquals("round $round", round == 2, segment(0, "t") == last)
        }
        build(scaled, mapOf(0 to middle))
        sheetMarks()[1].let { line -> change(listOf(restyled(line, kind = PdfMarkKind.SIGNATURE)), line) }
        build(scaled)
        val back = sheetMarks()[1]
        assertEquals(listOf(PdfMarkKind.SIGNATURE, 0x202FB0), listOf(back.mark.kind, back.mark.color))
        assertArrayEquals(drawn.clip, back.clip, 0.001f)
        assertArrayEquals(drawn.mark.path.points, back.mark.path.points, 0.01f)
        assertEquals(drawn.mark.width * 2, back.mark.width, 0.01f)
    }

    @Test
    fun aRestyledMarkAcrossTwoLabelsChangesOnBothInItsOwnSizeAlsoWhereACropHidesIt() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2
        project(save(pen("h", left.right - 40, y, right.right - 20, y + 2)))
        build(scaled)
        val drawn = sheetMarks()
        build(scaled, mapOf(0 to middle))
        val (hidden, seen) = sheetMarks()
        assertTrue(hidden.mark.path.points[0] > hidden.clip!![2] + 5)

        val fresh = pen("n", left.left + 20, y, left.left + 60, y)
        assertEquals(2, change(listOf(restyled(hidden, 0x202FB0, 2), fresh, restyled(seen, 0x202FB0, 2)), hidden, seen))

        build(scaled)
        for ((before, after) in drawn.zip(sheetMarks().filter { it.mark.id == "h" })) {
            assertEquals(0x202FB0, after.mark.color)
            assertArrayEquals(before.clip, after.clip, 0.001f)
            assertArrayEquals(before.mark.path.points, after.mark.path.points, 0.01f)
            assertEquals(before.mark.width * 2, after.mark.width, 0.01f)
        }
        assertEquals(listOf("h", "n"), layerIds(0))
        assertEquals(listOf("h"), layerIds(1))
    }

    @Test
    fun aRestyledMarkTakesItsNewLookAlsoOnALabelWhoseOtherCropHidesAllOfIt() {
        val west = PdfCropRect(0f, 0f, 0.4f, 1f)
        for (other in listOf(PdfCropRect(0.6f, 0f, 1f, 1f), PdfCropRect(0.4f, 0f, 0.8f, 1f))) {
            setUp()
            build(scaled, mapOf(1 to west))
            withoutCrops()
            val (left, right) = areas().let { it[0] to it[1] }
            val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2
            project(save(pen("h", left.left + 60, y, right.right - 20, y), pen("t", right.left + 5, y + 30, right.right - 5, y + 30)))
            val own = listOf("h", "t").associateWith { segment(1, it) }
            build(scaled, mapOf(1 to other))
            val hidden = sheetMarks().filter { it.clip!![0] == it.clip[2] }
            assertEquals(listOf("h", "t"), hidden.map { it.mark.id })
            val seen = sheetMarks().single { it.clip!![0] < it.clip[2] }

            change(sheetMarks().map(::again), *sheetMarks().toTypedArray())
            for ((id, content) in own) assertEquals(id, content, segment(1, id))
            assertEquals(2, change((listOf(seen) + hidden[0]).map { restyled(it, 0x202FB0, 2) }, seen, hidden[0]))

            for (index in 0..1) assertEquals(0x202FB0, PdfMarkContent.read(layer(index)!!).first().mark.color)
            assertEquals(listOf("h", "t"), layerIds(1))
            assertEquals(own["t"], segment(1, "t"))
            build(scaled, mapOf(1 to west))
            val back = sheetMarks().filter { it.mark.id == "h" }
            assertArrayEquals(floatArrayOf(6f, 6f), back.map { it.mark.width }.toFloatArray(), 0.01f)
            assertArrayEquals(floatArrayOf(right.left.toFloat(), right.right.toFloat()), floatArrayOf(back[1].clip!![0], back[1].clip!![2]), 0.01f)
        }
    }

    @Test
    fun changingTheLowestMarkAgainAndAgainNeitherGrowsNorDeepensItsLabel() {
        build(scaled)
        val area = areas()[0]
        val y = mid(area)
        project(save(square("s0", area.left + 60, y - 20, area.right - 60, y + 20), pen("t", area.left + 70, y, area.right - 70, y), pen("u", area.left + 5, y + 9, area.right - 5, y)))
        val sizes = ArrayList<Int>()
        var depth = -1
        for (round in 1..6) {
            build(scaled)
            if (round == 1) depth = maxDepth(nup()) else assertEquals("round $round", depth, maxDepth(nup()))
            val (square, line, upper) = sheetMarks()
            assertEquals(1, change(listOf(recolored("s$round", square)), square, line, upper, written = listOf(line, upper)))
            assertEquals(listOf("s$round", "t", "u"), layerIds(0))
            sizes += layer(0)!!.size
        }
        assertEquals(listOf(sizes.first()), sizes.distinct())
    }

    @Test
    fun twoMarksAcrossTwoLabelsKeepTheirOrderOnBothWhenOneOfThemIsWrittenAgain() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2
        val marks = listOf(
            square("q", right.right - 60, y + 40, right.right - 25, y + 58),
            pen("x", left.left + 20, y, right.right - 20, y + 60), pen("y", left.left + 20, y + 1, right.right - 20, y - 60)
        )
        project(save(*marks.toTypedArray()))
        build(scaled)
        val (square, _, crossing) = sheetMarks()
        assertEquals("x", crossing.mark.id)
        assertEquals(square.stream, crossing.stream)
        val own = segment(1, "x")

        change(listOf(recolored("r", square)), square, crossing, written = listOf(crossing))

        assertEquals(listOf("x", "y"), layerIds(0))
        assertEquals(listOf("r", "x", "y"), layerIds(1))
        assertEquals(own, segment(1, "x"))
        build(scaled)
        assertEquals(listOf("r", "x", "x", "y", "y"), sheetMarks().map { it.mark.id })
    }

    @Test
    fun aMarkAcrossTwoLabelsTakesTheSamePlaceOnBothAlsoUnderOneThatACropHidesOnTheFirst() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2
        project(save(pen("s", left.left + 100, y, right.right - 20, y), pen("h", left.right - 40, y, right.right - 20, y + 2)))
        build(scaled, mapOf(0 to middle))
        val marks = sheetMarks()
        val (onFirst, onSecond) = marks.filter { it.mark.id == "s" }
        val (hidden, upper) = marks.filter { it.mark.id == "h" }
        assertTrue(hidden.mark.path.points[0] > hidden.clip!![2] + 5)

        assertEquals(2, change(listOf(recolored("n", onSecond)), onFirst, onSecond, upper, written = listOf(upper)))

        assertEquals(listOf("n", "h"), layerIds(0))
        assertEquals(listOf("n", "h"), layerIds(1))
    }

    @Test
    fun marksWrittenInAnotherOrderThanTheirLabelsStillAllArriveOnce() {
        build(scaled)
        val area = areas()[0]
        val lines = listOf("t", "u").mapIndexed { index, id -> pen(id, area.left + 20, mid(area) + index, area.right - 20, mid(area) + index) }
        project(save(*lines.toTypedArray()))
        build(scaled)
        val (lower, upper) = sheetMarks()
        val fresh = listOf("n1", "n2").map { pen(it, area.left + 20, mid(area) + 10, area.right - 20, mid(area) + 10) }

        change(listOf(fresh[0], again(upper), fresh[1], again(lower)), lower, upper)

        assertEquals(listOf("t", "n1", "u", "n2"), layerIds(0))
    }

    @Test
    fun labelsThatAlsoHoldContentOfAnotherKindGetTheirMarksBackAboveIt() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val y = (max(left.bottom, right.bottom) + min(left.top, right.top)) / 2
        project(withOtherContent("0 0 1 rg ${left.left + 20} ${left.bottom + 20} 30 10 re f\n"))
        build(scaled)
        project(save(square("a", left.left + 60, y - 20, left.right - 60, y + 20), pen("t", left.left + 70, y, right.right - 70, y)))
        build(scaled)
        val (square, line) = sheetMarks()

        change(listOf(recolored("b", square), pen("n", right.left + 20, y + 5, right.right - 20, y + 5)), square, line, written = listOf(line))

        assertEquals(listOf("b", "t"), layerIds(0))
        assertEquals(listOf("t", "n"), layerIds(1))
        for (index in 0..1) {
            val content = layer(index)!!
            assertTrue(PdfMarkContent.hasOtherContent(content, PdfMarkContent.read(content)))
            assertTrue(String(content, Charsets.ISO_8859_1).substringBefore("/ReePDF").contains("0 0 1 rg"))
        }
    }

    @Test
    fun aMarkBetweenTheLabelsReachesNoSource() {
        build(scaled)
        val (left, right) = areas().let { it[0] to it[1] }
        val x = (left.right + right.left) / 2

        assertEquals(0, project(save(pen("p", x, mid(left) - 30, x, mid(left) + 30))))

        for (index in 0..3) assertNull(layer(index))
    }

    @Test
    fun everyQuarterTurnSendsAMarkOnlyToItsOwnTurnedLabel() {
        val rotation = intArrayOf(1, 2, 3, 0)
        build(scaled, rotation = rotation)
        val marks = areas().mapIndexed { index, area ->
            pen("m$index", area.left + 10, mid(area), (area.left + area.right) / 2, mid(area) + 15)
        }

        assertEquals(4, project(save(*marks.toTypedArray())))

        for (index in 0..3) {
            assertEquals(listOf("m$index"), layerIds(index))
            assertArea(NupArea(0.0, 0.0, 298.0, 420.0), sourceClips(index).single())
        }
        build(scaled, rotation = rotation)
        assertEquals(List(4) { "m$it" }.sorted(), sheetMarkIds().sorted())
    }

    @Test
    fun inFitModeAMarkCountsOnlyInsideTheScaledContentOfItsLabel() {
        fittedSheet(withAreas = true)
        val slots = slots(fitted)
        val inside = areas()[1]
        val reachingOver = NupCellArea.mapped(NupBox(0f, 0f, 298f, 420f), place(fitted, 0).matrix)!!
        val y = inside.bottom + 10
        val band = (slots[1].y + slots[1].height - 4).toDouble()

        assertTrue(reachingOver.right > inside.left + 40 && reachingOver.bottom < y && reachingOver.top > y)
        assertTrue(inside.top < band - 6)

        val changed = project(
            save(
                highlighter(inside.left + 5, y, inside.left + 35, y),
                pen("band", inside.left + 20, band, inside.left + 60, band)
            )
        )

        assertEquals(1, changed)
        assertEquals(listOf("h"), layerIds(1))
        for (index in listOf(0, 2, 3)) assertNull("source $index got a layer", layer(index))
        assertArea(NupArea(60.0, 150.0, 200.0, 322.0), sourceClips(1).single())
    }

    @Test
    fun inFitModeAMarkKeepsItsPageBeyondTheCropOnlyWhereTheContentReachedTheCrop() {
        fittedSheet(withAreas = true, crop = Rectangle(60f, 0f, 178f, 420f))
        val area = areas()[1]
        val y = mid(area)

        assertEquals(1, project(save(pen("w", area.left - 10, y, area.left + 20, y), pen("e", area.right - 20, y + 10, area.right + 20, y + 10))))

        assertEquals(listOf("w", "e"), layerIds(1))
        assertArea(NupArea(0.0, 150.0, 200.0, 322.0), sourceClips(1).single())
    }

    @Test
    fun contentThatIsNotAMarkStaysCutToWhatACroppedLabelShows() {
        build(scaled, mapOf(0 to middle))

        assertEquals(4, project(withNote()))

        assertArea(wholeA6, sourceClips(0).single())
        assertArea(middleBox, shownClips(0).single())
        for (index in 1..3) {
            assertArea(wholeA6, sourceClips(index).single())
            assertTrue(shownClips(index).isEmpty())
        }
    }

    @Test
    fun contentThatIsNotAMarkReachesEveryLabelCutToEach() {
        build(scaled)

        assertEquals(4, project(withNote()))

        for (index in 0..3) assertArea(wholeA6, sourceClips(index).single())
    }

    @Test
    fun theLayoutRecordKeepsTheWholeAndTheCroppedBoxOfEveryPage() {
        build(scaled, mapOf(0 to middle))

        val cells = cells()
        assertEquals(4, cells.size)
        for (cell in cells) assertEquals(NupBox(0f, 0f, 298f, 420f), cell.page)
        assertEquals(NupBox(74.5f, 105f, 149f, 210f), cells[0].crop)
        for (cell in cells.drop(1)) assertEquals(cell.page, cell.crop)
    }

    @Test
    fun aLayoutRecordWithoutCropsLeavesThemUnknown() {
        fittedSheet(withAreas = true)

        for (cell in cells()) {
            assertEquals(content.nup(), cell.box)
            assertNull(cell.page)
            assertNull(cell.crop)
        }
    }

    @Test
    fun aLayoutRecordWithoutAreasIsProjectedToEveryCellAsBefore() {
        fittedSheet(withAreas = false)
        val slot = slots(fitted)[0]

        assertEquals(4, project(save(pen("p", slot.x + 20.0, slot.y + slot.height / 2.0, slot.x + 60.0, slot.y + slot.height / 2.0))))

        for (index in 0..3) {
            assertEquals(listOf("p"), layerIds(index))
            assertTrue(sourceClips(index).isEmpty())
        }
    }

    @Test
    fun repeatedEditsOnALabelSheetKeepItsDepthAndEveryMarkOnItsOwnLabel() {
        build(scaled)
        var depthAfterFirst = -1
        for (round in 0 until 8) {
            val area = areas()[round % 4]
            project(save(pen("r$round", area.left + 10, mid(area) + round, area.right - 10, mid(area) + round)))
            build(scaled)
            val depth = maxDepth(nup())
            if (round == 0) depthAfterFirst = depth else assertEquals("round $round", depthAfterFirst, depth)
        }

        for (index in 0..3) assertEquals(listOf("r$index", "r${index + 4}"), layerIds(index))
    }

    @Test
    fun anUnderlineAndAStrikethroughDrawnAgainAndAgainKeepTheSheetDepthAndStayOnTheirOwnLabels() {
        build(scaled)
        var depthAfterFirst = -1
        for (round in 0 until 8) {
            val area = areas()[round % 4]
            val kind = if (round % 2 == 0) PdfMarkKind.UNDERLINE else PdfMarkKind.STRIKETHROUGH
            project(save(band("r$round", kind, area.left + 10, mid(area) + round, area.right - 10)))
            build(scaled)
            val depth = maxDepth(nup())
            if (round == 0) depthAfterFirst = depth else assertEquals("round $round", depthAfterFirst, depth)
        }

        for (index in 0..3) assertEquals(listOf("r$index", "r${index + 4}"), layerIds(index))
    }

    @Test
    fun aSignaturePlacedAgainAndAgainKeepsTheSheetDepthAndStaysOnItsOwnLabelWithItsKindAndColor() {
        build(scaled)
        var depthAfterFirst = -1
        for (round in 0 until 8) {
            val area = areas()[round % 4]
            project(save(signature("r$round", area, round.toDouble())))
            build(scaled)
            val depth = maxDepth(nup())
            if (round == 0) depthAfterFirst = depth else assertEquals("round $round", depthAfterFirst, depth)
        }

        for (index in 0..3) {
            val marks = PdfMarkContent.read(layer(index)!!).map { it.mark }
            assertEquals(listOf("r$index", "r${index + 4}"), marks.map { it.id })
            for (mark in marks) {
                assertEquals(PdfMarkKind.SIGNATURE, mark.kind)
                assertEquals(0x3D5FEC, mark.color)
                assertEquals(
                    listOf(PdfMarkPath.MOVE, PdfMarkPath.LINE, PdfMarkPath.MOVE, PdfMarkPath.CUBIC),
                    mark.path.verbs.toList()
                )
            }
        }
    }

    @Test
    fun formMarksPlacedAgainAndAgainKeepTheSheetDepthAndStayOnTheirOwnLabelWithTheirKinds() {
        val kinds = listOf(PdfMarkKind.BOX_X, PdfMarkKind.BOX_CHECK, PdfMarkKind.BOX_DASH, PdfMarkKind.BOX_DOT, PdfMarkKind.BOX_SQUARE)
        val rounds = kinds.size * 2
        build(scaled)
        var depthAfterFirst = -1
        for (round in 0 until rounds) {
            val area = areas()[round % 4]
            project(save(formMark("r$round", kinds[round / 2], area, round.toDouble())))
            build(scaled)
            val depth = maxDepth(nup())
            if (round == 0) depthAfterFirst = depth else assertEquals("round $round", depthAfterFirst, depth)
        }

        for (index in 0..3) {
            val marks = PdfMarkContent.read(layer(index)!!).map { it.mark }
            val own = (index until rounds step 4).toList()
            assertEquals(own.map { "r$it" }, marks.map { it.id })
            assertEquals(own.map { kinds[it / 2] }, marks.map { it.kind })
            for (mark in marks) {
                assertEquals(0x202FB0, mark.color)
                assertEquals(mark.kind.fills, mark.width == 0f)
                assertEquals(formMark("x", mark.kind, areas()[0], 0.0).path.verbs.toList(), mark.path.verbs.toList())
            }
        }
    }

    @Test
    fun erasingEveryMarkOfAProjectedPieceRemovesTheLayer() {
        build(scaled)
        val area = areas()[2]
        project(save(pen("p", area.left + 10, mid(area), area.right - 10, mid(area))))
        build(scaled)
        val layers = PdfDocument(PdfReader(nup())).use { pdf ->
            PdfEditProjection.editStreams(pdf.getPage(1)).mapNotNull { stream ->
                stream.indirectReference?.objNumber?.takeIf { PdfMarkContent.read(stream.bytes).isNotEmpty() }
            }
        }

        project(saveStreams(layers.associateWith { PdfStreamEdit(false, setOf("p")) }))

        assertEquals(1, layers.size)
        assertNull(layer(2))
    }

    private fun sources(size: PageSize, count: Int) {
        PdfDocument(PdfWriter(File(dir, "source_temp/0001.pdf"))).use { pdf ->
            val font = PdfFontFactory.createFont()
            for (number in 1..count) {
                PdfCanvas(pdf.addNewPage(size))
                    .setFillColorGray(0.6f).rectangle(60.0, 150.0, 140.0, 120.0).fill()
                    .setFillColorGray(0f)
                    .beginText().setFontAndSize(font, 28f).moveText(60.0, 300.0).showText("L$number").endText()
                    .release()
            }
        }
    }

    private fun build(config: NupConfig, crop: Map<Int, PdfCropRect> = emptyMap(), rotation: IntArray = IntArray(4)) {
        PdfNupBuilder.build(
            source = PdfSourceParts.open(File(dir, "source_temp")),
            totalSrcPages = rotation.size,
            outFile = nup(),
            workDir = dir,
            config = config,
            rotation = rotation,
            position = IntArray(rotation.size) { NupGeometry.DEFAULT_POSITION },
            crop = crop,
            batchSize = 2,
            progressStage = { NoProgress }
        )
    }

    private fun fittedSheet(withAreas: Boolean, crop: Rectangle? = null) {
        val generation = PdfEditProjection.newGeneration()
        val source = PdfSourceParts.open(File(dir, "source_temp"))
        source.batch { src ->
            PdfDocument(PdfWriter(nup().absolutePath, PdfIo.writerProperties())).use { pdf ->
                val sheet = pdf.addNewPage(PageSize.A4)
                val canvas = PdfCanvas(sheet)
                val cells = ArrayList<PdfEditProjection.Cell>()
                for (index in 0..3) {
                    val page = src.page(index)
                    val box = PdfCopySupport.visibleBox(page)
                    val cell = place(fitted, index)
                    val m = cell.matrix
                    canvas.saveState()
                    PdfCopySupport.concatPlacementMatrix(canvas, m[0], m[1], m[2], m[3], m[4], m[5])
                    cells += if (withAreas) {
                        PdfEditProjection.Cell(index, m, content.nup(), NupBox(cell.x, cell.y, cell.width, cell.height), box.nup().takeIf { crop != null }, crop?.nup())
                    } else {
                        PdfEditProjection.Cell(index, m)
                    }
                    val form = page.copyAsFormXObject(pdf)
                    form.bBox = PdfArray(box)
                    PdfEditProjection.tagLayerSource(form, page, index, generation)
                    canvas.addXObjectWithTransformationMatrix(form, 1f, 0f, 0f, 1f, 0f, 0f)
                    canvas.restoreState()
                }
                PdfEditProjection.markNupPage(sheet, cells, generation)
            }
        }
    }

    private fun place(config: NupConfig, slot: Int) = NupCellLayout.place(
        config, PageSize.A4.width, PageSize.A4.height, slot,
        NupBox(0f, 0f, 298f, 420f), NupBox(0f, 0f, 298f, 420f), content.nup(), 0, NupGeometry.DEFAULT_POSITION
    )

    private fun slots(config: NupConfig) = (0..3).map { place(config, it).let { cell -> NupBox(cell.x, cell.y, cell.width, cell.height) } }

    private fun Rectangle.nup() = NupBox(x, y, width, height)

    private fun cells(): List<PdfEditProjection.Cell> = PdfDocument(PdfReader(nup())).use { pdf ->
        PdfEditProjection.cells(PdfEditProjection.privateData(pdf.getPage(1).pdfObject)!!.getAsDictionary(PdfName("Base")))
    }

    private fun areas(): List<NupArea> = cells().map { cell -> NupCellArea.of(cell.box!!, cell.matrix, cell.slot!!)!! }

    private fun mid(area: NupArea) = (area.bottom + area.top) / 2

    private fun pen(id: String, x1: Double, y1: Double, x2: Double, y2: Double) = PdfMark(
        id, PdfMarkKind.PEN, 0xDD0000, 3f,
        PdfMarkPath.Builder().moveTo(x1.toFloat(), y1.toFloat()).lineTo(x2.toFloat(), y2.toFloat()).build()
    )

    private fun piece(mark: PdfMark, area: NupArea) =
        PdfMark(mark.id, mark.kind, mark.color, mark.width, mark.path, clip = doubleArrayOf(area.left, area.bottom, area.right, area.top))

    private fun storedClip(index: Int): NupArea = checkNotNull(PdfMarkContent.read(layer(index)!!).single().clip).let { NupArea(it[0], it[1], it[2], it[3]) }

    private fun highlighter(x1: Double, y1: Double, x2: Double, y2: Double) = PdfMark(
        "h", PdfMarkKind.HIGHLIGHTER, 0xFFFF00, 14f,
        PdfMarkPath.Builder().moveTo(x1.toFloat(), y1.toFloat()).lineTo(x2.toFloat(), y2.toFloat()).build()
    )

    private fun band(id: String, kind: PdfMarkKind, x1: Double, y: Double, x2: Double) = PdfMark(
        id, kind, 0x35C369, 0f,
        PdfMarkPath.Builder().moveTo(x1.toFloat(), y.toFloat()).lineTo(x2.toFloat(), y.toFloat())
            .lineTo(x2.toFloat(), (y + 1).toFloat()).lineTo(x1.toFloat(), (y + 1).toFloat()).close().build()
    )

    private fun signature(id: String, area: NupArea, shift: Double): PdfMark {
        val y = (mid(area) + shift).toFloat()
        val left = area.left.toFloat()
        val right = area.right.toFloat()
        return PdfMark(
            id, PdfMarkKind.SIGNATURE, 0x3D5FEC, 1.5f,
            PdfMarkPath.Builder().moveTo(left + 10, y).lineTo(left + 30, y + 8)
                .moveTo(left + 35, y).curveTo(left + 40, y + 10, left + 50, y - 10, right - 10, y).build()
        )
    }

    private fun formMark(id: String, kind: PdfMarkKind, area: NupArea, shift: Double): PdfMark {
        val x = (area.left + 10).toFloat()
        val y = (mid(area) + shift).toFloat()
        val path = when (kind) {
            PdfMarkKind.BOX_X -> PdfMarkPath.Builder().moveTo(x, y + 10).curveTo(x + 3, y + 7, x + 6, y + 4, x + 9, y)
                .moveTo(x + 9, y + 10).curveTo(x + 6, y + 8, x + 3, y + 4, x + 1, y)
            PdfMarkKind.BOX_CHECK -> PdfMarkPath.Builder().moveTo(x, y + 4).curveTo(x + 1, y + 3.5f, x + 3, y + 2, x + 4, y)
                .curveTo(x + 5, y + 3, x + 7, y + 7, x + 10, y + 10)
            PdfMarkKind.BOX_DASH -> PdfMarkPath.Builder().moveTo(x, y + 5).lineTo(x + 10, y + 5)
            PdfMarkKind.BOX_SQUARE -> PdfMarkPath.Builder().moveTo(x, y + 10).lineTo(x + 30, y + 10).lineTo(x + 30, y).lineTo(x, y).close()
            else -> PdfMarkPath.Builder().moveTo(x + 8, y + 5).curveTo(x + 8, y + 6.6f, x + 6.6f, y + 8, x + 5, y + 8)
                .curveTo(x + 3.4f, y + 8, x + 2, y + 6.6f, x + 2, y + 5).curveTo(x + 2, y + 3.4f, x + 3.4f, y + 2, x + 5, y + 2)
                .curveTo(x + 6.6f, y + 2, x + 8, y + 3.4f, x + 8, y + 5).close()
        }
        return PdfMark(id, kind, 0x202FB0, if (kind.fills) 0f else 1f, path.build())
    }

    private fun square(id: String, left: Double, bottom: Double, right: Double, top: Double) = PdfMark(
        id, PdfMarkKind.BOX_SQUARE, 0xFFFFFF, 0f,
        PdfMarkPath.Builder().moveTo(left.toFloat(), top.toFloat()).lineTo(right.toFloat(), top.toFloat())
            .lineTo(right.toFloat(), bottom.toFloat()).lineTo(left.toFloat(), bottom.toFloat()).close().build()
    )

    private fun recolored(id: String, piece: PdfPageMark) = PdfMark(id, piece.mark.kind, 0x202FB0, piece.mark.width, piece.mark.path)

    private fun restyled(piece: PdfPageMark, color: Int = piece.mark.color, times: Int = 1, kind: PdfMarkKind = piece.mark.kind): PdfMark =
        again(piece).let { PdfMark(it.id, kind, color, it.width * times, it.path, clip = it.clip) }

    private fun again(piece: PdfPageMark): PdfMark {
        val clip = checkNotNull(piece.clip)
        return PdfMark(piece.mark.id, piece.mark.kind, piece.mark.color, piece.mark.width, piece.mark.path, clip = DoubleArray(4) { clip[it].toDouble() })
    }

    private fun changed(added: List<PdfMark>, vararg gone: PdfPageMark): File =
        write(PdfMarkSave.Plan(mapOf(0 to added), gone.groupBy { it.stream }.mapValues { (_, marks) -> PdfStreamEdit(false, marks.map { it.mark.id }.toSet()) }))

    private fun change(added: List<PdfMark>, vararg gone: PdfPageMark, written: List<PdfPageMark> = emptyList()): Int =
        project(changed(added + written.map(::again), *gone))

    private fun segment(index: Int, id: String): String {
        val content = layer(index)!!
        val stored = PdfMarkContent.read(content).single { it.mark.id == id }
        return String(content, stored.start, stored.end - stored.start, Charsets.ISO_8859_1)
    }

    private fun withoutCrops() {
        val stripped = File(dir, "stripped.pdf")
        PdfDocument(PdfReader(nup()), PdfWriter(stripped), StampingProperties().useAppendMode()).use { pdf ->
            val page = pdf.getPage(1)
            PdfEditProjection.privateData(page.pdfObject)!!.getAsDictionary(PdfName("Base")).remove(PdfName("Crops"))
            page.pdfObject.setModified()
        }
        stripped.copyTo(nup(), overwrite = true)
        assertTrue(cells().all { it.page == null && it.crop == null && it.box != null })
    }

    private fun withNote(): File {
        val edited = File(dir, "edited_text.pdf")
        PdfDocument(PdfReader(nup()), PdfWriter(edited)).use { pdf ->
            val page = pdf.getPage(1)
            val form = PdfFormXObject(Rectangle(page.mediaBox))
            PdfCanvas(form, pdf).beginText().setFontAndSize(PdfFontFactory.createFont(), 10f).moveText(100.0, 600.0).showText("NOTE").endText()
            PdfCanvas(page.newContentStreamAfter(), page.resources, pdf).saveState().addXObjectWithTransformationMatrix(form, 1f, 0f, 0f, 1f, 0f, 0f).restoreState()
        }
        return edited
    }

    private fun withOtherContent(operators: String): File {
        val output = File(dir, "other_${++saves}.pdf")
        PdfDocument(PdfReader(nup()), PdfWriter(output.absolutePath), StampingProperties().useAppendMode()).use { pdf ->
            val page = pdf.getPage(1)
            page.newContentStreamAfter().setData(operators.toByteArray(Charsets.ISO_8859_1))
            page.pdfObject.setModified()
        }
        return output
    }

    private fun save(vararg marks: PdfMark): File = write(PdfMarkSave.Plan(added = mapOf(0 to marks.toList())))

    private fun saveStreams(streams: Map<Int, PdfStreamEdit>): File = write(PdfMarkSave.Plan(streams = streams))

    private fun write(plan: PdfMarkSave.Plan): File {
        val output = File(dir, "edited_${++saves}.pdf")
        assertTrue(PdfMarkSave.write(nup(), output, plan, 2, ProgressTracker { 0L }.let { it::stage }) {})
        return output
    }

    private fun project(edited: File): Int =
        PdfEditProjection.project(PdfSourceParts.open(File(dir, "source_temp")), edited, 2, writeStage = { NoProgress }) {}.changed

    private fun nup() = File(dir, "nup_temp.pdf")

    private fun sourcePage(index: Int): PdfDictionary? = PdfDocument(PdfReader(File(dir, "source_temp/0001.pdf"))).use { pdf ->
        PdfEditProjection.privateData(pdf.getPage(index + 1).pdfObject)
    }

    private fun layer(index: Int): ByteArray? = PdfDocument(PdfReader(File(dir, "source_temp/0001.pdf"))).use { pdf ->
        PdfEditProjection.privateData(pdf.getPage(index + 1).pdfObject)?.getAsStream(PdfName("LayerForm"))?.bytes
    }

    private fun contentForm(index: Int): PdfStream? = sourcePage(index)?.getAsStream(PdfName("ContentForm"))

    private fun layerIds(index: Int): List<String>? = layer(index)?.let { content -> PdfMarkContent.read(content).map { it.mark.id } }

    private fun sourceClips(index: Int): List<NupArea> {
        val text = String(layer(index) ?: return emptyList(), Charsets.ISO_8859_1)
        return clip.findAll(text).map { match -> mapped(numbers(match.groupValues[1]), numbers(match.groupValues[2])) }.toList()
    }

    private fun shownClips(index: Int): List<NupArea> {
        val text = String(layer(index) ?: return emptyList(), Charsets.ISO_8859_1)
        val matrix = numbers(checkNotNull(clip.find(text)).groupValues[1])
        return innerClip.findAll(text).map { match -> mapped(matrix, numbers(match.groupValues[1])) }.toList()
    }

    private fun numbers(text: String) = text.trim().split(' ').map { it.toDouble() }

    private fun mapped(m: List<Double>, rectangle: List<Double>): NupArea {
        val (x, y, w, h) = rectangle
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        for (px in doubleArrayOf(x, x + w)) {
            for (py in doubleArrayOf(y, y + h)) {
                xs += m[0] * px + m[2] * py + m[4]
                ys += m[1] * px + m[3] * py + m[5]
            }
        }
        return NupArea(xs.min(), ys.min(), xs.max(), ys.max())
    }

    private fun strokedPaths(): List<DoubleArray> = PdfDocument(PdfReader(nup())).use { pdf ->
        val paths = ArrayList<DoubleArray>()
        val listener = object : IEventListener {
            override fun eventOccurred(data: IEventData?, type: EventType?) {
                if (data !is PathRenderInfo || data.operation and PathRenderInfo.STROKE == 0) return
                val ctm = data.ctm
                paths += data.path.subpaths.flatMap { subpath ->
                    listOf(subpath.startPoint) + subpath.segments.flatMap { it.basePoints.drop(1) }
                }.flatMap { point ->
                    val vector = Vector(point.x.toFloat(), point.y.toFloat(), 1f).cross(ctm)
                    listOf(vector.get(0).toDouble(), vector.get(1).toDouble())
                }.toDoubleArray()
            }

            override fun getSupportedEvents(): Set<EventType> = setOf(EventType.RENDER_PATH)
        }
        PdfCanvasProcessor(listener).processPageContent(pdf.getPage(1))
        paths
    }

    private fun sheetMarkIds(): List<String> = PdfDocument(PdfReader(nup())).use { pdf ->
        PdfEditProjection.editStreams(pdf.getPage(1)).flatMap { stream -> PdfMarkContent.read(stream.bytes).map { it.mark.id } }
    }

    private fun sheetMarks(sheet: Int = 1): List<PdfPageMark> = PdfDocument(PdfReader(nup())).use { pdf ->
        val page = pdf.getPage(sheet)
        val layers = PdfEditProjection.editStreams(page).map { stream ->
            val source = PdfEditProjection.privateData(stream)?.getAsNumber(PdfName("Source"))?.intValue() ?: -1
            PdfPageEditData.Stream(stream.indirectReference.objNumber, stream.bytes, source)
        }
        PdfPageEditData(PdfMatrix.IDENTITY, PdfEditProjection.cells(PdfEditProjection.privateData(page.pdfObject)!!.getAsDictionary(PdfName("Base"))), emptyList(), layers).read().marks
    }

    private fun assertArea(expected: NupArea, actual: NupArea) {
        assertEquals("left", expected.left, actual.left, 0.01)
        assertEquals("bottom", expected.bottom, actual.bottom, 0.01)
        assertEquals("right", expected.right, actual.right, 0.01)
        assertEquals("top", expected.top, actual.top, 0.01)
    }

    private fun maxDepth(file: File): Int = PdfDocument(PdfReader(file)).use { pdf ->
        (1..pdf.numberOfPages).maxOf { depth(pdf.getPage(it).resources.pdfObject, 0, HashSet()) }
    }

    private fun depth(resources: PdfDictionary?, level: Int, seen: MutableSet<Int>): Int {
        val xObjects = resources?.getAsDictionary(PdfName.XObject) ?: return level
        var deepest = level
        for (name in xObjects.keySet()) {
            val stream = xObjects.getAsStream(name) ?: continue
            if (stream.getAsName(PdfName.Subtype) != PdfName.Form) continue
            val id = System.identityHashCode(stream)
            if (!seen.add(id)) continue
            deepest = max(deepest, depth(stream.getAsDictionary(PdfName.Resources), level + 1, seen))
            seen.remove(id)
        }
        return deepest
    }

    private object NoProgress : PdfProgress {
        override fun advance(units: Int) = Unit
        override fun idle() = Unit
    }
}
