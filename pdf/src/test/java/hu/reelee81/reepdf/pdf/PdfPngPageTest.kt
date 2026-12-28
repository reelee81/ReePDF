package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.Deflater
import java.util.zip.InflaterInputStream
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

class PdfPngPageTest {
    @get:Rule
    val temp = TemporaryFolder()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(30)

    @Test
    fun everyKindOfPictureIsDrawnOnWhiteToThePixel() {
        var pictures = 0
        for ((width, height) in listOf(1 to 1, 3 to 9, 8 to 8, 37 to 29)) {
            for ((type, depths) in TestPng.DEPTHS) for (depth in depths) for (interlaced in listOf(false, true)) {
                val keys = if (type == TestPng.GRAY_ALPHA || type == TestPng.RGB_ALPHA) listOf(false) else listOf(false, true)
                for (keyed in keys) for (filter in listOf(0, 1, 2, 3, 4, null)) {
                    val png = TestPng(width, height, type, depth, interlaced, keyed, filter)
                    val drawn = drawn(png.bytes())
                    assertDrawn("$width x $height, type $type, depth $depth, interlaced $interlaced, keyed $keyed, filter $filter", png, drawn)
                    pictures++
                }
            }
        }
        assertEquals(1248, pictures)
    }

    @Test
    fun aGrayPictureStaysGrayAndAPaletteStaysAPalette() {
        for ((type, depths) in TestPng.DEPTHS) for (depth in depths) {
            val image = drawn(TestPng(9, 5, type, depth).bytes()).bands.single()
            assertEquals("depth of type $type at $depth", minOf(depth, 8), image.depth)
            when (type) {
                TestPng.GRAY, TestPng.GRAY_ALPHA -> assertEquals(PdfName.DeviceGray, image.colors)
                TestPng.PALETTE -> {
                    assertEquals(listOf(PdfName.Indexed, PdfName.DeviceRGB), (image.colors as PdfArray).take(2))
                    assertEquals((1 shl depth) - 1, image.colors.getAsNumber(2).intValue())
                }
                else -> assertEquals(PdfName.DeviceRGB, image.colors)
            }
        }
    }

    @Test
    fun aRowKeepsItsOwnFilter() {
        for ((type, depths) in TestPng.DEPTHS) for (depth in depths) {
            assertEquals(List(23) { it % 5 }, drawn(TestPng(9, 23, type, depth).bytes()).bands.single().filters)
        }
        assertEquals(List(23) { 4 }, drawn(TestPng(9, 23, TestPng.RGB, 8, interlaced = true).bytes()).bands.single().filters)
    }

    @Test
    fun aTallPictureIsCutIntoBandsWithoutAGapOrAnOverlap() {
        for ((size, heights) in listOf(
            (5 to 5000) to listOf(2048, 2048, 904), (3000 to 710) to listOf(699, 11), (8411 to 260) to listOf(256, 4), (1024 to 2048) to listOf(2048)
        )) {
            for (interlaced in listOf(false, true)) {
                val png = TestPng(size.first, size.second, TestPng.GRAY, 1, interlaced)
                val drawn = drawn(png.bytes())
                assertEquals(heights, drawn.bands.map { it.height })
                assertEquals(heights.runningFold(0, Int::plus).dropLast(1), drawn.bands.map { it.top })
                assertDrawn("$size, interlaced $interlaced", png, drawn)
            }
        }
    }

    @Test
    fun aPictureOfManyPiecesIsDrawnToThePixel() {
        for ((type, interlaced) in listOf(TestPng.RGB to false, TestPng.RGB_ALPHA to true)) {
            val png = TestPng(1100, 1950, type, 8, interlaced)
            val drawn = drawn(png.bytes())
            assertEquals(listOf(1906, 44), drawn.bands.map { it.height })
            assertDrawn("type $type, interlaced $interlaced", png, drawn)
        }
    }

