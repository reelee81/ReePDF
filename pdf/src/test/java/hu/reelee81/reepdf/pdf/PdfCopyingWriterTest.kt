package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.geom.Rectangle
import com.itextpdf.kernel.pdf.CompressionConstants
import com.itextpdf.kernel.pdf.EncryptionConstants
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfNumber
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfPage
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfVersion
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.WriterProperties
import com.itextpdf.kernel.pdf.layer.PdfLayer
import com.itextpdf.kernel.pdf.xobject.PdfFormXObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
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

class PdfCopyingWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val writers = mapOf(
        "plain" to { path: String -> PdfIo.copyingWriter(path) },
        "sharing" to { path: String -> PdfIo.sharingWorkFileWriter(path) },
        "not read again" to { path: String -> PdfIo.sharingWorkFileWriter(path, readableCopies = false) },
        "same source" to { path: String -> PdfIo.sameSourceWriter(path) },
        "sharing switched off" to { path: String -> PdfIo.sharingWorkFileWriter(path).also { (it as PdfSharingWriter).sharing = false } },
        "with a password" to { path: String -> PdfIo.sameSourceWriter(path, locked(PdfIo.writerProperties())) }
    )

    @Test
    fun aLargeImageIsWrittenAsSoonAsItIsCopied() {
        val source = source { pdf, page ->
            val form = PdfFormXObject(Rectangle(100f, 100f)).apply { makeIndirect(pdf) }.pdfObject
            form.setData(noise(LARGE), false)
            put(form, INNER to image(pdf, noise(LARGE + 1)))
            put(page.pdfObject, KEPT to image(pdf, noise(LIMIT)), WRITTEN to image(pdf, noise(LIMIT + 1)), FORM to form)
        }
        for ((name, writer) in writers) {
            val out = copy(source, writer) { dest, _ ->
                val page = dest.getPage(1).pdfObject
                assertTrue(name, stream(page, WRITTEN).isFlushed)
                assertFalse(name, stream(page, KEPT).isFlushed)
                assertFalse(name, stream(page, FORM).isFlushed)
                assertTrue(name, stream(stream(page, FORM), INNER).isFlushed)
            }
            read(out) { pdf ->
                val page = pdf.getPage(1).pdfObject
                assertArrayEquals(name, noise(LIMIT + 1), stream(page, WRITTEN).bytes)
                assertArrayEquals(name, noise(LIMIT), stream(page, KEPT).bytes)
                assertArrayEquals(name, noise(LARGE), stream(page, FORM).bytes)
                assertArrayEquals(name, noise(LARGE + 1), stream(stream(page, FORM), INNER).bytes)
            }
        }
    }

    @Test
    fun theObjectAskedForStaysOpenAndOnlyWhatComesWithItIsWritten() {
        val source = source { pdf, page ->
            put(page.pdfObject, WRITTEN to image(pdf, noise(LARGE)).apply { put(PdfName.SMask, image(pdf, noise(LARGE + 1))) })
        }
        for ((name, writer) in writers) {
            val out = copy(source, writer) { dest, src ->
                val page = src.getPage(1).pdfObject
                assertThrows(name, IllegalStateException::class.java) {
                    page.getAsDictionary(PdfName.Resources).copyTo(dest, true) { _, key, _ -> check(key != WRITTEN).let { true } }
                }
                val copy = stream(page, WRITTEN).copyTo(dest, true) as PdfStream
                assertFalse(name, copy.isFlushed)
                assertTrue(name, copy.getAsStream(PdfName.SMask).isFlushed)
                copy.put(OWN, PdfNumber(7))
                put(dest.addNewPage(PageSize.A6).pdfObject, WRITTEN to copy)
            }
            read(out) { pdf ->
                val image = stream(pdf.getPage(2).pdfObject, WRITTEN)
                assertEquals(name, 7, image.getAsNumber(OWN).intValue())
                assertArrayEquals(name, noise(LARGE), image.bytes)
                assertArrayEquals(name, noise(LARGE + 1), image.getAsStream(PdfName.SMask).bytes)
            }
        }
    }

    @Test
    fun anImageOnALayerKeepsItsLayerInTheListOfLayers() {
        for ((name, writer) in writers) for (size in listOf(100, LARGE)) {
            val source = source { pdf, page ->
                val layer = PdfLayer("Map", pdf)
                PdfLayer("Elsewhere", pdf)
                put(page.pdfObject, WRITTEN to image(pdf, noise(size)).apply { put(PdfName.OC, layer.pdfObject) })
            }
            read(copy(source, writer)) { pdf ->
                val image = stream(pdf.getPage(1).pdfObject, WRITTEN)
                val listed = pdf.catalog.pdfObject.getAsDictionary(PdfName.OCProperties).getAsArray(PdfName.OCGs)
                assertEquals("$name, $size bytes", listOf(image.getAsDictionary(PdfName.OC).indirectReference), listed.map { it.indirectReference })
                assertArrayEquals("$name, $size bytes", noise(size), image.bytes)
            }
        }
    }

    @Test
    fun whatALargeImageLeadsToIsWrittenOnceAndStaysWhole() {
        val source = source { pdf, page ->
            val image = image(pdf, noise(LARGE)).apply {
                put(PdfName.SMask, image(pdf, noise(LARGE + 1)))
                put(PdfName.ColorSpace, PdfArray(listOf(PdfName.ICCBased, PdfStream(noise(500)).makeIndirect(pdf))).makeIndirect(pdf))
                put(PdfName.DecodeParms, PdfDictionary().makeIndirect(pdf))
            }
            for (holder in listOf(page, pdf.addNewPage(PageSize.A6))) put(holder.pdfObject, WRITTEN to image)
        }
        for ((name, writer) in writers) {
            read(copy(source, writer)) { pdf ->
                val images = (1..2).map { stream(pdf.getPage(it).pdfObject, WRITTEN) }
                assertEquals(name, 1, images.map { it.indirectReference }.distinct().size)
                assertArrayEquals(name, noise(LARGE), images[0].bytes)
                assertArrayEquals(name, noise(LARGE + 1), images[0].getAsStream(PdfName.SMask).bytes)
                assertArrayEquals(name, noise(500), images[0].getAsArray(PdfName.ColorSpace).getAsStream(1).bytes)
                assertEquals(name, 2, images(pdf))
            }
        }
    }

    @Test
    fun imagesLeadingToEachOtherAreWrittenOnlyWhenTheyAreWhole() {
        val source = source { pdf, page ->
            val first = image(pdf, noise(LARGE))
            val second = image(pdf, noise(LARGE + 1))
            first.put(PdfName.SMask, second)
            second.put(PdfName.SMask, first)
            put(page.pdfObject, WRITTEN to first, KEPT to second)
        }
        for ((name, writer) in writers) {
            read(copy(source, writer)) { pdf ->
                val page = pdf.getPage(1).pdfObject
                for ((key, other, size) in listOf(Triple(WRITTEN, KEPT, LARGE), Triple(KEPT, WRITTEN, LARGE + 1))) {
                    assertArrayEquals(name, noise(size), stream(page, key).bytes)
                    assertEquals(name, stream(page, other).bytes.size, stream(page, key).getAsStream(PdfName.SMask).bytes.size)
                }
            }
        }
    }

    @Test
    fun everyKindOfImageIsWrittenAsFromMemory() {
        val source = source { pdf, page ->
            val name = PdfName("DCTDecode").makeIndirect(pdf)
            val parameters = PdfDictionary().apply { put(PdfName.Predictor, PdfNumber(1)) }
            val mask = image(pdf, noise(LARGE + 1))
            val images = listOf(
                emptyMap(),
                mapOf(PdfName.Filter to PdfName.FlateDecode, PdfName.DecodeParms to parameters),
                mapOf(PdfName.Filter to name),
                mapOf(PdfName.Filter to PdfArray(listOf(PdfName.ASCIIHexDecode, PdfName.FlateDecode)), PdfName.DecodeParms to PdfArray(listOf(PdfDictionary(), parameters))),
                mapOf(PdfName.Filter to PdfArray(listOf(PdfName.FlateDecode)).makeIndirect(pdf), PdfName.DecodeParms to PdfDictionary().makeIndirect(pdf)),
                mapOf(PdfName.SMask to mask),
                mapOf(PdfName.Mask to mask, PdfName.Filter to PdfName.JBIG2Decode)
            ).mapIndexed { index, entries -> PdfName("Image$index") to image(pdf, noise(LARGE + 10 + index)).apply { for ((key, value) in entries) put(key, value) } }
            for (holder in listOf(page, pdf.addNewPage(PageSize.A6))) put(holder.pdfObject, *images.toTypedArray())
        }
        for ((name, writer) in writers) read(assertAsFromMemory(name, writer, source)) { pdf ->
            for (index in 0..6) assertRaw(name, noise(LARGE + 10 + index), stream(pdf.getPage(2).pdfObject, PdfName("Image$index")), isPacked = index in listOf(0, 5))
            assertEquals(name, 8, images(pdf))
        }
    }

    @Test
    fun aFilterSharedByStreamsGoesIntoEachOfThemOnlyWhereTheFileIsLocked() {
        val sizes = List(8) { if (it in listOf(4, 6)) LARGE + it else 100 + it }
        val source = source { pdf, page ->
            val shared = PdfName("DCTDecode").makeIndirect(pdf)
            val filters = listOf(shared, PdfArray(listOf(PdfName.DCTDecode)).makeIndirect(pdf), PdfArray(listOf(PdfName.ASCIIHexDecode, shared)), PdfArray().makeIndirect(pdf))
            val streams = sizes.mapIndexed { index, size ->
                val stream = image(pdf, noise(size)).apply { put(PdfName.Filter, filters[index % 4]) }
                if (index % 3 == 1) stream.put(PdfName.Subtype, PdfName.Form)
                PdfName("Stream$index") to stream
            }
            put(page.pdfObject, *streams.toTypedArray())
        }
        val expected = listOf(listOf(PdfName.DCTDecode), listOf(PdfName.DCTDecode), listOf(PdfName.ASCIIHexDecode, PdfName.DCTDecode), emptyList())
        for ((name, writer) in writers) read(copy(source, writer)) { pdf ->
            for ((index, size) in sizes.withIndex()) {
                val copy = stream(pdf.getPage(1).pdfObject, PdfName("Stream$index"))
                val filter = copy.get(PdfName.Filter)
                val parts = if (filter is PdfArray) List(filter.size()) { filter.get(it) } else listOf(filter)
                assertEquals("$name, $index", expected[index % 4], parts)
                assertEquals("$name, $index", name != "with a password", (parts + filter).any { it.indirectReference != null })
                assertArrayEquals("$name, $index", noise(size), copy.getBytes(false))
            }
        }
    }

    @Test
    fun aWrongLengthIsCorrectedOnceAndTheImageStaysOne() {
        val sound = source { pdf, page ->
            val image = image(pdf, noise(LARGE))
            for (holder in listOf(page, pdf.addNewPage(PageSize.A6))) put(holder.pdfObject, WRITTEN to image)
        }
        for (length in listOf("/Length ${LARGE + 7}", "/Length ${LARGE - 9}", "/Length ${LARGE * 3}", "/Longer $LARGE", "/Length 000100")) {
            val damaged = changed(sound, "/Length $LARGE", length)
            for ((name, writer) in writers) read(assertAsFromMemory("$name, $length", writer, damaged, isReadWhole = true)) { pdf ->
                for (number in 1..2) assertArrayEquals("$name, $length", noise(LARGE), stream(pdf.getPage(number).pdfObject, WRITTEN).bytes)
                assertEquals("$name, $length", 1, images(pdf))
            }
        }
    }

    @Test
    fun theWordAfterAnImageMayStandInFourWays() {
        val content = noise(LARGE).also { it[LARGE - 1] = '\r'.code.toByte() }
        val source = source { pdf, page -> put(page.pdfObject, WRITTEN to image(pdf, content)) }
        val length = "/Length $LARGE"
        val end = "endstream"
        for ((from, to) in listOf(length to length, length to "/Length ${LARGE + 1}", length to "/Length ${LARGE - 1}", "\n$end" to "\r$end")) {
            for ((name, writer) in writers) assertAsFromMemory("$name, $to", writer, changed(source, from, to))
        }
    }

    @Test
    fun theFileMayStartLateAndALockedOneIsReadInMemory() {
        val properties = locked(WriterProperties())
        val fill = { pdf: PdfDocument, page: PdfPage -> put(page.pdfObject, WRITTEN to image(pdf, noise(LARGE))) }
        val late = temp.newFile().apply { writeBytes("garbage\n".toByteArray() + source(fill = fill).readBytes()) }
        for ((name, writer) in writers) for ((file, isLocked) in listOf(late to false, source(properties, fill) to true)) {
            read(assertAsFromMemory(name, writer, file, isReadWhole = isLocked)) { pdf ->
                assertArrayEquals(name, noise(LARGE), stream(pdf.getPage(1).pdfObject, WRITTEN).bytes)
            }
        }
    }

    @Test
    fun aFileOpenedAgainIsNotReadWholeEither() {
        val source = source { pdf, page -> put(page.pdfObject, WRITTEN to image(pdf, noise(LARGE)), KEPT to image(pdf, noise(LARGE + 1))) }
        for ((name, writer) in writers) read(assertAsFromMemory(name, writer, source, source, source)) { pdf ->
            for (number in 1..3) assertArrayEquals(name, noise(LARGE), stream(pdf.getPage(number).pdfObject, WRITTEN).bytes)
            assertEquals(name, if (name in listOf("plain", "sharing switched off")) 6 else 2, images(pdf))
        }
    }

    @Test
    fun aCopyAskedForInBetweenIsTheOneTheLaterPagesGet() {
        val source = source { pdf, page ->
            val first = image(pdf, noise(LARGE))
            val second = image(pdf, noise(LARGE + 1)).apply { put(PdfName.SMask, first) }
            first.put(PdfName.SMask, second)
            for (holder in listOf(page, pdf.addNewPage(PageSize.A6))) put(holder.pdfObject, WRITTEN to first, KEPT to second)
        }
        for ((name, writer) in writers) for (asAnother in listOf(true, false)) for (pagesFirst in 0..2) {
            assertAsFromMemory("$name, $asAnother, $pagesFirst", writer, source, isReadWhole = if (asAnother) true else false.takeIf { pagesFirst > 0 }) { dest, src ->
                if (pagesFirst > 0) src.copyPagesTo(1, pagesFirst, dest)
                put(dest.addNewPage(PageSize.A6).pdfObject, WRITTEN to stream(src.getPage(1).pdfObject, WRITTEN).copyTo(dest, asAnother))
                if (pagesFirst < 2) src.copyPagesTo(pagesFirst + 1, 2, dest)
            }
        }
    }

    @Test
    fun aReferenceLeadingNowhereBecomesNothing() {
        val source = source { pdf, page ->
            put(page.pdfObject, WRITTEN to image(pdf, noise(LARGE)).apply { put(PdfName.SMask, image(pdf, noise(100))) })
        }
        for ((name, writer) in writers) assertAsFromMemory(name, writer, source) { dest, src ->
            (stream(src.getPage(1).pdfObject, WRITTEN).get(PdfName.SMask, false) as PdfIndirectReference).setFree()
            val resources = src.getPage(1).pdfObject.getAsDictionary(PdfName.Resources)
            dest.addNewPage(PageSize.A6).pdfObject.put(PdfName.Resources, resources.copyTo(dest, true))
        }
    }

    @Test
    fun anImageLeftHalfCopiedDoesNotNeedItsFileAnyMore() {
        val source = source { pdf, page ->
            val image = image(pdf, noise(LARGE)).apply { put(PdfName.SMask, image(pdf, noise(LARGE + 1))) }
            put(page.pdfObject, WRITTEN to image, KEPT to image(pdf, noise(LARGE + 2)))
        }
        for ((name, writer) in writers) {
            assertAsFromMemory(name, writer, source) { dest, src ->
                assertThrows(name, IllegalStateException::class.java) {
                    src.getPage(1).pdfObject.getAsDictionary(PdfName.Resources).copyTo(dest, true) { _, key, _ -> check(key != PdfName.SMask).let { true } }
                }
                src.copyPagesTo(1, 1, dest)
            }
        }
    }

    @Test
    fun nothingKeepsAClosedFile() {
        val source = source { pdf, page -> put(page.pdfObject, WRITTEN to image(pdf, noise(LARGE)), KEPT to image(pdf, noise(100))) }
        for ((name, writer) in writers) PdfDocument(writer(temp.newFile().absolutePath)).use { dest ->
            fun copied(): WeakReference<PdfDocument> = PdfDocument(PdfReader(source)).use { src ->
                src.copyPagesTo(1, 1, dest)
                PdfCopySupport.flushCopiedObjects(dest, src)
                WeakReference(src)
            }
            val closed = copied()
            repeat(100) {
                if (closed.get() != null) {
                    System.gc()
                    Thread.sleep(10)
                }
            }
            assertNull(name, closed.get())
        }
    }

    @Test
    fun aPartOfAFileHasItsSizeAndItsBytes() {
        val source = source { pdf, page -> put(page.pdfObject, WRITTEN to image(pdf, noise(LIMIT + 1)), KEPT to image(pdf, noise(LIMIT))) }
        read(source) { pdf ->
            val page = pdf.getPage(1).pdfObject
            assertNull(PdfFileRange.of(stream(page, KEPT)))
            assertNull(PdfFileRange.of(PdfStream(noise(LARGE))))
            val content = checkNotNull(PdfFileRange.of(stream(page, WRITTEN)))
            assertEquals(LIMIT + 1, content.size())
            assertArrayEquals(noise(LIMIT + 1), content.toByteArray())
            repeat(2) { assertArrayEquals(noise(LIMIT + 1), ByteArrayOutputStream().also(content::writeTo).toByteArray()) }
        }
        val end = String(source.readBytes(), Charsets.ISO_8859_1).indexOf("\nendstream", LIMIT)
        read(changed(source, "/Length ${LIMIT + 1}", "/Length $end")) { pdf ->
            val changed = stream(pdf.getPage(1).pdfObject, WRITTEN)
            changed.setData(noise(LARGE))
            assertNull(PdfFileRange.of(changed))
        }
    }

    private class Watched(file: File, private val inMemory: Boolean) : PdfReader(file.absolutePath, ReaderProperties().setPassword(PASSWORD)) {
        var largest = 0
            private set

        override fun isEncrypted(): Boolean = inMemory || super.isEncrypted()

        override fun readStreamBytesRaw(stream: PdfStream?): ByteArray? = super.readStreamBytesRaw(stream).also { largest = maxOf(largest, it?.size ?: 0) }
    }

    private fun assertAsFromMemory(
        name: String,
        writer: (String) -> PdfWriter,
        vararg sources: File,
        isReadWhole: Boolean? = false,
        copying: (dest: PdfDocument, src: PdfDocument) -> Unit = { dest, src -> src.copyPagesTo(1, src.numberOfPages, dest) }
    ): File {
        val (fromFile, fromMemory) = listOf(false, true).map { inMemory ->
            val out = temp.newFile()
            var largest = 0
            PdfDocument(writer(out.absolutePath)).use { dest ->
                for (source in sources) {
                    val reader = Watched(source, inMemory)
                    PdfDocument(reader).use { src ->
                        copying(dest, src)
                        PdfCopySupport.flushCopiedObjects(dest, src)
                    }
                    largest = maxOf(largest, reader.largest)
                }
            }
            if (isReadWhole != null) assertEquals("$name, in memory: $inMemory", inMemory || isReadWhole, largest > LIMIT)
            out
        }
        assertEquals(name, objects(fromMemory), objects(fromFile))
        return fromFile
    }

    private fun changed(file: File, from: String, to: String): File {
        val content = String(file.readBytes(), Charsets.ISO_8859_1)
        assertTrue(from, content.contains(from) && from.length == to.length)
        return temp.newFile().apply { writeBytes(content.replace(from, to).toByteArray(Charsets.ISO_8859_1)) }
    }

    private fun objects(file: File): List<String> = read(file) { pdf ->
        val changing = listOf(PdfName.Info, PdfName.Encrypt).mapNotNull { pdf.trailer.getAsDictionary(it)?.indirectReference?.objNumber }
        (1 until pdf.numberOfPdfObjects).filter { it !in changing }.mapNotNull { number ->
            val value = pdf.getPdfObject(number)
            val type = (value as? PdfStream)?.getAsName(PdfName.Type)
            if (type in listOf(PdfName.ObjStm, PdfName.XRef, PdfName.Metadata)) return@mapNotNull null
            val content = (value as? PdfStream)?.getBytes(false)
            "$number: $value, ${content?.size} bytes, ${content?.contentHashCode()}"
        }
    }

    private fun images(pdf: PdfDocument): Int =
        (1 until pdf.numberOfPdfObjects).count { (pdf.getPdfObject(it) as? PdfStream)?.getAsName(PdfName.Subtype) == PdfName.Image }

    private fun assertRaw(name: String, expected: ByteArray, image: PdfStream, isPacked: Boolean) =
        assertArrayEquals(name, expected, if (isPacked) image.bytes else image.getBytes(false))

    private fun locked(properties: WriterProperties): WriterProperties = properties
        .setPdfVersion(PdfVersion.PDF_2_0)
        .setStandardEncryption(PASSWORD, PASSWORD, 0, EncryptionConstants.ENCRYPTION_AES_256, null)

    private fun source(properties: WriterProperties = WriterProperties(), fill: (PdfDocument, PdfPage) -> Unit): File {
        val file = temp.newFile()
        PdfDocument(PdfWriter(file.absolutePath, properties)).use { pdf -> fill(pdf, pdf.addNewPage(PageSize.A6)) }
        return file
    }

    private fun copy(source: File, writer: (String) -> PdfWriter, look: (dest: PdfDocument, src: PdfDocument) -> Unit = { _, _ -> }): File {
        val out = temp.newFile()
        PdfDocument(writer(out.absolutePath)).use { dest ->
            PdfDocument(PdfReader(source)).use { src ->
                src.copyPagesTo(1, src.numberOfPages, dest)
                look(dest, src)
                PdfCopySupport.flushCopiedObjects(dest, src)
            }
        }
        return out
    }

    private fun <T> read(file: File, block: (PdfDocument) -> T): T =
        PdfDocument(PdfReader(file.absolutePath, ReaderProperties().setPassword(PASSWORD))).use(block)

    private fun image(pdf: PdfDocument, content: ByteArray): PdfStream = PdfStream(content, CompressionConstants.NO_COMPRESSION).apply {
        put(PdfName.Type, PdfName.XObject)
        put(PdfName.Subtype, PdfName.Image)
        put(PdfName.Width, PdfNumber(content.size))
        put(PdfName.Height, PdfNumber(1))
        makeIndirect(pdf)
    }

    private fun put(holder: PdfDictionary, vararg xObjects: Pair<PdfName, PdfObject>) {
        val resources = holder.getAsDictionary(PdfName.Resources) ?: PdfDictionary().also { holder.put(PdfName.Resources, it) }
        resources.put(PdfName.XObject, PdfDictionary().apply { for ((name, value) in xObjects) put(name, value) })
    }

    private fun stream(holder: PdfDictionary, name: PdfName): PdfStream =
        holder.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.XObject).getAsStream(name)

    private fun noise(size: Int): ByteArray = Random(size).nextBytes(size)

    private companion object {
        const val LIMIT = PdfCopyingWriter.MAX_KEPT_IMAGE_BYTES
        const val LARGE = 300_000
        val PASSWORD = "secret".toByteArray()
        val WRITTEN = PdfName("Written")
        val KEPT = PdfName("Kept")
        val INNER = PdfName("Inner")
        val FORM = PdfName("Form")
        val OWN = PdfName("Own")
    }
}
