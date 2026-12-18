package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMenuTurnTest {
    private class Menu : TextMenuShowing {
        var givenWay = 0

        override fun giveWay() {
            givenWay++
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val page = Any()
    private val field = Any()
    private val turn = TextMenuTurn().apply { focusChanged(field, hasFocus = true) }
    private var pageShown by mutableStateOf(false)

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