    @Test
    fun aPictureCutInTheMiddleOfAPieceKeepsItsWholeRows() {
        val png = TestPng(1100, 1000, TestPng.RGB, 8)
        for (rows in listOf(100, 159, 400, 999)) {
            val cut = TestPng.compressed(png.lines.take(rows) + png.lines[rows].copyOf(1000))
            assertCut("$rows rows", png, rows, drawn(png.bytes(data = listOf(cut))))
        }
    }

    @Test
    fun aPictureIsTheSameHoweverLateAWorkerIs() {
        val file = file(TestPng(1100, 1950, TestPng.RGB, 8).bytes())
        assertTrue(write(file))
        val expected = streams()
        val calls = AtomicInteger()
        repeat(5) {
            assertTrue(write(file, compressor { Thread.sleep(calls.getAndIncrement() * 7L % 5) }) {})
            assertEquals(expected, streams())
        }
    }

    @Test
    fun theFaultOfAWorkerStopsTheConversion() {
        val file = file(TestPng(1100, 1950, TestPng.RGB, 8).bytes())
        val fault = OutOfMemoryError("full")
        for (faulty in listOf(1, 40, 110)) {
            val calls = AtomicInteger()
            val failing = compressor { if (calls.incrementAndGet() == faulty) throw fault }
            assertSame(fault, assertThrows(OutOfMemoryError::class.java) { write(file, failing) {} })
        }
    }

    @Test
    fun theDataMayComeInAnyNumberOfPieces() {
        val png = TestPng(37, 29, TestPng.RGB, 8)
        val data = TestPng.compressed(png.lines)
        for (size in listOf(1, 7, 700)) {
            val pieces = data.toList().chunked(size).flatMap { listOf(ByteArray(0), it.toByteArray(), ByteArray(0)) }
            assertDrawn("pieces of $size", png, drawn(png.bytes(data = pieces)))
        }
        val others = TestPng.chunk(UNKNOWN_CHUNK, ByteArray(300_000) { it.toByte() }) + TestPng.chunk(UNKNOWN_CHUNK, ByteArray(0))
        assertDrawn("other chunks before the data", png, drawn(png.bytes(colors = others)))
    }

    @Test
    fun theTransparentColorIsReadAsDeepAsThePictureIs() {
        for ((type, depth, count) in listOf(Triple(TestPng.GRAY, 1, 1), Triple(TestPng.GRAY, 4, 1), Triple(TestPng.GRAY, 8, 1), Triple(TestPng.RGB, 8, 3))) {
            val png = TestPng(16, 16, type, depth, keyed = true)
            val own = png.transparency
            val overfull = ByteArray(own.size) { if (it % 2 == 0) 0x5A else (own[it].toInt() or (0xFF shl depth)).toByte() }
            assertEquals(count * 2, own.size)
            assertDrawn("type $type, depth $depth", png, drawn(png.bytes(colors = TestPng.chunk(TestPng.TRANSPARENCY_CHUNK, overfull))))
        }
    }

    @Test
    fun aTransparencyThatDoesNotFitThePictureIsLeftOut() {
        for (type in listOf(TestPng.GRAY, TestPng.RGB, TestPng.GRAY_ALPHA, TestPng.RGB_ALPHA)) {
            val png = TestPng(9, 5, type, 8)
            val color = png.firstColor()
            val sizes = if (type == TestPng.GRAY || type == TestPng.RGB) listOf(1, 257) else listOf(1, color.size, 257)
            for (size in sizes) {
                val content = ByteArray(size) { color[it % color.size] }
                assertDrawn("type $type, $size bytes", png, drawn(png.bytes(colors = TestPng.chunk(TestPng.TRANSPARENCY_CHUNK, content))))
            }
        }
    }

    @Test
    fun aPaletteWithAPartOfAColorAtItsEndKeepsItsWholeColors() {
        val png = TestPng(9, 5, TestPng.PALETTE, 4)
        assertDrawn("two bytes more", png, drawn(png.bytes(colors = TestPng.chunk(TestPng.PALETTE_CHUNK, png.palette + byteArrayOf(1, 2)))))
    }

