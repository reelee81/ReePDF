package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfReader
import hu.reelee81.reepdf.core.PageArraysFile
import hu.reelee81.reepdf.core.WorkFileBackup
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfImportPartsTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun theProgressCountsTheOldPagesAndTheLaterFilesToo() {
        val tracker = ProgressTracker { 0L }
        val adding = adding(tracker)
        val measured = listOf(2 to 4, 3 to 1, 1 to 0).map { (pages, laterPages) ->
            adding.add(pdf(pages), null, laterPages)
            tracker.snapshot().let { it.done to it.total }
        }

        assertEquals(listOf(2L to 12L, 7L to 14L, 13L to 19L), measured)
        assertEquals(listOf(6), adding.parts.layout.pageCounts)
    }

    @Test
    fun everyFileIsClosedHoweverItComesIn() {
        val descriptors = File("/proc/self/fd")
        val spoiled = spoiled()
        val hopeless = File(temp.root, "hopeless.pdf").apply { writeText("not a pdf\n%%EOF\nnot a pdf either\n%%EOF\n") }
        val whole = pdf(2)
        val adding = adding(ProgressTracker { 0L })
        adding.add(whole, null, 0)

        val before = checkNotNull(descriptors.list()).size
        val isEarlier = List(3) { listOf(whole, spoiled).map { adding.add(it, null, 0).isEarlier } }.flatten()
        repeat(3) { assertThrows(IOException::class.java) { adding.add(hopeless, null, 0) } }

        assertEquals(List(3) { listOf(false, true) }.flatten(), isEarlier)
        assertEquals(before, checkNotNull(descriptors.list()).size)
        assertEquals(listOf(11), adding.parts.layout.pageCounts)
    }

    @Test
    fun aSaveThatIsCutGivesWayToTheLastWholeOne() {
        val first = pdf(2).readBytes()
        val later = "3 0 obj\n<</Type/Page/Parent 2 0 R/MediaBox[0 0 400 300]/Contents 9 0 R>>\nendobj\n"
        val contents = "9 0 obj\n${RawPdf.stream("0 g ".repeat(500))}\nendobj\n"
        val saves = mapOf(later to (200 to true), "$later$contents" to (200 to true), "$later${contents}xref\n0 1\n" to (400 to false), "" to (200 to false))
        for ((save, expected) in saves) {
            val file = File(temp.root, "cut.pdf").apply { writeBytes(first + save.toByteArray()) }
            val adding = adding(ProgressTracker { 0L })
            val isEarlier = adding.add(file, null, 0).isEarlier
            val width = PdfDocument(PdfReader(adding.parts.file(0))).use { it.getPage(1).mediaBox.width.toInt() }
            assertEquals(save.take(90), expected, width to isEarlier)
            assertEquals(listOf(2), adding.parts.layout.pageCounts)
        }
    }

    @Test
    fun anAttachedFileNeverGivesItsPage() {
        val kind = AttachedPdf.Kind.ONE_SAVE
        val length = AttachedPdf.Length.RIGHT
        val files = mapOf(
            AttachedPdf().apply { addPage(200) }.apply { attach(kind, length) } to (200 to false),
            AttachedPdf().apply { addPage(200) }.apply { save() }.apply { addPage(210) }.apply { attach(kind, length) } to (200 to true),
            AttachedPdf().apply { attach(kind, length) }.apply { addPage(200) } to null
        )
        for ((pdf, expected) in files) for (size in listOf(pdf.attached.last - 40, pdf.attached.last + 1)) {
            val file = File(temp.root, "attached.pdf").apply { writeBytes(pdf.bytes.copyOf(size)) }
            val adding = adding(ProgressTracker { 0L })
            if (expected == null) {
                assertThrows(IOException::class.java) { adding.add(file, null, 0) }
            } else {
                val isEarlier = adding.add(file, null, 0).isEarlier
                assertEquals("$expected $size", expected, PdfDocument(PdfReader(adding.parts.file(0))).use { it.getPage(1).mediaBox.width.toInt() } to isEarlier)
            }
        }
    }

    @Test
    fun aCancelStopsTheSearchForAnEarlierSave() {
        var isCancelled = false
        val adding = adding(ProgressTracker { 0L }) { if (isCancelled) throw CancellationException("cancelled") }
        adding.add(pdf(2), null, 0)

        isCancelled = true
        assertThrows(CancellationException::class.java) { adding.add(spoiled(), null, 0) }
        assertEquals(listOf(2), adding.parts.layout.pageCounts)
    }

    @Test
    fun aCancelStopsTheCopyingOfAnEarlierSave() {
        val work = temp.newFolder()
        val adding = adding(ProgressTracker { 0L }, work) {
            if (work.list().orEmpty().any { it.startsWith("revision_") }) throw CancellationException("cancelled")
        }

        assertThrows(CancellationException::class.java) { adding.add(spoiled(), null, 0) }
        assertEquals(emptyList<String>(), work.list().orEmpty().asList())
    }

    private fun adding(tracker: ProgressTracker, work: File = temp.newFolder(), ensureActive: () -> Unit = {}): PdfImportParts {
        val backup = WorkFileBackup(work, "source_temp", "nup_temp.pdf", "source_temp_copy", "nup_temp_copy.pdf", PageArraysFile(work))
        return PdfImportParts(PdfLayoutChangeOperation.Files(work, File(work, "source_temp"), File(work, "nup_temp.pdf"), backup), "no pages", tracker, ensureActive)
    }

    private fun spoiled(): File {
        val later = "\n9 0 obj\n<</Found true>>\nendobj\ntrailer\n<</Size 10/Root 9 0 R>>\nstartxref\n0\n%%EOF\n"
        return File(temp.root, "spoiled.pdf").apply { writeBytes(pdf(1).readBytes() + later.toByteArray()) }
    }

    private fun pdf(pages: Int): File {
        val kids = (3 until 3 + pages).joinToString(" ") { "$it 0 R" }
        return RawPdf.write(
            File(temp.root, "$pages.pdf"), "<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[$kids]/Count $pages>>",
            *Array(pages) { "<</Type/Page/Parent 2 0 R/MediaBox[0 0 200 300]>>" }
        )
    }
}
