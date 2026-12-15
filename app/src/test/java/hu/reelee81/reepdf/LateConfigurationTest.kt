package hu.reelee81.reepdf

import org.junit.Assert.assertEquals
import org.junit.Test

class LateConfigurationTest {
    private var theme = "dark"
    private val told = mutableListOf<String>()
    private val late: LateConfiguration<String> = LateConfiguration({ theme }) { hear() }

    @Test
    fun aChangeThatOnlyReachedTheProcessIsToldOnce() {
        theme = "light"
        repeat(3) { late.onProcessChanged() }
        assertEquals(listOf("light"), told)
    }

    @Test
    fun aChangeTheScreenAlreadyHeardOfIsNotToldAgain() {
        theme = "light"
        late.onHeard()
        late.onProcessChanged()
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun aProcessChangeThatLeavesTheScreenAsItWasIsNotTold() {
        repeat(2) { late.onProcessChanged() }
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun everyLateChangeIsTold() {
        for (next in listOf("light", "dark", "light")) {
            theme = next
            late.onProcessChanged()
        }
        assertEquals(listOf("light", "dark", "light"), told)
    }

    @Test
    fun aLateChangeAfterAHeardOneIsTold() {
        theme = "light"
        late.onHeard()
        theme = "dark"
        late.onProcessChanged()
        assertEquals(listOf("dark"), told)
    }

    private fun hear() {
        told += theme
        late.onHeard()
    }
}