    @Test
    fun theDataEndsWhereAnotherChunkBegins() {
        val png = TestPng(200, 300, TestPng.RGB, 8)
        val data = TestPng.compressed(png.lines)
        val drawn = drawn(png.bytes(data = listOf(data.copyOf(data.size / 2))) + TestPng.chunk(UNKNOWN_CHUNK, data.copyOfRange(data.size / 2, data.size)))
        val rows = drawn.bands.sumOf { it.height }
        assertTrue("$rows rows", rows in 1 until png.height)
        assertCut("half of the data", png, rows, drawn)
    }

    @Test
    fun aColorProfileComesAlongWhereItFitsTheColors() {
        val rgb = profile("RGB ")
        val gray = profile("GRAY")
        val boastful = rgb.copyOf().also { it[0] = 0x7F }
        fun band(type: Int, content: ByteArray): Band {
            val png = TestPng(9, 5, type, 8)
            val withProfile = png.header() + TestPng.chunk(TestPng.PROFILE_CHUNK, content)
            return drawn(png.bytes(header = withProfile)).also { assertDrawn("type $type", png, it) }.bands.single()
        }

        for ((type, fitting) in listOf(
            TestPng.RGB to rgb, TestPng.RGB_ALPHA to rgb, TestPng.GRAY to gray, TestPng.GRAY_ALPHA to gray, TestPng.PALETTE to rgb, TestPng.RGB to boastful
        )) {
            assertArrayEquals("type $type", fitting, band(type, named(fitting)).profile)
        }
        for (unfit in listOf(named(gray), named(rgb).copyOf(60), named(rgb.copyOf(100)), named(ByteArray(3)), byteArrayOf(1, 2, 3), ByteArray(0))) {
            assertEquals(PdfName.DeviceRGB, band(TestPng.RGB, unfit).colors)
        }
        assertEquals(PdfName.DeviceGray, band(TestPng.GRAY, named(rgb)).colors)
        assertNull(band(TestPng.PALETTE, named(gray)).profile)
    }

    @Test
    fun aCutPictureKeepsItsWholeRowsOverWhite() {
        for ((type, depth) in listOf(TestPng.GRAY to 1, TestPng.RGB to 8, TestPng.PALETTE to 4, TestPng.RGB_ALPHA to 8)) {
            val png = TestPng(37, 29, type, depth)
            val cut = TestPng.compressed(png.lines.take(11) + png.lines[11].copyOf(2))
            assertCut("type $type", png, 11, drawn(png.bytes(data = listOf(cut))))
            val unknown = png.lines.mapIndexed { index, line -> if (index == 17) byteArrayOf(9) + line.drop(1) else line }
            assertCut("type $type, unknown filter", png, 17, drawn(png.bytes(data = listOf(TestPng.compressed(unknown)))))
        }

        val png = TestPng(200, 300, TestPng.RGB, 8)
        val whole = png.bytes()
        var before = 0
        for (size in listOf(whole.size / 4, whole.size / 2, whole.size - 100)) {
            val drawn = drawn(whole.copyOf(size))
            val rows = drawn.bands.sumOf { it.height }
            assertTrue("$rows rows of $size bytes", rows in before + 1 until png.height)
            assertCut("$size bytes", png, rows, drawn)
            before = rows
        }
    }

    @Test
    fun aPictureCutInALaterBandKeepsTheBandsBefore() {
        val png = TestPng(5, 5000, TestPng.GRAY, 8)
        for ((rows, heights) in listOf(2500 to listOf(2048, 452), 2048 to listOf(2048), 4096 to listOf(2048, 2048))) {
            val drawn = drawn(png.bytes(data = listOf(TestPng.compressed(png.lines.take(rows)))))
            assertEquals(heights, drawn.bands.map { it.height })
            assertCut("$rows rows", png, rows, drawn)
        }
    }

