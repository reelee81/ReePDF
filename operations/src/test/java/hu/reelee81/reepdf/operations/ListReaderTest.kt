package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.PageSizes
import hu.reelee81.reepdf.viewer.MainListCells
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ListReaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val bench by lazy {
        Bench(temp.root, mapOf("one" to FakeFile("one.pdf", "application/pdf", pdf(temp.newFile(), 200, 210, 220).readBytes()))).also { it.import("one") }
    }
    private val reader by lazy { ListReader(bench.host, bench.operations.progressTracker::stage) }

    @After
    fun tearDown() = bench.close()

    @Test
    fun aSinglePageOnASheetIsShownInItsOwnSize() {
        assertEquals(listOf(200f to 300f, 210f to 300f, 220f to 300f), sizes(read(layout(1, 1), per = 1)))
    }

    @Test
    fun knownSizesAreNotReadAgainUnlessTheirNumberDiffers() {
        val known = PageSizes(floatArrayOf(10f, 11f, 12f), floatArrayOf(20f, 21f, 22f))
        assertEquals(listOf(10f to 20f, 11f to 21f, 12f to 22f), sizes(read(layout(1, 1), per = 1, known)))

        val stale = PageSizes(floatArrayOf(10f), floatArrayOf(20f))
        assertEquals(listOf(200f to 300f, 210f to 300f, 220f to 300f), sizes(read(layout(1, 1), per = 1, stale)))
    }

    @Test
    fun severalPagesOnASheetShareTheSizeOfTheSheet() {
        assertEquals(listOf(595f to 842f, 595f to 842f), sizes(read(layout(2, 1), per = 2)))
        assertEquals(listOf(842f to 595f, 842f to 595f), sizes(read(layout(1, 2, isLandscape = true), per = 2)))
    }

    @Test
    fun withoutOneOfTheWorkFilesTheListIsEmpty() {
        bench.folder.nup.renameTo(bench.folder.newEdited())
        assertEquals(0, read(layout(1, 1), per = 1).groups)
        bench.folder.nup.writeText("layout")
        assertEquals(3, read(layout(1, 1), per = 1).groups)
        bench.folder.source.deleteRecursively()
        assertEquals(0, read(layout(1, 1), per = 1).groups)
    }

    @Test
    fun theListIsReadAfterTheCleanUpsBeforeIt() = runBlocking {
        val gate = CompletableDeferred<Boolean>()
        bench.host.clearAll { gate.await() }
        val reading = async { reader.read(1, layout(1, 1), null) }
        delay(300.milliseconds)
        assertFalse(reading.isCompleted)

        gate.complete(true)
        assertEquals(0, reading.await().groups)
    }

    private fun read(layout: NupConfig, per: Int, known: PageSizes? = null): MainListCells = runBlocking { reader.read(per, layout, known) }

    private fun sizes(cells: MainListCells): List<Pair<Float, Float>> = (0 until cells.groups).map { cells.width(it) to cells.height(it) }

    private fun layout(rows: Int, columns: Int, isLandscape: Boolean = false) =
        NupConfig(rows, columns, 0, isLandscape = isLandscape, drawFrame = false, scaleIndividually = false, fitIndividually = false)
}
