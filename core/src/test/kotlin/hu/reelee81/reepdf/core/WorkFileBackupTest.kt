package hu.reelee81.reepdf.core

import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkFileBackupTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun backupIn(dir: File) = WorkFileBackup(dir, "source.pdf", "nup.pdf", "source_copy.pdf", "nup_copy.pdf")

    @Test
    fun aBackupCopiesBothWorkFilesAndReplacesOlderCopies() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "nup.pdf").writeText("nup")
        File(dir, "source_copy.pdf").writeText("an older and longer source copy")

        backupIn(dir).backup()

        assertEquals("source", File(dir, "source_copy.pdf").readText())
        assertEquals("nup", File(dir, "nup_copy.pdf").readText())
    }

    @Test
    fun aMissingWorkFileGetsNoCopy() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")

        backupIn(dir).backup()

        assertTrue(File(dir, "source_copy.pdf").exists())
        assertFalse(File(dir, "nup_copy.pdf").exists())
    }

    @Test
    fun aRestoreBringsBackBothFilesAndClearsEverythingElse() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "nup.pdf").writeText("nup")
        val backup = backupIn(dir)
        backup.backup()
        File(dir, "source.pdf").writeText("half written")
        File(dir, "nup.pdf").delete()
        File(dir, "source_temp_work.pdf").writeText("work")

        assertTrue(backup.restore())

        assertEquals(setOf("source.pdf", "nup.pdf"), dir.list()!!.toSet())
        assertEquals("source", File(dir, "source.pdf").readText())
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aRestoreWithoutALayoutCopyReportsItAndKeepsOnlyTheSource() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        val backup = backupIn(dir)
        backup.backup()
        File(dir, "nup.pdf").writeText("new layout")

        assertFalse(backup.restore())

        assertEquals(setOf("source.pdf"), dir.list()!!.toSet())
        assertEquals("source", File(dir, "source.pdf").readText())
    }

    @Test
    fun aSourceFolderIsBackedUpAndRestoredWithAllItsParts() {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first")
        File(source, "0002.pdf").writeText("second")
        File(dir, "nup.pdf").writeText("nup")
        File(dir, "source_copy").apply { mkdirs() }.resolve("0009.pdf").writeText("an older copy")
        val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf")

        backup.backup()
        assertEquals(setOf("0001.pdf", "0002.pdf"), File(dir, "source_copy").list()!!.toSet())

        File(source, "0002.pdf").writeText("half written")
        File(source, "0003.pdf").writeText("new part")
        File(source, "0003.pdf.work").writeText("work")
        File(dir, "other").apply { mkdirs() }.resolve("kept.tmp").writeText("other")

        assertTrue(backup.restore())

        assertEquals(setOf("source", "nup.pdf", "other"), dir.list()!!.toSet())
        assertEquals(setOf("0001.pdf", "0002.pdf"), source.list()!!.toSet())
        assertEquals("first", File(source, "0001.pdf").readText())
        assertEquals("second", File(source, "0002.pdf").readText())
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aFailedBackupThrowsLeavesNoCopiesAndKeepsTheWorkFiles() {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first")
        val unreadable = File(source, "0002.pdf").apply { writeText("second") }
        File(dir, "nup.pdf").writeText("nup")
        File(dir, "nup_copy.pdf").writeText("an older layout copy")
        assumeTrue(unreadable.setReadable(false) && !unreadable.canRead())
        val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf")

        try {
            assertTrue(runCatching { backup.backup() }.isFailure)
        } finally {
            unreadable.setReadable(true)
        }

        assertEquals(setOf("source", "nup.pdf"), dir.list()!!.toSet())
        assertEquals(setOf("0001.pdf", "0002.pdf"), source.list()!!.toSet())
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aSourceFolderThatCannotBeListedFailsTheBackupAndLeavesNoCopies() {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first")
        File(dir, "nup.pdf").writeText("nup")
        assumeTrue(source.setReadable(false) && source.listFiles() == null)
        val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf")

        try {
            assertTrue(runCatching { backup.backup() }.exceptionOrNull() is IOException)
        } finally {
            source.setReadable(true)
        }

        assertEquals(setOf("source", "nup.pdf"), dir.list()!!.toSet())
        assertEquals(setOf("0001.pdf"), source.list()!!.toSet())
        assertEquals("first", File(source, "0001.pdf").readText())
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aSubfolderThatCannotBeListedFailsTheBackupAndLeavesNoCopies() {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first")
        val inner = File(source, "inner").apply { mkdirs() }
        File(inner, "part.pdf").writeText("inner")
        File(dir, "nup.pdf").writeText("nup")
        assumeTrue(inner.setReadable(false) && inner.listFiles() == null)
        val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf")

        try {
            assertTrue(runCatching { backup.backup() }.exceptionOrNull() is IOException)
        } finally {
            inner.setReadable(true)
        }

        assertEquals(setOf("source", "nup.pdf"), dir.list()!!.toSet())
        assertEquals(setOf("0001.pdf", "inner"), source.list()!!.toSet())
        assertEquals("inner", File(inner, "part.pdf").readText())
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aRestoreLeavesTheFilesItIsToldToKeep() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "nup.pdf").writeText("nup")
        val backup = WorkFileBackup(dir, "source.pdf", "nup.pdf", "source_copy.pdf", "nup_copy.pdf") { it.name == "123_in_2" }
        backup.backup()
        File(dir, "123_in_2").writeText("next import")
        File(dir, "source.pdf.work").writeText("work")

        assertTrue(backup.restore())

        assertEquals(setOf("source.pdf", "nup.pdf", "123_in_2"), dir.list()!!.toSet())
        assertEquals("next import", File(dir, "123_in_2").readText())
        assertEquals("source", File(dir, "source.pdf").readText())
    }

    @Test
    fun aBackupRunningOutOfMemoryLeavesNoCopies() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "nup.pdf").writeText("nup")
        var checks = 0

        assertThrows(OutOfMemoryError::class.java) {
            backupIn(dir).backup { if (++checks == 3) throw OutOfMemoryError() }
        }

        assertEquals(setOf("source.pdf", "nup.pdf"), dir.list()!!.toSet())
    }

    @Test
    fun aCancelledBackupStopsLeavesNoCopiesAndKeepsTheWorkFiles() {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first")
        File(source, "0002.pdf").writeText("second")
        File(dir, "nup.pdf").writeText("nup")
        val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf")
        var checks = 0

        assertThrows(CancellationException::class.java) {
            backup.backup { if (++checks == 3) throw CancellationException("cancelled") }
        }

        assertEquals(setOf("source", "nup.pdf"), dir.list()!!.toSet())
        assertEquals(setOf("0001.pdf", "0002.pdf"), source.list()!!.toSet())
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aBackupWithoutALayoutDropsAnOlderLayoutCopy() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "nup_copy.pdf").writeText("an older layout copy")
        val backup = backupIn(dir)

        backup.backup()
        File(dir, "nup.pdf").writeText("new layout")

        assertFalse(backup.restore())
        assertEquals(setOf("source.pdf"), dir.list()!!.toSet())
    }

    @Test
    fun aRestoreKeepsTheCopyWhenTheWorkFileCannotBeReplaced() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "nup.pdf").writeText("nup")
        val backup = backupIn(dir)
        backup.backup()
        File(dir, "nup.pdf").delete()
        val blocked = File(dir, "nup.pdf").apply { mkdirs() }
        val locked = File(blocked, "inner").apply { mkdirs() }.resolve("part.pdf").apply { writeText("x") }
        assumeTrue(locked.parentFile!!.setWritable(false))

        try {
            assertTrue(runCatching { backup.restore() }.exceptionOrNull() is IOException)
            assertEquals("nup", File(dir, "nup_copy.pdf").readText())
        } finally {
            locked.parentFile!!.setWritable(true)
        }
        assertEquals("source", File(dir, "source.pdf").readText())
    }

    @Test
    fun aRestoreThatCannotPutBackTheSourceThrowsAndKeepsTheSourceCopy() {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first")
        File(dir, "nup.pdf").writeText("nup")
        val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf")
        backup.backup()
        File(source, "0001.pdf").writeText("modified")
        val locked = File(source, "inner").apply { mkdirs() }.resolve("part.pdf").apply { writeText("x") }
        assumeTrue(locked.parentFile!!.setWritable(false))

        try {
            assertTrue(runCatching { backup.restore() }.exceptionOrNull() is IOException)
            assertEquals("first", File(dir, "source_copy").resolve("0001.pdf").readText())
        } finally {
            locked.parentFile!!.setWritable(true)
        }
        assertEquals("nup", File(dir, "nup.pdf").readText())
    }

    @Test
    fun aRestoreWithoutCopiesEmptiesTheFolder() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        File(dir, "other.tmp").writeText("other")

        assertFalse(backupIn(dir).restore())

        assertEquals(emptySet<String>(), dir.list()!!.toSet())
    }

    @Test
    fun aBackupIsUnfinishedUntilTheNewFilesAreCompleteOrTheOldOnesAreBack() {
        val dir = temp.newFolder()
        File(dir, "source.pdf").writeText("source")
        val mark = File(dir, WorkFileBackup.UNFINISHED_NAME)
        val backup = backupIn(dir)

        backup.backup(OPERATION)
        assertEquals(listOf("$OPERATION", "source_copy.pdf"), mark.readLines())
        backup.finish()
        assertFalse(mark.exists())

        backup.backup()
        assertTrue(mark.exists())
        backup.restore()
        assertFalse(mark.exists())
    }

    @Test
    fun aStopAnywhereIsFollowedByTheOldFilesUntilTheNewLayoutIsInPlaceAndThenByTheNewOnes() {
        val after = started().let { dir ->
            CHANGING.forEach { it(dir) }
            content(dir) - WorkFileBackup.UNFINISHED_NAME - COPIES
        }
        for (stop in 0..CHANGING.size) {
            val dir = started()
            val before = content(dir) - WorkFileBackup.UNFINISHED_NAME - COPIES
            CHANGING.take(stop).forEach { it(dir) }

            backupOfParts(dir).recover()

            if (stop < IN_PLACE) assertEquals("stopped after $stop steps of the change", before, content(dir))
            else assertEquals("stopped after $stop steps of the change", after, content(dir) - COPIES)
        }
        for (stop in 1..RESTORING.size) {
            val dir = started()
            val before = content(dir) - WorkFileBackup.UNFINISHED_NAME - COPIES
            CHANGING.forEach { it(dir) }
            RESTORING.take(stop).forEach { it(dir) }

            backupOfParts(dir).recover()

            assertEquals("stopped after $stop steps of the restore", before, content(dir))
        }
    }

    @Test
    fun aStopInTheFirstImportLeavesNothing() {
        for (stop in 0 until IN_PLACE) {
            val dir = temp.newFolder()
            backupOfParts(dir).backup(OPERATION)
            File(dir, "source").mkdirs()
            CHANGING.take(stop).forEach { it(dir) }

            backupOfParts(dir).recover()

            assertEquals("$stop", emptyMap<String, String>(), content(dir))
        }
    }

    @Test
    fun aRestoreWithoutEveryCopyLeavesNothingInsteadOfAMixture() {
        for (stop in 0..CHANGING.size) for (lost in COPIES) for (restores in listOf(true, false)) {
            val dir = started()
            CHANGING.take(stop).forEach { it(dir) }
            assertTrue(File(dir, lost).delete())
            val backup = backupOfParts(dir)

            if (restores) assertFalse(backup.restore()) else if (stop < IN_PLACE) backup.recover() else continue

            assertEquals("$lost is lost after $stop steps", emptyMap<String, String>(), content(dir))
        }
    }

    @Test
    fun aRestoreNotesThatItHasBegunBeforeItTouchesAnything() {
        for (isFinished in listOf(false, true)) {
            val dir = started()
            CHANGING.forEach { it(dir) }
            if (isFinished) backupOfParts(dir).finish()
            val before = content(dir) - WorkFileBackup.UNFINISHED_NAME
            val stopping = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf", PageArraysFile(dir)) { throw StackOverflowError("stopped") }
            File(dir, "other.tmp").writeText("other")

            assertThrows(StackOverflowError::class.java) { stopping.restore() }

            assertEquals(before, content(dir) - WorkFileBackup.UNFINISHED_NAME - "other.tmp")
            assertEquals("returning", File(dir, WorkFileBackup.UNFINISHED_NAME).readLines().first())
            backupOfParts(dir).recover()
            assertEquals("first layout", File(dir, "nup.pdf").readText())
        }
    }

    @Test
    fun aFinishedChangeStaysUntilItIsForgotten() {
        val dir = started()
        CHANGING.forEach { it(dir) }
        backupOfParts(dir).finish()
        val after = content(dir)
        backupOfParts(dir).recover()
        assertEquals(after, content(dir))

        backupOfParts(dir).forget()
        backupOfParts(dir).finish()
        backupOfParts(dir).recover()
        assertEquals(emptyMap<String, String>(), content(dir))
    }

    @Test
    fun aForgottenChangeLeavesNothingWhereverItStops() {
        for (stop in 0..CHANGING.size) for (goesOn in listOf(true, false)) {
            val dir = started()
            CHANGING.take(stop).forEach { it(dir) }
            backupOfParts(dir).forget()
            if (goesOn) {
                CHANGING.drop(stop).forEach { it(dir) }
                backupOfParts(dir).finish()
            }
            backupOfParts(dir).recover()
            assertEquals("$stop", emptyMap<String, String>(), content(dir))
        }
    }

    @Test
    fun aChangeForgottenWhileItsFilesAreCopiedLeavesNothing() {
        var checks = 0
        backupOfParts(copyOfPages()).backup(OPERATION) { checks++ }
        assertTrue(checks > COPIES.size)
        for (at in 1..checks) {
            val dir = copyOfPages()
            var check = 0
            assertThrows(CancellationException::class.java) {
                backupOfParts(dir).backup(OPERATION) {
                    if (++check == at) backupOfParts(dir).forget()
                    if (check >= at) throw CancellationException("discarded")
                }
            }
            backupOfParts(dir).recover()
            assertEquals("forgotten at check $at", emptyMap<String, String>(), content(dir))
        }
    }

    @Test
    fun anEditStillToBeAppliedStaysOnlyWithThePagesItBelongsTo() {
        for (isForgotten in listOf(false, true)) {
            val dir = started()
            File(dir, "edited_1.pdf").writeText("edited")
            val backup = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf", PageArraysFile(dir), isPending = { it.name.startsWith("edited_") })
            if (isForgotten) backup.forget()
            backup.recover()
            assertEquals(!isForgotten, File(dir, "edited_1.pdf").exists())
            assertEquals(!isForgotten, File(dir, "nup.pdf").exists())
        }
    }

    @Test
    fun pagesWithoutALayoutAreLeftoversButALayoutAloneStays() {
        val dir = temp.newFolder()
        File(dir, "source").mkdirs()
        File(dir, "source/0002.pdf").writeText("left part")
        File(dir, "source_copy").mkdirs()
        File(dir, "source_copy/0001.pdf").writeText("left copy")
        File(dir, "kept").writeText("kept")
        WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf", PageArraysFile(dir)) { it.name == "kept" }.recover()
        assertEquals(setOf("kept"), content(dir).keys)

        val layout = temp.newFolder()
        File(layout, "nup.pdf").writeText("layout")
        backupOfParts(layout).recover()
        assertEquals(setOf("nup.pdf"), content(layout).keys)
    }

    @Test
    fun aNewBackupNoLongerCountsOnTheCopiesOfTheOneBefore() {
        val dir = started()
        CHANGING.forEach { it(dir) }
        val changed = content(dir) - WorkFileBackup.UNFINISHED_NAME - COPIES
        val dead = temp.newFolder()
        var checks = 0

        backupOfParts(dir).backup { if (++checks == 2) dir.copyRecursively(dead, overwrite = true) }
        val half = (content(dead).keys - changed.keys).single()
        assertTrue(half, half.startsWith("source_copy/"))
        backupOfParts(dead).recover()

        assertEquals(changed, content(dead) - half)
    }

    @Test
    fun aChangeCancelledAfterItsEndIsStillTakenBack() {
        val dir = started()
        val before = content(dir) - WorkFileBackup.UNFINISHED_NAME - COPIES
        CHANGING.forEach { it(dir) }
        val backup = backupOfParts(dir)
        backup.finish()

        assertTrue(backup.restore())

        assertEquals(before, content(dir))
    }

    private fun backupOfParts(dir: File) = WorkFileBackup(dir, "source", "nup.pdf", "source_copy", "nup_copy.pdf", PageArraysFile(dir))

    private fun started(): File = copyOfPages().also { backupOfParts(it).backup(OPERATION) }

    private fun copyOfPages(): File {
        val dir = temp.newFolder()
        val source = File(dir, "source").apply { mkdirs() }
        File(source, "0001.pdf").writeText("first part")
        File(source, "0002.pdf").writeText("second part")
        PageArraysFile(dir).replace(layout(dir, "first layout"), File(dir, "nup.pdf"), first, PagesShown(OPERATION - 1, setOf(1), null, 5))
        return dir
    }

    private fun content(dir: File): Map<String, String> =
        dir.walk().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readBytes().contentToString() }

    private val first = PageArrays(intArrayOf(0, 1), intArrayOf(5, 9), mapOf(1 to PdfCropRect(0f, 0f, 1f, 0.5f)))
    private val second = PageArrays(intArrayOf(1, 1), intArrayOf(5, 9), emptyMap())

    private fun backupWithPages(dir: File) =
        WorkFileBackup(dir, "source.pdf", "nup.pdf", "source_copy.pdf", "nup_copy.pdf", PageArraysFile(dir))

    private fun layout(dir: File, content: String): File = File(dir, "nup.part").apply { writeText(content) }

    @Test
    fun thePageArraysAreBackedUpAndRestoredWithTheLayout() {
        val dir = temp.newFolder()
        val nup = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        File(dir, "source.pdf").writeText("first source")
        pages.replace(layout(dir, "first layout"), nup, first)
        val backup = backupWithPages(dir)

        backup.backup()
        assertArrayEquals(pages.file.readBytes(), pages.copy.readBytes())
        File(dir, "source.pdf").writeText("second source")
        pages.replace(layout(dir, "second layout"), nup, second)
        pages.prepare(layout(dir, "third layout"), second)

        assertTrue(backup.restore())
        assertEquals("first layout", nup.readText())
        assertEquals("first source", File(dir, "source.pdf").readText())
        assertEquals(first, pages.read(nup))
        assertEquals(listOf("nup.pdf", PageArraysFile.NAME, "source.pdf"), dir.list()!!.sorted())
    }

    @Test
    fun aRestoreDropsThePageArraysWhenThereWereNoneBefore() {
        val dir = temp.newFolder()
        val nup = File(dir, "nup.pdf").apply { writeText("first layout") }
        val pages = PageArraysFile(dir)
        val backup = backupWithPages(dir)

        backup.backup()
        assertFalse(pages.copy.exists())
        pages.replace(layout(dir, "second layout"), nup, second)

        assertTrue(backup.restore())
        assertEquals("first layout", nup.readText())
        assertNull(pages.read(nup))
        assertFalse(pages.file.exists())
    }

    @Test
    fun aBackupFirstFinishesAStopBetweenTheTwoRenames() {
        val dir = temp.newFolder()
        val nup = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(layout(dir, "first layout"), nup, first)
        val next = layout(dir, "second layout")
        pages.prepare(next, second)
        WorkFiles.replace(next, nup)

        backupWithPages(dir).backup()

        assertFalse(pages.prepared.exists())
        assertEquals(second, PageArraysFormat.decode(pages.file.readBytes())!!.arrays)
        assertArrayEquals(pages.file.readBytes(), pages.copy.readBytes())
        assertEquals(second, pages.read(nup))
    }

    @Test
    fun aBackupDropsPageArraysThatBelongToAnotherLayout() {
        val dir = temp.newFolder()
        val nup = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(layout(dir, "first layout"), nup, first)
        nup.writeText("layout of another workspace")

        backupWithPages(dir).backup()

        assertFalse(pages.file.exists())
        assertFalse(pages.copy.exists())
    }

    @Test
    fun everyStopInsideTheRestoreLeavesThePageArraysOfTheLayoutOnDisk() {
        val dir = temp.newFolder()
        val nup = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(layout(dir, "first layout"), nup, first)
        backupWithPages(dir).backup()
        pages.replace(layout(dir, "second layout"), nup, second)

        assertTrue(pages.copy.renameTo(pages.prepared))
        assertEquals(second, pages.read(nup))

        assertTrue(nup.delete())
        assertTrue(File(dir, "nup_copy.pdf").renameTo(nup))
        assertEquals(first, pages.read(nup))

        pages.settle(nup)
        assertFalse(pages.prepared.exists())
        assertEquals(first, PageArraysFormat.decode(pages.file.readBytes())!!.arrays)
    }

    private companion object {
        const val OPERATION = 1_798_502_400_123
        const val IN_PLACE = 6
        val COPIES = setOf("source_copy/0001.pdf", "source_copy/0002.pdf", "nup_copy.pdf", PageArraysFile.COPY_NAME)

        val CHANGING: List<(File) -> Unit> = listOf(
            { File(it, "source/0001.pdf").writeText("changed part") },
            { File(it, "source/0002.pdf").delete() },
            { File(it, "source/0003.pdf").writeText("new part") },
            { File(it, "nup.pdf.part").writeText("second layout") },
            { PageArraysFile(it).prepare(File(it, "nup.pdf.part"), PageArrays(intArrayOf(1, 1), intArrayOf(5, 9), emptyMap()), PagesShown(OPERATION, emptySet(), null, 5)) },
            { File(it, "nup.pdf.part").renameTo(File(it, "nup.pdf")) },
            { PageArraysFile(it).run { prepared.renameTo(file) } }
        )

        val RESTORING: List<(File) -> Unit> = listOf(
            { dir -> File(dir, WorkFileBackup.UNFINISHED_NAME).run { writeText((listOf("returning") + readLines().drop(1)).joinToString("\n")) } },
            { PageArraysFile(it).run { copy.renameTo(prepared) } },
            { File(it, "source/0001.pdf").delete() },
            { File(it, "source").deleteRecursively() },
            { File(it, "source_copy").renameTo(File(it, "source")) },
            { File(it, "nup.pdf").delete() },
            { File(it, "nup_copy.pdf").renameTo(File(it, "nup.pdf")) },
            { PageArraysFile(it).run { prepared.renameTo(file) } }
        )
    }
}
