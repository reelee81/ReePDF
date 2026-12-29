package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PageArraysFile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkFolderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val root by lazy { File(temp.root, "cache") }
    private val folder by lazy { WorkFolder(root) }

    @Test
    fun theWorkFilesKeepTheirNames() {
        assertEquals(
            listOf("source_temp", "nup_temp.pdf", "output", "page_arrays.bin"),
            listOf(folder.source, folder.nup, folder.output, folder.pages.file).map { it.relativeTo(root).path }
        )
        assertEquals(listOf("source_temp_copy", "nup_temp_copy.pdf", "page_arrays_copy.bin"), WorkFolder.CANCEL_COPIES)
        assertEquals(listOf(root, folder.source, folder.nup), folder.files.let { listOf(it.workDir, it.sourceDir, it.nup) })
    }

    @Test
    fun aNewFileMakesTheFolderAndEveryIncomingOneGetsAnotherName() {
        assertFalse(root.exists())
        val first = folder.newIncoming()
        val second = folder.newIncoming()

        assertTrue(root.isDirectory)
        assertEquals(listOf("1", "2"), listOf(first, second).map { checkNotNull(Regex("""\d{13}_in_(\d+)""").matchEntire(it.name)).groupValues[1] })
        assertTrue(folder.newImagePdf().name.matches(Regex("""\d{13}_from_image_\d{13}\.pdf""")))
        assertTrue(folder.newEdited().name.matches(Regex("""edited_\d{13}\.pdf""")))
        assertEquals(setOf(root), setOf(first, second, folder.newImagePdf(), folder.newEdited()).map { it.parentFile }.toSet())
    }

    @Test
    fun anIncomingFileIsProtectedUntilItIsReleasedOrDiscarded() {
        val released = folder.newIncoming().apply { writeText("released") }
        val discarded = folder.newIncoming().apply { writeText("discarded") }
        assertEquals(listOf(true, true, true, true), listOf(released, discarded).flatMap { listOf(folder.isIncoming(it), folder.isWork(it)) })

        folder.releaseIncoming(released)
        folder.discardIncoming(discarded)

        assertEquals(listOf(false, false, false, false), listOf(released, discarded).flatMap { listOf(folder.isIncoming(it), folder.isWork(it)) })
        assertTrue(released.exists())
        assertFalse(discarded.exists())
    }

    @Test
    fun onlyTheWorkspaceItselfCountsAsWork() {
        val work = listOf(folder.source, folder.nup, folder.pages.file, folder.pages.prepared)
        for (file in work) assertTrue(file.name, folder.isWork(file))
        for (name in WorkFolder.CANCEL_COPIES + listOf("output", "edited_1.pdf", "nup_temp.pdf.part")) assertFalse(name, folder.isWork(File(root, name)))
        for (file in work) assertFalse(file.name, folder.isIncoming(file))
    }

    @Test
    fun aRestoredBackupKeepsTheIncomingTheSharedAndTheEditedFileAndDropsTheRest() {
        folder.create()
        folder.source.mkdirs()
        File(folder.source, "0001.pdf").writeText("part")
        folder.nup.writeText("nup")
        folder.backup.backup()
        val incoming = folder.newIncoming().apply { writeText("incoming") }
        folder.output.mkdirs()
        val edited = folder.newEdited().apply { writeText("edited") }
        File(folder.source, "0001.pdf").writeText("changed part")
        folder.nup.writeText("changed nup")
        File(root, "nup_temp.pdf.part").writeText("half")

        assertTrue(folder.backup.restore())

        assertEquals(listOf("nup", "part"), listOf(folder.nup, File(folder.source, "0001.pdf")).map { it.readText() })
        assertEquals(setOf(incoming.name, edited.name, "nup_temp.pdf", "source_temp", "output"), root.list().orEmpty().toSet() - PageArraysFile.NAME)
    }
}
