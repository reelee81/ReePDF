package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.MainDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenDialogsTest {
    private val calls = mutableListOf<String>()
    private val dialogs = MainScreenDialogs(FakeDialogShell(calls))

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

    private fun assertShown(expected: List<MainDialog>) {
        assertEquals(expected, dialogs.shown.map { it.kind })
    }

    private fun assertCalls(vararg expected: String) {
        assertEquals(expected.toList(), calls)
    }
}
