package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMenuTurnTest {
    private class Menu(private val leave: (Menu) -> Unit = {}) : TextMenuShowing {
        var givenWay = 0

        override fun giveWay() {
            givenWay++
            leave(this)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private class Speed(override val scaleFactor: Float) : MotionDurationScale

    private val page = Any()
    private val field = Any()
    private val turn = TextMenuTurn().apply { focusChanged(field, hasFocus = true) }
    private var pageShown by mutableStateOf(false)
    private val scheduler = TestCoroutineScheduler()
    private val clock = TestTimeSource()
    private val timed = TextMenuTurn(clock)
    private var waited: Boolean? = null

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun aFieldMenuHiddenForAHandleDragKeepsTheTurnWhileTheFieldHasFocus() {
        val pageMenu = Menu()
        val fieldMenu = Menu()
        turn.take(page, pageMenu)
        assertTrue(turn.request(field))
        assertEquals(1, pageMenu.givenWay)
        turn.take(field, fieldMenu)
        turn.closed(fieldMenu)
        turn.requestEnded(field, windowFocused = true)
        assertOwner(field)
        assertTrue(turn.request(field))
        assertOwner(field)
        assertEquals(0, fieldMenu.givenWay)
        turn.focusChanged(field, hasFocus = false)
        assertTrue(turn.allows(page))
    }

    @Test
    fun aPageMenuHiddenForAHandleDragKeepsTheTurnWhileThePageSelectionLives() {
        val pageMenu = Menu()
        val fieldMenu = Menu()
        turn.take(field, fieldMenu)
        turn.claim(page)
        assertEquals(1, fieldMenu.givenWay)
        turn.take(page, pageMenu)
        turn.closed(pageMenu)
        assertOwner(page)
        turn.release(page)
        assertTrue(turn.allows(field))
    }

    @Test
    fun aNewPageSelectionClaimsTheTurnFromAShownFieldMenu() {
        val fieldMenu = Menu()
        turn.take(field, fieldMenu)
        turn.claim(page)
        assertEquals(1, fieldMenu.givenWay)
        assertOwner(page)
        turn.claim(page)
        assertEquals(1, fieldMenu.givenWay)
    }

    @Test
    fun aMovedPageClaimsTheTurnOnlyWhenItsMenuHasAPlace() {
        turn.request(field)
        movePage()
        bringPageMenuBack()
        assertOwner(field)
        showPageText(true)
        assertOwner(page)
    }

    @Test
    fun aPageTextThatComesIntoViewByItselfWaitsForItsTurn() {
        selectOnPage()
        turn.request(field)
        showPageText(false)
        showPageText(true)
        assertOwner(field)
    }

    @Test
    fun aPageMovedBeforeTheFieldWasTouchedDoesNotTakeTheTurnLater() {
        selectOnPage()
        showPageText(false)
        movePage()
        turn.request(field)
        showPageText(true)
        assertOwner(field)
        movePage()
        assertOwner(page)
    }

    @Test
    fun aFieldHandlePressedWhileThePageFlingsKeepsTheTurn() {
        turn.request(field)
        movePage()
        turn.requestEnded(field, windowFocused = true)
        pageShown = true
        bringPageMenuBack()
        assertOwner(field)
        turn.request(field)
        assertOwner(field)
    }

    @Test
    fun aFieldSelectionMadeWhileThePageFlingsKeepsTheTurn() {
        turn.claim(page)
        movePage()
        turn.request(field)
        pageShown = true
        bringPageMenuBack()
        assertOwner(field)
    }

    @Test
    fun aPageStillHeldWhenAnEarlierFieldRequestArrivesTakesTheTurnAtItsRelease() {
        movePage()
        turn.request(field)
        movePage()
        pageShown = true
        bringPageMenuBack()
        assertOwner(page)
    }

    @Test
    fun aRequestCutOffByTheWindowGoesOnWithoutTakingTheTurn() {
        turn.request(field)
        turn.claim(page)
        turn.requestEnded(field, windowFocused = false)
        assertTrue(turn.request(field))
        assertOwner(page)
    }

    @Test
    fun aRequestCutOffByTheWindowIsNotATouch() {
        turn.request(field)
        movePage()
        bringPageMenuBack()
        turn.requestEnded(field, windowFocused = false)
        assertTrue(turn.request(field))
        assertOwner(field)
        showPageText(true)
        assertOwner(page)
    }

    @Test
    fun theRequestAfterTheContinuedOneTakesTheTurn() {
        turn.request(field)
        turn.claim(page)
        turn.requestEnded(field, windowFocused = false)
        turn.request(field)
        turn.requestEnded(field, windowFocused = true)
        turn.request(field)
        assertOwner(field)
    }

    @Test
    fun aRequestCutOffByTheWindowStillGetsAFreeTurn() {
        turn.request(field)
        turn.claim(page)
        turn.requestEnded(field, windowFocused = false)
        turn.release(page)
        assertTrue(turn.request(field))
        assertTrue(turn.allows(field))
    }

    @Test
    fun aFieldThatLostItsFocusDoesNotGoOnWithTheOldRequest() {
        turn.request(field)
        turn.requestEnded(field, windowFocused = false)
        turn.focusChanged(field, hasFocus = false)
        turn.claim(page)
        turn.focusChanged(field, hasFocus = true)
        turn.request(field)
        assertOwner(field)
    }

    @Test
    fun aRequestArrivingAfterTheFieldLostItsFocusGetsNoTurn() {
        val pageMenu = Menu()
        turn.take(page, pageMenu)
        turn.focusChanged(field, hasFocus = false)
        assertFalse(turn.request(field))
        assertOwner(page)
        assertEquals(0, pageMenu.givenWay)
        turn.release(page)
        assertFalse(turn.request(field))
        assertTrue(turn.allows(page))
    }

    @Test
    fun aRequestEndingAfterTheFieldLostItsFocusLeavesNoTrace() {
        turn.request(field)
        turn.focusChanged(field, hasFocus = false)
        turn.requestEnded(field, windowFocused = false)
        turn.claim(page)
        turn.focusChanged(field, hasFocus = true)
        turn.request(field)
        assertOwner(field)

        movePage()
        bringPageMenuBack()
        turn.focusChanged(field, hasFocus = false)
        turn.requestEnded(field, windowFocused = true)
        showPageText(true)
        assertOwner(page)
    }

    @Test
    fun onlyTheOwnerReleasesTheTurn() {
        turn.take(field, Menu())
        turn.release(page)
        assertOwner(field)
        turn.release(field)
        assertTrue(turn.allows(page))
        assertTrue(turn.allows(field))
    }

    @Test
    fun aMenuOpeningAgainDoesNotGiveWayToItself() {
        val pageMenu = Menu()
        turn.take(page, pageMenu)
        turn.take(page, pageMenu)
        turn.claim(page)
        assertEquals(0, pageMenu.givenWay)
    }

    @Test
    fun anAnswerTakesTheTurnOnlyWhenTheFieldWasNotTouchedSinceItWasAskedFor() {
        turn.request(field)
        turn.ask(page)
        turn.answered(page)
        assertOwner(page)
        turn.ask(page)
        turn.request(field)
        turn.answered(page)
        assertOwner(field)
        turn.ask(page)
        turn.requestEnded(field, windowFocused = true)
        turn.answered(page)
        assertOwner(field)
    }

    @Test
    fun anAnswerTakesTheTurnAlsoWhenThePageWasMovedWhileItWasAwaited() {
        turn.request(field)
        turn.ask(page)
        movePage()
        assertOwner(field)
        turn.answered(page)
        assertOwner(page)
    }

    @Test
    fun aRequestCutOffByTheWindowDoesNotStopAnAnswerStillAwaited() {
        turn.request(field)
        turn.ask(page)
        turn.requestEnded(field, windowFocused = false)
        turn.request(field)
        assertOwner(field)
        turn.answered(page)
        assertOwner(page)
    }

    @Test
    fun aMenuOpensAtOnceWhenNoneWasShownLately() {
        assertWaits(Menu(), 0.milliseconds)
        timed.closed(Menu())
        pass(TextMenuTurn.CLOSING_TIME)
        assertWaits(Menu(), 0.milliseconds)
    }

    @Test
    fun aMenuOpensOnlyWhenTheOneBeforeItHasFaded() {
        val before = Menu()
        timed.take(page, before)
        timed.closed(before)
        assertWaits(before, TextMenuTurn.CLOSING_TIME)
        timed.closed(before)
        pass(100.milliseconds)
        assertWaits(Menu(), TextMenuTurn.CLOSING_TIME - 100.milliseconds)
    }

    @Test
    fun aMenuWaitsAsLongAsThePhoneTakesToFadeTheOneBeforeIt() {
        for ((scale, time) in listOf(0f to Duration.ZERO, 0.5f to TextMenuTurn.CLOSING_TIME / 2, 2f to TextMenuTurn.CLOSING_TIME * 2)) {
            timed.closed(Menu())
            assertWaits(Menu(), time, scale)
        }
    }

    @Test
    fun aMenuStillOpenIsClosedBeforeAnotherOneOpens() {
        val pageMenu = Menu { timed.closed(it) }
        timed.take(page, pageMenu)
        assertWaits(Menu(), TextMenuTurn.CLOSING_TIME)
        assertEquals(1, pageMenu.givenWay)
        assertWaits(Menu(), 0.milliseconds)
        assertEquals(1, pageMenu.givenWay)
    }

    @Test
    fun aMenuThatIsOpenItselfIsNotAskedToLeave() {
        val pageMenu = Menu { timed.closed(it) }
        timed.take(page, pageMenu)
        assertWaits(pageMenu, 0.milliseconds)
        assertEquals(0, pageMenu.givenWay)
    }

    private fun assertWaits(menu: Menu, time: Duration, scale: Float = 1f) {
        waited = null
        CoroutineScope(StandardTestDispatcher(scheduler) + Speed(scale)).launch { waited = timed.awaitGone(menu) }
        scheduler.runCurrent()
        if (time.isPositive()) {
            pass(time - 1.milliseconds)
            assertNull(waited)
            pass(1.milliseconds)
        }
        assertEquals(time.isPositive(), waited)
    }

    private fun pass(time: Duration) {
        clock += time
        scheduler.advanceTimeBy(time)
        scheduler.runCurrent()
    }

    private fun assertOwner(owner: Any) {
        assertEquals(listOf(owner === page, owner === field), listOf(turn.allows(page), turn.allows(field)))
    }

    private fun selectOnPage() {
        pageShown = true
        turn.claim(page)
        bringPageMenuBack()
    }

    private fun movePage() {
        turn.touch(page)
        Snapshot.sendApplyNotifications()
    }

    private fun bringPageMenuBack() {
        scope.launch { turn.claimWhenShown(page) { pageShown } }
    }

    private fun showPageText(shown: Boolean) {
        pageShown = shown
        Snapshot.sendApplyNotifications()
    }
}
