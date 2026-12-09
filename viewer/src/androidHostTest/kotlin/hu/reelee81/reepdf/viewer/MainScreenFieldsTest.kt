package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainFieldError
import hu.reelee81.reepdf.core.MainSetting
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenFieldsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val calls = mutableListOf<String>()
    private val store = FakeStore()
    private val profiles = FakeProfiles(store, calls)
    private val shell = FakeShell()
    private val runner = FakeRunner(calls)
    private val work = FakeWork(runner, calls)
    private val state = MainScreenState(
        scope, FakeSettings(store), profiles, shell, runner, work, FakeStartup(calls), MainOperationBackup(), FakeDialogShell(calls),
        FakeSignatureShell(calls), FakeListShell(calls), FakeRenderer(calls), "3.35"
    )
    private val fields = state.fields
    private val list = state.list

    init {
        shell.screen = fields
        list.arraysLoaded(PageArrays(IntArray(4), IntArray(4) { 5 }, emptyMap()))
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun loadingTheCurrentSettingsShowsThemWithoutALeadingZero() {
        current(MainSettings.ROWS, "2")
        current(MainSettings.SIGNATURE_PORTRAIT_X, "05")
        store.write(MainSettings.currentValue(MainSettings.POSITION, 3))
        fields.loadCurrent()
        assertText(MainField.ROWS, "2")
        assertText(MainField.X, "5")
        assertText(MainField.NAME, TEMPLATES.first)
        assertEquals(3, list.defaultPosition)
        assertWrites(listOf(MainField.entries.toList()))
        assertStarted(0)
    }

    @Test
    fun theChecksFollowTheFields() {
        startAlive()
        shell.refreshed.clear()
        assertHint(TEMPLATES.first)
        fields.onText(MainField.COLUMNS, "2")
        assertHint(TEMPLATES.second)
        fields.onText(MainField.ROWS, "")
        assertError(MainField.ROWS, MainFieldError.RANGE_1_100)
        fields.onText(MainField.X, "")
        assertError(MainField.X, MainFieldError.RANGE_0_209)
        fields.onText(MainField.NAME, "")
        assertError(MainField.NAME, MainFieldError.NO_FILE_NAME)
        assertOutput(TEMPLATES.second)
        assertRefreshed(listOf(MainField.COLUMNS, MainField.ROWS, MainField.X, MainField.NAME))
        assertWrites(listOf(MainField.entries.toList()))
        assertStarted(0)
    }

    @Test
    fun landscapeSwapsTheSignaturePositionThroughTheCurrentKeys() {
        startAlive()
        fields.onText(MainField.X, "100")
        fields.onLandscape(true)
        assertText(MainField.X, "235")
        assertText(MainField.Y, "165")
        assertStored(MainSettings.SIGNATURE_PORTRAIT_X, "100")
        assertWrites(listOf(MainField.entries.toList(), listOf(MainField.X, MainField.Y)))
        assertStarted(1)
        finish()
        fields.onText(MainField.Y, "50")
        fields.onLandscape(false)
        assertText(MainField.X, "100")
        assertText(MainField.Y, "245")
        assertStored(MainSettings.SIGNATURE_LANDSCAPE_Y, "50")
        assertStarted(2)
    }

    @Test
    fun switchesRebuildOnlyWhenAliveWithAWorkFile() {
        fields.loadCurrent()
        fields.onFrame(true)
        assertStarted(0)
        state.resumed()
        shell.hasWorkFile = false
        fields.onScale(ScaleMode.FIT)
        assertStarted(0)
        shell.hasWorkFile = true
        fields.onFrame(false)
        assertStarted(1)
    }

    @Test
    fun loadsAndTheCancelRestoreWriteTheSwitchesBackEvenUnchangedButAToggleDoesNot() {
        startAlive()
        assertSwitchWrites(1)
        fields.onLandscape(true)
        fields.onFrame(true)
        fields.onScale(ScaleMode.SCALE)
        fields.onPassword(true)
        assertSwitchWrites(1)
        finish()
        assertStarted(2)
        finish()
        fields.loadProfile(SettingsProfile.ONE)
        assertSwitchWrites(2)
        fields.restore("1", "1", "0", landscape = false, frame = false, scale = ScaleMode.OFF)
        assertSwitchWrites(3)
        fields.restore("1", "1", "0", landscape = false, frame = false, scale = ScaleMode.OFF)
        assertSwitchWrites(4)
    }

    @Test
    fun aRefusedSwitchIsWrittenBackAndItsEchoChangesNothingWhileAFingerHolds() {
        startAlive()
        assertSwitchWrites(1)
        assertEquals(ScaleMode.OFF, fields.scale)
        state.fingerDown()
        fields.onLandscape(true)
        fields.onFrame(true)
        fields.onScale(ScaleMode.SCALE)
        fields.onPassword(true)
        assertSwitchWrites(5)
        assertFalse(fields.landscape)
        assertFalse(fields.frame)
        assertEquals(ScaleMode.OFF, fields.scale)
        assertFalse(fields.password)
        fields.onFocus(MainField.COLUMNS, true)
        assertEquals(listOf(MainField.COLUMNS), shell.dropped)
        fields.chooseFile()
        assertEquals(0, shell.chooserOpens)
        state.fingerUp()
        assertStarted(0)
        fields.chooseFile()
        assertEquals(1, shell.chooserOpens)
        fields.onFocus(MainField.COLUMNS, true)
        assertEquals(listOf(MainField.COLUMNS), shell.dropped)
        fields.onLandscape(true)
        assertSwitchWrites(5)
        assertStarted(1)
    }

    @Test
    fun leavingAFieldRebuildsOnlyAfterARealChange() {
        startAlive()
        leave(MainField.ROWS, "1")
        leave(MainField.ROWS, "")
        leave(MainField.X, "10")
        leave(MainField.NAME, "Label")
        assertStarted(0)
        leave(MainField.COLUMNS, "2")
        assertStarted(1)
    }

    @Test
    fun nothingRebuildsBeforeTheFirstResume() {
        current(MainSettings.ROWS, "3")
        fields.loadCurrent()
        list.built = fields.layout()
        fields.onFrame(true)
        leave(MainField.COLUMNS, "2")
        fields.loadProfile(SettingsProfile.ONE)
        assertStarted(0)
        assertButtonWrites(1)
        assertEquals(5, list.defaultPosition)
    }

    @Test
    fun theCancelRestoreSwapsTheSignatureBackWithoutRebuilding() {
        startAlive()
        fields.restore("2", "3", "4", landscape = true, frame = true, scale = ScaleMode.FIT)
        assertText(MainField.ROWS, "2")
        assertText(MainField.X, "235")
        assertWrites(listOf(MainField.entries.toList(), listOf(MainField.ROWS, MainField.COLUMNS, MainField.MARGIN, MainField.X, MainField.Y)))
        fields.restore("05", "3", "4", landscape = true, frame = false, scale = ScaleMode.OFF)
        assertText(MainField.ROWS, "5")
        assertWrites(
            listOf(
                MainField.entries.toList(),
                listOf(MainField.ROWS, MainField.COLUMNS, MainField.MARGIN, MainField.X, MainField.Y),
                listOf(MainField.ROWS, MainField.COLUMNS, MainField.MARGIN)
            )
        )
        assertStarted(0)
    }

    @Test
    fun savingAProfileWithAChangedFocusedFieldStartsExactlyOneRebuildAfterTheProfileIsWritten() {
        startAlive()
        fields.onFocus(MainField.ROWS, true)
        shell.focused = MainField.ROWS
        fields.onText(MainField.ROWS, "3")
        fields.saveProfile(SettingsProfile.TWO)
        assertStarted(1)
        assertEquals(listOf("profile save", "launch LAYOUT"), calls.filter { it == "profile save" || it.startsWith("launch") })
        assertProfileTwoRows("3")
        assertStored(MainSettings.ROWS, "3")
        assertMessages(listOf(MainScreenMessage.ProfileSaved))
        assertFalse(state.works.isWorking)
    }

    @Test
    fun aSecondProfileSaveDuringTheFirstDoesNothing() {
        startAlive()
        val saving = CompletableDeferred<Unit>()
        profiles.saving = saving
        fields.saveProfile(SettingsProfile.ONE)
        assertTrue(state.works.isWorking)
        fields.saveProfile(SettingsProfile.TWO)
        fields.loadProfile(SettingsProfile.TWO)
        saving.complete(Unit)
        assertEquals(listOf("profile save"), calls.filter { it == "profile save" })
        assertMessages(listOf(MainScreenMessage.ProfileSaved))
        assertStarted(0)
        assertFalse(state.works.isWorking)
    }

    @Test
    fun aProfileSaveThatEndsInTheBackgroundRebuildsOnlyAfterTheScreenIsStartedAgain() {
        startAlive()
        val saving = CompletableDeferred<Unit>()
        profiles.saving = saving
        fields.onText(MainField.ROWS, "2")
        fields.saveProfile(SettingsProfile.ONE)
        state.stopped()
        saving.complete(Unit)
        assertStarted(0)
        assertTrue(state.works.isWorking)
        state.started()
        assertStartedRows(listOf(2))
        assertFalse(state.works.isWorking)
    }

    @Test
    fun savingAnUnchangedProfileStartsNothing() {
        startAlive()
        fields.saveProfile(SettingsProfile.ONE)
        assertStarted(0)
        assertMessages(listOf(MainScreenMessage.ProfileSaved))
    }

    @Test
    fun aFailedProfileSaveIsReported() {
        startAlive()
        profiles.saveFailure = IllegalStateException("disk full")
        fields.saveProfile(SettingsProfile.ONE)
        assertMessages(listOf(MainScreenMessage.ProfileSaveFailed("disk full")))
    }

    @Test
    fun loadingAProfileShowsItRebuildsAndStoresWhatItShows() {
        current(MainSettings.ROWS, "3")
        store.write(mapOf(SettingsProfile.ONE.key(MainSettings.SIGNATURE_PORTRAIT_X) to EditorTransfer.Value.Text("05")))
        startAlive()
        fields.loadProfile(SettingsProfile.ONE)
        assertText(MainField.ROWS, "1")
        assertText(MainField.X, "5")
        assertStored(MainSettings.SIGNATURE_PORTRAIT_X, "5")
        assertStarted(1)
        assertProfilePositions(listOf(5))
        assertButtonWrites(0)
    }

    @Test
    fun aProfileLoadWithoutChangesOnlyResetsThePositions() {
        startAlive()
        val before = list.positions
        fields.loadProfile(SettingsProfile.ONE)
        assertStarted(0)
        assertButtonWrites(1)
        assertEquals(5, list.defaultPosition)
        assertEquals(listOf(5, 5, 5, 5), list.positions.toList())
        assertFalse(before === list.positions)
    }

    @Test
    fun aFailedEditorLoadIsReportedButTheFieldsStillLoad() {
        current(MainSettings.ROWS, "3")
        startAlive()
        profiles.editorFailure = IllegalStateException("broken")
        fields.loadProfile(SettingsProfile.ONE)
        assertText(MainField.ROWS, "1")
        assertMessages(listOf(MainScreenMessage.ProfileLoadFailed("broken")))
        assertStarted(1)
    }

    @Test
    fun theProfileLoadIsAWorkUntilItsRebuildStarts() {
        current(MainSettings.ROWS, "3")
        startAlive()
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        fields.loadProfile(SettingsProfile.ONE)
        assertEquals(MainWorkKind.PROFILE_LOAD, state.works.current?.kind)
        fields.onFrame(true)
        leave(MainField.COLUMNS, "2")
        assertStarted(0)
        editor.complete(Unit)
        assertFalse(state.works.isWorking)
        assertStarted(1)
        assertProfilePositions(listOf(5))
    }

    @Test
    fun aSecondProfileLoadDuringTheFirstDoesNothing() {
        current(MainSettings.ROWS, "3")
        startAlive()
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        fields.loadProfile(SettingsProfile.ONE)
        fields.loadProfile(SettingsProfile.TWO)
        editor.complete(Unit)
        assertText(MainField.ROWS, "1")
        assertStarted(1)
        assertFalse(state.works.isWorking)
        finish()
        assertText(MainField.ROWS, "1")
        assertStartedRows(listOf(1))
    }

    @Test
    fun aSaveTappedDuringALoadDoesNothing() {
        current(MainSettings.ROWS, "3")
        startAlive()
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        fields.loadProfile(SettingsProfile.ONE)
        fields.saveProfile(SettingsProfile.TWO)
        editor.complete(Unit)
        assertStarted(1)
        finish()
        assertFalse("profile save" in calls)
        assertProfileTwoRows("2")
        assertStarted(1)
        assertMessages(emptyList())
    }

    @Test
    fun aProfileLoadInsideAnotherWorkRebuildsAsThatWorksContinuation() {
        current(MainSettings.ROWS, "3")
        startAlive()
        state.works.start(MainWorkKind.SETTINGS_LOAD) { work ->
            fields.loadProfile(SettingsProfile.ONE, work)
            calls += "after load"
        }
        assertText(MainField.ROWS, "1")
        assertStartedRows(listOf(1))
        assertProfilePositions(listOf(5))
        assertEquals(listOf("launch LAYOUT", "after load"), calls.filter { it == "after load" || it.startsWith("launch") })
        assertFalse(state.works.isWorking)
    }

    @Test
    fun aFieldLeftDuringAnOperationRebuildsAfterItWhenTheLayoutStillDiffers() {
        startAlive()
        leave(MainField.COLUMNS, "2")
        leave(MainField.ROWS, "2")
        assertStartedRows(listOf(1))
        finish()
        assertStartedRows(listOf(1, 2))
        assertEquals(listOf(2, 2), work.started.map { it.layout.cols })
    }

    @Test
    fun aFieldChangedBackDuringAnOperationRebuildsToTheShownLayout() {
        startAlive()
        leave(MainField.COLUMNS, "2")
        leave(MainField.COLUMNS, "1")
        assertStarted(1)
        finish()
        assertEquals(listOf(2, 1), work.started.map { it.layout.cols })
    }

    @Test
    fun aFieldLeftDuringAnOperationDoesNotRebuildWhenItEndsWithTheSameLayout() {
        startAlive()
        leave(MainField.COLUMNS, "2")
        leave(MainField.ROWS, "2")
        leave(MainField.ROWS, "1")
        finish()
        assertStarted(1)
    }

    @Test
    fun aFieldLeftDuringAnOperationRebuildsOnlyAfterTheScreenIsStartedAgain() {
        startAlive()
        leave(MainField.COLUMNS, "2")
        leave(MainField.ROWS, "2")
        state.stopped()
        finish()
        assertStartedRows(listOf(1))
        state.started()
        assertStartedRows(listOf(1, 2))
    }

    @Test
    fun aProfileLoadThatEndsInTheBackgroundRebuildsOnlyAfterTheScreenIsStartedAgain() {
        current(MainSettings.ROWS, "3")
        startAlive()
        val editor = CompletableDeferred<Unit>()
        profiles.editor = editor
        fields.loadProfile(SettingsProfile.ONE)
        state.stopped()
        editor.complete(Unit)
        assertText(MainField.ROWS, "1")
        assertStarted(0)
        assertTrue(state.works.isWorking)
        state.started()
        assertStartedRows(listOf(1))
        assertProfilePositions(listOf(5))
        assertFalse(state.works.isWorking)
    }

    @Test
    fun aFieldLeftDuringAnOperationIsForgottenWhenTheCancelRestoresTheFields() {
        startAlive()
        leave(MainField.COLUMNS, "2")
        leave(MainField.ROWS, "2")
        state.operations.cancelPressed()
        runner.cancelled()
        state.operations.onState(runner.state.value)
        work.releaseReload()
        assertText(MainField.ROWS, "1")
        assertText(MainField.COLUMNS, "1")
        assertStarted(1)
    }

    @Test
    fun storingTheCurrentValuesWritesTheShownFields() {
        startAlive()
        fields.onText(MainField.MARGIN, "7")
        fields.onText(MainField.NAME, "Label")
        fields.storeCurrent()
        assertStored(MainSettings.MARGIN, "7")
        assertStored(MainSettings.FILE_NAME_TEMPLATE, "Label")
    }

    private fun startAlive() {
        fields.loadCurrent()
        state.resumed()
        list.built = fields.layout()
    }

    private fun leave(field: MainField, text: String) {
        fields.onFocus(field, true)
        fields.onText(field, text)
        fields.onFocus(field, false)
    }

    private fun current(setting: MainSetting<String>, value: String) {
        store.write(MainSettings.currentValue(setting, value))
    }

    private fun assertText(field: MainField, expected: String) = assertEquals(expected, fields.text(field))

    private fun assertError(field: MainField, expected: MainFieldError) = assertEquals(expected, fields.error(field))

    private fun assertHint(expected: String) = assertEquals(expected, fields.hint)

    private fun assertOutput(expected: String) = assertEquals(expected, fields.outputTemplate())

    private fun assertStored(setting: MainSetting<String>, expected: String) =
        assertEquals(expected, MainSettings.readCurrent(store, setting, TEMPLATES))

    private fun assertProfileTwoRows(expected: String) =
        assertEquals(expected, MainSettings.readProfile(store, SettingsProfile.TWO, TEMPLATES)[MainSettings.ROWS])

    private fun finish() {
        val start = work.started.last()
        val rebuild = start.change as MainChange.Rebuild
        val arrays = list.arrays
        val positions = if (rebuild.resetPositions) IntArray(arrays.position.size) { start.defaultPosition } else arrays.position
        val applied = MainApplied(
            PageArrays(arrays.rotation, positions, arrays.crops),
            start.defaultPosition,
            start.layout,
            emptyList(),
            cleared = false,
            pageSizes = null
        )
        runner.finish(FakeResult(applied))
        state.operations.onState(runner.state.value)
        work.releaseReload()
    }

    private fun assertStarted(expected: Int) = assertEquals(expected, work.started.size)

    private fun assertStartedRows(expected: List<Int>) = assertEquals(expected, work.started.map { it.layout.rows })

    private fun assertProfilePositions(expected: List<Int?>) =
        assertEquals(expected, work.started.map { start -> start.defaultPosition.takeIf { (start.change as MainChange.Rebuild).resetPositions } })

    private fun assertButtonWrites(expected: Int) = assertEquals(expected, shell.buttonWrites)

    private fun assertRefreshed(expected: List<MainField>) = assertEquals(expected, shell.refreshed)

    private fun assertWrites(expected: List<List<MainField>>) = assertEquals(expected, shell.writes)

    private fun assertSwitchWrites(expected: Int) = assertEquals(expected, shell.switchWrites)

    private fun assertMessages(expected: List<MainScreenMessage>) = assertEquals(expected, shell.messages)

    private class FakeStore : SettingsStore {
        private val values = HashMap<String, EditorTransfer.Value>()

        override fun text(key: String): String? = (values[key] as? EditorTransfer.Value.Text)?.text

        override fun number(key: String): Int? = (values[key] as? EditorTransfer.Value.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? EditorTransfer.Value.Flag)?.flag

        override fun write(values: Map<String, EditorTransfer.Value>) {
            this.values.putAll(values)
        }
    }

    private class FakeSettings(private val store: SettingsStore) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles(private val store: SettingsStore, private val calls: MutableList<String>) : MainScreenProfiles {
        var editor: CompletableDeferred<Unit>? = null
        var saving: CompletableDeferred<Unit>? = null
        var editorFailure: Exception? = null
        var saveFailure: Exception? = null

        override suspend fun loadEditor() {
            editor?.await()
            editorFailure?.let { throw it }
        }

        override suspend fun read(profile: SettingsProfile): MainValues = MainSettings.readProfile(store, profile, TEMPLATES)

        override suspend fun save(values: Map<String, EditorTransfer.Value>) {
            calls += "profile save"
            saving?.await()
            saveFailure?.let { throw it }
            store.write(values)
        }
    }

    private class FakeShell : MainScreenShell {
        lateinit var screen: MainScreenFields
        override val templates = TEMPLATES
        override var hasWorkFile = true
        var focused: MainField? = null
        val writes = mutableListOf<List<MainField>>()
        var switchWrites = 0
        val refreshed = mutableListOf<MainField>()
        val messages = mutableListOf<MainScreenMessage>()
        var buttonWrites = 0
        val dropped = mutableListOf<MainField>()
        var chooserOpens = 0

        override fun show(texts: List<MainField>) {
            writes += texts
            for (field in texts) screen.onText(field, screen.text(field))
        }

        override fun showSwitches() {
            switchWrites++
            screen.onLandscape(screen.landscape)
            screen.onFrame(screen.frame)
            screen.onScale(screen.scale)
            screen.onPassword(screen.password)
        }

        override fun refresh(field: MainField) {
            refreshed += field
        }

        override fun clearFocus(fields: List<MainField>) {
            val field = focused?.takeIf { it in fields } ?: return
            focused = null
            screen.onFocus(field, false)
        }

        override fun dropFocus(field: MainField) {
            dropped += field
            focused = null
            screen.onFocus(field, false)
        }

        override fun chooseFile() {
            chooserOpens++
        }

        override fun tell(message: MainScreenMessage) {
            messages += message
        }

        override fun showButtons() {
            buttonWrites++
        }
    }

    private companion object {
        val TEMPLATES = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
    }
}
