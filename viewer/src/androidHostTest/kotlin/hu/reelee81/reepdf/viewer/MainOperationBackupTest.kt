package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.NupConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainOperationBackupTest {
    private val backup = MainOperationBackup()

    @Test
    fun aSavedStateIsReadBack() {
        backup.saveSelection(listOf(1, 3, 3), 7, -12)
        backup.saveLayout(NupConfig(2, 3, 5, isLandscape = true, drawFrame = true, scaleIndividually = true, fitIndividually = true), 4)

        val saved = backup.read(defaultPosition = 6)

        assertEquals(setOf(1, 3), saved.selected)
        assertEquals(7, saved.first)
        assertEquals(-12, saved.offset)
        assertEquals("2", saved.rows)
        assertEquals("3", saved.columns)
        assertEquals("5", saved.margin)
        assertFalse(saved.isPortrait)
        assertTrue(saved.drawFrame)
        assertTrue(saved.scale)
        assertTrue(saved.fit)
        assertEquals(4, saved.defaultPosition)
    }

    @Test
    fun anEmptyBackupGivesTheDefaults() {
        assertDefaults(backup.read(defaultPosition = 6))
    }

    @Test
    fun theSelectionAndTheLayoutAreKeptApart() {
        backup.saveLayout(NupConfig(2, 1, 0, isLandscape = false, drawFrame = false, scaleIndividually = false, fitIndividually = false), 9)
        backup.saveSelection(emptyList(), null, 0)

        val saved = backup.read(defaultPosition = 6)

        assertEquals(emptySet<Int>(), saved.selected)
        assertNull(saved.first)
        assertEquals("2", saved.rows)
        assertTrue(saved.isPortrait)
        assertEquals(9, saved.defaultPosition)
    }

    @Test
    fun clearingForgetsEverything() {
        backup.saveSelection(listOf(1), 3, 5)
        backup.saveLayout(NupConfig(2, 3, 5, isLandscape = true, drawFrame = true, scaleIndividually = true, fitIndividually = true), 4)

        backup.clear()

        assertDefaults(backup.read(defaultPosition = 6))
    }

    private fun assertDefaults(saved: MainOperationBackup.Snapshot) {
        assertEquals(emptySet<Int>(), saved.selected)
        assertNull(saved.first)
        assertEquals(0, saved.offset)
        assertEquals("1", saved.rows)
        assertEquals("1", saved.columns)
        assertEquals("0", saved.margin)
        assertTrue(saved.isPortrait)
        assertFalse(saved.drawFrame)
        assertFalse(saved.scale)
        assertFalse(saved.fit)
        assertEquals(6, saved.defaultPosition)
    }
}
