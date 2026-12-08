package hu.reelee81.reepdf.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainListViewTest {
    private val posted = ArrayDeque<() -> Unit>()
    private var redraws = 0
    private val view = MainListView(object : MainListPlatform {
        override val now: Long = 7L

        override fun later(block: () -> Unit) {
            posted += block
        }

        override fun after(delayMs: Long, block: () -> Unit): () -> Unit = { posted.remove(block) }

        override fun redraw() {
            redraws++
        }
    })

    @Test
    fun anEmptyListHasNoSpotAndNothingVisible() {
        val spot = view.spot()
        assertNull(spot.first)
        assertEquals(0, spot.offset)
        assertNull(view.visible())
        assertEquals(7L, view.now)
    }

    @Test
    fun anArrivedImageGoesOnceToTheCellsWaitingForItsKey() {
        val arrived = mutableListOf<String>()
        view.waitFor("a|1") { arrived += "first" }
        view.waitFor("a|1") { arrived += "second" }
        view.waitFor("a|2") { arrived += "other" }
        view.arrived("a|1", FakeThumbnail())
        view.arrived("a|1", FakeThumbnail())
        assertEquals(listOf("first", "second"), arrived)
    }

    @Test
    fun aCellThatStoppedWaitingGetsNothing() {
        val arrived = mutableListOf<String>()
        val stop = view.waitFor("a|1") { arrived += "gone" }
        view.waitFor("a|1") { arrived += "kept" }
        stop()
        view.arrived("a|1", FakeThumbnail())
        assertEquals(listOf("kept"), arrived)
    }

    @Test
    fun aResetForgetsTheWaitersAndRebindsTheCells() {
        val arrived = mutableListOf<String>()
        view.waitFor("a|1") { arrived += "old" }
        val bound = view.bound
        view.thumbnailsReset()
        view.arrived("a|1", FakeThumbnail())
        assertEquals(emptyList<String>(), arrived)
        assertEquals(bound + 1, view.bound)
    }

    @Test
    fun aChangedRangeRebindsTheCells() {
        val bound = view.bound
        view.changed(0..3)
        view.changed(5..5)
        assertEquals(bound + 2, view.bound)
    }

    @Test
    fun aWatcherIsAskedOnTheNextTurnAndAfterEveryLayoutUntilItIsDone() {
        var asks = 0
        var done = false
        view.watchLayout {
            asks++
            done
        }
        assertEquals(0, asks)
        runPosted()
        assertEquals(1, asks)
        view.laidOut(layout())
        assertEquals(2, asks)
        done = true
        view.laidOut(layout())
        view.laidOut(layout())
        assertEquals(3, asks)
    }

    @Test
    fun aRequestedScrollDelaysTheFirstAskUntilTheNextLayout() {
        var asks = 0
        view.scrollTo(4, -10)
        view.watchLayout {
            asks++
            true
        }
        runPosted()
        view.redraw()
        assertEquals(0, asks)
        assertEquals(1, redraws)
        view.laidOut(layout())
        assertEquals(1, asks)
    }

    @Test
    fun aLayoutMeasuredBeforeTheRequestedScrollDoesNotEndTheWait() {
        var asks = 0
        view.scrollTo(4, -10)
        view.watchLayout {
            asks++
            true
        }
        runPosted()
        view.laidOut(view.grid.layoutInfo)
        assertEquals(0, asks)
        view.laidOut(layout())
        assertEquals(1, asks)
    }

    @Test
    fun aStoppedWatcherIsNotAskedAgain() {
        var asks = 0
        val stop = view.watchLayout {
            asks++
            false
        }
        stop()
        runPosted()
        view.laidOut(layout())
        assertEquals(0, asks)
    }

    @Test
    fun theListHeightStartsUnsetAndFollowsTheShell() {
        assertEquals(0, view.height)
        view.resize(1155)
        assertEquals(1155, view.height)
    }

    private fun runPosted() {
        while (posted.isNotEmpty()) posted.removeFirst()()
    }

    private fun layout(): Any = Any()
}
