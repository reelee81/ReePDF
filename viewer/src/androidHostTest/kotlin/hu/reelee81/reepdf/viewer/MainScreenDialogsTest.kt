package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.MainDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenDialogsTest {
    private val calls = mutableListOf<String>()
    private var current: Int? = 5
    private val dialogs = MainScreenDialogs(
        FakeDialogShell(calls),
        { slots ->
            calls += "current $slots"
            current
        },
        { slots, position, fromMainWindow -> calls += "position $slots $position $fromMainWindow" }
    )

    @Test
    fun theLastOpenedDialogIsOnTop() {
        dialogs.open(MainScreenDialog.About)
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        assertShown(listOf(MainDialog.ABOUT, MainDialog.MAX_COORDINATES))
        assertCalls("layer true", "layer true")
    }

    @Test
    fun reopeningADialogReplacesItAndRaisesIt() {
        dialogs.open(MainScreenDialog.MaxCoordinates(157, 279, imageTooLarge = false))
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.open(MainScreenDialog.MaxCoordinates(-3, 12, imageTooLarge = true))
        assertShown(listOf(MainDialog.EXIT_APP, MainDialog.MAX_COORDINATES))
        val coordinates = dialogs.shown.last() as MainScreenDialog.MaxCoordinates
        assertEquals(-3, coordinates.x)
        assertTrue(coordinates.imageTooLarge)
    }

    @Test
    fun theLayerHidesOnlyWhenTheLastDialogCloses() {
        dialogs.open(MainScreenDialog.Notifications)
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.close(MainDialog.NOTIFICATIONS)
        dialogs.close(MainDialog.EXIT_APP)
        assertShown(emptyList())
        assertCalls("layer true", "layer true", "layer false")
    }

    @Test
    fun closingADialogThatIsNotOpenChangesNothing() {
        dialogs.open(MainScreenDialog.About)
        dialogs.close(MainDialog.EXIT_APP)
        assertShown(listOf(MainDialog.ABOUT))
        assertCalls("layer true")
    }

    @Test
    fun importWarningsListTheirLinesPerFileInTheExistingOrder() {
        dialogs.showImportWarnings(
            listOf(
                MainImportWarning("a.pdf", skippedPages = 0, missingContent = true, earlierRevision = true),
                MainImportWarning("b.pdf", skippedPages = 2, missingContent = false, earlierRevision = false),
                MainImportWarning("c.pdf", skippedPages = 1, missingContent = true, earlierRevision = false)
            )
        )
        val warnings = dialogs.shown.single() as MainScreenDialog.ImportWarnings
        assertEquals(
            listOf(
                "MISSING_CONTENT a.pdf 0",
                "EARLIER_REVISION a.pdf 0",
                "SKIPPED_PAGES b.pdf 2",
                "SKIPPED_PAGES c.pdf 1",
                "MISSING_CONTENT c.pdf 0"
            ),
            warnings.lines.map { "${it.kind} ${it.name} ${it.pages}" }
        )
    }

    @Test
    fun importWarningsWithoutALineOpenNothing() {
        dialogs.showImportWarnings(emptyList())
        dialogs.showImportWarnings(listOf(MainImportWarning("a.pdf", skippedPages = 0, missingContent = false, earlierRevision = false)))
        assertShown(emptyList())
        assertCalls()
    }

    @Test
    fun theBatteryOkClosesTheDialogBeforeOpeningTheSettings() {
        dialogs.openBatterySettings()
        dialogs.open(MainScreenDialog.BatteryOptimization)
        dialogs.openBatterySettings()
        dialogs.openBatterySettings()
        assertShown(emptyList())
        assertCalls("layer true", "layer false", "batterySettings")
    }

    @Test
    fun theNotificationOkClosesTheDialogBeforeOpeningTheSettings() {
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.open(MainScreenDialog.Notifications)
        dialogs.openNotificationSettings()
        dialogs.openNotificationSettings()
        assertShown(listOf(MainDialog.EXIT_APP))
        assertCalls("layer true", "layer true", "notificationSettings")
    }

    @Test
    fun theExitButtonLeavesTheQuestionOpenWhileTheAppCloses() {
        dialogs.exit()
        dialogs.open(MainScreenDialog.ExitApp)
        dialogs.exit()
        assertShown(listOf(MainDialog.EXIT_APP))
        assertCalls("layer true", "exitApp")
    }

    @Test
    fun linksAndMailOpenOnlyFromTheAboutDialog() {
        dialogs.openLink("https://example.com/a")
        dialogs.writeEmail("one@example.com")
        dialogs.open(MainScreenDialog.About)
        dialogs.openLink("https://example.com/b")
        dialogs.writeEmail("two@example.com")
        assertCalls("layer true", "link https://example.com/b", "email two@example.com")
        assertFalse(dialogs.isOpen(MainDialog.EXIT_APP))
        assertEquals("3.35", dialogs.version)
    }

    @Test
    fun thePositionDialogOpensOnTheCurrentPositionWithOkDisabled() {
        dialogs.openPosition(listOf(2, 0), fromMainWindow = false)
        assertShown(listOf(MainDialog.POSITION))
        assertPosition(slots = listOf(2, 0), fromMainWindow = false, mark = 5, accepted = false)
        assertCalls("current [2, 0]", "layer true")
    }

    @Test
    fun mixedPositionsOpenOnTheEmptyGridWithOkDisabled() {
        current = null
        dialogs.openPosition(listOf(1, 3), fromMainWindow = true)
        assertPosition(slots = listOf(1, 3), fromMainWindow = true, mark = 0, accepted = false)
    }

    @Test
    fun onlyAnotherCellEnablesOk() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.selectPosition(9)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 9, accepted = true)
        dialogs.selectPosition(5)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 5, accepted = false)
        dialogs.selectPosition(1)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 1, accepted = true)
    }

    @Test
    fun everyCellEnablesOkForMixedPositions() {
        current = null
        dialogs.openPosition(listOf(0, 1), fromMainWindow = true)
        dialogs.selectPosition(5)
        assertPosition(slots = listOf(0, 1), fromMainWindow = true, mark = 5, accepted = true)
    }

    @Test
    fun okClosesTheDialogBeforeThePositionStarts() {
        dialogs.openPosition(listOf(1, 3), fromMainWindow = true)
        dialogs.selectPosition(7)
        dialogs.acceptPosition()
        dialogs.openPosition(listOf(2), fromMainWindow = false)
        dialogs.selectPosition(3)
        dialogs.acceptPosition()
        assertShown(emptyList())
        assertCalls(
            "current [1, 3]", "layer true", "layer false", "position [1, 3] 7 true",
            "current [2]", "layer true", "layer false", "position [2] 3 false"
        )
    }

    @Test
    fun okWithoutAnotherPositionStartsNothing() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.acceptPosition()
        dialogs.selectPosition(5)
        dialogs.acceptPosition()
        assertShown(listOf(MainDialog.POSITION))
        assertCalls("current [0]", "layer true")
    }

    @Test
    fun cancelClosesThePositionDialogWithoutAnOperation() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.selectPosition(9)
        dialogs.close(MainDialog.POSITION)
        dialogs.acceptPosition()
        assertShown(emptyList())
        assertCalls("current [0]", "layer true", "layer false")
    }

    @Test
    fun withoutSlotsThePositionDialogDoesNotOpen() {
        dialogs.openPosition(emptyList(), fromMainWindow = true)
        dialogs.selectPosition(9)
        dialogs.acceptPosition()
        assertShown(emptyList())
        assertCalls()
    }

    @Test
    fun theCurrentPositionIsReadOnlyWhenTheDialogOpens() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        current = 9
        dialogs.selectPosition(9)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 9, accepted = true)
        dialogs.selectPosition(5)
        assertPosition(slots = listOf(0), fromMainWindow = false, mark = 5, accepted = false)
    }

    @Test
    fun reopeningThePositionDialogStartsFromTheNewCurrentPosition() {
        dialogs.openPosition(listOf(0), fromMainWindow = false)
        dialogs.selectPosition(9)
        current = 2
        dialogs.openPosition(listOf(1), fromMainWindow = true)
        assertShown(listOf(MainDialog.POSITION))
        assertPosition(slots = listOf(1), fromMainWindow = true, mark = 2, accepted = false)
    }

    private fun assertPosition(slots: List<Int>, fromMainWindow: Boolean, mark: Int, accepted: Boolean) {
        val position = dialogs.shown.last() as MainScreenDialog.Position
        assertEquals(
            listOf(slots, fromMainWindow, mark, accepted),
            listOf(position.slots, position.fromMainWindow, position.mark, position.accepted)
        )
    }

    private fun assertShown(expected: List<MainDialog>) {
        assertEquals(expected, dialogs.shown.map { it.kind })
    }

    private fun assertCalls(vararg expected: String) {
        assertEquals(expected.toList(), calls)
    }
}
