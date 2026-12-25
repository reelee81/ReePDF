package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.insert
import androidx.compose.ui.text.TextRange
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainFieldError
import hu.reelee81.reepdf.core.MainSavedFields
import hu.reelee81.reepdf.core.MainSetting
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.PageArrays
import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        FakeSignatureShell(calls), FakeOwnShell(calls), FakeListShell(calls), FakeRenderer(calls), "3.35"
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
        assertStarted(0)
    }

    @Test
    fun aValueSetByTheBrainPutsTheCursorAtTheStartLikeTheOldField() {
        current(MainSettings.SIGNATURE_PORTRAIT_X, "155")
        fields.loadCurrent()
        assertEquals(TextRange(0), fields.state(MainField.X).selection)
        assertEquals(TextRange(0), fields.state(MainField.NAME).selection)
    }

    @Test
    fun aNewLanguageSwapsADefaultNameInPlaceAndTheHintOfAnEmptyOne() {
        startAlive()
        shell.templates = OTHER_LANGUAGE
        fields.languageChanged()
        assertText(MainField.NAME, OTHER_LANGUAGE.first)
        fields.enter(MainField.NAME, TEMPLATES.second)
        fields.languageChanged()
        assertText(MainField.NAME, OTHER_LANGUAGE.second)
        fields.enter(MainField.NAME, "")
        fields.languageChanged()
        assertText(MainField.NAME, "")
        assertHint(OTHER_LANGUAGE.first)
        assertOutput(OTHER_LANGUAGE.first)
        assertStarted(0)
    }

    @Test
    fun aNewLanguageTouchesNeitherAnOwnNameNorItsCursor() {
        startAlive()
        val name = fields.state(MainField.NAME)
        name.edit {
            replace(0, length, "Own_[YYYY]")
            selection = TextRange(3, 5)
        }
        shell.templates = OTHER_LANGUAGE
        fields.languageChanged()
        assertText(MainField.NAME, "Own_[YYYY]")
        assertEquals(TextRange(3, 5), name.selection)
    }

    @Test
    fun aRefusedFileNameCharacterAsksOnceForTheBubbleWithTheVisibleCharacters() {
        typeName("1${Char(1)}:/:2")
        val refusal = fields.refusal
        assertEquals("NAME : / 12", "${refusal?.field} ${refusal?.shown} ${fields.name}")
        fields.refusalShown(refusal!!)
        assertNull(fields.refusal)
        typeName(Char(0x7F).toString())
        assertEquals("NAME  12", "${fields.refusal?.field} ${fields.refusal?.shown} ${fields.name}")
    }

    @Test
    fun anOlderShownRefusalLeavesTheNewerOne() {
        typeName("/")
        val older = fields.refusal!!
        typeName("?")
        fields.refusalShown(older)
        assertEquals("?", fields.refusal?.shown)
    }

    @Test
    fun aStoredFileNameShowsItsForbiddenCharactersAsUnderscores() {
        current(MainSettings.FILE_NAME_TEMPLATE, "Own/Label\tSheet")
        fields.loadCurrent()
        assertText(MainField.NAME, "Own_Label_Sheet")
    }

    @Test
    fun aTimestampGoesToTheCursorOfTheNameAndTheCursorFollowsIt() {
        fields.loadCurrent()
        val name = fields.state(MainField.NAME)
        name.edit {
            replace(0, length, "Sheet_Label")
            selection = TextRange(6)
        }
        fields.insertIntoName("[YYYY]_")
        assertText(MainField.NAME, "Sheet_[YYYY]_Label")
        assertEquals(TextRange(13), name.selection)
        name.edit { selection = TextRange(6, 13) }
        fields.insertIntoName("[hh]")
        assertText(MainField.NAME, "Sheet_[hh][YYYY]_Label")
        assertEquals(TextRange(10), name.selection)
    }

    @Test
    fun theKeyboardsDoneAsksTheShellToLeaveOnlyThatField() {
        startAlive()
        focus(MainField.MARGIN)
        fields.done(MainField.MARGIN)
        assertEquals(listOf(listOf(MainField.MARGIN)), shell.cleared)
        assertNull(fields.focused)
        assertStarted(0)
    }

    @Test
    fun theChecksFollowTheFields() {
        startAlive()
        assertHint(TEMPLATES.first)
        fields.enter(MainField.COLUMNS, "2")
        assertHint(TEMPLATES.second)
        fields.enter(MainField.ROWS, "")
        assertError(MainField.ROWS, MainFieldError.RANGE_1_100)
        fields.enter(MainField.X, "")
        assertError(MainField.X, MainFieldError.RANGE_0_209)
        fields.onLandscape(true)
        fields.enter(MainField.X, "")
        assertError(MainField.X, MainFieldError.RANGE_0_296)
        fields.enter(MainField.NAME, "")
        assertError(MainField.NAME, MainFieldError.NO_FILE_NAME)
        assertOutput(TEMPLATES.second)
    }

    @Test
    fun landscapeSwapsTheSignaturePositionThroughTheCurrentKeys() {
        startAlive()
        fields.enter(MainField.X, "100")
        fields.onLandscape(true)
        assertText(MainField.X, "235")
        assertText(MainField.Y, "165")
        assertStored(MainSettings.SIGNATURE_PORTRAIT_X, "100")
        assertStarted(1)
        finish()
        fields.enter(MainField.Y, "50")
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
    fun aRestoredRebuildWaitsForALiveScreenAndIsDroppedWithoutAWorkFile() {
        val waiting = MainSavedFields(
            rows = "3",
            columns = "1",
            margin = "0",
            x = "",
            y = "",
            name = "",
            landscape = false,
            frame = false,
            scale = ScaleMode.OFF,
            password = false,
            focus = null,
            entered = null,
            rebuilds = true
        )
        fields.restoreSaved(waiting)
        fields.leaveRestored()
        assertStarted(0)
        assertTrue(fields.saved().rebuilds)

        state.resumed()
        shell.hasWorkFile = false
        fields.leaveRestored()
        assertFalse(fields.saved().rebuilds)
        shell.hasWorkFile = true
        fields.leaveRestored()
        assertStarted(0)

        fields.restoreSaved(waiting)
        fields.leaveRestored()
        assertStarted(1)
    }

    @Test
    fun aRefusedSwitchKeepsTheBrainsStateWhileAFingerHolds() {
        startAlive()
        assertEquals(ScaleMode.OFF, fields.scale)
        state.fingerDown()
        fields.onLandscape(true)
        fields.onFrame(true)
        fields.onScale(ScaleMode.SCALE)
        fields.onPassword(true)
        assertFalse(fields.landscape)
        assertFalse(fields.frame)
        assertEquals(ScaleMode.OFF, fields.scale)
        assertFalse(fields.password)
        focus(MainField.COLUMNS)
        assertEquals(listOf(listOf(MainField.COLUMNS)), shell.cleared)
        assertNull(fields.focused)
        fields.chooseFile()
        assertEquals(0, shell.chooserOpens)
        state.fingerUp()
        assertStarted(0)
        fields.chooseFile()
        assertEquals(1, shell.chooserOpens)
        focus(MainField.COLUMNS)
        assertEquals(listOf(listOf(MainField.COLUMNS)), shell.cleared)
        assertEquals(MainField.COLUMNS, fields.focused)
        fields.onLandscape(true)
        assertTrue(fields.landscape)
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
        assertEquals(5, list.defaultPosition)
    }

    @Test
    fun theCancelRestoreSwapsTheSignatureBackWithoutRebuilding() {
        startAlive()
        fields.restore("2", "3", "4", landscape = true, frame = true, scale = ScaleMode.FIT)
        assertText(MainField.ROWS, "2")
        assertText(MainField.X, "235")
        assertTrue(fields.frame)
        assertEquals(ScaleMode.FIT, fields.scale)
        fields.restore("05", "3", "4", landscape = true, frame = false, scale = ScaleMode.OFF)
        assertText(MainField.ROWS, "5")
        assertText(MainField.X, "235")
        assertFalse(fields.frame)
        assertStarted(0)
    }

    @Test
    fun savingAProfileWithAChangedFocusedFieldStartsExactlyOneRebuildAfterTheProfileIsWritten() {
        startAlive()
        focus(MainField.ROWS)
        fields.enter(MainField.ROWS, "3")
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
        fields.enter(MainField.ROWS, "2")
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
        store.write(mapOf(SettingsProfile.ONE.key(MainSettings.SIGNATURE_PORTRAIT_X) to SettingsValue.Text("05")))
        startAlive()
        fields.loadProfile(SettingsProfile.ONE)
        assertText(MainField.ROWS, "1")
        assertText(MainField.X, "5")
        assertStored(MainSettings.SIGNATURE_PORTRAIT_X, "5")
        assertStarted(1)
        assertProfilePositions(listOf(5))
    }

    @Test
    fun aProfileReadBeforeTheLanguageChangedIsShownAndStoredInTheNewLanguage() {
        startAlive()
        val reading = CompletableDeferred<Unit>()
        profiles.reading = reading
        fields.loadProfile(SettingsProfile.TWO)
        shell.templates = OTHER_LANGUAGE
        fields.languageChanged()
        reading.complete(Unit)
        assertText(MainField.NAME, OTHER_LANGUAGE.second)
        assertStored(MainSettings.FILE_NAME_TEMPLATE, OTHER_LANGUAGE.second)
    }

    @Test
    fun aProfileLoadWithoutChangesOnlyResetsThePositions() {
        startAlive()
        val before = list.positions
        fields.loadProfile(SettingsProfile.ONE)
        assertStarted(0)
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
        fields.enter(MainField.MARGIN, "7")
        fields.enter(MainField.NAME, "Label")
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
        focus(field)
        fields.enter(field, text)
        shell.focused = null
        fields.onFocus(field, false)
    }

    private fun focus(field: MainField) {
        shell.focused = field
        fields.onFocus(field, true)
    }

    private fun typeName(text: String) {
        fields.state(MainField.NAME).edit {
            insert(length, text)
            with(fields.typing(MainField.NAME)) { transformInput() }
        }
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

    private fun assertMessages(expected: List<MainScreenMessage>) = assertEquals(expected, shell.messages)

    private class FakeStore : SettingsStore {
        private val values = HashMap<String, SettingsValue>()

        override fun text(key: String): String? = (values[key] as? SettingsValue.Text)?.text

        override fun number(key: String): Int? = (values[key] as? SettingsValue.Number)?.number

        override fun flag(key: String): Boolean? = (values[key] as? SettingsValue.Flag)?.flag

        override fun write(values: Map<String, SettingsValue>) {
            this.values.putAll(values)
        }
    }

    private class FakeSettings(private val store: SettingsStore) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = block(store)
    }

    private class FakeProfiles(private val store: SettingsStore, private val calls: MutableList<String>) : MainScreenProfiles {
        var editor: CompletableDeferred<Unit>? = null
        var reading: CompletableDeferred<Unit>? = null
        var saving: CompletableDeferred<Unit>? = null
        var editorFailure: Exception? = null
        var saveFailure: Exception? = null

        override suspend fun loadEditor() {
            editor?.await()
            editorFailure?.let { throw it }
        }

        override suspend fun read(profile: SettingsProfile): MainValues {
            val values = MainSettings.readProfile(store, profile, TEMPLATES)
            reading?.await()
            return values
        }

        override suspend fun save(values: Map<String, SettingsValue>) {
            calls += "profile save"
            saving?.await()
            saveFailure?.let { throw it }
            store.write(values)
        }

        override suspend fun toFile(): Map<String, SettingsValue> = emptyMap()

        override suspend fun fromFile(values: Map<String, SettingsValue>) = Unit
    }

    private class FakeShell : MainScreenShell {
        lateinit var screen: MainScreenFields
        override var templates = TEMPLATES
        override val languages = listOf(TEMPLATES, OTHER_LANGUAGE)
        override var hasWorkFile = true
        var focused: MainField? = null
        val messages = mutableListOf<MainScreenMessage>()
        val cleared = mutableListOf<List<MainField>>()
        var chooserOpens = 0

        override fun clearFocus(fields: List<MainField>) {
            cleared += fields
            val field = focused?.takeIf { it in fields } ?: return
            focused = null
            screen.onFocus(field, false)
        }

        override fun chooseFile() {
            chooserOpens++
        }

        override fun tell(message: MainScreenMessage) {
            messages += message
        }
    }

    private companion object {
        val TEMPLATES = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        val OTHER_LANGUAGE = FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]")
    }
}
