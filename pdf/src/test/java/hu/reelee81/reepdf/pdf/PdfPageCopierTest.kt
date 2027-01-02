package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfReader
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.PdfWriter
import com.itextpdf.kernel.pdf.ReaderProperties
import com.itextpdf.kernel.pdf.WriterProperties
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfPageCopierTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val password = "secret".toByteArray()

    @Test
    fun whatAPageInheritsIsWrittenOnThePage() {
        val source = raw(
            CATALOG,
            "<</Type/Pages/Kids[3 0 R]/Count 1/MediaBox[0 0 200 300]/Rotate 90/Resources<</Font<</F1 5 0 R>>>>>>",
            "<</Type/Pages/Parent 2 0 R/Kids[4 0 R]/Count 1/CropBox[10 10 100 100]>>",
            "<</Type/Page/Parent 3 0 R>>",
            "<</Type/Font/Subtype/Type1/BaseFont/Courier>>"
        )

        opened(copied(source)) { pdf ->
            val page = pdf.getPage(1).pdfObject
            assertEquals("[0 0 200 300]", textOf(page.get(PdfName.MediaBox)))
            assertEquals("[10 10 100 100]", textOf(page.get(PdfName.CropBox)))
            assertEquals(90, page.getAsNumber(PdfName.Rotate).intValue())
            assertEquals(PdfName("Courier"), page.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F1")).get(PdfName.BaseFont))
        }
    }

    @Test
    fun aPageWithoutASizeOrResourcesGetsTheDefaults() {
        opened(copied(raw(CATALOG, PAGES, "<</Parent 2 0 R>>"))) { pdf ->
            assertEquals("[0 0 612 792]", textOf(pdf.getPage(1).pdfObject.get(PdfName.MediaBox)))
            assertEquals(PdfName.Page, pdf.getPage(1).pdfObject.get(PdfName.Type))
            assertTrue(pdf.getPage(1).pdfObject.getAsDictionary(PdfName.Resources).isEmpty)
        }
    }

    @Test
    fun whatBelongsToTheWholeDocumentStaysBehind() {
        val source = raw(CATALOG, PAGES, page("/Annots[4 0 R]/StructParents 3/B[4 0 R]/Tabs/S"), "<</Marker true>>")

        opened(copied(source)) { pdf ->
            val names = pdf.getPage(1).pdfObject.keySet().mapTo(HashSet()) { it.value }
            assertEquals(setOf("Type", "Parent", "MediaBox", "Resources", "Tabs"), names)
            assertFalse((1 until pdf.numberOfPdfObjects).any { (pdf.getPdfObject(it) as? PdfDictionary)?.containsKey(PdfName("Marker")) == true })
        }
        assertEquals(2, Regex("/Parent ").findAll(copied(source).readText(Charsets.ISO_8859_1)).count())
    }

    @Test
    fun emptyAndUnusualNamesAndBinaryStringsAreKept() {
        val text = "\\000\\377\\(\\)\\\\7\\r\\n"
        val long = "Name".repeat(1000)
        val source = raw(CATALOG, PAGES, page("/Extra<</ 4 0 R/A#20B#23 / /#C3#A9#2F ($text)/$long/$long/Last <00FF41>>>"), "<</Found true>>")

        for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
            val extra = pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Extra"))
            assertEquals(setOf("", "A B#", "\u00C3\u00A9/", long, "Last"), extra.keySet().mapTo(HashSet()) { it.value })
            assertEquals(PdfName(long), extra.get(PdfName(long)))
            assertTrue(extra.getAsDictionary(PdfName("")).getAsBool(PdfName("Found")))
            assertEquals(PdfName(""), extra.get(PdfName("A B#")))
            assertArrayEquals(byteArrayOf(0, -1) + "()\\7\r\n".toByteArray(), extra.getAsString(PdfName("\u00C3\u00A9/")).valueBytes)
            assertArrayEquals(byteArrayOf(0, -1, 0x41), extra.getAsString(PdfName("Last")).valueBytes)
        }
    }

    @Test
    fun aReferenceToNothingOrToAnotherPageIsNull() {
        val source = raw(
            CATALOG, "<</Type/Pages/Kids[3 0 R 4 0 R 6 0 R]/Count 3>>", page("/Extra[9 0 R 4 0 R 3 0 R 2 0 R 1 0 R 5 0 R 6 0 R 7 0 R]"), page("/Marker true"),
            "null", "<</Parent 2 0 R/Marker true>>", "<</Type/Page/Marker true>>"
        )

        opened(copied(source, pages = listOf(0))) { pdf ->
            assertEquals("[null null null null null null null null]", textOf(pdf.getPage(1).pdfObject.get(PdfName("Extra"))))
            assertEquals(1, pdf.numberOfPages)
            assertFalse((1 until pdf.numberOfPdfObjects).any { (pdf.getPdfObject(it) as? PdfDictionary)?.containsKey(PdfName("Marker")) == true })
        }
    }

    @Test
    fun objectsThatReferToEachOtherAreCopiedOnce() {
        val source = raw(
            CATALOG, PAGES, page("/Extra 4 0 R/Again 5 0 R"), "<</Next 5 0 R/Own 4 0 R/Name/First>>", "<</Next 4 0 R/Name/Second>>"
        )

        for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
            val first = pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Extra"))
            val second = first.getAsDictionary(PdfName("Next"))
            assertEquals(PdfName("First"), first.get(PdfName.Name))
            assertEquals(PdfName("Second"), second.get(PdfName.Name))
            assertEquals(first.indirectReference, second.getAsDictionary(PdfName("Next")).indirectReference)
            assertEquals(first.indirectReference, first.getAsDictionary(PdfName("Own")).indirectReference)
            assertEquals(second.indirectReference, pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Again")).indirectReference)
        }
    }

    @Test
    fun aStreamIsWholeWhateverItsLengthSays() {
        val content = "0 0 10 10 re f " + "1 0 0 RG ".repeat(40)

        for (length in listOf("${content.length}", "5", "0", "-3", "99999999", "5 0 R", "/None", "null")) {
            val source = raw(CATALOG, PAGES, page("/Contents 4 0 R"), RawPdf.stream(content, length = length), "${content.length}")
            for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
                assertEquals("$mode $length", content.trim(), String(pdf.getPage(1).contentBytes, Charsets.ISO_8859_1).trim())
            }
        }
    }

    @Test
    fun aFilterThatIsNoneIsLeftOut() {
        val plain = "0 0 10 10 re f"
        val packed = "303020313020313020726520663E"

        for (filter in listOf("5", "<</A 1>>", "null", "(Text)", "5 0 R", "6 0 R", "9 0 R")) {
            opened(copied(raw(CATALOG, PAGES, page("/Contents 4 0 R"), RawPdf.stream(plain, "/Filter $filter/DecodeParms<</K 1>>"), "7", "null"))) { pdf ->
                val stream = pdf.getPage(1).getContentStream(0)
                assertEquals(filter, plain, String(stream.bytes, Charsets.ISO_8859_1))
                assertEquals(filter, PdfName.FlateDecode, stream.get(PdfName.Filter))
                assertNull(filter, stream.get(PdfName.DecodeParms))
            }
        }
        for (filter in listOf("/ASCIIHexDecode", "[/ASCIIHexDecode]", "5 0 R", "6 0 R")) for (mode in Mode.entries) {
            val source = raw(CATALOG, PAGES, page("/Contents 4 0 R"), RawPdf.stream(packed, "/Filter $filter"), "/ASCIIHexDecode", "[/ASCIIHexDecode]")
            opened(copied(source, mode)) { pdf -> assertArrayEquals("$mode $filter", packed.toByteArray(), pdf.getPage(1).getContentStream(0).getBytes(false)) }
        }
    }

    @Test
    fun aFilterSharedByTwoStreamsOpensWithAPasswordToo() {
        val source = raw(
            CATALOG, PAGES, page("/Contents[4 0 R 5 0 R]"),
            RawPdf.stream("7120>", "/Filter 6 0 R"), RawPdf.stream("5120>", "/Filter 6 0 R"), "[/ASCIIHexDecode]"
        )

        for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
            assertEquals("$mode", listOf("q ", "Q "), List(2) { String(pdf.getPage(1).getContentStream(it).bytes, Charsets.ISO_8859_1) })
        }
    }

    @Test
    fun aPageThatStandsInThePageTreeItselfIsCopied() {
        val source = raw(CATALOG, "<</Type/Pages/Count 2/Kids[<</Type/Page/MediaBox[0 0 50 60]/Contents 4 0 R>> 3 0 R]>>", page(), RawPdf.stream("q Q"))

        opened(copied(source)) { pdf ->
            assertEquals(2, pdf.numberOfPages)
            assertEquals(50f, pdf.getPage(1).pageSize.width, 0f)
            assertEquals("q Q", String(pdf.getPage(1).contentBytes, Charsets.ISO_8859_1).trim())
        }
    }

    @Test
    fun theObjectsOfAnObjectStreamAreRead() {
        val source = File(temp.root, "packed.pdf")
        PdfDocument(PdfWriter(source.path, WriterProperties().setFullCompressionMode(true))).use { pdf ->
            repeat(3) { pdf.addNewPage().pdfObject.put(PdfName("Extra"), PdfDictionary().apply { put(PdfName.Name, PdfName("N$it")) }.makeIndirect(pdf)) }
        }

        opened(copied(source)) { pdf ->
            assertEquals(List(3) { PdfName("N$it") }, (1..3).map { pdf.getPage(it).pdfObject.getAsDictionary(PdfName("Extra")).get(PdfName.Name) })
        }
    }

    @Test
    fun theLastOfTwoObjectsWithOneNumberCounts() {
        val file = File(temp.root, "twice.pdf")
        file.writeText(
            "%PDF-1.7\n1 0 obj\n$CATALOG\nendobj\n2 0 obj\n$PAGES\nendobj\n3 0 obj\n${page("/Contents 4 0 R")}\nendobj\n" +
                "4 0 obj\n${RawPdf.stream("% old", "/Old true")}\nendobj\n4 0 obj\n${RawPdf.stream("% newer")}\nendobj\ntrailer\n<</Root 1 0 R>>\n",
            Charsets.ISO_8859_1
        )

        opened(copied(file)) { pdf ->
            val content = pdf.getPage(1).getContentStream(0)
            assertEquals("% newer", String(content.bytes, Charsets.ISO_8859_1))
            assertFalse(content.containsKey(PdfName("Old")))
        }
    }

    @Test
    fun aShortChainOfReferencesIsFollowedAndAnEndlessOneIsNull() {
        fun chain(length: Int, end: String) = raw(CATALOG, PAGES, page("/Extra 4 0 R"), *Array(length) { "${it + 5} 0 R" }, end)

        opened(copied(chain(3, "<</Name/End>>"))) { pdf ->
            assertEquals(PdfName("End"), pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Extra")).get(PdfName.Name))
        }
        for ((length, end) in listOf(5000 to "<</Name/End>>", 1 to "4 0 R")) {
            opened(copied(chain(length, end))) { pdf -> assertNull(pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Extra"))) }
        }
    }

    @Test
    fun twoWaysToOneObjectLeadToOneCopy() {
        val source = raw(CATALOG, PAGES, page("/Extra[4 0 R 5 0 R 6 0 R]"), "6 0 R", "4 0 R", "<<$LAYER/Name/End>>")

        for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
            val found = pdf.getPage(1).pdfObject.getAsArray(PdfName("Extra")).let { array -> (0..2).map { array.getAsDictionary(it).indirectReference.objNumber } }
            assertEquals(1, found.distinct().size)
        }
    }

    @Test(timeout = 20_000)
    fun twoWaysToOneObjectLeadToOneCopyHoweverDeepTheyAre() {
        for (depth in listOf(99, 100, 101, 200)) for (early in listOf("", "/Early ${depth + 6} 0 R")) {
            val source = raw(
                CATALOG, PAGES, page("/Extra 4 0 R$early"), *Array(depth - 1) { "<</Next ${it + 5} 0 R>>" }, "[${depth + 4} 0 R ${depth + 6} 0 R ${depth + 5} 0 R]",
                "${depth + 5} 0 R", "${depth + 6} 0 R", "<<$LAYER/Again ${depth + 4} 0 R>>"
            )

            for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
                val page = pdf.getPage(1).pdfObject
                var last = page.getAsDictionary(PdfName("Extra"))
                repeat(depth - 2) { last = last.getAsDictionary(PdfName("Next")) }
                val ways = last.getAsArray(PdfName("Next")).let { array -> (0..2).map(array::getAsDictionary) } + listOfNotNull(page.getAsDictionary(PdfName("Early")))
                assertEquals("$mode $depth$early", 1, (ways + ways.map { it.getAsDictionary(PdfName("Again")) }).distinctBy { it.indirectReference.objNumber }.size)
            }
        }
    }

    @Test
    fun objectsNestedDeeplyThroughReferencesAreAllCopied() {
        val depth = 20_000
        val source = raw(CATALOG, PAGES, page("/Extra 4 0 R"), *Array(depth) { "<</Index $it${if (it < depth - 1) "/Next ${it + 5} 0 R" else ""}/Page 3 0 R>>" })

        for (mode in Mode.entries) opened(copied(source, mode)) { pdf ->
            var next: PdfDictionary? = pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Extra"))
            repeat(depth) { index ->
                val current = checkNotNull(next)
                assertEquals(index, current.getAsNumber(PdfName("Index")).intValue())
                next = current.getAsDictionary(PdfName("Next"))
            }
            assertNull(next)
        }
    }

    @Test
    fun aFileWithoutPagesHasNone() {
        PdfObjectSource.open(raw(CATALOG, "<</Type/Pages/Kids[]/Count 0>>")).use { assertEquals(0, it.pages.size) }
    }

    @Test
    fun aPageTreeThatRunsInACircleEnds() {
        val source = raw(CATALOG, "<</Type/Pages/Count 3/Kids[3 0 R 4 0 R 3 0 R]>>", page(), "<</Type/Pages/Count 2/Kids[2 0 R 4 0 R 5 0 R]>>", page())

        PdfObjectSource.open(source).use { assertArrayEquals(intArrayOf(3, 5, 3), it.pages) }
    }

    @Test
    fun aPlaceBeyondFourGigabytesIsRead() {
        val file = File(temp.root, "huge.pdf")
        val place = 5L * 1024 * 1024 * 1024
        java.io.RandomAccessFile(file, "rw").use { out ->
            fun at(start: Long, text: String) {
                out.seek(start)
                out.write(text.toByteArray(Charsets.ISO_8859_1))
            }
            at(0, "%PDF-1.7\n5 0 obj\nnull\nendobj\n")
            at(place, "1 0 obj\n$CATALOG\nendobj\n")
            at(place + 100, "2 0 obj\n$PAGES\nendobj\n")
            at(place + 200, "3 0 obj\n${page("/Marker 7")}\nendobj\n")
            val entries = listOf(0L, place, place + 100, place + 200).joinToString("") { "%02X%010X00".format(java.util.Locale.ROOT, if (it == 0L) 0 else 1, it) }
            at(place + 400, "4 0 obj\n${RawPdf.stream(entries, "/Type/XRef/W[1 5 1]/Index[0 4]/Size 5/Root 1 0 R/Filter/ASCIIHexDecode")}\nendobj\nstartxref\n${place + 400}\n%%EOF\n")
        }

        opened(copied(file)) { pdf -> assertEquals(7, pdf.getPage(1).pdfObject.getAsNumber(PdfName("Marker")).intValue()) }
    }

    @Test
    fun aBrokenPageOrObjectStopsTheCopyUnlessItIsAskedToGoOn() {
        val source = raw(CATALOG, "<</Type/Pages/Kids[3 0 R 4 0 R 6 0 R]/Count 3>>", page("/Extra 5 0 R/Again[5 0 R 5 0 R]"), "<</Type/Page 1 2 3>>", "<<1 2>>", page())

        assertThrows(PdfObjectSource.BrokenObjectException::class.java) { copied(source) }

        val broken = ArrayList<String>()
        opened(copied(source, onBroken = { broken += "${it.message}" })) { pdf ->
            assertEquals(2, pdf.numberOfPages)
            assertNull(pdf.getPage(1).pdfObject.getAsDictionary(PdfName("Extra")))
        }
        assertEquals(2, broken.size)
    }

    @Test
    fun theSameContentIsWrittenOnceAcrossFiles() {
        fun source(name: String) = RawPdf.write(
            File(temp.root, name), CATALOG, PAGES, page("/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>/Extra 7 0 R"), RawPdf.stream("0 g"),
            "<</Type/Font/FontDescriptor 6 0 R>>", "<</Type/FontDescriptor/Name/$name>>", RawPdf.stream("x".repeat(100_000), "/Private 1")
        )
        val (one, same, other) = listOf("one.pdf", "same.pdf", "other.pdf").map(::source)
        same.writeBytes(one.readBytes())

        opened(joined(listOf(one, same, other))) { pdf ->
            fun numbers(of: (PdfDictionary) -> PdfDictionary) = (1..3).map { of(pdf.getPage(it).pdfObject).indirectReference.objNumber }
            val fonts = numbers { it.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F1")) }
            assertEquals(1, numbers { it.getAsStream(PdfName.Contents) }.distinct().size)
            assertEquals(1, numbers { it.getAsStream(PdfName("Extra")) }.distinct().size)
            assertEquals(fonts[0], fonts[1])
            assertNotEquals(fonts[0], fonts[2])
        }
    }

    @Test
    fun whatHasAnArrayOrAValueOfItsOwnIsWrittenOnceToo() {
        fun source(name: String, space: String = "/ICCBased 8 0 R", width: Int = 3) = RawPdf.write(
            File(temp.root, name), CATALOG, "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox 11 0 R/Contents 12 0 R/Resources 4 0 R>>", "<</XObject<</Im0 5 0 R>>/Font<</F1 6 0 R>>>>",
            RawPdf.stream("abc", "/Subtype/Image/Width 10 0 R/ColorSpace 7 0 R"), "<</Type/Font/Widths 9 0 R/BaseFont 13 0 R>>", "[$space]", RawPdf.stream("profile", "/N 1"), "[500 600]", "$width",
            "[0 0 100 100]", "[14 0 R 14 0 R]", "/Name", RawPdf.stream("q Q")
        )
        val sources = listOf(source("one.pdf"), source("same.pdf"), source("space.pdf", space = "/ICCBased 8 0 R 1"), source("width.pdf", width = 4))

        opened(joined(sources)) { pdf ->
            val pages = (1..4).map { pdf.getPage(it).pdfObject }
            fun numbers(of: (PdfDictionary) -> PdfObject) = pages.map { of(it).let { value -> (value as? PdfIndirectReference ?: value.indirectReference).objNumber } }
            val pictures = numbers { it.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.XObject).getAsStream(PdfName("Im0")) }

            assertEquals(pictures[0], pictures[1])
            assertEquals("another color space, another width", 3, pictures.distinct().size)
            assertEquals(1, numbers { it.getAsDictionary(PdfName.Resources).getAsDictionary(PdfName.Font).getAsDictionary(PdfName("F1")) }.distinct().size)
            assertEquals("the content of the pages", 1, numbers { it.getAsArray(PdfName.Contents).getAsStream(1) }.distinct().size)
            for (key in listOf(PdfName.Contents, PdfName.MediaBox)) assertEquals("the editor may add to the $key of one page", 4, numbers { it.get(key, false) }.distinct().size)
        }
    }

    @Test
    fun onlyAnArrayOfThePageItselfStaysApart() {
        val source = raw(CATALOG, PAGES, page("/Extra 4 0 R"), "[1 2]", "[1 2]", "[1 2]")
        written(Mode.WORK) { target, sharing ->
            PdfObjectSource.open(source).use { opened ->
                val copier = PdfPageCopier(opened, target, sharing)
                copier.copyPage(0)
                val (ofThePage, first, second) = listOf(4, 5, 6).map(copier::copyObject)
                assertEquals("copied after the page", first, second)
                assertNotEquals(ofThePage, first)
            }
        }
    }

    @Test
    fun whatHasAnIdentityOfItsOwnIsNeverSharedByContent() {
        for (entry in listOf("/Type/Annot", "/Type/Sig", LAYER, "/P null", "/Rect[0 0 1 1]", "/FT/Tx", "/Subtype/Link", "/S/GoTo")) {
            val source = raw(CATALOG, PAGES, page("/Extra[4 0 R 5 0 R 4 0 R]"), "<<$entry>>", "<<$entry>>")
            opened(copied(source)) { pdf ->
                val numbers = pdf.getPage(1).pdfObject.getAsArray(PdfName("Extra")).let { array -> (0..2).map { array.getAsDictionary(it).indirectReference.objNumber } }
                assertNotEquals(entry, numbers[0], numbers[1])
                assertEquals(entry, numbers[0], numbers[2])
            }
        }
    }

    @Test
    fun aLayerBecomesOneOfTwoOfOursHoweverDeepItIsMet() {
        for (levels in listOf(1, 98, 99, 100, 101, 250)) for (mode in listOf(Mode.WORK, Mode.PACKED)) {
            val (off, on) = levels + 4 to levels + 5
            val chain = Array(levels) { if (it == levels - 1) "<</Off $off 0 R/On $on 0 R/Member<</Type/OCMD>>>>" else "<</Next ${it + 5} 0 R>>" }
            val catalog = "<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[$off 0 R $on 0 R]/D<</OFF[$off 0 R]>>>>>>"
            val source = raw(catalog, PAGES, page("/Extra 4 0 R/Same $off 0 R/Contents ${on + 1} 0 R"), *chain, "<</Type/OCG/Name(a)/Usage<<>>>>", "<</Type/OCMD/OCGs $off 0 R/P/AllOff>>", RawPdf.stream("0 g", "/Type/OCG"))
            opened(copied(source, mode)) { pdf ->
                val page = pdf.getPage(1).pdfObject
                val last = generateSequence(page.getAsDictionary(PdfName("Extra"))) { it.getAsDictionary(PdfName("Next")) }.last()
                val layers = pdf.catalog.pdfObject.getAsDictionary(PdfName.OCProperties)
                val (hidden, shown) = listOf("Off", "On").map { last.getAsDictionary(PdfName(it)) }
                assertEquals("$levels levels", listOf("Hidden", "Visible"), listOf(hidden, shown).map { "${it.getAsString(PdfName.Name)}" })
                assertEquals("nothing else is left to decide from", setOf(PdfName.Type, PdfName.Name), hidden.keySet() + shown.keySet())
                assertEquals("$levels levels", listOf(hidden), layersOf(layers.getAsDictionary(PdfName.D).getAsArray(PdfName.OFF)))
                assertEquals("$levels levels", setOf(hidden, shown), layersOf(layers.getAsArray(PdfName.OCGs)).toSet())
                assertEquals("met twice", hidden, page.getAsDictionary(PdfName("Same")))
                assertEquals("the content of a page is never a layer", "0 g", String(pdf.getPage(1).contentBytes).trim())
            }
        }
    }

    @Test
    fun onlyALayerThatCanStillBeEditedStaysApart() {
        fun ours(data: String) = "/PieceInfo<</hureelee81reepdf<</LastModified(D:20260101)/Private<<$data>>>>>>"
        val copies = mapOf(
            "" to 1, "/PieceInfo<</Other<</Private/Footer>>>>" to 1, LAYER to 2, "$LAYER/Last 1" to 2, "/PieceInfo<</Other<</Private 1>>/hureelee81reepdf<</Private<</Layer true>>>>>>" to 2,
            ours("/Layer true/Source 3/Gen(a)") to 1, ours("/Layer true/Merged true") to 1, ours("/Layer false") to 1, "/PieceInfo 6 0 R" to 1, "/PieceInfo null" to 1, "/PieceInfo 5" to 1, "/Other<</Private<</Layer true>>>>" to 1
        )
        for ((info, count) in copies) for (part in listOf(RawPdf.stream("0 g", info), "<<$info>>")) {
            val numbers = opened(copied(raw(CATALOG, PAGES, page("/Extra[4 0 R 5 0 R]"), part, part, "<</hureelee81reepdf<</Private<</Layer true>>>>>>"))) { pdf ->
                pdf.getPage(1).pdfObject.getAsArray(PdfName("Extra")).let { array -> (0..1).map { array.get(it).indirectReference.objNumber } }
            }
            assertEquals(part, count, numbers.distinct().size)
        }
    }

    @Test
    fun aLargeStreamIsComparedByItsContent() {
        val sizes = listOf(65_535, 65_536, 65_537, 200_000)
        for (size in sizes) {
            val content = String(Random(size).nextBytes(size), Charsets.ISO_8859_1).replace("endstream", "end-stream")
            val last = content.dropLast(1) + if (content.last() == 'a') 'b' else 'a'
            val source = raw(
                CATALOG, PAGES, page("/Extra[4 0 R 5 0 R 6 0 R]"), RawPdf.stream(content, FILTER), RawPdf.stream(last, FILTER), RawPdf.stream(content, FILTER)
            )
            for (mode in Mode.entries) for (isSourceKept in listOf(false, true)) opened(copied(source, mode, isSourceKept = isSourceKept)) { pdf ->
                val streams = pdf.getPage(1).pdfObject.getAsArray(PdfName("Extra")).let { array -> (0..2).map { array.getAsStream(it) } }
                for ((stream, expected) in streams.zip(listOf(content, last, content))) assertContent("$mode $size", expected, stream)
                assertEquals("$mode $size", mode == Mode.WORK, streams[0].indirectReference == streams[2].indirectReference)
            }
        }
    }

    @Test
    fun whatIsEqualAmongLargeStreamsIsWrittenOnceInAnyOrder() {
        val noise = String(Random(7).nextBytes(70_000), Charsets.ISO_8859_1).replace("endstream", "end-stream")
        val kinds = listOf(RawPdf.stream(noise, FILTER), RawPdf.stream(noise.reversed(), FILTER), RawPdf.stream(noise, "$FILTER/Width 9"))
        val orders = (0 until 81).map { order -> List(4) { order / intArrayOf(1, 3, 9, 27)[it] % 3 } }
        for (order in orders) for (sources in 1..2) {
            val files = order.chunked(4 / sources).mapIndexed { index, half ->
                val extra = half.indices.joinToString(" ", "[", "]") { "${4 + it} 0 R" }
                RawPdf.write(File(temp.root, "half$index.pdf"), CATALOG, PAGES, page("/Extra$extra"), *half.map(kinds::get).toTypedArray())
            }
            opened(joined(files, isSourceKept = true)) { pdf ->
                val streams = (1..sources).flatMap { page -> pdf.getPage(page).pdfObject.getAsArray(PdfName("Extra")).let { array -> List(array.size()) { array.getAsStream(it) } } }
                for ((stream, kind) in streams.zip(order)) {
                    assertContent("$order $sources", if (kind == 1) noise.reversed() else noise, stream)
                    assertEquals("$order $sources", kind == 2, stream.containsKey(PdfName("Width")))
                }
                assertEquals("$order $sources", order.toSet().size, streams.map { it.indirectReference.objNumber }.toSet().size)
                assertEquals("$order $sources", emptyList<Int>(), TestPdfs.unusedIn(pdf))
            }
        }
    }

    @Test
    fun theKeyOfALargeStreamIsMadeOnlyForTheNextOneLikeIt() {
        var blocks = 0
        fun entriesAfter(isSourceKept: Boolean, vararg streams: String): Int {
            var entries = 0
            blocks = 0
            written(Mode.WORK) { target, sharing ->
                PdfObjectSource.open(raw(CATALOG, PAGES, page("/Extra${streams.indices.joinToString(" ", "[", "]") { "${4 + it} 0 R" }}"), *streams)).use {
                    PdfPageCopier(it, target, sharing, { blocks++ }, isSourceKept).copyPage(0)
                }
                entries = checkNotNull(sharing).entries
            }
            return entries
        }

        val (one, other) = listOf("x", "y").map { RawPdf.stream(it.repeat(70_000), FILTER) }
        val longer = RawPdf.stream("x".repeat(70_001), FILTER)
        assertEquals(listOf(0, 1), listOf(true, false).map { entriesAfter(it, one) })
        assertEquals("nothing like it", listOf(0, 2), listOf(true, false).map { entriesAfter(it, one, longer) })
        assertEquals("the same twice", listOf(1, 1), listOf(true, false).map { entriesAfter(it, one, one) })
        assertEquals("only as long", listOf(2, 2), listOf(true, false).map { entriesAfter(it, one, other) })
        val passes = (1..4).map { count -> entriesAfter(true, *Array(count) { one }).let { blocks - 1 } }
        assertEquals("the first one is read again only once", listOf(1, 3, 4, 5).map { it * passes[0] }, passes)
    }

    @Test
    fun aStreamWithoutAFilterIsPacked() {
        for (size in listOf(0, 1, 15, 16, 17, 65_536, 300_000)) {
            val content = "0 g ".repeat(size / 4 + 1).take(size)
            for (mode in Mode.entries) opened(copied(raw(CATALOG, PAGES, page("/Contents 4 0 R"), RawPdf.stream(content)), mode)) { pdf ->
                val stream = pdf.getPage(1).getContentStream(0)
                assertEquals(PdfName.FlateDecode, stream.get(PdfName.Filter))
                assertEquals("$mode $size", content.trim(), String(stream.bytes, Charsets.ISO_8859_1).trim())
            }
        }
    }

    @Test
    fun metadataStaysReadable() {
        for (filter in listOf("", "/Filter/Crypt", "/Filter[/Crypt]/DecodeParms[<</Name/Identity>>]")) {
            val source = raw(CATALOG, PAGES, page("/Extra 4 0 R"), RawPdf.stream("<x:meta/>", "/Type/Metadata/Subtype/XML$filter"))
            assertTrue(filter, copied(source).readText(Charsets.ISO_8859_1).contains("stream\n<x:meta/>\nendstream"))
            opened(copied(source, Mode.LOCKED)) { pdf -> assertNull(filter, pdf.getPage(1).pdfObject.getAsStream(PdfName("Extra")).get(PdfName.Filter)) }
        }
    }

    @Test
    fun noStreamKeepsACryptFilter() {
        val packed = "7120>"
        val plain = mapOf(
            "/Filter/Crypt" to "", "/Filter[/Crypt]/DecodeParms[<</Name/Identity>>]" to "", "/Filter 5 0 R/DecodeParms 6 0 R" to "", "/Filter[5 0 R]/DecodeParms[6 0 R]" to "",
            "/Filter[8 0 R]/DecodeParms 9 0 R" to "", "/Filter[/Crypt/Crypt]" to "", "/Filter 7 0 R/DecodeParms[<</Name 10 0 R>>]" to ""
        )
        val coded = mapOf(
            "/Filter[/Crypt/ASCIIHexDecode]" to "", "/Filter[/Crypt/ASCIIHexDecode]/DecodeParms[<</Name/Identity>>null]" to "", "/Filter[/ASCIIHexDecode/Crypt]" to "",
            "/Filter[8 0 R/ASCIIHexDecode]/DecodeParms[6 0 R 11 0 R]" to "[<</K 12 0 R >> ]", "/Filter[/Crypt/ASCIIHexDecode]/DecodeParms<</Name/Identity>>" to "",
            "/Filter[/Crypt/ASCIIHexDecode]/DecodeParms[<</Name 10 0 R>>null]" to "", "/Filter[/Crypt/ASCIIHexDecode]/DecodeParms[<</Name 99 0 R>>null]" to ""
        )
        val others = arrayOf("/Crypt", "<</Name/Identity>>", "[/Crypt]", "5 0 R", "[6 0 R]", "/Identity", "<</K 12 0 R>>", "<</Found true>>")
        for (mode in Mode.entries) for ((written, parameters) in plain + coded) {
            val content = if (written in plain) "q" else packed
            val file = copied(raw(CATALOG, PAGES, page("/Contents 4 0 R"), RawPdf.stream(content, written), *others), mode)
            opened(file) { pdf ->
                val stream = pdf.getPage(1).getContentStream(0)
                assertEquals("$mode $written", if (written in plain) "q" else "q ", String(stream.bytes, Charsets.ISO_8859_1).removeSuffix("\n"))
                assertEquals("$mode $written", if (written in plain) "/FlateDecode" else "[/ASCIIHexDecode ]", "${stream.get(PdfName.Filter)}")
                assertEquals("$mode $written", parameters.isEmpty(), stream.get(PdfName.DecodeParms) == null)
                if (parameters.isNotEmpty()) assertTrue(stream.getAsArray(PdfName.DecodeParms).getAsDictionary(0).getAsDictionary(PdfName("K")).getAsBool(PdfName("Found")))
                if (mode == Mode.WORK) assertEquals(written, emptyList<Int>(), TestPdfs.unusedIn(pdf))
            }
        }
    }

    @Test
    fun aStreamLockedByItsOwnFilterComesOutOpen() {
        val large = "0 g ".repeat(50_000)
        val locks = listOf("/Crypt" to "[<</Name/StdCF>>]", "/Crypt" to "2 0 R", "/Crypt/Crypt" to "[<</Name/Identity>><</Name/StdCF>>]", "/Crypt/Crypt" to "[3 0 R<</Name/Identity>>]")
        for (content in listOf("q Q", large)) for ((filter, kept) in listOf("" to "/FlateDecode", "/FlateDecode" to "/FlateDecode", "/JPXDecode" to "[/JPXDecode ]")) for (lock in locks) {
            val source = lockedByName(content, filter, lock)
            written(Mode.WORK) { target, sharing ->
                PdfObjectSource.open(source, password).use { PdfPageCopier(it, target, sharing).copyPage(0) }
            }.also(RawPdf::assertStrict).let { file ->
                opened(file) { pdf ->
                    val stream = pdf.getPage(1).getContentStream(0)
                    assertEquals("$lock $filter", kept, "${stream.get(PdfName.Filter)}")
                    assertNull("$lock $filter", stream.get(PdfName.DecodeParms))
                    assertEquals("$lock $filter", content, String(stream.getBytes(filter != "/JPXDecode"), Charsets.ISO_8859_1).trimEnd('\n'))
                }
            }
        }
    }

    @Test
    fun aStreamWhoseLockCannotBeOpenedIsMissing() {
        for (parameters in listOf("[<</Name/Missing>>]", "[<</Name 4 0 R>>]")) {
            val source = lockedByName("q Q", "/FlateDecode", "/Crypt" to parameters)
            val broken = ArrayList<String?>()
            val file = written(Mode.WORK) { target, sharing ->
                PdfObjectSource.open(source, password).use { opened -> PdfPageCopier(opened, target, sharing, onBroken = { broken += it.message }).copyPage(0) }
            }
            opened(file) { pdf ->
                assertEquals(parameters, "null", "${pdf.getPage(1).pdfObject.get(PdfName.Contents)}")
                assertEquals(parameters, emptyList<Int>(), TestPdfs.unusedIn(pdf))
            }
            assertEquals(parameters, 1, broken.size)
            assertThrows(parameters, PdfObjectSource.BrokenObjectException::class.java) {
                written(Mode.WORK) { target, sharing -> PdfObjectSource.open(source, password).use { PdfPageCopier(it, target, sharing).copyPage(0) } }
            }
        }
    }

    @Test
    fun aLargePictureNeverStandsInTheMemory() {
        val size = 32 * 1024 * 1024
        val source = File(temp.root, "picture.pdf")
        PdfDocument(PdfWriter(source.path)).use { pdf ->
            val picture = PdfStream(Random(3).nextBytes(size)).apply { put(PdfName.Filter, PdfName.DCTDecode) }
            repeat(2) { pdf.addNewPage().pdfObject.put(PdfName("Extra"), PdfArray(picture.makeIndirect(pdf))) }
        }

        fun copyIn(mode: Mode) = written(mode) { target, sharing ->
            PdfObjectSource.open(source).use { opened ->
                val copier = PdfPageCopier(opened, target, sharing)
                for (page in opened.pages.indices) copier.copyPage(page)
            }
        }

        for (mode in Mode.entries) {
            copyIn(mode)
            val allocated = TestMemory.allocatedBy { copyIn(mode) }
            assertTrue("$mode: $allocated", allocated < size / 8)
        }
    }

    @Test
    fun aCancelStopsInsideALargePicture() {
        val source = raw(CATALOG, PAGES, page("/Extra 4 0 R"), RawPdf.stream("x".repeat(1_000_000), FILTER))
        var calls = 0

        assertThrows(CancellationException::class.java) {
            copied(source, ensureActive = { if (++calls == 5) throw CancellationException() })
        }
        assertEquals(5, calls)
    }

    private enum class Mode { WORK, PACKED, LOCKED }

    private fun layersOf(list: PdfArray): List<PdfDictionary> = (0 until list.size()).map(list::getAsDictionary)

    private fun raw(vararg objects: String) = RawPdf.write(File(temp.root, "source.pdf"), *objects)

    private fun page(entries: String = "") = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]$entries>>"

    private fun copied(
        source: File,
        mode: Mode = Mode.WORK,
        pages: List<Int>? = null,
        ensureActive: () -> Unit = {},
        isSourceKept: Boolean = false,
        onBroken: (PdfObjectSource.BrokenObjectException) -> Unit = { throw it }
    ): File = written(mode) { target, sharing ->
        PdfObjectSource.open(source).use { opened ->
            val copier = PdfPageCopier(opened, target, sharing, ensureActive, isSourceKept, onBroken = onBroken)
            for (page in pages ?: opened.pages.indices) copier.copyPage(page)
        }
    }.also(RawPdf::assertStrict)

    private fun lockedByName(content: String, filter: String, lock: Pair<String, String>): File {
        val file = File(temp.root, "locked.pdf")
        fun textOf(text: String) = PdfByteText().apply { add(text) }
        val data = content.toByteArray().let { if (filter == "/FlateDecode") packed(it) else it }
        PdfDocumentWriter(file, password = password).use { target ->
            for (referred in listOf("[3 0 R]", "<</Name/StdCF>>", "/StdCF")) target.writeObject(target.newNumber(), textOf(referred))
            val number = target.newNumber()
            target.beginStream(number, textOf("<</Filter[${lock.first}$filter]/DecodeParms ${lock.second}"), compresses = false, encrypts = true, size = data.size)
            target.append(data, 0, data.size)
            target.endStream()
            target.writePage(textOf("<</Type/Page/MediaBox[0 0 100 100]/Resources<<>>/Contents $number 0 R"))
            target.finish()
        }
        return file
    }

    private fun packed(content: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> DeflaterOutputStream(out).use { it.write(content) } }.toByteArray()

    private fun joined(files: List<File>, isSourceKept: Boolean = false): File = written(Mode.WORK) { target, sharing ->
        val sources = files.map(PdfObjectSource::open)
        for (source in sources) {
            PdfPageCopier(source, target, sharing, isSourceKept = isSourceKept).copyPage(0)
            if (!isSourceKept) source.close()
        }
        sources.forEach(PdfObjectSource::close)
    }.also(RawPdf::assertStrict)

    private fun written(mode: Mode, copy: (PdfDocumentWriter, PdfContentTable?) -> Unit): File {
        val out = File(temp.root, "copy.pdf")
        PdfDocumentWriter(out, packed = mode != Mode.WORK, password.takeIf { mode == Mode.LOCKED }).use { target ->
            copy(target, if (mode == Mode.WORK) PdfContentTable() else null)
            target.finish()
        }
        return out
    }

    private fun <T> opened(file: File, check: (PdfDocument) -> T): T =
        PdfDocument(PdfReader(file.path, ReaderProperties().setPassword(password))).use(check)

    private fun textOf(value: PdfObject): String = "$value".replace(" ]", "]")

    private fun assertContent(message: String, expected: String, stream: PdfStream) =
        assertArrayEquals(message, expected.toByteArray(Charsets.ISO_8859_1), stream.getBytes(false))

    private companion object {
        const val CATALOG = "<</Type/Catalog/Pages 2 0 R>>"
        const val PAGES = "<</Type/Pages/Kids[3 0 R]/Count 1>>"
        const val FILTER = "/Filter/DCTDecode"
        const val LAYER = "/PieceInfo<</hureelee81reepdf<</LastModified(D:20260101)/Private<</Layer true>>>>>>"
    }
}
