package hu.reelee81.reepdf.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MainSettingsFileTest {
    private val textKeys = setOf(
        "reeprofile1_rows", "reeprofile2_rows",
        "reeprofile1_columns", "reeprofile2_columns",
        "reeprofile1_margin", "reeprofile2_margin",
        "reeprofile1_sig_pos_portrait_x", "reeprofile2_sig_pos_portrait_x",
        "reeprofile1_sig_pos_portrait_y", "reeprofile2_sig_pos_portrait_y",
        "reeprofile1_sig_pos_landscape_x", "reeprofile2_sig_pos_landscape_x",
        "reeprofile1_sig_pos_landscape_y", "reeprofile2_sig_pos_landscape_y",
        "reeprofile1_file_name_template", "reeprofile2_file_name_template",
        "key_last_loaded_profile"
    )
    private val flagKeys = setOf(
        "reeprofile1_scale", "reeprofile2_scale",
        "reeprofile1_fit", "reeprofile2_fit",
        "reeprofile1_crop", "reeprofile2_crop",
        "reeprofile1_orientation", "reeprofile2_orientation",
        "reeprofile1_draw_frame", "reeprofile2_draw_frame",
        "reeprofile1_password_out", "reeprofile2_password_out",
        "reeprofile1_scan_effect", "reeprofile2_scan_effect",
        "reeprofile1_grayscale", "reeprofile2_grayscale",
        "key_last_scan_effect", "key_last_grayscale_page"
    )
    private val positionKeys = setOf("reeprofile1_position", "reeprofile2_position")
    private val dpiKeys = setOf("reeprofile1_sig_dpi_index", "reeprofile2_sig_dpi_index", "key_last_signature_dpi_index")
    private val currentKeys = MainSettings.ALL.map { it.current }.toSet()
    private val templates = FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]")

    private fun assertTaken(key: String, value: SettingsValue) = assertEquals(mapOf(key to value), MainSettings.fromFile(mapOf(key to value)))

    private fun assertRefused(key: String, value: SettingsValue) {
        val error = assertThrows("$key $value", InvalidSettingsValue::class.java) { MainSettings.fromFile(mapOf(key to value)) }
        assertEquals(key, error.key)
    }

    @Test
    fun aFileHoldsExactlyTheProfilesAndTheSignatureChoices() {
        val keys = textKeys + flagKeys + positionKeys + dpiKeys

        assertEquals(40, keys.size)
        assertEquals(keys, MainSettings.toFile(MapStore(), templates).keys)
    }

    @Test
    fun anEmptyStoreGivesAFileFullOfDefaults() {
        val file = MainSettings.toFile(MapStore(), templates)

        assertEquals(t("1"), file["reeprofile1_rows"])
        assertEquals(t("2"), file["reeprofile2_rows"])
        assertEquals(t("2"), file["reeprofile2_margin"])
        assertEquals(f(false), file["reeprofile1_scale"])
        assertEquals(f(true), file["reeprofile2_scale"])
        assertEquals(f(true), file["reeprofile2_orientation"])
        assertEquals(n(5), file["reeprofile2_position"])
        assertEquals(t("235"), file["reeprofile1_sig_pos_landscape_x"])
        assertEquals(t("Sheet_1_[YYYY]"), file["reeprofile1_file_name_template"])
        assertEquals(t("Sheet_2_[YYYY]"), file["reeprofile2_file_name_template"])
        assertEquals(n(0), file["key_last_signature_dpi_index"])
        assertEquals(t("reeprofile1"), file["key_last_loaded_profile"])
    }

    @Test
    fun aFileCarriesTheStoredValuesAndNothingOfTheMainScreen() {
        val store = MapStore(
            "rows" to "3", "theme_mode" to "dark", "reeprofile2_rows" to "4", "reeprofile1_position" to 7,
            "reeprofile1_file_name_template" to "Own_ő", "key_last_signature_dpi_index" to 1, "key_last_loaded_profile" to "reeprofile2"
        )

        val file = MainSettings.toFile(store, templates)

        assertEquals(t("4"), file["reeprofile2_rows"])
        assertEquals(n(7), file["reeprofile1_position"])
        assertEquals(t("Own_ő"), file["reeprofile1_file_name_template"])
        assertEquals(n(1), file["key_last_signature_dpi_index"])
        assertEquals(t("reeprofile2"), file["key_last_loaded_profile"])
        assertTrue("rows" !in file && "theme_mode" !in file)
    }

    @Test
    fun textKeysTakeAnyTextAndOnlyText() {
        for (key in textKeys) {
            assertTaken(key, t(" Label ő ű "))
            assertTaken(key, t(""))
            assertRefused(key, n(1))
            assertRefused(key, f(true))
        }
    }

    @Test
    fun flagKeysTakeOnlyAFlag() {
        for (key in flagKeys) {
            assertTaken(key, f(true))
            assertTaken(key, f(false))
            assertRefused(key, t("true"))
            assertRefused(key, n(1))
        }
    }

    @Test
    fun positionKeysTakeOnlyTheNinePositions() {
        for (key in positionKeys) {
            for (position in 1..9) assertTaken(key, n(position))
            for (position in listOf(0, 10, -5, Int.MAX_VALUE)) assertRefused(key, n(position))
            assertRefused(key, t("5"))
        }
    }

    @Test
    fun dpiKeysTakeOnlyZeroAndOne() {
        for (key in dpiKeys) {
            for (index in 0..1) assertTaken(key, n(index))
            for (index in listOf(2, -1)) assertRefused(key, n(index))
            assertRefused(key, f(false))
        }
    }

    @Test
    fun otherKeysAreSkippedWhateverTheyHold() {
        val others = listOf("rows", "position", "theme_mode", "backup_rows", "key_theme_restore_first", "key_first_run_initialized", "viewer_edit", "new")

        assertTrue(MainSettings.fromFile(others.associateWith { n(1000) }).isEmpty())
    }

    @Test
    fun oneWrongValueRefusesTheWholeFile() {
        val values = mapOf("reeprofile1_columns" to t("2"), "reeprofile2_position" to n(0), "reeprofile1_rows" to t("3"))

        assertEquals("reeprofile2_position", assertThrows(InvalidSettingsValue::class.java) { MainSettings.fromFile(values) }.key)
    }

    @Test
    fun theFormerStoreGivesOnlyItsKnownKeysWithTheRightKind() {
        val known = mapOf(
            "rows" to t("3"), "position" to n(2), "scale" to f(true), "theme_mode" to t("dark"),
            "key_last_loaded_profile" to t("reeprofile2"), "reeprofile2_position" to n(9), "key_last_scan_effect" to f(true)
        )
        val unknown = mapOf(
            "key_first_run_initialized" to f(true), "key_last_inner_pdf_reader" to f(true), "backup_rows" to t("2"),
            "columns" to n(2), "fit" to t("true"), "reeprofile1_position" to n(10), "margin" to f(false)
        )

        assertEquals(known, MainSettings.known(known + unknown))
        assertEquals(currentKeys + textKeys + flagKeys + positionKeys + dpiKeys + "theme_mode", everyKnownKey())
    }

    private fun everyKnownKey(): Set<String> {
        val candidates = currentKeys + textKeys + flagKeys + positionKeys + dpiKeys +
            listOf("theme_mode", "key_first_run_initialized", "reeprofile_editor", "viewer_edit", "vector_signature_1", "undo_panel_top")
        return candidates.filter { key -> listOf(t("1"), n(1), f(true)).any { MainSettings.known(mapOf(key to it)).isNotEmpty() } }.toSet()
    }

    @Test
    fun whateverTheStoreHoldsItsFileCanBeLoadedBack() {
        val random = Random(7)
        val keys = (currentKeys + textKeys + flagKeys + positionKeys + dpiKeys + "theme_mode" + "new").toList()
        repeat(500) {
            val stored = RawStore(
                keys.filter { random.nextBoolean() }.associateWith {
                    when (random.nextInt(3)) {
                        0 -> t(listOf("", "0", "12", "Own_[YYYY]", "reeprofile2", "é").random(random))
                        1 -> n(random.nextInt(-2, 12))
                        else -> f(random.nextBoolean())
                    }
                }
            )
            val file = MainSettings.toFile(stored, templates)

            assertEquals(file, MainSettings.fromFile(file))
            assertEquals(file, MainSettings.toFile(RawStore(file), templates))
        }
    }

    private class RawStore(private val values: Map<String, SettingsValue>) : SettingsReader {
        override fun text(key: String): String? = (values[key] as? SettingsValue.Text)?.text
        override fun number(key: String): Int? = (values[key] as? SettingsValue.Number)?.number
        override fun flag(key: String): Boolean? = (values[key] as? SettingsValue.Flag)?.flag
    }
}

private fun t(text: String): SettingsValue = SettingsValue.Text(text)
private fun n(number: Int): SettingsValue = SettingsValue.Number(number)
private fun f(flag: Boolean): SettingsValue = SettingsValue.Flag(flag)
