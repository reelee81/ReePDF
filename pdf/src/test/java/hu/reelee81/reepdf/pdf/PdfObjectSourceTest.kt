package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun theCatalogGivesItsEntriesDirectAndByReference() {
        val file = raw("<</Type/Catalog/Pages 2 0 R/Direct<</A 1>>/Referred 4 0 R>>", PAGES, PAGE, "<</B 2>>")

        PdfObjectSource.open(file).use { source ->
            assertEquals("<</A 1>>", "${source.catalogEntry(PdfName("Direct"))}")
            assertEquals("<</B 2>>", "${source.catalogEntry(PdfName("Referred")) as PdfDictionary}")
            assertNull(source.catalogEntry(PdfName("Missing")))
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
    }
}
