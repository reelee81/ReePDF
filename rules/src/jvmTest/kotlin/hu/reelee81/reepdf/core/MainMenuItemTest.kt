package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MainMenuItemTest {
    @Test
    fun theMenuKeepsTheOrderAndTheGroupsOfTheOldMenu() {
        assertEquals(
            listOf(
                listOf("THEME_LIGHT", "THEME_DARK", "THEME_SYSTEM"),
                listOf("BATTERY_OPTIMIZATION", "NOTIFICATIONS"),
                listOf("SAVE_SETTINGS", "LOAD_SETTINGS"),
                listOf("ABOUT")
            ),
            MainMenuItem.GROUPS.map { group -> group.map { it.name } }
        )
    }

    @Test
    fun everyItemIsInExactlyOneGroup() {
        assertEquals(MainMenuItem.entries, MainMenuItem.GROUPS.flatten())
    }

    @Test
    fun everyThemeHasItsOwnItem() {
        assertEquals(MainTheme.entries, MainMenuItem.entries.mapNotNull { it.theme })
    }
}
