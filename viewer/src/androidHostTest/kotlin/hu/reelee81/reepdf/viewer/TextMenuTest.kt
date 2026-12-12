package hu.reelee81.reepdf.viewer

import androidx.compose.ui.geometry.Rect
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMenuTest {
    private val area = Rect(0f, 100f, 1000f, 1800f)

    private fun content(selection: Rect, handles: Float = HANDLES, within: Rect = area): Rect? =
        TextMenuPlacement.content(selection, within, handles, ROOM)

    private fun menuTop(selection: Rect, handles: Float = HANDLES, within: Rect = area): Float {
        val content = content(selection, handles, within)
        assertNotNull(content)
        return systemMenuTop(content!!)
    }

    private fun assertActions(expected: List<TextMenuAction>, actual: List<TextMenuAction>) = assertEquals(expected, actual)

    private fun systemMenuTop(content: Rect): Float = when {
        content.top >= ROOM -> content.top - ROOM
        SCREEN_BOTTOM - content.bottom >= ROOM -> content.bottom
        else -> max(0f, content.top - ROOM)
    }

    @Test
    fun theMenuSitsAboveTheSelection() {
        assertEquals(Rect(300f, 500f, 600f, 600f), content(Rect(300f, 500f, 600f, 540f)))
        assertEquals(500f - ROOM, menuTop(Rect(300f, 500f, 600f, 540f)), 0f)
        assertEquals(area.top, menuTop(Rect(300f, area.top + ROOM, 600f, 400f)), 0f)
    }

    @Test
    fun withoutRoomAboveItGoesBelowTheHandlesAndNeverOverTheBar() {
        assertEquals(320f + HANDLES, menuTop(Rect(300f, 280f, 600f, 320f), within = Rect(0f, 150f, 1000f, 1800f)), 0f)
        assertEquals(200f + HANDLES, menuTop(Rect(300f, area.top, 600f, 200f)), 0f)
        assertEquals(200f, menuTop(Rect(300f, area.top, 600f, 200f), handles = 0f), 0f)
    }

    @Test
    fun withoutRoomOnBothSidesItSitsAtTheTopOfThePages() {
        assertEquals(area.top, menuTop(Rect(0f, -500f, 1000f, 2500f)), 0f)
        assertEquals(area.top, menuTop(Rect(0f, area.top + ROOM - 1f, 1000f, area.bottom - HANDLES - ROOM + 1f)), 0f)
    }

    @Test
    fun theKeyboardLeavesNoRoomBelow() {
        val uncovered = Rect(0f, 100f, 1000f, 700f)
        val selection = Rect(100f, 200f, 900f, 560f)

        assertEquals(560f + HANDLES, menuTop(selection), 0f)
        assertEquals(uncovered.top, menuTop(selection, within = uncovered), 0f)
    }

    @Test
    fun theMenuAlwaysStaysInTheUncoveredArea() {
        for (top in -300..2000 step 20) {
            for (height in 10..2400 step 70) {
                val selection = Rect(200f, top.toFloat(), 700f, (top + height).toFloat())
                val content = content(selection) ?: continue
                val menu = systemMenuTop(content)

                assertTrue("$top+$height: $menu", menu >= area.top && menu + ROOM <= area.bottom)
                val covers = menu < minOf(selection.bottom, area.bottom) + HANDLES && menu + ROOM > max(selection.top, area.top)
                assertTrue("$top+$height covers the selection at $menu", !covers || menu == area.top)
            }
        }
    }

    @Test
    fun onlyTheShownPartOfAWideSelectionCounts() {
        assertEquals(Rect(0f, 500f, 400f, 600f), content(Rect(-900f, 500f, 400f, 540f)))
    }

    @Test
    fun aSelectionOutsideThePagesHasNoMenu() {
        assertNull(content(Rect(0f, 1900f, 100f, 2000f)))
        assertNull(content(Rect(0f, 20f, 100f, 60f)))
        assertNull(content(Rect(-200f, 500f, -10f, 540f)))
    }

    @Test
    fun theActionsFollowTheSelectionAndTheClipboard() {
        assertActions(listOf(TextMenuAction.COPY, TextMenuAction.SELECT_ALL), TextMenuAction.ofPage(false))
        assertActions(listOf(TextMenuAction.COPY), TextMenuAction.ofPage(true))
        assertActions(TextMenuAction.entries, TextMenuAction.ofTyped(7, 3, 10, hasClip = true))
        assertActions(listOf(TextMenuAction.CUT, TextMenuAction.COPY, TextMenuAction.SELECT_ALL), TextMenuAction.ofTyped(0, 3, 10, hasClip = false))
        assertActions(listOf(TextMenuAction.CUT, TextMenuAction.COPY, TextMenuAction.PASTE), TextMenuAction.ofTyped(10, 0, 10, hasClip = true))
        assertActions(listOf(TextMenuAction.PASTE, TextMenuAction.SELECT_ALL), TextMenuAction.ofTyped(4, 4, 10, hasClip = true))
        assertActions(listOf(TextMenuAction.PASTE), TextMenuAction.ofTyped(0, 0, 0, hasClip = true))
        assertActions(emptyList(), TextMenuAction.ofTyped(0, 0, 0, hasClip = false))
    }

    private companion object {
        const val ROOM = 160f
        const val HANDLES = 60f
        const val SCREEN_BOTTOM = 2000f
    }
}
