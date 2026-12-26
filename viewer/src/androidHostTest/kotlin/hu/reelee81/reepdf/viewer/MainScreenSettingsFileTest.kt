package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.ChosenSettings
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.SettingsFileRead
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.time.Duration.Companion.milliseconds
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

class MainScreenSettingsFileTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val calls = mutableListOf<String>()
    private val settings = MemorySettings()
    private val shell = FakeShell()
    private val runner = FakeRunner(calls)
    private val startupShell = FakeStartup(calls)
    private val state = MainScreenState(
        scope, FakeSettings(settings), SettingsProfiles({ settings }, shell), shell, runner, FakeWork(runner, calls), startupShell,
        MainOperationBackup(), FakeDialogShell(calls), FakeSignatureShell(calls), FakeOwnShell(calls), FakeListShell(calls), FakeRenderer(calls), "3.35"
    )
    private val works = state.works
    private val file = FakeFile()

    init {
        state.fields.loadCurrent()
        state.started()
        state.resumed()
        startupShell.reads = { work, chosen ->
            if (chosen == TARGET) state.settingsFile.save(work, file) else state.settingsFile.load(work, file)
        }
        works.takeWaiting()
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun settle() = scheduler.runCurrent()

    private fun save() {
        works.receive(TARGET)
        settle()
    }

    private fun load(read: SettingsFileRead) {
        file.content = read
        works.receive(ChosenSettings("file", saves = false))
        settle()
    }

    private fun assertMessages(vararg expected: MainScreenMessage) = assertEquals(expected.toList(), shell.messages)

    @Test
    fun theProfilesAreWrittenIntoTheChosenFile() {
        settings.values = texts("reeprofile1_rows" to "3", "rows" to "5")

        save()

        assertEquals(40, file.written?.size)
        assertEquals(SettingsValue.Text("3"), file.written?.get("reeprofile1_rows"))
        assertMessages(MainScreenMessage.SettingsFileSaved)
        assertFalse(file.deleted)
        assertNull(works.current)
    }

    @Test
    fun aFailedSaveIsReportedAndKeepsTheFile() {
        file.failure = IllegalStateException("disk full")

        save()

        assertMessages(MainScreenMessage.ProfileSaveFailed("disk full"))
        assertFalse(file.deleted)
        assertNull(works.current)
    }

    @Test
    fun aCancelledSaveDeletesTheFileWithoutAMessage() {
        file.gate = CompletableDeferred()
        save()
        assertEquals(MainWorkKind.SETTINGS_SAVE, works.current?.kind)
        assertEquals(true, works.current?.cancelEnabled)

        works.cancelPressed()
        settle()

        assertTrue(file.deleted)
        assertMessages()
        assertNull(works.current)
    }

    @Test
    fun aSaveStoppedByTheEndOfItsScreenLeavesTheFileToTheNextOne() {
        file.gate = CompletableDeferred()
        save()

        scope.cancel()
        settle()

        assertFalse(file.deleted)
        assertMessages()
    }

    @Test
    fun aLoadedFileIsTakenAndItsLastProfileIsShown() {
        settings.values = texts("rows" to "9", "reeprofile1_rows" to "8")
        val source = texts("reeprofile1_rows" to "3", "reeprofile2_rows" to "4", "reeprofile2_columns" to "5", "key_last_loaded_profile" to "reeprofile2")

        load(SettingsFileRead.Values(source))

        assertEquals("4 5", "${state.fields.rows} ${state.fields.columns}")
        assertEquals("3", settings.locked { it.text("reeprofile1_rows") })
        assertMessages(MainScreenMessage.SettingsFileLoaded)
        assertNull(works.current)
    }

    @Test
    fun aFileWithoutAProfileToShowLeavesTheFieldsAlone() {
        settings.values = texts("rows" to "9")
        state.fields.loadCurrent()

        load(SettingsFileRead.Values(texts("reeprofile1_rows" to "3", "key_last_loaded_profile" to "something")))

        assertEquals("9", state.fields.rows)
        assertEquals("3", settings.locked { it.text("reeprofile1_rows") })
        assertMessages(MainScreenMessage.SettingsFileLoaded)
    }

    @Test
    fun aLoadWithoutALastProfileInTheFileShowsTheOneOfThePhone() {
        settings.values = texts("rows" to "9", "key_last_loaded_profile" to "reeprofile1")
        state.fields.loadCurrent()

        load(SettingsFileRead.Values(texts("reeprofile1_rows" to "3")))

        assertEquals("3", state.fields.rows)
    }

    @Test
    fun aFileThatCannotBeUsedSaysWhyAndChangesNothing() {
        val before = texts("reeprofile1_rows" to "8", "key_last_loaded_profile" to "reeprofile1")
        settings.values = before

        load(SettingsFileRead.Foreign)
        load(SettingsFileRead.Damaged)
        load(SettingsFileRead.TooLarge)
        load(SettingsFileRead.Values(texts("reeprofile1_rows" to "3") + ("reeprofile2_position" to SettingsValue.Number(0))))
        settings.failure = IllegalStateException("disk full")
        load(SettingsFileRead.Values(texts("reeprofile1_rows" to "3")))
        file.failure = IllegalStateException("cannot open")
        load(SettingsFileRead.Foreign)

        assertMessages(
            MainScreenMessage.SettingsFileForeign,
            MainScreenMessage.SettingsFileDamaged,
            MainScreenMessage.SettingsFileTooLarge,
            MainScreenMessage.SettingsFileWrongValue("reeprofile2_position"),
            MainScreenMessage.ProfileLoadFailed("disk full"),
            MainScreenMessage.ProfileLoadFailed("cannot open")
        )
        assertEquals(before, settings.values)
        assertNull(works.current)
    }

    @Test
    fun readingCanBeCancelledButTakingTheFileCannot() {
        val source = SettingsFileRead.Values(texts("reeprofile1_rows" to "3"))
        file.gate = CompletableDeferred()
        load(source)
        assertEquals(MainWorkKind.SETTINGS_LOAD, works.current?.kind)
        works.cancelPressed()
        settle()
        assertNull(works.current)
        assertTrue(settings.values.isEmpty())
        assertMessages()

        file.gate = null
        val taking = CompletableDeferred<Unit>()
        settings.gate = taking
        load(source)
        assertEquals(false, works.current?.cancelEnabled)
        works.cancelPressed()
        settings.gate = null
        taking.complete(Unit)
        settle()

        assertEquals("3", settings.locked { it.text("reeprofile1_rows") })
        assertMessages(MainScreenMessage.SettingsFileLoaded)
        assertNull(works.current)
    }

    @Test
    fun aFileChosenDuringAWorkWaitsForItsEnd() {
        val saving = CompletableDeferred<Unit>()
        settings.gate = saving
        state.fields.saveProfile(SettingsProfile.ONE)
        settle()

        save()
        assertNull(file.written)
        settings.gate = null
        saving.complete(Unit)
        scheduler.advanceTimeBy(500.milliseconds)
        settle()

        assertEquals(40 + 1, file.written?.size)
        assertMessages(MainScreenMessage.ProfileSaved, MainScreenMessage.SettingsFileSaved)
    }

    private companion object {
        val TARGET = ChosenSettings("file", saves = true)
    }

    private class FakeFile : ChosenSettingsFile {
        var content: SettingsFileRead = SettingsFileRead.Foreign
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null
        var written: Map<String, SettingsValue>? = null
        var deleted = false

        override suspend fun read(): SettingsFileRead {
            gate?.await()
            failure?.let { throw it }
            return content
        }

        override suspend fun write(values: Map<String, SettingsValue>) {
            gate?.await()
            failure?.let { throw it }
            written = values
        }

        override suspend fun delete() {
            deleted = true
        }
    }

    private class FakeSettings(private val settings: MemorySettings) : MainScreenSettings {
        override fun <T> locked(block: (SettingsStore) -> T): T = settings.locked(block)
    }

    private class FakeShell : MainScreenShell {
        override val templates = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        override val languages = listOf(templates)
        override val hasWorkFile = false
        val messages = mutableListOf<MainScreenMessage>()

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) {
            messages += message
        }
    }
}
