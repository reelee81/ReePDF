package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.InvalidSettingsValue
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsProfilesTest {
    private val shell = FakeShell()
    private val settings = MemorySettings()
    private val profiles = SettingsProfiles({ settings }, shell)
    private val editor = ViewerEditSettings(penColor = 5)
    private val editorText = ViewerEditSettingsFormat.encode(editor)
    private val signature = "ReePDF signature 1\nwidth 1\n0.1 0.2 0.3 0.1\n"

    @Test
    fun aProfileIsSavedWithTheEditorAndItsSignaturesInOneStep() = runBlocking {
        settings.values = EditorSettings.values(editor) + texts("vector_signature_2" to signature, "reeprofile_vector_signature_1" to signature)

        profiles.save(texts("reeprofile2_rows" to "4"))

        assertEquals(
            listOf(
                texts("reeprofile2_rows" to "4", "reeprofile_editor" to editorText, "reeprofile_vector_signature_2" to signature) +
                    ("reeprofile_vector_signature_1" to null)
            ),
            settings.commits
        )
    }

    @Test
    fun theEditorPartIsLoadedInOneStep() = runBlocking {
        settings.values = texts("reeprofile_editor" to editorText, "reeprofile_vector_signature_1" to signature)

        profiles.loadEditor()

        assertEquals(listOf(texts("viewer_edit" to editorText, "vector_signature_1" to signature)), settings.commits)
    }

    @Test
    fun aProfileIsReadWithItsDefaultNamesInTheLanguageOfTheScreen() = runBlocking {
        settings.values = texts(
            "file_name_template" to "Own", "reeprofile1_file_name_template" to OTHER.first, "reeprofile2_file_name_template" to OTHER.second,
            "reeprofile2_rows" to "4"
        )

        val second = profiles.read(SettingsProfile.TWO)

        assertEquals("4", second[MainSettings.ROWS])
        assertEquals(SHOWN.second, second[MainSettings.FILE_NAME_TEMPLATE])
        assertEquals(
            texts("file_name_template" to "Own", "reeprofile1_file_name_template" to SHOWN.first, "reeprofile2_file_name_template" to SHOWN.second),
            settings.values.filterKeys { "template" in it }
        )
    }

    @Test
    fun aProfileNeverSavedIsReadWithItsDefaults() = runBlocking {
        val second = profiles.read(SettingsProfile.TWO)

        assertEquals("2", second[MainSettings.ROWS])
        assertEquals(SHOWN.second, second[MainSettings.FILE_NAME_TEMPLATE])
        assertTrue(settings.values.isEmpty())
    }

    @Test
    fun aFileTakesTheProfilesOfOnePhoneToTheOther() = runBlocking {
        settings.values = texts(
            "rows" to "7", "theme_mode" to "dark", "reeprofile1_rows" to "3", "reeprofile_editor" to editorText,
            "reeprofile_vector_signature_1" to signature, "key_last_loaded_profile" to "reeprofile2"
        )
        val file = profiles.toFile()
        val other = MemorySettings(
            texts("rows" to "9", "theme_mode" to "light", "reeprofile1_rows" to "5", "reeprofile2_rows" to "6", "vector_signature_2" to signature)
        )
        shell.templates = OTHER

        SettingsProfiles({ other }, shell).fromFile(file)

        assertEquals(43 - 1, file.size)
        assertEquals(1, other.commits.size)
        assertEquals("9", other.locked { it.text("rows") })
        assertEquals("light", other.locked { it.text("theme_mode") })
        assertEquals("3", other.locked { it.text("reeprofile1_rows") })
        assertEquals("2", other.locked { it.text("reeprofile2_rows") })
        assertEquals("reeprofile2", other.locked { it.text("key_last_loaded_profile") })
        assertEquals(editor, other.locked(EditorSettings::read))
        assertEquals(listOf(signature, signature), List(2) { slot -> other.locked { it.text(EditorSettings.signature(slot)) } })
        assertNull(other.locked { it.text("reeprofile_vector_signature_2") })
        assertEquals(file, SettingsProfiles({ other }, shell).toFile())
    }

    @Test
    fun aFileWithOneWrongValueChangesNothing() = runBlocking {
        settings.values = texts("reeprofile1_rows" to "3")
        val main = runCatching { profiles.fromFile(texts("reeprofile1_rows" to "4") + ("reeprofile2_position" to SettingsValue.Number(0))) }
        val part = runCatching { profiles.fromFile(texts("reeprofile1_rows" to "4", "reeprofile_editor" to "broken")) }

        assertEquals(listOf("reeprofile2_position", "reeprofile_editor"), listOf(main, part).map { (it.exceptionOrNull() as InvalidSettingsValue).key })
        assertEquals(texts("reeprofile1_rows" to "3"), settings.values)
    }

    @Test
    fun theSignaturesOfTheEditorAreKeptInTheSettings() = runBlocking {
        val store = SettingsSignatures(settings)
        val drawn = checkNotNull(ViewerSignatureFormat.decode(signature))

        assertNull(store.read(0))
        store.write(1, drawn)
        assertEquals(texts("vector_signature_2" to signature), settings.values)
        assertEquals(signature, store.read(1)?.let(ViewerSignatureFormat::encode))
        settings.values += texts("vector_signature_1" to "broken")
        assertNull(store.read(0))
        store.delete(1)
        assertEquals(texts("vector_signature_1" to "broken"), settings.values)
        settings.failure = IllegalStateException("disk full")
        assertEquals("disk full", runCatching { store.write(0, drawn) }.exceptionOrNull()?.message)
    }

    private class FakeShell : MainScreenShell {
        override var templates = SHOWN
        override val languages = listOf(SHOWN, OTHER)
        override val hasWorkFile = false

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit
    }

    private companion object {
        val SHOWN = FileNameTemplates("First_[YYYY]", "Second_[YYYY]")
        val OTHER = FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]")
    }
}
