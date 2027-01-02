package hu.reelee81.reepdf.pdf

import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfPasswordProbeTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun aFileWithoutAPasswordOpensAtOnceWithItsPages() {
        val pages = Array(3) { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]>>" }
        val probe = probed(RawPdf.write(file("plain"), CATALOG, "<</Type/Pages/Kids[3 0 R 4 0 R 5 0 R]/Count 3>>", *pages))

        assertTrue(probe.canOpen)
        assertEquals(3, probe.pages)
        assertNull(probe.password)
    }

    @Test
    fun onlyTheRightPasswordOpensALockedFile() {
        val locked = TestPdfs.locked(file("locked"))

        for (typed in listOf(null, "", "wrong")) assertFalse("$typed", probed(locked, typed).canOpen)
        for (typed in listOf("secret", "owner")) {
            val probe = probed(locked, typed)
            assertTrue(typed, probe.canOpen)
            assertArrayEquals(typed, typed.toByteArray(), probe.password)
            assertEquals(typed, 1, probe.pages)
        }
    }

    @Test
    fun anAccentedPasswordOpensWhatAnyProgramMadeOfIt() {
        val typed = "Café"
        for (revision in 2..6) for (charset in listOf(Charsets.UTF_8, Charsets.ISO_8859_1)) {
            val probe = probed(TestPdfs.encrypted(file("accented"), typed.toByteArray(charset), revision), typed)
            assertTrue("R$revision $charset", probe.canOpen)
            assertArrayEquals("R$revision $charset", typed.toByteArray(charset), probe.password)
        }
        for (revision in 5..6) {
            val prepared = "Café 1".toByteArray()
            val probe = probed(TestPdfs.encrypted(file("prepared"), prepared, revision), "Café${Typography.nbsp}1")
            assertArrayEquals("R$revision", prepared, probe.password)
        }
    }

    @Test
    fun whatTheImportHasToTellIsNotAskedForAPassword() {
        val page = "<</Type/Page/Parent 2 0 R/MediaBox[0 0 100 100]>>"
        val files = listOf(
            file("text").apply { writeText("not a pdf") }, file("empty").apply { writeText("") }, File(temp.root, "missing.pdf"),
            file("picture").apply { writeBytes(TestPng(4, 3, TestPng.RGB, depth = 8).bytes()) },
            *listOf("/Count -3", "/Count 99999", "").map { count -> RawPdf.write(file("pages${count.length}"), CATALOG, "<</Type/Pages/Kids[3 0 R]$count>>", page) }.toTypedArray()
        )
        for (file in files) {
            val probe = probed(file)
            assertTrue(file.name, probe.canOpen)
            assertEquals(file.name, 0, probe.pages)
        }
    }

    @Test
    fun aCancelStopsBeforeTheNextCandidate() {
        val locked = TestPdfs.encrypted(file("cancelled"), "Café".toByteArray(Charsets.ISO_8859_1), 4)
        for (allowed in 0..2) {
            var checks = 0
            assertThrows("$allowed", CancellationException::class.java) {
                PdfPasswordProbe.of(locked, "Café") { if (checks++ == allowed) throw CancellationException("cancelled") }
            }
            assertEquals(allowed + 1, checks)
        }
        var checks = 0
        assertTrue(PdfPasswordProbe.of(locked, "Café") { checks++ }.canOpen)
        assertEquals(3, checks)
    }

    @Test
    fun theFileIsClosedHoweverTheProbeEnds() {
        val descriptors = File("/proc/self/fd")
        val locked = TestPdfs.locked(file("locked"))
        val text = file("text").apply { writeText("not a pdf") }
        probed(locked)

        val before = checkNotNull(descriptors.list()).size
        repeat(5) {
            for (typed in listOf(null, "wrong", "secret")) probed(locked, typed)
            probed(text)
        }
        assertEquals(before, checkNotNull(descriptors.list()).size)
    }

    private fun probed(file: File, typed: String? = null) = PdfPasswordProbe.of(file, typed) {}

    private fun file(name: String) = File(temp.root, "$name.pdf").apply { if (!exists()) createNewFile() }

    private companion object {
        const val CATALOG = "<</Type/Catalog/Pages 2 0 R>>"
    }
}
