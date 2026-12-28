package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.ChosenSignature
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.viewer.MainScreenDialog
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainWorkKind
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SignatureFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val files = HashMap<String, ExternalFile>()
    private val bench by lazy {
        files["pages"] = FakeFile("pages.pdf", "application/pdf", pdf(temp.newFile(), 200, 210).readBytes())
        Bench(temp.root, files).also {
            it.import("pages")
            it.onMain { it.screen.list.toggle(0) }
        }
    }

    @After
    fun tearDown() = bench.close()

    @Test
    fun aChosenImageGetsItsSignatureNameAndTheChooserOpensWithIt() {
        for ((name, stored) in listOf("name.png" to "sign_name.png", "sign_Label.PNG" to "sign_Label.PNG", "photo.jpg" to "sign_photo.png", "plain" to "sign_plain.png")) {
            files[name] = FakeFile(name, "image/png", name.toByteArray())
            choose(name)
            assertEquals(name, File(bench.signaturesDir, stored).readText())
        }

        assertEquals(listOf("sign_name.png", "sign_Label.PNG", "sign_photo.png", "sign_plain.png").sorted(), stored())
        assertEquals(4, chooser().signatures.size)
        assertEquals(setOf("nup_temp.pdf", "source_temp", "page_arrays.bin"), bench.cache())
    }

    @Test
    fun anImageChosenOnPurposeAgainGetsAnotherName() {
        files["one"] = FakeFile("name.png", "image/png", byteArrayOf(1, 2, 3))

        repeat(3) { choose("one") }

        assertEquals(listOf("sign_name.png", "sign_name_1.png", "sign_name_2.png"), stored())
    }

    @Test
    fun anImageCopiedAgainAfterAStopAppearsOnce() {
        files["one"] = FakeFile("name.png", "image/png", ByteArray(200_000) { (it % 7).toByte() })
        files["other"] = FakeFile("name.png", "image/png", ByteArray(200_000) { (it % 7).toByte() }.also { it[199_999] = 9 })
        files["longer"] = FakeFile("name.png", "image/png", ByteArray(200_001) { (it % 7).toByte() })
        choose("one")

        choose("one", again = true)
        assertEquals(listOf("sign_name.png"), stored())
        assertEquals(1, chooser().signatures.size)

        choose("other", again = true)
        choose("longer", again = true)
        choose("other", again = true)
        assertEquals(listOf("sign_name.png", "sign_name_1.png", "sign_name_2.png"), stored())
    }

    @Test
    fun anImageThatCannotBeReadIsReported() {
        files["broken"] = FakeFile("name.png", "image/png").apply { opening = { throw IOException("no connection") } }
        files["gone"] = FakeFile("name.png", "image/png")

        choose("broken")
        choose("gone")

        assertEquals(listOf(MainScreenMessage.SignatureCopyFailed("no connection")), bench.told)
        assertEquals(emptyList<String>(), stored())
    }

    @Test
    fun aCopyingTheUserStopsLeavesNoImage() {
        val gate = CompletableDeferred<Unit>()
        files["one"] = FakeFile("name.png", "image/png", byteArrayOf(1, 2, 3))
        holdTheList(gate)
        assertEquals(listOf("sign_name.png"), stored())

        bench.onMain { bench.screen.works.cancelPressed() }
        gate.complete(Unit)
        bench.await("the image is still there") { stored().isEmpty() }
    }

    @Test
    fun aCopyingStoppedByTheEndOfItsScreenKeepsItsImageForTheNextOne() {
        val gate = CompletableDeferred<Unit>()
        files["one"] = FakeFile("name.png", "image/png", byteArrayOf(1, 2, 3))
        holdTheList(gate)

        runBlocking { bench.scope.coroutineContext.job.cancelAndJoin() }
        assertEquals(listOf("sign_name.png"), stored())

        Bench(temp.newFolder(), files).use { next ->
            val signatures = SignatureFiles(bench.signaturesDir, next.folder) { error("no size expected") }
            next.onMain {
                next.screen.works.start(MainWorkKind.SIGNATURE_IMAGE) { work -> signatures.add(work, files.getValue("one"), again = true) {} }
            }
            next.free()
        }
        assertEquals(listOf("sign_name.png"), stored())
    }

    @Test
    fun aDeletedImageIsGoneAndTheListIsInTheOrderOfTheirTime() {
        bench.signaturesDir.mkdirs()
        for ((index, name) in listOf("sign_c.png", "sign_a.png", "sign_b.png").withIndex()) {
            File(bench.signaturesDir, name).apply {
                writeText(name)
                setLastModified(1_000_000L * (index + 1))
            }
        }
        File(bench.signaturesDir, "folder").mkdirs()

        assertEquals(listOf("sign_c.png", "sign_a.png", "sign_b.png"), bench.onMain { bench.operations.signatures() }.map { it.fileName })
        val path = File(bench.signaturesDir, "sign_a.png").absolutePath
        assertEquals(listOf(40, 30), bench.onMain { bench.operations.size(path) }.let { listOf(it.width, it.height) })
        assertTrue(bench.onMain { bench.operations.delete(path) })
        assertEquals(listOf("sign_c.png", "sign_b.png"), bench.onMain { bench.operations.signatures() }.map { it.fileName })
    }

    private fun choose(address: String, again: Boolean = false) {
        bench.onMain {
            bench.screen.dialogs.close(MainDialog.SIGNATURE_CHOOSER)
            if (again) bench.screen.works.receive(ChosenSignature(address, again = true)) else bench.operations.signatureChosen(address)
        }
        bench.free()
    }

    private fun holdTheList(gate: CompletableDeferred<Unit>) {
        val listing = CountDownLatch(1)
        val signatures = SignatureFiles(bench.signaturesDir, bench.folder) { error("no size expected") }
        bench.onMain {
            bench.screen.works.start(MainWorkKind.SIGNATURE_IMAGE) { work ->
                signatures.add(work, files.getValue("one"), again = false) {
                    listing.countDown()
                    gate.await()
                }
            }
        }
        listing.await()
    }

    private fun stored(): List<String> = bench.signaturesDir.list().orEmpty().sorted()

    private fun chooser(): MainScreenDialog.SignatureChooser = bench.screen.dialogs.shown.filterIsInstance<MainScreenDialog.SignatureChooser>().single()
}