    @Test
    fun aCutInterlacedPictureKeepsTheRowsThatHaveEveryPixel() {
        val png = TestPng(16, 16, TestPng.RGB, 8, interlaced = true)
        for ((left, rows) in listOf(1 to 15, 3 to 11, 7 to 3, 8 to 1)) {
            assertCut("$left lines left out", png, rows, drawn(png.bytes(data = listOf(TestPng.compressed(png.lines.dropLast(left))))))
        }
        assertFalse(write(file(png.bytes(data = listOf(TestPng.compressed(png.lines.take(3)))))))
    }

    @Test
    fun aPictureWithoutAWholeRowIsNotDrawn() {
        val png = TestPng(37, 29, TestPng.RGB, 8)
        val unknown = byteArrayOf(5) + png.lines[0].drop(1)
        for ((name, data) in mapOf(
            "no data" to listOf(ByteArray(0)), "half a row" to listOf(TestPng.compressed(png.lines[0].copyOf(50))),
            "no compressed data" to listOf(ByteArray(500) { it.toByte() }), "unknown filter" to listOf(TestPng.compressed(listOf(unknown) + png.lines.drop(1)))
        )) {
            assertFalse(name, write(file(png.bytes(data = data))))
        }
        val whole = png.bytes()
        assertFalse("nothing after the length", write(file(whole.copyOf(TestPng.SIGNATURE.size + png.header().size + 8))))
    }

    @Test
    fun aDamagedHeaderIsRefusedWithoutReadingFurther() {
        val png = TestPng(9, 5, TestPng.PALETTE, 4)
        val palette = png.bytes().let { it.copyOfRange(TestPng.SIGNATURE.size + png.header().size, it.size) }
        val valid = TestPng.DEPTHS.flatMap { (type, depths) -> depths.map { type to it } }.toSet()
        for (type in 0..7) for (depth in 0..32) {
            val bytes = png.bytes(header = png.header(type, depth))
            if (type to depth in valid) assertNotNull(PngImage.open(file(bytes))) else assertRefused("type $type, depth $depth", bytes)
        }
        for ((name, header) in mapOf(
            "compression" to png.header(methods = 0x0100), "filtering" to png.header(methods = 0x0001), "interlacing" to png.header(interlacing = 2),
            "no header" to ByteArray(0), "another chunk first" to png.header().also { it[4] = 0x58 }, "longer header" to png.header().also { it[3] = 14 }, "cut header" to png.header().copyOf(12)
        )) {
            assertRefused(name, TestPng.SIGNATURE + header + palette)
        }
        assertRefused("no palette", png.bytes(colors = ByteArray(0)))
        assertRefused("too short palette", png.bytes(colors = TestPng.chunk(TestPng.PALETTE_CHUNK, ByteArray(2))))
        assertRefused("too long palette", png.bytes(colors = TestPng.chunk(TestPng.PALETTE_CHUNK, ByteArray(257 * 3))))
        for (name in listOf(TestPng.PALETTE_CHUNK, TestPng.TRANSPARENCY_CHUNK, TestPng.PROFILE_CHUNK, UNKNOWN_CHUNK)) {
            for (length in listOf(Int.MAX_VALUE, -1, -12, 1000)) {
                assertRefused("$length bytes in $name", TestPng.SIGNATURE + png.header() + TestPng.chunk(name, ByteArray(900), length))
            }
        }
        assertRefused("no data", TestPng.SIGNATURE + png.header())
        assertRefused("only the signature", TestPng.SIGNATURE)
    }

    @Test
    fun aPictureOfAnotherKindIsNotTakenForAPng() {
        assertNull(PngImage.open(file(byteArrayOf(-1, -40, -1, -32, 0, 16, 74, 70, 73, 70))))
        assertNull(PngImage.open(file(TestPng.SIGNATURE.copyOf().also { it[5] = 0 } + ByteArray(100))))
    }

