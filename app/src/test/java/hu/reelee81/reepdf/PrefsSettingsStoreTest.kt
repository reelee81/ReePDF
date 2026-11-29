package hu.reelee81.reepdf

import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SettingsProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PrefsSettingsStoreTest {
    private val prefs = MemoryPreferences()
    private val store = PrefsSettingsStore(prefs)
    private val templates = FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]")

    @Test
    fun missingKeysReadAsMissing() {
        assertNull(store.text("rows"))
        assertNull(store.number("position"))
        assertNull(store.flag("scale"))
    }

    @Test
    fun storedZeroAndFalseAreReadAsStoredValues() {
        prefs.values["rows"] = ""
        prefs.values["position"] = 0
        prefs.values["scale"] = false

        assertEquals("", store.text("rows"))
        assertEquals(0, store.number("position"))
        assertEquals(false, store.flag("scale"))
    }

    @Test
    fun aWriteStoresEveryValueWithItsOwnType() {
        store.write(
            mapOf(
                "reeprofile1_rows" to EditorTransfer.Value.Text("3"),
                "reeprofile1_position" to EditorTransfer.Value.Number(7),
                "reeprofile1_scale" to EditorTransfer.Value.Flag(true)
            )
        )

        assertEquals(mapOf<String, Any?>("reeprofile1_rows" to "3", "reeprofile1_position" to 7, "reeprofile1_scale" to true), prefs.values)
    }

    @Test
    fun theFirstRunStoresTheTableWithTheTypesTheOldCodeUsed() {
        MainSettings.initialize(store, templates)

        assertEquals(57, prefs.values.size)
        assertFalse("key_restore_lock_until_reload" in prefs.values)
        assertEquals("1", prefs.values["rows"])
        assertEquals("2", prefs.values["reeprofile2_margin"])
        assertEquals(5, prefs.values["reeprofile2_position"])
        assertEquals(0, prefs.values["key_last_signature_dpi_index"])
        assertEquals(true, prefs.values["reeprofile2_scale"])
        assertEquals("system", prefs.values["theme_mode"])
        assertEquals(true, prefs.values["key_first_run_initialized"])
        assertEquals("Sheet_2_[YYYY]", prefs.values["reeprofile2_file_name_template"])
    }

    @Test
    fun aProfileReadsBackWhatTheFirstRunStored() {
        MainSettings.initialize(store, templates)

        val second = MainSettings.readProfile(store, SettingsProfile.TWO, templates)

        assertEquals("2", second[MainSettings.ROWS])
        assertEquals(true, second[MainSettings.SCALE])
        assertEquals(5, second[MainSettings.POSITION])
        assertEquals("Sheet_2_[YYYY]", second[MainSettings.FILE_NAME_TEMPLATE])
    }
}
