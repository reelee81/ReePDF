package hu.reelee81.reepdf

import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SettingsFile
import hu.reelee81.reepdf.core.SettingsFileRead
import hu.reelee81.reepdf.core.SettingsFormat
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.core.StoredSettings
import hu.reelee81.reepdf.viewer.EditorSettings
import hu.reelee81.reepdf.viewer.MainScreenMessage
import hu.reelee81.reepdf.viewer.MainScreenShell
import hu.reelee81.reepdf.viewer.SettingsProfiles
import hu.reelee81.reepdf.viewer.SettingsSignatures
import hu.reelee81.reepdf.viewer.ViewerEditSettings
import hu.reelee81.reepdf.viewer.ViewerSignature
import hu.reelee81.reepdf.viewer.ViewerSignatureFormat
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsOnDiskTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val drawn = ViewerSignature(1f, listOf(floatArrayOf(0.1f, 0.2f, 0.3f, 0.1f)))
    private val other = ViewerSignature(2f, listOf(floatArrayOf(0.5f, 0.1f)))

    private fun <T> process(name: String, block: suspend (StoredSettings, SettingsProfiles) -> T): T = runBlocking {
        val data = File(temp.root, name)
        val running = Job()
        val settings = StoredSettings(CoroutineScope(running + Dispatchers.IO), SettingsFile(File(data, "files/settings.reepdf")), FormerPhone(data).former)
        try {
            block(settings, SettingsProfiles({ settings }, Shell)).also { repeat(2) { settings.inBackground { } } }
        } finally {
            running.cancelAndJoin()
        }
    }

    private fun texts(signature: ViewerSignature?): String? = signature?.let(ViewerSignatureFormat::encode)

    @Test
    fun aPhoneUpdatedFromTheFormerVersionKeepsEverythingInOneFile() {
        val phone = FormerPhone(File(temp.root, "phone"))
        phone.sample()
        phone.signature("Signatures", 1, ViewerSignatureFormat.encode(drawn))
        phone.signature("ProfileSignatures", 2, ViewerSignatureFormat.encode(other))
        phone.file("files/Signatures/sign_Stamp.png").writeText("picture")
        val expected = phone.former.read()

        val first = process("phone") { settings, profiles ->
            settings.locked(MainSettings::theme)
            profiles.localizeTemplates()
            settings.inBackground { }
        }
        assertEquals(Unit, first)

        assertEquals(listOf("files/Signatures/sign_Stamp.png", "files/settings.reepdf"), phone.names())
        assertEquals(expected, SettingsFile(phone.file("files/settings.reepdf")).read())
        process("phone") { settings, _ ->
            assertEquals("[YYYY].[MM].[DD]_Own_ő&_()", settings.locked { it.text("file_name_template") })
            assertEquals(2, settings.locked { it.number("position") })
            assertEquals(texts(drawn), texts(SettingsSignatures(settings).read(0)))
        }
        assertEquals(expected, SettingsFile(phone.file("files/settings.reepdf")).read())
    }

    @Test
    fun aSavedProfileIsWholeAfterARestart() {
        process("phone") { settings, profiles ->
            settings.locked { it.write(EditorSettings.values(ViewerEditSettings(penColor = 5))) }
            SettingsSignatures(settings).write(1, drawn)
            profiles.save(mapOf("reeprofile2_rows" to SettingsValue.Text("4"), "reeprofile2_position" to SettingsValue.Number(7)))
        }
        process("phone") { settings, profiles ->
            settings.locked { it.write(EditorSettings.values(ViewerEditSettings(penColor = 1))) }
            SettingsSignatures(settings).write(1, other)
            SettingsSignatures(settings).write(0, other)
            profiles.loadEditor()
        }
        process("phone") { settings, profiles ->
            val second = profiles.read(SettingsProfile.TWO)
            assertEquals("4", second[MainSettings.ROWS])
            assertEquals(7, second[MainSettings.POSITION])
            assertEquals(5, settings.inBackground(EditorSettings::read).penColor)
            assertEquals(listOf(texts(other), texts(drawn)), List(2) { slot -> texts(SettingsSignatures(settings).read(slot)) })
            profiles.save(emptyMap())
            SettingsSignatures(settings).delete(1)
            profiles.save(emptyMap())
            assertNull(settings.locked { it.text(EditorSettings.profileSignature(1)) })
        }
    }

    @Test
    fun aFileSavedOnOnePhoneIsLoadedOnTheOther() {
        val bytes = process("first") { settings, profiles ->
            SettingsSignatures(settings).write(0, drawn)
            profiles.save(mapOf("reeprofile1_rows" to SettingsValue.Text("3"), "reeprofile1_file_name_template" to SettingsValue.Text("Own_ő_€")))
            SettingsFormat.encode(profiles.toFile())
        }
        process("second") { settings, profiles ->
            settings.locked { it.write(mapOf("rows" to SettingsValue.Text("9"), "theme_mode" to SettingsValue.Text("dark"))) }
            SettingsSignatures(settings).write(0, other)
            profiles.fromFile((SettingsFormat.read(bytes.inputStream()) as SettingsFileRead.Values).values)
        }
        val again = process("second") { settings, profiles ->
            assertEquals(listOf("9", "dark"), listOf("rows", "theme_mode").map { key -> settings.locked { it.text(key) } })
            val first = profiles.read(SettingsProfile.ONE)
            assertEquals("3 Own_ő_€", "${first[MainSettings.ROWS]} ${first[MainSettings.FILE_NAME_TEMPLATE]}")
            assertEquals(texts(drawn), texts(SettingsSignatures(settings).read(0)))
            SettingsFormat.encode(profiles.toFile())
        }

        assertArrayEquals(bytes, again)
    }

    @Test
    fun theFileOfAFormerVersionIsForeign() {
        val former = "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n<preferences>\n  <map name=\"ReePDFPrefs\">\n  </map>\n</preferences>"

        assertEquals(SettingsFileRead.Foreign, SettingsFormat.read(former.byteInputStream()))
        assertTrue(SettingsFormat.encode(emptyMap()).size < former.length)
    }

    private object Shell : MainScreenShell {
        override val templates = FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]")
        override val languages = listOf(templates)
        override val hasWorkFile = false

        override fun clearFocus(fields: List<MainField>) = Unit

        override fun chooseFile() = Unit

        override fun tell(message: MainScreenMessage) = Unit
    }
}
