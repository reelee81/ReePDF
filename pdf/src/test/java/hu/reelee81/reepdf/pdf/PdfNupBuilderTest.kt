package hu.reelee81.reepdf.pdf

import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.Matrix
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.CompressionConstants
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.canvas.PdfCanvas
import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageSizes
import hu.reelee81.reepdf.core.PdfCropRect
import hu.reelee81.reepdf.core.WorkFiles
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfNupBuilderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val a4 = PageSize.A4.width to PageSize.A4.height
    private val toA4Sideways = PageSize.A4.width / PageSize.A4.height

    private class Built(
        val sizes: List<Pair<Float, Float>>,
        val cells: List<List<DoubleArray>>,
        val source: PdfSourceParts,
        val pageSizes: PageSizes?,
        val units: Long,
        val output: File
    )

    @Test
    fun theLayoutIsAWorkFileForEveryPartSize() {
        val pages = List(7) { a4 }
        for (partPages in listOf(1, 3, 7)) {
            val built = build(pages, config(rows = 2, cols = 1), partPages = partPages)

            TestPdfs.assertWorkFile(built.output)
            RawPdf.assertStrict(built.output)
            assertEquals(4, built.sizes.size)
        }
    }

    @Test
    fun aOneUpPortraitA4PageIsPlacedUnscaled() {
        val built = build(listOf(a4), config(rows = 1, cols = 1))

        assertEquals(listOf(a4), built.sizes)
        assertCell(built.cells[0][0], 0, 1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    }

    @Test
    fun quarterTurnsShrinkASidewaysPageIntoTheCentreAndAHalfTurnFlipsIt() {
        val k = toA4Sideways.toDouble()
        val sidewaysHeight = PageSize.A4.width * toA4Sideways
        val bottom = (PageSize.A4.height - sidewaysHeight) / 2.0
        val built = build(listOf(a4, a4, a4), config(rows = 1, cols = 1), rotation = intArrayOf(1, 2, 3))

        assertEquals(listOf(a4, a4, a4), built.sizes)
        assertCell(built.cells[0][0], 0, 0.0, k, -k, 0.0, PageSize.A4.width.toDouble(), bottom)
        assertCell(built.cells[1][0], 1, -1.0, 0.0, 0.0, -1.0, PageSize.A4.width.toDouble(), PageSize.A4.height.toDouble())
        assertCell(built.cells[2][0], 2, 0.0, -k, k, 0.0, 0.0, bottom + sidewaysHeight)
    }

    @Test
    fun aOneUpLandscapeLayoutShrinksAPortraitPageAndCentresIt() {
        val k = toA4Sideways.toDouble()
        val built = build(listOf(a4), config(rows = 1, cols = 1, landscape = true))

        assertEquals(listOf(PageSize.A4.height to PageSize.A4.width), built.sizes)
        assertCell(built.cells[0][0], 0, k, 0.0, 0.0, k, (PageSize.A4.height - PageSize.A4.width * toA4Sideways) / 2.0, 0.0)
    }

    @Test
    fun aCropMovesTheCroppedOriginToTheCentreOfTheCell() {
        val crop = mapOf(0 to PdfCropRect(0.5f, 0.5f, 1f, 1f))
        val built = build(listOf(a4), config(rows = 1, cols = 1), crop = crop)

        val halfWidth = PageSize.A4.width / 2f
        val halfHeight = PageSize.A4.height / 2f
        val left = (PageSize.A4.width - halfWidth) * 0.5f
        val bottom = (PageSize.A4.height - halfHeight) * 0.5f
        assertCell(built.cells[0][0], 0, 1.0, 0.0, 0.0, 1.0, (left - halfWidth).toDouble(), (bottom - halfHeight).toDouble())
    }

    @Test
    fun aTwoByTwoLayoutWithMarginScalesEachPageIntoItsCellAndHonorsPositions() {
        val pages = List(5) { 200f to 100f }
        val built = build(
            pages,
            config(rows = 2, cols = 2, marginMm = 10, drawFrame = true, scale = true),
            position = intArrayOf(1, 9, 5, 5, 5)
        )

        val margin = 10 * 72f / 25.4f
        val cellW = (PageSize.A4.width - margin * 3) / 2
        val cellH = (PageSize.A4.height - margin * 3) / 2
        val k = cellW / 200f
        val scaledH = 100f * k
        val topRowY = margin + cellH + margin

        assertEquals(listOf(a4, a4), built.sizes)
        assertEquals(listOf(4, 1), built.cells.map { it.size })
        assertCell(built.cells[0][0], 0, k.toDouble(), 0.0, 0.0, k.toDouble(), margin.toDouble(), (topRowY + cellH - scaledH).toDouble())
        assertCell(built.cells[0][1], 1, k.toDouble(), 0.0, 0.0, k.toDouble(), (margin + cellW + margin).toDouble(), topRowY.toDouble())
        assertCell(built.cells[1][0], 4, k.toDouble(), 0.0, 0.0, k.toDouble(), margin.toDouble(), (topRowY + (cellH - scaledH) * 0.5f).toDouble())
    }

    @Test
    fun pagesSharingOneListOfImagesKeepOneCopyOfEach() {
        val dir = temp.newFolder()
        val sourceDir = File(dir, "source_temp").apply { mkdirs() }
        PdfDocument(PdfWriter(File(sourceDir, "0001.pdf"))).use { pdf ->
            val images = PdfDictionary()
            repeat(6) { images.put(PdfName("Im$it"), noise(it).makeIndirect(pdf)) }
            val shared = PdfDictionary().apply { put(PdfName.XObject, images) }.makeIndirect(pdf)
            repeat(6) { index ->
                val page = pdf.addNewPage(PageSize.A4)
                page.pdfObject.put(PdfName.Resources, shared)
                page.newContentStreamAfter().setData("q 100 0 0 100 50 50 cm /Im$index Do Q".toByteArray())
            }
        }
        PdfNupBuilder.build(
            source = PdfSourceParts.open(sourceDir),
            outFile = File(dir, "nup.pdf"),
            config = config(rows = 1, cols = 1),
            rotation = IntArray(6),
            position = IntArray(6) { 5 },
            crop = emptyMap(),
            progressStage = { CountingProgress() }
        )

        PdfDocument(PdfReader(File(dir, "nup.pdf"))).use { pdf ->
            assertEquals(6, pdf.numberOfPages)
            val images = (1..pdf.numberOfPdfObjects).count { number ->
                (pdf.getPdfObject(number) as? PdfStream)?.getAsName(PdfName.Subtype) == PdfName.Image
            }
            assertEquals(6, images)
        }
    }

    @Test
    fun anEmptySourceGivesAnEmptyFile() {
        val output = temp.newFile()
        val stages = ArrayList<Long>()

        val sizes = PdfNupBuilder.build(
            source = PdfSourceParts.open(temp.newFolder()),
            outFile = output,
            config = config(rows = 1, cols = 1),
            rotation = IntArray(0),
            position = IntArray(0),
            crop = emptyMap(),
            progressStage = { units -> CountingProgress().also { stages += units } }
        )

        assertEquals(0L, output.length())
        assertEquals(0, sizes!!.widths.size)
        assertEquals(emptyList<Long>(), stages)
    }

    @Test
    fun aPageWithoutRotationOrPositionStandsUprightInTheMiddle() {
        val pages = listOf(200f to 100f, 200f to 100f)
        val config = config(rows = 1, cols = 1, landscape = true)
        val given = build(pages, config)
        val missing = build(pages, config, rotation = IntArray(1), position = IntArray(0))

        given.cells.flatten().zip(missing.cells.flatten()).forEach { (a, b) -> assertArrayEquals(a, b, 0.0) }
    }

    @Test
    fun theFrameIsDrawnOverThePageAndOnlyWhereAPageStands() {
        val pages = List(5) { a4 }
        val framed = contents(build(pages, config(rows = 2, cols = 2, marginMm = 10, drawFrame = true)).output)
        val plain = contents(build(pages, config(rows = 2, cols = 2, marginMm = 10)).output)
        val frame = Regex(" Do\n0 0 m\nn\nBT\nET\nQ\n0 0 0 RG\n1 w\n([0-9.]+) ([0-9.]+) 254\\.98 378\\.48 re\nS\n")

        assertEquals(listOf(4, 1), framed.map { frame.findAll(it).count() })
        assertEquals(listOf(listOf("28.35", "435.17"), listOf("311.67", "435.17")), frame.findAll(framed[0]).take(2).map { it.groupValues.drop(1) }.toList())
        assertEquals(plain, framed.map { frame.replace(it, " Do\n0 0 m\nn\nBT\nET\nQ\n") })
    }

    @Test
    fun aClippingTextThatNeverEndsStaysOnItsPage() {
        val whole = "1 0 0 rg 20 20 60 60 re f 0 g BT /F0 30 Tf 90 40 Td (Whole) Tj ET 0 0 1 rg 120 10 40 20 re f"
        val start = "0 1 0 rg 5 5 20 20 re f"
        val clipping = "$start BT /F0 60 Tf 7 Tr 20 30 Td (CLIP) Tj"
        fun drawn(first: String): ByteArray {
            val folder = temp.newFolder()
            val output = temp.newFile()
            part(folder, 1, first, whole, whole)
            layout(folder, output, config(rows = 2, cols = 2, marginMm = 10))
            val document = MuPdfStart.document(output.path)
            val picture = document.loadPage(0).toPixmap(Matrix(0.5f), ColorSpace.DeviceRGB, false)
            return picture.samples.also {
                picture.destroy()
                document.destroy()
            }
        }
        val picture = "1 0 0 1 20 30 cm 1 0 1 rg 0 0 150 40 re f"

        assertFalse("the clip shows", drawn("$clipping ET").contentEquals(drawn("$clipping ET $picture")))
        assertArrayEquals("the pages after it", drawn("$clipping ET"), drawn(clipping))
        assertArrayEquals("the page itself goes on", drawn("$start $picture"), drawn("$clipping $picture"))
    }

    @Test
    fun whatTheFirstLayoutFoundOutIsNotReadAgain() {
        val folder = temp.newFolder()
        val output = temp.newFile()
        val content = "0 g ".repeat(500_000)
        val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Resources<</XObject<</X0 5 0 R>>/Font<</F0<<>>>>>>/Contents 4 0 R>>"
        val form = RawPdf.stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 595 842]/Resources<<>>")
        RawPdf.write(File(folder, "0001.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", page, RawPdf.stream("/X0 Do"), form)

        val (first, second) = List(2) { TestMemory.allocatedBy { layout(folder, output, config(rows = 1, cols = 1, marginMm = 0)) } }
        assertTrue("$second after $first", second < first - content.length)
    }

    @Test
    fun aPartThatWasReplacedIsJudgedAnew() {
        val folder = temp.newFolder()
        val output = temp.newFile()
        val borrower = "0 0 1 rg BT /F0 90 Tf 40 300 Td (Text) Tj ET"
        fun form(content: String) = RawPdf.stream(content, "/Type/XObject/Subtype/Form/BBox[0 0 595 842]/Resources<</ProcSet[/PDF]>>")
        fun built(content: String): String {
            val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Resources<</XObject<</X0 5 0 R>>/Font<</F0<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>>>>>/Contents 4 0 R>>"
            val written = RawPdf.write(temp.newFile(), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", page, RawPdf.stream("/X0 Do"), form(content))
            assertTrue(written.setLastModified(1_000_000))
            WorkFiles.replace(written, File(folder, "0001.pdf"))
            repeat(2) { layout(folder, output, config(rows = 1, cols = 1, marginMm = 0)) }
            return PdfDocument(PdfReader(output)).use { pdf ->
                val placed = pdf.getPage(1).resources.pdfObject.getAsDictionary(PdfName.XObject)
                String(placed.getAsStream(placed.keySet().single()).bytes, Charsets.ISO_8859_1).trim()
            }
        }

        val own = borrower.replace("/F0", "%F0")
        assertEquals("taken off its page", own, built(own))
        assertEquals("stays on it", "/X0 Do", built(borrower))
        assertEquals("taken off again", own, built(own))
    }

    @Test
    fun aPageCutInTheMiddleOfALineDoesNotDrawOverItsNeighbor() {
        val folder = temp.newFolder()
        val output = temp.newFile()
        part(folder, 1, "BT ET 9 w 20 20 m 180 80 l 900 20 l 20 90 l", "BT ET")
        layout(folder, output, config(rows = 1, cols = 2, marginMm = 10, drawFrame = true))
        val slot = checkNotNull(cells(output)[1].slot)
        val document = MuPdfStart.document(output.path)
        val picture = document.loadPage(0).toPixmap(Matrix(1f), ColorSpace.DeviceGray, false)
        fun darkIn(columns: IntRange) = (slot.y.toInt() + 3..(slot.y + slot.height).toInt() - 3).sumOf { row ->
            columns.count { picture.getSample(it, picture.height - 1 - row, 0).toUByte() < 128u }
        }

        assertEquals("inside the empty page", 0, darkIn(slot.x.toInt() + 3..(slot.x + slot.width).toInt() - 3))
        assertTrue("its frame", darkIn(slot.x.toInt() - 1..slot.x.toInt() + 1) > 0)
        picture.destroy()
        document.destroy()
    }

    @Test
    fun theMeasuredContentOfAPageFillsItsCell() {
        val pages = listOf(200f to 100f, 300f to 100f, 200f to 200f)
        val built = build(pages, fitted, crop = mapOf(1 to PdfCropRect(0.5f, 0f, 1f, 1f)), partPages = 2)
        val wide = PageSize.A4.width / 180.0
        val cropped = PageSize.A4.width / 140.0
        val tall = PageSize.A4.height / 2 / 180.0

        assertCell(built.cells[0][0], 0, wide, 0.0, 0.0, wide, -10 * wide, PageSize.A4.height * 0.75 - 50 * wide)
        assertCell(built.cells[0][1], 1, cropped, 0.0, 0.0, cropped, -150 * cropped, PageSize.A4.height * 0.25 - 50 * cropped)
        assertCell(built.cells[1][0], 2, tall, 0.0, 0.0, tall, PageSize.A4.width / 2 - 100 * tall, PageSize.A4.height * 0.75 - 100 * tall)
        val areas = cells(built.output).map { cell -> checkNotNull(cell.box).let { floatArrayOf(it.x, it.y, it.width, it.height) } }
        for ((area, box) in areas.zip(listOf(floatArrayOf(10f, 10f, 180f, 80f), floatArrayOf(150f, 10f, 140f, 80f), floatArrayOf(10f, 10f, 180f, 180f)))) assertArrayEquals(box, area, 0.001f)
    }

    @Test
    fun aPageThatCannotBeMeasuredIsLaidWhole() {
        val folder = temp.newFolder()
        val whole = temp.newFile()
        val output = temp.newFile()
        val warnings = ArrayList<String>()
        val deleting = object : PdfProgress {
            override fun advance(units: Int) = folder.listFiles().orEmpty().forEach { it.delete() }

            override fun idle() = Unit
        }
        part(folder, 1, "0 0 9 9 re f", "0 0 9 9 re f")
        layout(folder, whole, fitted.copy(fitIndividually = false))

        layout(folder, output, fitted, deleting) { message, _ -> warnings += message }

        assertEquals(listOf("MuPDF open failed"), warnings)
        assertEquals(cells(whole).map { it.matrix.toList() to it.box }, cells(output).map { it.matrix.toList() to it.box })
    }

    @Test
    fun aPageThatStopsTheMeasuringIsLaidWholeToo() {
        val folder = temp.newFolder()
        val output = temp.newFile()
        val warnings = ArrayList<String>()
        val last = 105
        val chain = (5..last).map { number ->
            RawPdf.stream(if (number == last) "0 0 9 9 re f" else "/F Do", "/Type/XObject/Subtype/Form/BBox[0 0 200 100]/Resources<</XObject<</F ${number + 1} 0 R>>>>")
        }
        RawPdf.write(
            File(folder, "0001.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>",
            "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 100]/Resources<</XObject<</F 5 0 R>>>>/Contents 4 0 R>>", RawPdf.stream("/F Do"), *chain.toTypedArray()
        )

        layout(folder, output, fitted) { message, _ -> warnings += message }

        assertEquals(listOf("Fit measurement failed on page 1"), warnings)
        assertEquals(NupBox(0f, 0f, 200f, 100f), cells(output).single().box)
    }

    @Test
    fun aStoppedLayoutLeavesNoFileAndNothingOpen() {
        val folder = temp.newFolder()
        val output = temp.newFile()
        for ((number, content) in listOf("BT ET", "BT ET %".padEnd(4_300_000), "BT ET").withIndex()) part(folder, number + 1, content)
        fun steps(stopAt: Int): Int {
            var steps = 0
            layout(folder, output, fitted, object : PdfProgress {
                override fun advance(units: Int) {
                    if (++steps == stopAt) throw CancellationException()
                }

                override fun idle() = Unit
            })
            return steps
        }
        val all = steps(stopAt = 0)

        assertTrue("a large page can be stopped at every block, not only $all times", all > 60)
        assertEquals(emptyList<String>(), openFiles(folder))
        for (stop in listOf(1, 2, 4, all / 2, all)) {
            output.writeText("earlier")
            assertThrows(CancellationException::class.java) { steps(stop) }
            assertFalse("stopped at $stop of $all", output.exists())
            assertEquals(emptyList<String>(), openFiles(folder))
        }
    }

    @Test
    fun whatSeveralPagesUseIsWrittenOnce() {
        val folder = temp.newFolder()
        val output = temp.newFile()
        for (number in 1..2) part(folder, number, "0 Tc /F Do", "0 Tc /F Do 1 w")

        layout(folder, output, config(rows = 1, cols = 1))

        val text = output.readText(Charsets.ISO_8859_1)
        assertEquals("the same font of two parts", 1, text.split("/Helvetica").size - 1)
        assertEquals("a form with private data, once for each part", 2, text.split("/Mine").size - 1)
        assertEquals(4, cells(output).size)
    }

    @Test
    fun aSheetLaidOutAgainAndAgainDoesNotGetDeeper() {
        for ((count, padding) in listOf(300 to 2_000, 40 to 15_000, 600 to 0)) {
            var folder = temp.newFolder()
            part(folder, 1, *Array(count) { "BT ET % $it ".padEnd(padding) })
            val depths = List(8) { round ->
                val next = temp.newFolder()
                val sheets = File(next, "0001.pdf")
                layout(folder, sheets, config(rows = 2, cols = if (round < 6) 2 else 1, drawFrame = true))
                folder = next
                depthOf(sheets)
            }

            assertEquals("$count pages", List(8) { 1 }, depths)
        }
    }

    @Test
    fun aSourceInSeveralPartsGivesTheSameLayout() {
        val pages = List(7) { if (it % 3 == 0) a4 else 300f + it to 200f }
        val cropBoxOf = mapOf(2 to Rectangle(10f, 20f, 150f, 120f))
        for ((rows, cols) in listOf(1 to 1, 2 to 2)) {
            val cfg = config(rows = rows, cols = cols, marginMm = 3)
            val rotation = intArrayOf(0, 1, 2, 3, 0, 1, 2)
            val whole = build(pages, cfg, rotation = rotation, cropBoxOf = cropBoxOf)
            val parted = build(pages, cfg, rotation = rotation, cropBoxOf = cropBoxOf, partPages = 2)

            assertEquals(4, parted.source.layout.parts)
            assertEquals(whole.sizes, parted.sizes)
            assertEquals(whole.cells.map { it.size }, parted.cells.map { it.size })
            whole.cells.flatten().zip(parted.cells.flatten()).forEach { (a, b) -> assertArrayEquals(a, b, 1e-9) }
            assertEquals(whole.pageSizes?.widths?.toList(), parted.pageSizes?.widths?.toList())
            assertEquals(whole.pageSizes?.heights?.toList(), parted.pageSizes?.heights?.toList())
        }
    }

    @Test
    fun theSingleUpPageSizesAreTheSameAsTheSeparateReading() {
        val pages = listOf(a4, 300f to 200f, 100f to 400f, a4, 250f to 250f)
        val cropBoxOf = mapOf(1 to Rectangle(10f, 20f, 150f, 120f), 4 to Rectangle(0f, 0f, 200f, 100f))
        for (landscape in listOf(false, true)) {
            val cfg = config(rows = 1, cols = 1, landscape = landscape)
            val built = build(pages, cfg, cropBoxOf = cropBoxOf)
            val (fallbackW, fallbackH) = PdfPageSizes.fallback(cfg)
            val expected = PdfPageSizes.read(built.source, pages.size, fallbackW, fallbackH, CountingProgress())

            val actual = built.pageSizes!!
            assertArrayEquals(expected.widths, actual.widths, 0f)
            assertArrayEquals(expected.heights, actual.heights, 0f)
        }
    }

    @Test
    fun aMultiUpLayoutCollectsNoPageSizes() {
        val built = build(List(5) { a4 }, config(rows = 2, cols = 2))

        assertNull(built.pageSizes)
    }

    @Test
    fun theBuilderAdvancesOncePerSourcePage() {
        val pages = List(5) { a4 }
        for ((rows, cols) in listOf(1 to 1, 1 to 2, 2 to 2)) {
            val built = build(pages, config(rows = rows, cols = cols))

            assertUnits(pages.size.toLong(), built.units)
        }
    }

    private fun config(
        rows: Int,
        cols: Int,
        marginMm: Int = 0,
        landscape: Boolean = false,
        drawFrame: Boolean = false,
        scale: Boolean = false
    ) = NupConfig(rows, cols, marginMm, landscape, drawFrame, scale, fitIndividually = false)

    private fun build(
        pages: List<Pair<Float, Float>>,
        config: NupConfig,
        rotation: IntArray = IntArray(pages.size),
        position: IntArray = IntArray(pages.size) { 5 },
        crop: Map<Int, PdfCropRect> = emptyMap(),
        cropBoxOf: Map<Int, Rectangle> = emptyMap(),
        partPages: Int = pages.size
    ): Built {
        val dir = temp.newFolder()
        val sourceDir = File(dir, "source_temp").apply { mkdirs() }
        for ((part, chunk) in pages.indices.chunked(partPages).withIndex()) {
            PdfDocument(PdfWriter(File(sourceDir, "${part + 1}".padStart(4, '0') + ".pdf"))).use { pdf ->
                for (index in chunk) {
                    val (width, height) = pages[index]
                    val page = pdf.addNewPage(PageSize(width, height))
                    cropBoxOf[index]?.let { page.setCropBox(it) }
                    PdfCanvas(page).rectangle(10.0, 10.0, (width - 20).toDouble(), (height - 20).toDouble()).fill().release()
                }
            }
        }
        val source = PdfSourceParts.open(sourceDir)
        val output = File(dir, "nup.pdf")
        val progress = CountingProgress()
        val pageSizes = PdfNupBuilder.build(
            source = source,
            outFile = output,
            config = config,
            rotation = rotation,
            position = position,
            crop = crop,
            progressStage = { progress }
        )
        return PdfDocument(PdfReader(output)).use { pdf ->
            val sizes = (1..pdf.numberOfPages).map { pdf.getPage(it).pageSize.let { box -> box.width to box.height } }
            val cells = (1..pdf.numberOfPages).map { number ->
                val values = pdf.getPage(number).pdfObject
                    .getAsDictionary(PdfName.PieceInfo)
                    .getAsDictionary(PdfName("hureelee81reepdf"))
                    .getAsDictionary(PdfName.Private)
                    .getAsDictionary(PdfName("Base"))
                    .getAsArray(PdfName("Cells"))
                (0 until values.size() / 7).map { cell ->
                    DoubleArray(7) { values.getAsNumber(cell * 7 + it).doubleValue() }
                }
            }
            Built(sizes, cells, source, pageSizes, progress.units, output)
        }
    }

    private val fitted = NupConfig(rows = 2, cols = 1, marginMm = 0, isLandscape = false, drawFrame = false, scaleIndividually = true, fitIndividually = true)

    private fun layout(folder: File, output: File, config: NupConfig, progress: PdfProgress = CountingProgress(), warn: (String, Throwable) -> Unit = { _, _ -> }) {
        PdfNupBuilder.build(PdfSourceParts.open(folder), output, config, IntArray(0), IntArray(0), emptyMap(), { progress }, warn)
    }

    private fun part(folder: File, number: Int, vararg contents: String) {
        val pages = contents.indices.map { 5 + 2 * it }
        val objects = contents.zip(pages).flatMap { (content, page) ->
            listOf(
                "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 100]/Resources<</Font<</F0 3 0 R>>/XObject<</F 4 0 R>>>>/Contents ${page + 1} 0 R>>",
                RawPdf.stream(content)
            )
        }
        RawPdf.write(
            File(folder, "000$number.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[${pages.joinToString(" ") { "$it 0 R" }}]/Count ${pages.size}>>",
            "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>",
            RawPdf.stream("1 w", "/Type/XObject/Subtype/Form/BBox[0 0 9 9]/Resources<<>>/PieceInfo<</Mine<</LastModified(D:20260101)/Private 1>>>>/LastModified(D:20260101)"),
            *objects.toTypedArray()
        )
    }

    private fun openFiles(folder: File): List<String> = File("/proc/self/fd").listFiles().orEmpty().map { it.canonicalPath }.filter { folder.path in it }

    private fun cells(file: File): List<PdfEditProjection.Cell> = PdfDocument(PdfReader(file)).use { pdf ->
        (1..pdf.numberOfPages).flatMap { number ->
            val record = checkNotNull(PdfEditProjection.privateData(pdf.getPage(number).pdfObject)).getAsDictionary(PdfName("Base"))
            PdfEditProjection.cells(record)
        }
    }

    private fun depthOf(file: File): Int = PdfDocument(PdfReader(file)).use { pdf -> (1..pdf.numberOfPages).maxOf { depthOf(pdf.getPage(it).pdfObject) } }

    private fun depthOf(owner: PdfDictionary): Int {
        val forms = owner.getAsDictionary(PdfName.Resources)?.getAsDictionary(PdfName.XObject) ?: return 0
        return forms.keySet().mapNotNull(forms::getAsStream).maxOfOrNull { 1 + if (" Do" in String(it.bytes, Charsets.ISO_8859_1)) depthOf(it) else 0 } ?: 0
    }

    private fun contents(file: File): List<String> = PdfDocument(PdfReader(file)).use { pdf ->
        (1..pdf.numberOfPages).map { String(pdf.getPage(it).contentBytes, Charsets.ISO_8859_1) }
    }

    private fun noise(seed: Int): PdfStream = PdfStream(Random(seed).nextBytes(NOISE_BYTES.toInt()), CompressionConstants.NO_COMPRESSION).apply {
        put(PdfName.Type, PdfName.XObject)
        put(PdfName.Subtype, PdfName.Image)
        put(PdfName.Width, PdfNumber(200))
        put(PdfName.Height, PdfNumber(200))
        put(PdfName.ColorSpace, PdfName.DeviceRGB)
        put(PdfName.BitsPerComponent, PdfNumber(8))
    }

    private fun assertCell(actual: DoubleArray, sourceIndex: Int, vararg matrix: Double) {
        assertEquals(sourceIndex.toDouble(), actual[0], 0.0)
        assertArrayEquals(matrix, actual.copyOfRange(1, 7), 0.01)
    }

    private fun assertUnits(expected: Long, actual: Long) {
        assertEquals(expected, actual)
    }

    private class CountingProgress : PdfProgress {
        var units = 0L

        override fun advance(units: Int) {
            this.units += units
        }

        override fun idle() = Unit
    }

    private companion object {
        const val NOISE_BYTES = 200L * 200 * 3
    }
}