    @Test
    fun aCancelledConversionStopsAtTheNextBand() {
        val png = TestPng(5, 5000, TestPng.GRAY, 8)
        var asked = 0
        assertThrows(CancellationException::class.java) {
            write(file(png.bytes())) { if (++asked == 2) throw CancellationException("cancelled") }
        }
        assertEquals(2, asked)

        asked = 0
        assertTrue(write(file(png.bytes())) { asked++ })
        assertEquals(3, asked)
    }

    private class Band(val top: Int, val height: Int, val depth: Int, val colors: PdfObject, val profile: ByteArray?, val filters: List<Int>)

    private class Drawn(val bands: List<Band>, val pixels: ByteArray)

    private fun file(bytes: ByteArray) = File(temp.root, "picture.png").apply { writeBytes(bytes) }

    private fun write(file: File, ensureActive: () -> Unit = {}): Boolean = checked {
        PdfPngPage.write(checkNotNull(PngImage.open(file)), File(temp.root, "page.pdf"), ensureActive)
    }

    private fun write(file: File, compressor: PngCompressor, ensureActive: () -> Unit): Boolean = checked {
        PdfPngPage.write(checkNotNull(PngImage.open(file)), File(temp.root, "page.pdf"), compressor, ensureActive)
    }

    private fun checked(write: () -> Boolean): Boolean = try {
        TestThreads.noneLeftBy(write)
    } finally {
        assertEquals("files left open", emptyList<String>(), openFiles())
    }

    private fun compressor(before: () -> Unit) = PngCompressor {
        object : Deflater(4, true) {
            override fun deflate(output: ByteArray, off: Int, len: Int, flush: Int): Int {
                before()
                return super.deflate(output, off, len, flush)
            }
        }
    }

    private fun streams(): List<List<Byte>> = PdfDocument(PdfReader(File(temp.root, "page.pdf"))).use { pdf ->
        (1 until pdf.numberOfPdfObjects).mapNotNull { pdf.getPdfObject(it) as? PdfStream }.map { it.getBytes(false).toList() }
    }

    private fun openFiles(): List<String> = File("/proc/self/fd").listFiles().orEmpty()
        .mapNotNull { runCatching { Files.readSymbolicLink(it.toPath()).toString() }.getOrNull() }
        .filter { it.startsWith(temp.root.path) }

    private fun drawn(bytes: ByteArray): Drawn {
        val file = file(bytes)
        assertTrue(write(file))
        val image = checkNotNull(PngImage.open(file))
        return read(image.width, image.height)
    }

    private fun read(width: Int, height: Int): Drawn = PdfDocument(PdfReader(File(temp.root, "page.pdf"))).use { pdf ->
        val page = pdf.getPage(1)
        assertEquals(listOf(1f, width.toFloat(), height.toFloat()), listOf(pdf.numberOfPages.toFloat(), page.pageSize.width, page.pageSize.height))
        assertNull(page.pdfObject.get(PdfName.Group))
        assertNull(page.resources.pdfObject.get(PdfName.ExtGState))
        val pixels = ByteArray(width * height * 3) { -1 }
        val content = String(page.contentBytes, Charsets.ISO_8859_1).trim()
        val bands = PLACED.findAll(content).map { match ->
            val (columns, rows, bottom, name) = match.destructured
            val image = page.resources.pdfObject.getAsDictionary(PdfName.XObject).getAsStream(PdfName(name))
            assertEquals(listOf(columns, rows), listOf(image.getAsNumber(PdfName.Width), image.getAsNumber(PdfName.Height)).map { "${it.intValue()}" })
            assertEquals("$width", columns)
            assertEquals(listOf(PdfName.Image, PdfName.FlateDecode), listOf(image.get(PdfName.Subtype), image.get(PdfName.Filter)))
            for (key in listOf(PdfName.SMask, PdfName.Mask, PdfName.Decode, PdfName.ImageMask)) assertNull(image.get(key))
            val top = height - bottom.toInt() - rows.toInt()
            paint(image, width, top, pixels)
            val colors = image.get(PdfName.ColorSpace)
            Band(top, rows.toInt(), image.getAsNumber(PdfName.BitsPerComponent).intValue(), colors, profile(colors), filters(image))
        }.toList()
        assertEquals("", content.replace(PLACED, "").trim())
        Drawn(bands, pixels)
    }

