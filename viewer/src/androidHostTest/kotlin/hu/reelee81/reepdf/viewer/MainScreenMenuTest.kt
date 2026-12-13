package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainMenuItem
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainTheme
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.PdfOperationKind
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenMenuTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val store = FakeStore(calls)
    private val shell = FakeShell(calls)
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val state = MainScreenState(
        scope, FakeSettings(store), FakeProfiles(), shell, runner, work, FakeStartup(calls), MainOperationBackup(), FakeDialogShell(calls),
        FakeSignatureShell(calls), FakeListShell(calls), FakeRenderer(calls), "3.35"
    )
    private val menu = state.menu
    private val dialogs = state.dialogs

    init {
        shell.left = { state.fields.onFocus(it, false) }
        state.fields.loadCurrent()
        state.started()
        state.resumed()
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun theMenuIsAWindowOfTheStackAndTheBackButtonClosesIt() {
        menu.open()
        assertTrue(menu.isOpen)
        assertShown(MainDialog.MENU)
        state.back()
        assertFalse(menu.isOpen)
        assertCalls("layer true", "layer false")
    }

    @Test
    fun aThemeClosesTheMenuStoresItsNameAndIsThenApplied() {
        for ((item, theme) in listOf(
            MainMenuItem.THEME_LIGHT to MainTheme.LIGHT,
            MainMenuItem.THEME_DARK to MainTheme.DARK,
            MainMenuItem.THEME_SYSTEM to MainTheme.SYSTEM
        )) {
            calls.clear()
            menu.open()
            menu.choose(item)
            assertShown()
            assertCalls("layer true", "layer false", "store {theme_mode=${theme.stored}}", "theme $theme")
            assertEquals(theme, MainSettings.theme(store))
        }
    }

    @Test
    fun theWindowItemsReplaceTheMenuWithTheirWindow() {
        for ((item, dialog) in listOf(
            MainMenuItem.BATTERY_OPTIMIZATION to MainDialog.BATTERY_OPTIMIZATION,
            MainMenuItem.NOTIFICATIONS to MainDialog.NOTIFICATIONS,
            MainMenuItem.ABOUT to MainDialog.ABOUT
        )) {
            menu.open()
            menu.choose(item)
            assertShown(dialog)
            dialogs.close(dialog)
        }
    }

    @Test
    fun theSettingsItemsCloseTheMenuBeforeTheFilePickerOpens() {
        menu.open()
        menu.choose(MainMenuItem.SAVE_SETTINGS)
        menu.open()
        menu.choose(MainMenuItem.LOAD_SETTINGS)
        assertShown()
        assertCalls("layer true", "layer false", "settingsTarget", "layer true", "layer false", "settingsFile")
    }

    @Test
    fun aChoiceWithoutTheOpenMenuDoesNothing() {
        for (item in MainMenuItem.entries) menu.choose(item)
        assertShown()
        assertCalls()
    }

    @Test
    fun aHeldScreenNeitherOpensTheMenuNorTakesAChoice() {
        state.fingerDown()
        menu.open()
        menu.keyPressed()
        assertShown()
        state.fingerUp()
        menu.open()
        state.fingerDown()
        for (item in MainMenuItem.entries) menu.choose(item)
        menu.keyPressed()
        assertShown(MainDialog.MENU)
        assertCalls("layer true")
        state.fingerUp()
        menu.choose(MainMenuItem.THEME_DARK)
        assertEquals(MainTheme.DARK, MainSettings.theme(store))
    }

    @Test
    fun duringAWorkTheMenuDoesNotOpenAndAnOpenOneWaitsUnderIt() {
        val gate = CompletableDeferred<Unit>()
        menu.open()
        assertTrue(state.works.start(MainWorkKind.READING_FILE) { gate.await() })
        for (item in MainMenuItem.entries) menu.choose(item)
        menu.keyPressed()
        state.back()
        assertShown(MainDialog.MENU)
        assertFalse(calls.any { it.startsWith("theme") || it.startsWith("settings") || it.startsWith("store") })
        gate.complete(Unit)
        scheduler.runCurrent()
        menu.close()
        assertTrue(state.works.start(MainWorkKind.READING_FILE) { CompletableDeferred<Unit>().await() })
        menu.open()
        menu.keyPressed()
        assertShown()
    }

    @Test
    fun theMenuKeyOpensAndClosesTheMenuButNotUnderAProgressWindow() {
        menu.keyPressed()
        assertShown(MainDialog.MENU)
        menu.keyPressed()
        assertShown()
        state.operations.showUpdate(null)
        menu.keyPressed()
        assertShown()
        state.operations.hideUpdate()
        menu.keyPressed()
        assertShown(MainDialog.MENU)
    }

    @Test
    fun aFieldIsLeftBeforeTheMenuOpens() {
        for (open in listOf(menu::open, menu::keyPressed)) {
            for (field in MainField.entries) {
                calls.clear()
                state.fields.onFocus(field, true)
                open()
                assertNull(state.fields.focused)
                assertShown(MainDialog.MENU)
                assertCalls("leave $field", "layer true")
                menu.close()
            }
        }
        assertTrue(work.started.isEmpty())
    }

    @Test
    fun aFieldWhoseLeaveStartsARebuildKeepsTheMenuClosed() {
        state.fields.onFocus(MainField.ROWS, true)
        state.fields.enter(MainField.ROWS, "3")
        menu.keyPressed()
        assertEquals(listOf(PdfOperationKind.LAYOUT), work.started.map { it.kind })
        assertTrue(state.operations.progressShown)
        assertShown()
    }

    @Test
    fun aMenuThatMayNotOpenLeavesTheFieldFocused() {
        state.fields.onFocus(MainField.ROWS, true)
        state.fingerDown()
        menu.open()
        menu.keyPressed()
        state.fingerUp()
        state.operations.showUpdate(null)
        menu.open()
        menu.keyPressed()
        state.operations.hideUpdate()
        assertShown()
        assertEquals(MainField.ROWS, state.fields.focused)
        assertFalse(calls.any { it.startsWith("leave") })
    }

    @Test
    fun theNotificationMarkFollowsTheStateTheShellReads() {
        assertFalse(menu.notificationsOff)
        menu.notificationsTurned(on = false)
        assertTrue(menu.notificationsOff)
        menu.notificationsTurned(on = true)
        assertFalse(menu.notificationsOff)
    }

    @Test
    fun withoutPagesTheBackButtonAndTheBackArrowLeaveTheApp() {
        state.back()
        state.requestExit()
        assertShown()
        assertCalls("exitApp", "exitApp")
    }

    @Test
    fun withPagesOrDuringAReloadTheExitAsks() {
        state.list.loaded(MainListCells(2, null, null, 595f, 842f))
        state.list.applied(PageArrays(IntArray(2), IntArray(2) { 5 }, emptyMap()), 5, state.fields.layout())
        state.requestExit()
        assertShown(MainDialog.EXIT_APP)
        state.back()
        assertShown()
        state.back()
        assertShown(MainDialog.EXIT_APP)
        assertFalse("exitApp" in calls)
    }

    @Test
    fun aHeldScreenAProgressWindowAndAWorkKeepTheBackButtonFromLeaving() {
        state.fingerDown()
        state.back()
        state.fingerUp()
        state.operations.showUpdate(null)
        state.back()
        state.operations.hideUpdate()
        state.works.start(MainWorkKind.READING_FILE) { CompletableDeferred<Unit>().await() }
        state.back()
        assertShown()
        assertFalse("exitApp" in calls)
    }

    private fun assertShown(vararg expected: MainDialog) = assertEquals(expected.toList(), dialogs.shown.map { it.kind })

    private fun assertCalls(vararg expected: String) = assertEquals(expected.toList(), calls)

    private class FakeShell(private val calls: MutableList<String>) : MainScreenShell {
        var left: (MainField) -> Unit = {}

        override val templates = FileNameTemplates("Label_1_", "Label_2_")
        override val hasWorkFile = true

        override fun clearFocus(fields: List<MainField>) {
            calls += "leave ${fields.joinToString()}"
            fields.forEach(left)
        }

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit
    }

    private class FakeStore(private val calls: MutableList<String>) : SettingsStore {
        private val values = HashMap<String, EditorTransfer.Value>()

        override fun text(key: String): String? = (values[key] as? EditorTransfer.Value.Text)?.text

        override fun number(key: String): Int? = (values[key] as? EditorTransfer.Value.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? EditorTransfer.Value.Flag)?.flag

        override fun write(values: Map<String, EditorTransfer.Value>) {
            calls += "store ${values.mapValues { (_, value) -> (value as? EditorTransfer.Value.Text)?.text }}"
            this.values.putAll(values)
        }
    }

    private class FakeSettings(private val store: SettingsStore) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles : MainScreenProfiles {
        override suspend fun loadEditor() = Unit

        override suspend fun read(profile: SettingsProfile): MainValues = throw UnsupportedOperationException()

        override suspend fun save(values: Map<String, EditorTransfer.Value>) = Unit
    }
}
