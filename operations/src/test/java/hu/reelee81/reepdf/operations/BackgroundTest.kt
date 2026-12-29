package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.PdfOperationState
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainSignRequest
import hu.reelee81.reepdf.viewer.MainStarter
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackgroundTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val signing = CountDownLatch(1)
    private val gate = CountDownLatch(1)
    private val files by lazy { mapOf("one" to FakeFile("one.pdf", "application/pdf", pdf(temp.newFile(), 200, 210, 220).readBytes())) }
    private val bench by lazy {
        Bench(temp.root, files, Bench.withoutMuPdf(signing = {
            signing.countDown()
            gate.await()
        })).also {
            it.import("one")
            it.service.story.clear()
        }
    }
    private val list by lazy { bench.screen.list }
    private val operations by lazy { bench.screen.operations }

    @After
    fun tearDown() {
        gate.countDown()
        bench.close()
    }

    @Test
    fun anOperationThatEndsInTheBackgroundIsTakenOverOnlyOnTheReturn() {
        sign()
        bench.hide()
        assertTrue(bench.service.isRunning)
        gate.countDown()
        bench.await("the signing has not ended") { bench.host.runner.state.value is PdfOperationState.Done }
        assertFalse(bench.service.isRunning)
        assertEquals(listOf(true, false, 1), listOf(operations.operationShown, operations.handedOver, list.selectedCount))

        bench.show()
        bench.free()
        assertEquals(listOf(false, 0, 3), listOf(operations.progressShown, list.selectedCount, list.count))
        assertService("SIGN", "stop")
    }

    @Test
    fun theServiceLastsUntilTheNewListIsThereWhereverTheScreenIs() {
        bench.renderer.isDrawing = true
        bench.onMain { operations.rotate(0) }
        bench.await("the pictures are not waited for") { operations.handedOver && list.count == 3 }
        bench.hide()
        assertEquals(listOf(true, true), listOf(bench.service.isRunning, operations.operationShown))
        bench.renderer.isDrawing = false
        bench.await("the list is not finished") { !operations.progressShown }
        assertFalse(bench.service.isRunning)

        bench.show()
        bench.free()
        assertEquals(listOf(1, 0, 0), list.rotation.toList())
        assertService("ROTATION", "stop")
    }

    @Test
    fun aCancelledOperationPutsEverythingBackOnTheReturn() {
        val before = bench.folder.nup.readBytes()
        sign()
        bench.onMain { operations.cancelPressed() }
        bench.hide()
        assertTrue(bench.service.isRunning)
        gate.countDown()
        bench.await("the signing is not cancelled") { bench.host.runner.state.value is PdfOperationState.Cancelled }
        assertFalse(bench.service.isRunning)
        assertEquals(listOf(true, false), listOf(operations.updateShown, operations.handedOver))

        bench.show()
        bench.free()
        assertEquals(listOf(false, 1, 3), listOf(operations.progressShown, list.selectedCount, list.count))
        assertTrue(before.contentEquals(bench.folder.nup.readBytes()))
        assertService("SIGN", "stop")
    }

    @Test
    fun comingAndGoingNeitherStopsNorRestartsTheService() {
        sign()
        repeat(5) {
            bench.hide()
            bench.show()
        }
        bench.renderer.isDrawing = true
        gate.countDown()
        bench.await("the pictures are not waited for") { operations.handedOver && list.count == 3 }
        repeat(5) {
            bench.hide()
            bench.show()
        }
        assertTrue(operations.operationShown)
        bench.renderer.isDrawing = false
        bench.free()
        assertEquals(0, list.selectedCount)
        assertService("SIGN", "stop")
    }

    @Test
    fun anAppStartedRightAfterItsExitEndsTheOperationOfTheLeavingScreen() {
        sign()
        bench.exit()
        Bench(temp.root, files, earlier = bench).use { next ->
            bench.leave(newest = false)
            assertTrue(bench.service.isRunning)
            assertTrue(next.screen.operations.updateShown)
            gate.countDown()
            next.free()
            assertEquals(listOf(false, 0), listOf(next.screen.operations.progressShown, next.screen.list.count))
            assertEquals(emptySet<String>(), next.cache())
            assertService("SIGN", "stop")

            next.import("one")
            assertEquals(3, next.screen.list.count)
            assertEquals(emptyList<MainScreenMessage>(), next.told)
            assertService("SIGN", "stop", "IMPORT", "stop")
        }
    }

    @Test
    fun aScreenLeftBeforeTheOperationIsOverLeavesItsEndToTheNextOne() {
        sign()
        bench.exit()
        Bench(temp.root, files, earlier = bench).use { second ->
            second.exit()
            Bench(temp.root, files, earlier = second).use { third ->
                bench.leave(newest = false)
                assertTrue(third.screen.operations.updateShown)
                gate.countDown()
                third.free()
                second.leave(newest = false)
                assertFalse(third.screen.operations.progressShown)
                assertService("SIGN", "stop")

                third.import("one")
                assertEquals(3, third.screen.list.count)
                assertService("SIGN", "stop", "IMPORT", "stop")
            }
        }
    }

    @Test
    fun aScreenSweptAwayCancelsItsOperationAndClearsTheFilesAfterItsEnd() {
        sign()
        bench.hide()
        bench.leave(newest = true)
        assertTrue(bench.service.isRunning)
        assertTrue(bench.folder.nup.exists())
        assertClearedAtTheEnd()
        assertService("SIGN", "stop")

        Bench(temp.root, files, earlier = bench).use { next ->
            next.free()
            assertEquals(0, next.screen.list.count)
            assertService("SIGN", "stop")
        }
    }

    @Test
    fun aFreshAppRecreatedBeforeTheSweptOperationHasEndedKeepsNothingOfTheOldPages() {
        turnTheFirstPage()
        sign()
        bench.hide()
        bench.leave(newest = true)
        Bench(temp.root, files, earlier = bench).use { second ->
            second.hide()
            second.destroy()
            Bench(temp.root, files, earlier = second, saved = second.kept).use { third ->
                third.await("no window covers the screen") { third.screen.operations.updateShown }
                assertEquals(emptyList<Int>(), third.screen.list.rotation.toList())
                gate.countDown()
                assertEmptyAndUsable(third)
            }
        }
    }

    @Test
    fun aFreshAppRecreatedAfterTheSweptOperationHasEndedKeepsNothingOfTheOldPages() {
        turnTheFirstPage()
        sign()
        bench.hide()
        bench.leave(newest = true)
        Bench(temp.root, files, earlier = bench).use { second ->
            second.hide()
            second.destroy()
            gate.countDown()
            bench.await("the signing is not cancelled") { bench.host.runner.state.value is PdfOperationState.Cancelled }
            Bench(temp.root, files, earlier = second, saved = second.kept).use(::assertEmptyAndUsable)
        }
    }

    @Test
    fun anAppStartedRightAfterItsExitStaysEmptyAlsoWhenItIsRecreated() {
        turnTheFirstPage()
        sign()
        bench.exit()
        Bench(temp.root, files, earlier = bench).use { second ->
            bench.leave(newest = false)
            second.hide()
            second.destroy()
            Bench(temp.root, files, earlier = second, saved = second.kept).use { third ->
                third.await("no window covers the screen") { third.screen.operations.updateShown }
                gate.countDown()
                assertEmptyAndUsable(third)
            }
        }
    }

    @Test
    fun theFilesOfAnAbandonedOperationAreClearedAtItsEndAlsoWithoutAScreen() {
        sign()
        bench.exit()
        Bench(temp.root, files, earlier = bench).use { second ->
            bench.leave(newest = false)
            second.hide()
            assertClearedAtTheEnd()
            Bench(temp.root, files, saved = second.kept).use(::assertEmptyAndUsable)
        }
    }

    @Test
    fun aRecreatedScreenGetsItsPagesBackAsTheyWere() {
        turnTheFirstPage()
        bench.hide()
        bench.destroy()
        for (earlier in listOf(bench, null)) {
            Bench(temp.root, files, earlier = earlier, saved = bench.kept).use { next ->
                next.free()
                assertEquals(listOf(1, 0, 0), next.screen.list.rotation.toList())
                assertEquals(3, next.screen.list.count)
            }
        }
    }

    @Test
    fun aRecreatedScreenWhoseSourcePagesAreGoneGetsNothingOfTheOldOnesBack() {
        turnTheFirstPage()
        bench.hide()
        bench.destroy()
        assertTrue(bench.folder.source.deleteRecursively())
        Bench(temp.root, files, saved = bench.kept).use { next ->
            next.free()
            assertTrue(next.folder.nup.exists())
            assertEquals(emptyList<Int>(), next.screen.list.rotation.toList())
            next.import("one")
            assertEquals(listOf(0, 0, 0), next.screen.list.rotation.toList())
            assertEquals(3, next.screen.list.count)
        }
    }

    private fun turnTheFirstPage() {
        bench.onMain { operations.rotate(0) }
        bench.free()
        assertEquals(listOf(1, 0, 0), list.rotation.toList())
        bench.kinds.remove(PdfOperationKind.ROTATION)
        bench.service.story.clear()
    }

    private fun assertClearedAtTheEnd() {
        gate.countDown()
        bench.await("the signing is not cancelled") { bench.host.runner.state.value is PdfOperationState.Cancelled }
        bench.onMain { bench.host.cleaner.awaitIdle() }
        assertEquals(emptySet<String>(), bench.cache())
    }

    private fun assertEmptyAndUsable(next: Bench) {
        next.free()
        val list = next.screen.list
        assertEquals(listOf(false, 0), listOf(next.screen.operations.progressShown, list.count))
        assertEquals(emptyList<Int>(), list.rotation.toList())
        assertEquals(emptySet<String>(), next.cache())
        next.import("one")
        assertEquals(listOf(0, 0, 0), list.rotation.toList())
        assertEquals(3, list.count)
        assertEquals(emptyList<MainScreenMessage>(), next.told)
    }

    private fun sign() {
        bench.onMain {
            list.toggle(0)
            bench.operations.sign(MainSignRequest("/none.png", 30, 10, 20f, 20f, 0, scanEffect = false, grayscale = false, MainStarter.USER))
        }
        signing.await()
        assertEquals(listOf(PdfOperationKind.IMPORT, PdfOperationKind.SIGN), bench.kinds)
    }

    private fun assertService(vararg expected: String) {
        assertFalse(bench.service.isRunning)
        assertEquals(expected.toList(), bench.service.story)
    }
}