    private fun paint(image: PdfStream, width: Int, top: Int, pixels: ByteArray) {
        val depth = image.getAsNumber(PdfName.BitsPerComponent).intValue()
        val colors = image.get(PdfName.ColorSpace)
        val indexed = (colors as? PdfArray)?.takeIf { it.getAsName(0) == PdfName.Indexed }
        val palette = indexed?.getAsString(3)?.valueBytes
        val channels = when {
            indexed != null || colors == PdfName.DeviceGray -> 1
            colors is PdfArray -> colors.getAsStream(1).getAsNumber(PdfName.N).intValue()
            else -> 3
        }
        val parameters = image.getAsDictionary(PdfName.DecodeParms)
        assertEquals(
            listOf(15, channels, depth, width),
            listOf(PdfName.Predictor, PdfName.Colors, PdfName.BitsPerComponent, PdfName.Columns).map { parameters.getAsNumber(it).intValue() }
        )
        if (indexed != null) assertEquals((indexed.getAsNumber(2).intValue() + 1) * 3, indexed.getAsString(3).valueBytes.size)
        val rows = TestPng.rows(lines(image), (width * channels * depth + 7) / 8, maxOf(1, channels * depth / 8))
        assertEquals(image.getAsNumber(PdfName.Height).intValue(), rows.size)
        for ((y, row) in rows.withIndex()) for (x in 0 until width) for (color in 0..2) {
            val bit = (x * channels + if (channels == 3) color else 0) * depth
            val value = (row[bit / 8].toInt() and 0xFF shr (8 - depth - bit % 8)) and ((1 shl depth) - 1)
            pixels[((top + y) * width + x) * 3 + color] = palette?.get(value * 3 + color) ?: (value * 0xFF / ((1 shl depth) - 1)).toByte()
        }
    }

    private fun lines(image: PdfStream): ByteArray = InflaterInputStream(image.getBytes(false).inputStream()).readBytes()

    private fun filters(image: PdfStream): List<Int> {
        val lines = lines(image)
        return (lines.indices step lines.size / image.getAsNumber(PdfName.Height).intValue()).map { lines[it].toInt() }
    }

    private fun assertDrawn(name: String, png: TestPng, drawn: Drawn) = assertArrayEquals(name, png.onWhite, drawn.pixels)

    private fun assertCut(name: String, png: TestPng, rows: Int, drawn: Drawn) {
        assertEquals(name, rows, drawn.bands.sumOf { it.height })
        val left = rows * png.width * 3
        assertArrayEquals(name, png.onWhite.copyOf(left) + ByteArray(png.onWhite.size - left) { -1 }, drawn.pixels)
    }

    private fun assertRefused(name: String, bytes: ByteArray) {
        assertThrows(name, IOException::class.java) { PngImage.open(file(bytes)) }
    }

    private fun profile(colors: PdfObject): ByteArray? = when ((colors as? PdfArray)?.getAsName(0)) {
        PdfName.Indexed -> profile(colors.get(1))
        PdfName.ICCBased -> colors.getAsStream(1).bytes
        else -> null
    }

    private fun profile(colors: String) = ByteArray(400) { it.toByte() }.also {
        it.fill(0, 0, 4)
        colors.toByteArray().copyInto(it, 16)
        byteArrayOf(0x61, 0x63, 0x73, 0x70).copyInto(it, 36)
    }

    private fun named(profile: ByteArray): ByteArray = "Display".toByteArray() + byteArrayOf(0, 0) + TestPng.compressed(profile)

    private companion object {
        const val UNKNOWN_CHUNK = 0x74455874
        val PLACED = Regex("""q\s+(\d+) 0 0 (\d+) 0 (\d+) cm\s+/(\w+) Do\s+Q""")
    }
}
