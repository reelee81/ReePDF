package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.DeflaterOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfObjectSourceTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun anObjectComesWithItsTextAndItsData() {
        val small = "x".repeat(60_000)
        val large = "y".repeat(70_000)
        val file = raw(CATALOG, PAGES, PAGE, RawPdf.stream(small), RawPdf.stream(large), "[1 2 0 R /Name (text)]")

        PdfObjectSource.open(file).use { source ->
            val loaded = PdfObjectSource.Loaded()
            source.loadObject(4, loaded)
            assertEquals("<</Length 60000>>", "${loaded.toObject()}")
            assertTrue(loaded.isStream)
            assertFalse(loaded.isLarge)
            assertEquals(small, String(loaded.bytes, loaded.textSize, loaded.dataSize, Charsets.ISO_8859_1))

            source.loadObject(6, loaded)
            assertEquals("[1 2 0 R /Name  <74657874>]", "${loaded.toObject()}")
            assertFalse(loaded.isStream)

            source.loadObject(5, loaded)
            assertTrue(loaded.isLarge)
            assertEquals(70_000L, loaded.length)
            repeat(2) { assertEquals(large, read(source, 5)) }
            assertEquals(small, read(source, 4))

            source.loadObject(99, loaded)
            assertEquals("null", "${loaded.toObject()}")
        }
    }

    @Test
    fun onlyTheRightPasswordOpensALockedFile() {
        val secret = "hidden é".toByteArray()
        for (revision in listOf(3, 4, 5, 6)) {
            val file = TestPdfs.encrypted(File(temp.root, "locked.pdf"), secret, revision)

            PdfObjectSource.open(file, secret).use { assertEquals("$revision", 1, it.pages.size) }
            for (wrong in listOf(ByteArray(0), "hidden".toByteArray())) {
                val failure = assertThrows("$revision", IOException::class.java) { PdfObjectSource.open(file, wrong) }
                assertFalse(failure is PdfObjectSource.BrokenObjectException)
            }
        }
    }

    @Test
    fun whatIsNoPdfOrIsMissingFails() {
        val text = File(temp.root, "text.pdf").apply { writeText("no PDF at all") }

        assertThrows(PdfObjectSource.BrokenObjectException::class.java) { PdfObjectSource.open(text) }
        val missing = assertThrows(IOException::class.java) { PdfObjectSource.open(File(temp.root, "missing.pdf")) }
        assertTrue("${missing.message}", "${missing.message}".contains("missing.pdf"))
    }

    @Test
    fun aFileThatNeedsMoreMemoryThanItMayTakeRunsOutOfMemory() {
        val objects = Array(20_000) { "<</Index $it/Text(${"x".repeat(100)})>>" }
        val file = raw(CATALOG, PAGES, PAGE, *objects)

        val whole = PdfObjectSource.open(file).use { loadAll(it) }
        assertEquals(objects.size + 3, whole)
        for (memory in listOf(100_000L, 1_000_000L)) {
            assertThrows("$memory", OutOfMemoryError::class.java) { PdfObjectSource.open(file, memory = memory).use(::loadAll) }
        }
        PdfObjectSource.open(file, memory = 8_000_000L).use { assertEquals(whole, loadAll(it)) }
    }

    @Test
    fun aPageThatTheFileDoesNotHaveIsRefused() {
        PdfObjectSource.open(raw(CATALOG, PAGES, PAGE)).use { source ->
            for (index in listOf(-1, 1, Int.MAX_VALUE)) {
                val failure = assertThrows("$index", PdfObjectSource.BrokenObjectException::class.java) { source.loadPage(index, PdfObjectSource.Loaded()) }
                assertTrue("${failure.message}", "${failure.message}".contains("index $index"))
            }
        }
    }

    @Test
    fun thePagesAreThoseOfTheTreeWhateverItsCountSays() {
        for (count in listOf("/Count 7", "/Count 1", "/Count -3", "")) {
            assertPages(count, listOf(3, 4), "<</Type/Pages/Kids[3 0 R 4 0 R]$count>>", DRAWN_PAGE, DRAWN_PAGE)
        }
    }

    @Test
    fun aNodeOfThePageTreeIsKnownByWhatItHolds() {
        val node = "/Parent 2 0 R/Kids[3 0 R]/Count 1>>"
        for (written in listOf("<</Type/Pages$node", "<<$node", "<</Type/Page$node")) {
            assertPages(written, listOf(3, 5), "<</Type/Pages/Kids[4 0 R 5 0 R]>>", DRAWN_PAGE, written, DRAWN_PAGE)
        }
        assertPages("empty", listOf(3, 5), "<</Type/Pages/Kids[3 0 R 4 0 R 5 0 R]>>", DRAWN_PAGE, "<</Type/Pages/Parent 2 0 R/Kids[]>>", DRAWN_PAGE)

        val page = "/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 5 0 R"
        val pages = listOf(
            "<</Type/Page$page/Kids[]>>", "<</Type/Page$page/Kids[null]>>", "<</Type/Page$page/Kids[3 0 R]>>", "<<$page/Kids[]>>", "<<$page>>",
            "<</Type/Pages$page>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Kids[]>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Kids[null]>>"
        )
        for (written in pages) {
            assertPages(written, listOf(3, 4), "<</Type/Pages/Kids[3 0 R 4 0 R]>>", DRAWN_PAGE, written, RawPdf.stream("0 0 9 9 re f"))
        }
    }

    @Test
    fun aFileWithoutAReadablePageIsRepaired() {
        val file = raw(CATALOG, PAGES, PAGE)
        val lines = file.readText(Charsets.ISO_8859_1).split(" n \n")
        file.writeText(lines.take(3).joinToString(" n \n") + " f \n" + lines.drop(3).joinToString(" n \n"), Charsets.ISO_8859_1)

        PdfObjectSource.open(file).use { source ->
            assertEquals(listOf(3), source.pages.asList())
            assertTrue(pageOf(source) is PdfDictionary)
        }
    }

    @Test
    fun aDamagedFileOpensWithItsPasswordOrWithoutOneToo() {
        val damages = listOf({ file: File -> damage(file, "5") }, ::withoutAByte)
        for (secret in listOf("secret", "")) for (revision in 3..6) for (isPacked in listOf(false, true)) for ((index, damaged) in damages.withIndex()) {
            val message = "$secret $revision $isPacked $index"
            val password = secret.toByteArray()
            val file = TestPdfs.encrypted(File(temp.root, "locked.pdf"), password, revision, isPacked, pages = 12)
            val whole = PdfObjectSource.open(file, password).use { "${pageOf(it)}" }
            damaged(file)

            PdfObjectSource.open(file, password).use { source ->
                assertEquals(message, 12, source.pages.size)
                assertEquals(message, whole, "${pageOf(source)}")
            }
            if (secret.isNotEmpty()) {
                val failure = assertThrows(message, IOException::class.java) { PdfObjectSource.open(file) }
                assertFalse(message, failure is PdfObjectSource.BrokenObjectException)
            }
        }
    }

    @Test
    fun anOffsetThatNoFileCanHaveIsRepaired() {
        val impossible = "9223372036854775000"
        val files = listOf(
            damage(raw(CATALOG, PAGES, PAGE), impossible),
            RawPdf.write(File(temp.root, "previous.pdf"), CATALOG, PAGES, PAGE, trailer = "/Root 1 0 R/Prev $impossible")
        )

        for (file in files) PdfObjectSource.open(file).use { assertTrue(file.name, pageOf(it) is PdfDictionary) }
    }

    @Test
    fun oneStrayTokenInADictionaryIsSkipped() {
        for (stray in listOf(")", "]", "5", "(text)", "null")) {
            val places = listOf(
                "<<$stray /Type/Page/Rotate 90/UserUnit 2>>", "<</Type/Page $stray/Rotate 90/UserUnit 2>>",
                "<</Type/Page/Rotate 90.0 $stray/UserUnit 2>>", "<</Type/Page/Rotate 90 $stray/UserUnit 2>>", "<</Type/Page/UserUnit 2/Rotate 90 $stray>>"
            )
            for (written in places) {
                PdfObjectSource.open(raw(CATALOG, PAGES, written)).use { source ->
                    val page = pageOf(source) as? PdfDictionary
                    assertEquals(written, listOf(90, 2), listOf("Rotate", "UserUnit").map { (page?.get(PdfName(it)) as? PdfNumber)?.intValue() })
                }
            }
            PdfObjectSource.open(raw(CATALOG, PAGES, "<</Type/Page $stray $stray/Rotate 90>>")).use { source ->
                assertEquals(stray, "null", "${pageOf(source)}")
            }
        }
    }

    @Test
    fun aBrokenObjectIsOnlyLostItself() {
        val broken = listOf(
            "", "(not closed", "[(not closed]", "<41424344", "<</A 1", "<</A(not closed>>", "<</A[1 2 3>>", "<</A<</B 1>>", "<</A 1/B%>>", "[<</A(not closed>>]", ") endobj (",
            "/Name(not closed", "<</A<</Encrypt<<>>/Root 9 0 R>>/B(not closed>>", "<</Length 3>>\nstream\n0 g\nendstream(", "<</Length 3>>\nstream\n0 g\nendstream endobj (",
            "stream\n0 g\nendstream", "%<</Length 3>>\nstream\n0 g\nendstream", "<</Length 3>>\nstream\n0 g\nend1stream", "<</Length 3/A(not closed>>\nstream\n0 g\nendstream",
            "<</Length 9>>\nstream\n0 g\nendobj (", "<</Length 9223372036854775000>>\nstream\n0 g\nendstream", "<</A 1$NO_END", "<</Length 9>>\nstream\n0 g$NO_END"
        )
        for (written in broken) for (place in 0..4) PdfObjectSource.open(aroundBroken(written, place)).use { source ->
            val contents = (pageOf(source) as? PdfDictionary)?.get(PdfName("Contents"))
            assertTrue("$written at $place", contents is PdfIndirectReference)
            assertEquals("$written at $place", DRAWING, read(source, (contents as PdfIndirectReference).objNumber))
        }
    }

    @Test
    fun aNumberIsReadWhateverIsLeftOfTheEndOfItsObject() {
        for (end in listOf("\nendobj", "", "\nendobj000", "\nend", " 7", " 7 0", " 7 0 x", " ]", "\n(text)")) for (isDamaged in listOf(false, true)) {
            val file = raw("<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", PAGE, "295$end$NO_END", "4 0 R")
            file.writeText(file.readText(Charsets.ISO_8859_1).replace("$NO_END\nendobj", " ".repeat(NO_END.length + 7)), Charsets.ISO_8859_1)
            if (isDamaged) damage(file, "5")
            PdfObjectSource.open(file).use { source ->
                assertEquals("$end $isDamaged", "295", "${PdfObjectSource.Loaded().also { source.loadObject(4, it) }.toObject()}")
                assertEquals("$end $isDamaged", 1, source.pages.size)
            }
        }
    }

    @Test
    fun anObjectThatGoesOnIntoAnotherOneDoesNotHideThoseBetween() {
        val pairs = listOf(
            "<</A(not closed>>" to ")>> 5", "<</A(not closed>>" to ")>>)", "<</A(not closed>>" to ") ) )/Name",
            "(not closed" to ")", "/Name(not closed" to ")"
        )
        for ((start, end) in pairs) {
            val objects = arrayOf(start, "<</Type/Catalog/Pages 3 0 R>>", "<</Type/Pages/Kids[4 0 R]/Count 1>>", "<</Type/Page/Parent 3 0 R>>", end)
            val file = damage(RawPdf.write(File(temp.root, "long.pdf"), *objects, trailer = "/Root 2 0 R"), "0")
            PdfObjectSource.open(file).use { assertTrue("$start $end", pageOf(it) is PdfDictionary) }
        }
    }

    @Test
    fun aBrokenTrailerDoesNotHideTheObjectsAfterIt() {
        val file = damage(raw(CATALOG, PAGES, PAGE), "0")
        val trailer = "trailer\n<</Root 1 0 R/A(not closed>>\nstartxref\n0\n%%EOF"
        file.writeText(file.readText(Charsets.ISO_8859_1).replace("\n3 0 obj", "\n$trailer\n3 0 obj"), Charsets.ISO_8859_1)

        PdfObjectSource.open(file).use { assertTrue(pageOf(it) is PdfDictionary) }
    }

    @Test
    fun theTrailerIsReadAfterABrokenObject() {
        val secret = "secret".toByteArray()
        val files = listOf("<</A(not closed>>\nendobj", "<</A(not closed>>", "(not closed\nendobj", "5").map { it to "trailer" } + ("<</A(not closed>>\nendobj" to "#")
        for ((broken, word) in files) {
            val file = damage(TestPdfs.encrypted(File(temp.root, "locked.pdf"), secret, 4), "5")
            file.writeText(file.readText(Charsets.ISO_8859_1).replace("\nxref", "\n99 0 obj\n$broken\nxref").replace("trailer", word), Charsets.ISO_8859_1)

            assertThrows("$broken $word", IOException::class.java) { PdfObjectSource.open(file) }
            PdfObjectSource.open(file, secret).use { assertEquals("$broken $word", 1, it.pages.size) }
        }
    }

    @Test
    fun aFileThatEndsInsideAnObjectKeepsTheOthers() {
        val whole = raw(CATALOG, PAGES, PAGE, "<</A 1/List[1 2 3]>>").readText(Charsets.ISO_8859_1)
        for (end in listOf("4 0 obj", "<</A", "/List[1", "3]")) {
            val file = File(temp.root, "cut.pdf").apply { writeText(whole.substringBefore(end) + end, Charsets.ISO_8859_1) }
            PdfObjectSource.open(file).use { assertEquals(end, listOf(3), it.pages.asList()) }
        }
    }

    @Test
    fun aBrokenObjectReplacesTheWholeOneOnlyInALaterSave() {
        fun rotationAfter(later: String): String {
            val file = damage(raw(CATALOG, PAGES, "<</Type/Page/Rotate 180>>"), "0")
            file.writeText(file.readText(Charsets.ISO_8859_1).replace("\nxref", "\n$later\nendobj\nxref"), Charsets.ISO_8859_1)
            return PdfObjectSource.open(file).use { "${(pageOf(it) as? PdfDictionary)?.get(PdfName("Rotate"))}" }
        }
        val whole = "3 0 obj\n<</Type/Page/Rotate 90>>"
        for (broken in listOf("3 0 obj\n<</Type/Page/Rotate 90", "3 0 obj\n<</Type/Page/Rotate 90/A) ) )>>")) {
            assertEquals(broken, "180", rotationAfter(broken))
            assertEquals(broken, "90", rotationAfter("$broken\nendobj\n$whole"))
            assertEquals(broken, "null", rotationAfter("startxref\n0\n%%EOF\n$broken"))
        }
        for (endless in listOf("3 0 obj\n<</Rotate 90/List[1 2>>", "3 0 obj\n<</Rotate 90/A(not closed>>")) {
            assertEquals(endless, listOf("180", "180"), listOf(rotationAfter(endless), rotationAfter("startxref\n0\n%%EOF\n$endless")))
        }
        assertEquals("90", rotationAfter(whole))
    }

    @Test
    fun anObjectThatHasLostItsNumberLeavesTheOneBeforeItAlone() {
        val file = damage(raw(CATALOG, PAGES, PAGE, RawPdf.stream(DRAWING), "<</Length 9>>\nstream\n0 g\nendstream"), "0")
        file.writeText(file.readText(Charsets.ISO_8859_1).replace("\n5 0 obj", "\nobj"), Charsets.ISO_8859_1)

        PdfObjectSource.open(file).use { source ->
            val loaded = PdfObjectSource.Loaded().also { source.loadObject(4, it) }
            assertEquals("<</Length ${DRAWING.length}>>", "${loaded.toObject()}")
        }
    }

    @Test
    fun aBrokenObjectInAnObjectStreamIsOnlyLostItself() {
        for (broken in listOf("<</A 1", "(not closed", "[1 2 3", "<</A) )/B 1>>", "endobj")) {
            val (content, entries) = packed(" ", "<</Type/Pages/Kids[13 0 R]/Count 1>>", broken, "<</Type/Page/Rotate 90>>")
            val file = damage(raw("<</Type/Catalog/Pages 11 0 R>>", RawPdf.stream(content, entries)), "0")

            PdfObjectSource.open(file).use { source ->
                assertEquals(broken, listOf(13), source.pages.asList())
                assertEquals(broken, "90", "${(pageOf(source) as? PdfDictionary)?.get(PdfName("Rotate"))}")
            }
        }
    }

    @Test
    fun theDamagedIndexOfAnObjectStreamIsNotBelieved() {
        val (pages, page) = listOf("<</Type/Pages/Kids[12 0 R]/Count 1>>", "<</Type/Page/Rotate 90>>")
        val (at, end) = listOf(pages.length + 1, pages.length + page.length + 2)
        val whole = "11 0 12 $at"
        val indexes = mapOf(
            "$whole 14 $end" to 15, "$whole 400000 $end" to 400_001, "$whole 8000000 3" to 14, "$whole 400000 $end 15 5" to 14,
            "$whole 8388607 $end" to 14, "$whole 99999999 $end 700000 ${end + 1}" to 14, "$whole 14 $end 8000000 $end" to 14,
            "$whole 400000 3000000000 8000000 5" to 14
        )
        for ((index, count) in indexes) for (isPacked in listOf(false, true)) {
            PdfObjectSource.open(withIndex(index, "$pages $page <<>>", isPacked), memory = 24_000_000L).use { source ->
                assertEquals("$index $isPacked", listOf(12), source.pages.asList())
                assertEquals("$index $isPacked", "90", "${(pageOf(source) as? PdfDictionary)?.get(PdfName("Rotate"))}")
                assertEquals("$index $isPacked", count, source.objectCount)
            }
        }

        PdfObjectSource.open(withIndex("$whole 400000 $end 15", "$pages $page <<>>", isPacked = true)).use { assertEquals(14, it.objectCount) }
        PdfObjectSource.open(withIndex("$whole 5 3", "$pages $page <<>>", isPacked = true)).use { source ->
            assertEquals("<</Old 5>>", "${PdfObjectSource.Loaded().also { source.loadObject(5, it) }.toObject()}")
        }

        val afterImpossible = withIndex("99999999 0 11 0 12 $at", "$pages $page <<>>", isPacked = false)
        PdfObjectSource.open(afterImpossible).use { assertEquals(listOf(12), it.pages.asList()) }
    }

    @Test
    fun aStreamThatHasLostItsEndEndsWithItsObject() {
        val ends = mapOf("\nend1stream" to "0 g\nend1stream", "" to "0 g", " endobj" to "0 g ", " endobj 99 0 obj 1" to "0 g ")
        for ((end, expected) in ends) for (isRepaired in listOf(false, true)) {
            for (length in listOf("0", "2", "3") + if (isRepaired) listOf("99", "9 0 R", "9223372036854775000") else emptyList()) {
                val file = raw(CATALOG, PAGES, PAGE, "<</Length $length>>\nstream\n0 g$end", RawPdf.stream(DRAWING))
                PdfObjectSource.open(if (isRepaired) damage(file, "0") else file).use { source ->
                    assertEquals("$end $isRepaired $length", listOf(expected, DRAWING), listOf(4, 5).map { read(source, it) })
                }
            }
        }
    }

    @Test
    fun theEndOfAStreamIsFoundWhereverItFalls() {
        for (size in 0..200) {
            val data = "x".repeat(size)
            val file = damage(raw(CATALOG, PAGES, PAGE, "<</Length 0>>\nstream\n$data$NO_END", RawPdf.stream(DRAWING)), "0")
            file.writeText(file.readText(Charsets.ISO_8859_1).replace("$NO_END\nendobj\n5 0 obj", "\n5 0${" ".repeat(16)}obj"), Charsets.ISO_8859_1)
            PdfObjectSource.open(file).use { source -> assertEquals("$size", listOf(data, DRAWING), listOf(4, 5).map { read(source, it) }) }
        }
    }

    @Test
    fun theNamesOfTheEndsAreNoEndInsideTheData() {
        val drawn = "(see endobj and 12 0 obj for it) Tj % 5 0 obj\n0 g"
        val (content, entries) = packed("\n% 1 0 obj\n", "<</Type/Pages/Kids[12 0 R]/Count 1>>", "<</Type/Page/Contents 3 0 R>>")
        for (length in listOf("0", "3")) {
            val objects = arrayOf("<</Type/Catalog/Pages 11 0 R>>", RawPdf.stream(content, entries, length), RawPdf.stream(drawn, length = length))
            PdfObjectSource.open(damage(raw(*objects), "0")).use { source ->
                assertEquals(length, listOf(12), source.pages.asList())
                assertEquals(length, drawn, read(source, 3).trimEnd())
            }
        }
    }

    @Test
    fun aLockedStreamIsReadToItsEndWhateverItsLengthSays() {
        val secret = "secret".toByteArray()
        val content = CharArray(1000) { 'a' + it % 26 }.concatToString()
        for (revision in listOf(3, 4, 5, 6)) for (length in listOf(null, 0, 15, 16, 17, 500, 999, 1030, 9999)) {
            val file = lockedWith(content, secret, revision)
            val text = file.readText(Charsets.ISO_8859_1)
            val written = if (revision == 3) 1000 else 1024
            if (length != null) file.writeText(text.replace("/Length $written", "/Length ${"$length".padStart(4, '0')}"), Charsets.ISO_8859_1)

            PdfObjectSource.open(file, secret).use { source ->
                val contents = (pageOf(source) as PdfDictionary)[PdfName("Contents")] as PdfIndirectReference
                val read = read(source, contents.objNumber, isDecoded = true)
                assertEquals("$revision $length", content, if (length == null || length <= written) read else read.take(1000))
            }
        }
    }

    @Test
    fun aLockedStreamLosesOnlyItsBrokenEnd() {
        val secret = "secret".toByteArray()
        val content = CharArray(1000) { 'a' + it % 26 }.concatToString()
        for (revision in listOf(4, 5, 6)) for (cut in listOf(1, 16)) {
            val file = lockedWith(content, secret, revision)
            val bytes = file.readBytes()
            val end = endOfData(file)
            for (place in end - cut until end) bytes[place] = (bytes[place] + 1).toByte()
            file.writeBytes(bytes)

            PdfObjectSource.open(file, secret).use { source ->
                val contents = (pageOf(source) as PdfDictionary)[PdfName("Contents")] as PdfIndirectReference
                assertEquals("$revision $cut", content.take(976), read(source, contents.objNumber, isDecoded = true).take(976))
            }
        }
    }

    @Test
    fun aPageInheritsThroughTheTreeWhateverItsParentSays() {
        val inherited = "/MediaBox[0 0 70 80]/Rotate 90/Resources<</A 1>>"
        val expected = listOf("[0 0 70 80]", "90", "<</A 1>>")
        val other = "<</Type/Pages/Kids[]/MediaBox[0 0 9 9]/Rotate 180>>"
        for (parent in listOf("", "2 0 R", "3 0 R", "4 0 R", "1 0 R", "99 0 R", "null", "7")) {
            val page = if (parent.isEmpty()) "<</Type/Page>>" else "<</Type/Page/Parent $parent>>"
            assertInherited(parent, expected, "<</Type/Pages/Kids[3 0 R]/Count 1$inherited>>", page, other)
            assertInherited("node $parent", expected, "<</Type/Pages/Kids[5 0 R]/Count 1$inherited>>", page, other, "<</Type/Pages/Kids[3 0 R]/Count 1>>")
        }
        val page = "<</Type/Page/Parent 2 0 R/Rotate null/Resources<</B 2>>/MediaBox 6 0 R>>"
        assertInherited("nearest", listOf("[0 0 5 5]", "270", "<</B 2>>"), "<</Type/Pages/Kids[5 0 R]/Count 1$inherited>>", page, other, "<</Type/Pages/Kids[3 0 R]/Count 1/Rotate 270/MediaBox[0 0 5 5]>>", "null")
    }

    @Test
    fun aSourceClosesTwiceAndLeavesNoOpenFile() {
        val descriptors = File("/proc/self/fd")
        val file = raw(CATALOG, PAGES, PAGE)
        val locked = TestPdfs.encrypted(File(temp.root, "locked.pdf"), "secret".toByteArray(), 6)
        PdfObjectSource.open(file).close()

        val before = checkNotNull(descriptors.list()).size
        repeat(20) {
            PdfObjectSource.open(file).run {
                close()
                close()
            }
            runCatching { PdfObjectSource.open(locked) }
        }
        assertEquals(before, checkNotNull(descriptors.list()).size)
    }

    @Test
    fun everyPasswordGetsKeysOfItsOwn() {
        val values = List(2) { PdfObjectSource.encryption("secret".toByteArray(), permissions = 0) }

        for (value in values) assertEquals(212, value.size)
        assertFalse(values[0].copyOf(32).contentEquals(values[1].copyOf(32)))
    }

    @Test
    fun thePermissionsStandInTheirOwnEntryAndLockedAsWell() {
        for ((asked, given) in listOf(0 to -3904, (1 shl 9) to -3392, -1 to -4)) {
            val values = PdfObjectSource.encryption("secret".toByteArray(), asked)
            val cipher = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(values, 0, 32, "AES")) }
            val locked = ByteBuffer.wrap(cipher.doFinal(values, 192, 16)).order(ByteOrder.LITTLE_ENDIAN)

            assertEquals(given, ByteBuffer.wrap(values, 208, 4).int)
            assertEquals(given to -1, locked.int to locked.int)
            assertEquals(listOf('T', 'a', 'd', 'b'), (8..11).map { Char(locked.array()[it].toInt()) })
        }
    }

    private fun assertPages(message: String, expected: List<Int>, vararg objects: String) {
        PdfObjectSource.open(raw(CATALOG, *objects)).use { assertEquals(message, expected, it.pages.asList()) }
    }

    private fun assertInherited(message: String, expected: List<String>, vararg objects: String) {
        PdfObjectSource.open(raw(CATALOG, *objects)).use { source ->
            val page = pageOf(source) as PdfDictionary
            assertEquals(message, expected, listOf("MediaBox", "Rotate", "Resources").map { "${page[PdfName(it)]}" })
        }
    }

    private fun aroundBroken(written: String, place: Int): File {
        fun number(index: Int) = index + if (index < place) 1 else 2
        val whole = listOf(
            "<</Type/Catalog/Pages ${number(1)} 0 R>>", "<</Type/Pages/Kids[${number(2)} 0 R]/Count 1>>",
            "<</Type/Page/Parent ${number(1)} 0 R/MediaBox[0 0 100 100]/Contents ${number(3)} 0 R>>", RawPdf.stream(DRAWING)
        )
        val objects = whole.take(place) + written + whole.drop(place)
        val file = RawPdf.write(File(temp.root, "broken.pdf"), *objects.toTypedArray(), trailer = "/Root ${number(0)} 0 R")
        file.writeText(file.readText(Charsets.ISO_8859_1).replace("$NO_END\nendobj", ""), Charsets.ISO_8859_1)
        return damage(file, "0")
    }

    private fun lockedWith(content: String, secret: ByteArray, revision: Int): File {
        while (true) {
            val file = TestPdfs.encrypted(File(temp.root, "locked.pdf"), secret, revision, content = content)
            val endsLikeALine = file.readBytes()[endOfData(file) - 1] == '\r'.code.toByte()
            if (!endsLikeALine) return file
        }
    }

    private fun endOfData(locked: File): Int = locked.readText(Charsets.ISO_8859_1).let { it.indexOf("\nendstream", it.indexOf("/Length 10")) }

    private fun packed(separator: String, vararg objects: String): Pair<String, String> {
        val starts = objects.indices.map { index -> objects.take(index).sumOf { it.length + separator.length } }
        val index = starts.withIndex().joinToString(" ", postfix = separator) { (at, start) -> "${11 + at} $start" }
        return index + objects.joinToString(separator) to "/Type/ObjStm/N ${objects.size}/First ${index.length}"
    }

    private fun withIndex(index: String, objects: String, isPacked: Boolean): File {
        val content = "$index $objects"
        val entries = "/Type/ObjStm/N ${(index.split(" ").size + 1) / 2}/First ${index.length + 1}"
        val (data, filter) = if (isPacked) deflated(content) to "/Filter/FlateDecode" else content to ""
        return damage(raw("<</Type/Catalog/Pages 11 0 R>>", *Array(11) { "<</Old ${it + 2}>>" }, RawPdf.stream(data, "$entries$filter")), "0")
    }

    private fun deflated(content: String): String {
        val packed = ByteArrayOutputStream()
        DeflaterOutputStream(packed).use { it.write(content.toByteArray(Charsets.ISO_8859_1)) }
        return packed.toString(Charsets.ISO_8859_1.name())
    }

    private fun pageOf(source: PdfObjectSource): PdfObject = PdfObjectSource.Loaded().also { source.loadPage(0, it) }.toObject()

    private fun damage(file: File, startOfTable: String): File = file.apply {
        val text = readText(Charsets.ISO_8859_1)
        writeText("${text.substringBeforeLast("startxref")}startxref\n$startOfTable\n%%EOF\n", Charsets.ISO_8859_1)
    }

    private fun withoutAByte(file: File): File = file.apply {
        val text = readText(Charsets.ISO_8859_1)
        val comment = text.indexOf("\n%") + 2
        writeText(text.removeRange(comment, comment + 1), Charsets.ISO_8859_1)
    }

    private fun loadAll(source: PdfObjectSource): Int {
        val loaded = PdfObjectSource.Loaded()
        return (1 until source.objectCount).count { number ->
            source.loadObject(number, loaded)
            loaded.toObject() is PdfDictionary
        }
    }

    private fun read(source: PdfObjectSource, number: Int, isDecoded: Boolean = false): String {
        val content = StringBuilder()
        source.openStream(number, isDecoded)
        while (true) {
            val count = source.readBlock()
            if (count == 0) return "$content"
            content.append(String(source.block, 0, count, Charsets.ISO_8859_1))
        }
    }

    private fun raw(vararg objects: String) = RawPdf.write(File(temp.root, "source.pdf"), *objects)

    private companion object {
        const val CATALOG = "<</Type/Catalog/Pages 2 0 R>>"
        const val PAGES = "<</Type/Pages/Kids[3 0 R]/Count 1>>"
        const val PAGE = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]>>"
        const val DRAWING = "0 g 1 1 9 9 re f"
        const val NO_END = "#"
        const val DRAWN_PAGE = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]/Contents 9 0 R>>"
    }
}
