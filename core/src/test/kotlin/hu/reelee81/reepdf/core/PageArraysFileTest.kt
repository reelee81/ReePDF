package hu.reelee81.reepdf.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.CRC32
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PageArraysFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val arrays = PageArrays(
        rotation = intArrayOf(0, 1, 0, 0, 0, 0, 0, 0),
        position = intArrayOf(5, 5, 9, 5, 5, 5, 5, 5),
        crops = mapOf(3 to PdfCropRect(0f, 0f, 1f, 0.54426754f))
    )
    private val rotatedFirst = PageArrays(
        rotation = intArrayOf(1, 1, 0, 0, 0, 0, 0, 0),
        position = intArrayOf(5, 5, 9, 5, 5, 5, 5, 5),
        crops = mapOf(3 to PdfCropRect(0f, 0f, 1f, 0.54426754f))
    )

    @Test
    fun theArraysComeBackForTheWorkFileTheyWereWrittenWith() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)

        pages.replace(work(dir, "layout one"), target, arrays)

        assertEquals("layout one", target.readText())
        assertEquals(arrays, pages.read(target))
        assertFalse(File(dir, "nup.pdf.part").exists())
        assertFalse(pages.prepared.exists())
        assertEquals(listOf("nup.pdf", PageArraysFile.NAME), dir.list()!!.sorted())
    }

    @Test
    fun aNewLayoutReplacesTheArraysTogetherWithTheWorkFile() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)

        pages.replace(work(dir, "layout two"), target, rotatedFirst)

        assertEquals("layout two", target.readText())
        assertEquals(rotatedFirst, pages.read(target))
    }

    @Test
    fun thirtyThousandPagesTakeAboutTwoBytesPerPage() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        val big = PageArrays(
            rotation = IntArray(30_000) { it % 4 },
            position = IntArray(30_000) { 1 + it % 9 },
            crops = (0 until 30_000 step 1000).associateWith { PdfCropRect(0.1f, 0.2f, 0.9f, 0.8f) }
        )

        pages.replace(work(dir, "big layout"), target, big)

        assertTrue(pages.file.length() < 2 * 30_000 + 30 * 20 + 100)
        assertEquals(big, pages.read(target))
    }

    @Test
    fun valuesThatDoNotFitInAByteAreKeptExactly() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        val odd = PageArrays(intArrayOf(-1, 300, Int.MAX_VALUE, Int.MIN_VALUE), intArrayOf(), emptyMap())

        pages.replace(work(dir, "layout"), target, odd)

        assertEquals(odd, pages.read(target))
    }

    @Test
    fun theArraysOfAnotherWorkFileAreNeverUsed() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)

        target.writeText("layout of another workspace")

        assertNull(pages.read(target))
    }

    @Test
    fun aWorkFileOfTheSameLengthButOtherContentIsAnotherWorkFile() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)

        target.writeText("layout two")

        assertNull(pages.read(target))
    }

    @Test
    fun aCopiedAndRestoredWorkFileKeepsItsArraysWhateverItsTime() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)
        val targetCopy = File(dir, "nup_copy.pdf")
        val pagesCopy = File(dir, "page_arrays_copy.bin")
        WorkFiles.copy(target, targetCopy) {}
        WorkFiles.copy(pages.file, pagesCopy) {}

        pages.replace(work(dir, "layout two"), target, rotatedFirst)
        assertTrue(targetCopy.setLastModified(targetCopy.lastModified() - 60_000))
        WorkFiles.replace(targetCopy, target)
        WorkFiles.replace(pagesCopy, pages.file)

        assertEquals(arrays, pages.read(target))
    }

    @Test
    fun withoutAWorkFileThereAreNoArrays() {
        val dir = temp.newFolder()
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), File(dir, "nup.pdf"), arrays)

        assertNull(pages.read(File(dir, "missing.pdf")))
        assertNull(PageArraysFile(temp.newFolder()).read(File(dir, "nup.pdf")))
    }

    @Test
    fun aStopBeforeTheWorkFileIsReplacedKeepsTheOldPair() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)

        pages.prepare(work(dir, "layout two"), rotatedFirst)

        assertEquals("layout one", target.readText())
        assertEquals(arrays, pages.read(target))
        pages.settle(target)
        assertFalse(pages.prepared.exists())
        assertEquals(arrays, pages.read(target))
    }

    @Test
    fun aStopBetweenTheTwoRenamesTakesTheNewArraysAndTheNextStartFinishesTheSwap() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)

        val next = work(dir, "layout two")
        pages.prepare(next, rotatedFirst)
        WorkFiles.replace(next, target)

        assertEquals(rotatedFirst, pages.read(target))
        pages.settle(target)
        assertFalse(pages.prepared.exists())
        assertEquals(rotatedFirst, pages.read(target))
        assertEquals(rotatedFirst, PageArraysFormat.decode(pages.file.readBytes())!!.arrays)
    }

    @Test
    fun aStopWhileThePreparedFileIsWrittenLeavesTheOldPair() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)
        val full = PageArraysFormat.encode(WorkFileIdentity.of(target)!!, rotatedFirst)
        File(dir, PageArraysFile.NAME + ".part.tmp").writeBytes(full.copyOf(full.size / 2))

        assertEquals(arrays, pages.read(target))
    }

    @Test
    fun settlingDropsArraysThatBelongToNoWorkFile() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)
        pages.prepare(work(dir, "layout two"), rotatedFirst)
        target.writeText("layout of another workspace")

        pages.settle(target)

        assertFalse(pages.file.exists())
        assertFalse(pages.prepared.exists())
    }

    @Test
    fun settlingWithoutAWorkFileDropsTheArrays() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout one"), target, arrays)
        target.delete()

        pages.settle(target)

        assertFalse(pages.file.exists())
    }

    @Test
    fun everyCutAndEveryChangedByteIsRejected() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf").apply { writeText("layout one") }
        val bytes = PageArraysFormat.encode(WorkFileIdentity.of(target)!!, arrays)
        assertEquals(arrays, PageArraysFormat.decode(bytes)!!.arrays)

        for (size in bytes.indices) assertNull("cut at $size", PageArraysFormat.decode(bytes.copyOf(size)))
        for (index in bytes.indices) {
            val changed = bytes.copyOf().also { it[index] = (it[index].toInt() xor 0x01).toByte() }
            assertNull("byte $index changed", PageArraysFormat.decode(changed))
        }
        assertNull(PageArraysFormat.decode(bytes + 0.toByte()))
    }

    @Test
    fun anotherMagicVersionOrBrokenCountIsRejectedEvenWithAValidChecksum() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf").apply { writeText("layout one") }
        val body = PageArraysFormat.encode(WorkFileIdentity.of(target)!!, arrays).let { it.copyOf(it.size - Int.SIZE_BYTES) }

        assertNotNull(PageArraysFormat.decode(withChecksum(body)))
        assertNull(PageArraysFormat.decode(withChecksum(body.copyOf().also { it[0] = 'X'.code.toByte() })))
        assertNull(PageArraysFormat.decode(withChecksum(body.copyOf().also { it[4] = 2 })))
        val countAt = 4 + 1 + 8 + 32
        assertNull(PageArraysFormat.decode(withChecksum(body.copyOf().also { it[countAt] = 0x7f })))
        assertNull(PageArraysFormat.decode(withChecksum(body.copyOf().also { it[countAt + 4] = 2 })))
    }

    @Test
    fun aRepeatedCropIndexIsRejected() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf").apply { writeText("layout one") }
        val identity = WorkFileIdentity.of(target)!!
        val twoCrops = PageArrays(intArrayOf(), intArrayOf(), mapOf(1 to PdfCropRect(0f, 0f, 1f, 0.5f), 2 to PdfCropRect(0f, 0f, 1f, 0.5f)))
        val body = PageArraysFormat.encode(identity, twoCrops).let { it.copyOf(it.size - Int.SIZE_BYTES) }
        val secondIndexAt = body.size - 20
        assertEquals(2, body[secondIndexAt + 3].toInt())

        assertNull(PageArraysFormat.decode(withChecksum(body.copyOf().also { it[secondIndexAt + 3] = 1 })))
    }

    @Test
    fun aReaderAlwaysSeesAWholePairWhileTheLayoutIsReplaced() {
        val dir = temp.newFolder()
        val target = File(dir, "nup.pdf")
        val pages = PageArraysFile(dir)
        pages.replace(work(dir, "layout 0"), target, numbered(0))
        val problems = Collections.synchronizedList(ArrayList<String>())
        val writing = AtomicBoolean(true)

        val reader = thread {
            var last = 0
            while (writing.get()) {
                val read = pages.read(target)
                if (read == null) {
                    problems.add("no arrays")
                } else {
                    val number = read.position[0]
                    if (number < last) problems.add("went back from $last to $number")
                    last = number
                }
            }
        }
        for (number in 1..200) pages.replace(work(dir, "layout $number"), target, numbered(number))
        writing.set(false)
        reader.join()

        assertEquals(emptyList<String>(), problems.toList())
        assertEquals(numbered(200), pages.read(target))
    }

    private fun numbered(number: Int) = PageArrays(intArrayOf(number % 4), intArrayOf(number), emptyMap())

    private fun work(dir: File, content: String): File = File(dir, "nup.pdf.part").apply { writeText(content) }

    private fun withChecksum(body: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).run {
            write(body)
            writeInt(CRC32().apply { update(body) }.value.toInt())
            flush()
        }
        return output.toByteArray()
    }
}
