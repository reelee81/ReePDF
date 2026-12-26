package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.viewer.MainScreenMessage
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExternalSettingsFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file = FakeFile("ReePDF_settings.reepdf")
    private val bench by lazy { Bench(temp.root, mapOf("settings" to file)) }

    @After
    fun tearDown() = bench.close()

    @Test
    fun theSettingsGoIntoTheChosenFileAndComeBackFromIt() {
        file.written.write("a longer file that was there before".toByteArray())
        saveProfile(rows = "3")
        save()
        file.content = file.written.toByteArray()
        saveProfile(rows = "4")
        assertEquals("4", bench.screen.fields.rows)

        load()

        assertEquals("3", bench.screen.fields.rows)
        assertEquals(
            listOf(
                MainScreenMessage.ProfileSaved, MainScreenMessage.SettingsFileSaved, MainScreenMessage.ProfileSaved, MainScreenMessage.SettingsFileLoaded
            ),
            bench.told
        )
    }

    @Test
    fun aFileThatCannotBeReadOrWrittenIsReportedWithItsReason() {
        load()
        file.opening = { throw IOException("no connection") }
        load()
        file.emptying = { null }
        save()
        file.emptying = { throw IOException("read only") }
        save()
        file.opening = { "notes".byteInputStream() }
        load()

        assertEquals(
            listOf(
                MainScreenMessage.ProfileLoadFailed("INPUT_MISSING"),
                MainScreenMessage.ProfileLoadFailed("no connection"),
                MainScreenMessage.ProfileSaveFailed("OUTPUT_MISSING"),
                MainScreenMessage.ProfileSaveFailed("read only"),
                MainScreenMessage.SettingsFileForeign
            ),
            bench.told
        )
    }

    @Test
    fun aDeletedTargetMayAlreadyBeGone() {
        val gone = object : ExternalFile by file {
            override fun delete() = throw IOException("already gone")
        }

        runBlocking {
            ExternalSettingsFile(gone, bench.platform).delete()
            ExternalSettingsFile(file, bench.platform).write(mapOf("landscape" to SettingsValue.Flag(true)))
            ExternalSettingsFile(file, bench.platform).delete()
        }

        assertTrue(file.isDeleted)
        assertTrue(file.written.size() > 0)
    }

    private fun saveProfile(rows: String) {
        bench.onMain {
            bench.screen.fields.restore(rows, "1", "0", landscape = false, frame = false, ScaleMode.OFF)
            bench.screen.fields.saveProfile(SettingsProfile.ONE)
        }
        bench.free()
    }

    private fun save() {
        bench.onMain { bench.operations.settingsTargetChosen("settings") }
        bench.free()
    }

    private fun load() {
        bench.onMain { bench.operations.settingsFileChosen("settings") }
        bench.free()
    }
}
