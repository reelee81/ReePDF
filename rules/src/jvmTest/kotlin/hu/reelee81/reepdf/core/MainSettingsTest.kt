package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainSettingsTest {
    private data class Row(
        val current: String,
        val first: String,
        val second: String,
        val firstDefault: SettingsValue,
        val secondDefault: SettingsValue
    )

    private val templates = FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]")

    private val existingTable = listOf(
        Row("rows", "reeprofile1_rows", "reeprofile2_rows", t("1"), t("2")),
        Row("columns", "reeprofile1_columns", "reeprofile2_columns", t("1"), t("2")),
        Row("scale", "reeprofile1_scale", "reeprofile2_scale", f(false), f(true)),
        Row("fit", "reeprofile1_fit", "reeprofile2_fit", f(false), f(false)),
        Row("position", "reeprofile1_position", "reeprofile2_position", n(5), n(5)),
        Row("crop", "reeprofile1_crop", "reeprofile2_crop", f(false), f(false)),
        Row("margin", "reeprofile1_margin", "reeprofile2_margin", t("0"), t("2")),
        Row("orientation", "reeprofile1_orientation", "reeprofile2_orientation", f(true), f(true)),
        Row("draw_frame", "reeprofile1_draw_frame", "reeprofile2_draw_frame", f(false), f(false)),
        Row("sig_pos_portrait_x", "reeprofile1_sig_pos_portrait_x", "reeprofile2_sig_pos_portrait_x", t("155"), t("155")),
        Row("sig_pos_portrait_y", "reeprofile1_sig_pos_portrait_y", "reeprofile2_sig_pos_portrait_y", t("245"), t("245")),
        Row("sig_pos_landscape_x", "reeprofile1_sig_pos_landscape_x", "reeprofile2_sig_pos_landscape_x", t("235"), t("235")),
        Row("sig_pos_landscape_y", "reeprofile1_sig_pos_landscape_y", "reeprofile2_sig_pos_landscape_y", t("165"), t("165")),
        Row("password_out", "reeprofile1_password_out", "reeprofile2_password_out", f(false), f(false)),
        Row(
            "file_name_template", "reeprofile1_file_name_template", "reeprofile2_file_name_template",
            t("Sheet_1_[YYYY]"), t("Sheet_2_[YYYY]")
        ),
        Row("key_last_signature_dpi_index", "reeprofile1_sig_dpi_index", "reeprofile2_sig_dpi_index", n(0), n(0)),
        Row("key_last_scan_effect", "reeprofile1_scan_effect", "reeprofile2_scan_effect", f(false), f(false)),
        Row("key_last_grayscale_page", "reeprofile1_grayscale", "reeprofile2_grayscale", f(false), f(false))
    )

    @Test
    fun everySettingKeepsItsExistingKeysKindsAndDefaults() {
        val table = MainSettings.ALL.map {
            Row(
                it.current,
                SettingsProfile.ONE.key(it),
                SettingsProfile.TWO.key(it),
                it.encodedDefault(SettingsProfile.ONE),
                it.encodedDefault(SettingsProfile.TWO)
            )
        }

        assertEquals(existingTable, table)
    }

    @Test
    fun theProfilesKeepTheirIdsAndTheGeneralKeysTheirNames() {
        assertEquals(listOf("reeprofile1", "reeprofile2"), SettingsProfile.entries.map { it.id })
        assertEquals(SettingsProfile.TWO, SettingsProfile.of("reeprofile2"))
        assertEquals(null, SettingsProfile.of("reeprofile3"))
        assertEquals(listOf("theme_mode", "key_last_loaded_profile"), listOf(MainSettings.THEME_MODE, MainSettings.LAST_LOADED_PROFILE))
    }

    @Test
    fun theStoredThemesKeepTheirNamesAndAnythingElseFollowsTheSystem() {
        assertEquals(listOf("light", "dark", "system"), MainTheme.entries.map { it.stored })
        for (theme in MainTheme.entries) {
            val store = MapStore("theme_mode" to "dark")
            store.write(MainSettings.themeValue(theme))
            assertEquals(mapOf("theme_mode" to theme.stored), store.values)
            assertEquals(theme, MainSettings.theme(store))
        }
        assertEquals(MainTheme.SYSTEM, MainSettings.theme(MapStore()))
        assertEquals(MainTheme.SYSTEM, MainSettings.theme(MapStore("theme_mode" to "Dark")))
    }

    @Test
    fun aProfileSaveTakesEveryValueUnderTheExistingProfileKeys() {
        val expected = mapOf(
            "reeprofile2_rows" to t("3"),
            "reeprofile2_columns" to t("2"),
            "reeprofile2_scale" to f(true),
            "reeprofile2_fit" to f(true),
            "reeprofile2_position" to n(7),
            "reeprofile2_crop" to f(true),
            "reeprofile2_margin" to t("5"),
            "reeprofile2_orientation" to f(false),
            "reeprofile2_draw_frame" to f(true),
            "reeprofile2_sig_pos_portrait_x" to t("100"),
            "reeprofile2_sig_pos_portrait_y" to t("120"),
            "reeprofile2_sig_pos_landscape_x" to t("200"),
            "reeprofile2_sig_pos_landscape_y" to t("150"),
            "reeprofile2_password_out" to f(true),
            "reeprofile2_file_name_template" to t("Label_ő_ű"),
            "reeprofile2_sig_dpi_index" to n(1),
            "reeprofile2_scan_effect" to f(true),
            "reeprofile2_grayscale" to f(true)
        )

        assertEquals(expected, MainSettings.profileValues(SettingsProfile.TWO, changedValues()))
    }

    @Test
    fun aMainScreenSaveWritesTheCurrentKeysOfTheGivenValuesOnly() {
        val values = MainValues().apply {
            this[MainSettings.ROWS] = "4"
            this[MainSettings.SIGNATURE_LANDSCAPE_X] = "100"
            this[MainSettings.SIGNATURE_LANDSCAPE_Y] = "120"
            this[MainSettings.POSITION] = 3
            this[MainSettings.PASSWORD_OUT] = true
        }

        assertEquals(
            mapOf(
                "rows" to t("4"),
                "sig_pos_landscape_x" to t("100"),
                "sig_pos_landscape_y" to t("120"),
                "position" to n(3),
                "password_out" to f(true)
            ),
            MainSettings.currentValues(values)
        )
    }

    @Test
    fun aProfileLoadFallsBackToTheExistingDefaultsOfThatProfile() {
        val first = MainSettings.readProfile(MapStore(), SettingsProfile.ONE, templates)
        val second = MainSettings.readProfile(MapStore(), SettingsProfile.TWO, templates)

        assertEquals(existingTable.associate { it.first to it.firstDefault }, MainSettings.profileValues(SettingsProfile.ONE, first))
        assertEquals(existingTable.associate { it.second to it.secondDefault }, MainSettings.profileValues(SettingsProfile.TWO, second))
    }

    @Test
    fun aProfileLoadReadsTheStoredValuesOfThatProfileOnly() {
        val store = MapStore(
            "reeprofile1_rows" to "6",
            "reeprofile1_scale" to true,
            "reeprofile1_position" to 9,
            "reeprofile1_file_name_template" to "Own",
            "reeprofile2_rows" to "8",
            "rows" to "9"
        )

        val loaded = MainSettings.readProfile(store, SettingsProfile.ONE, templates)

        assertEquals("6", loaded[MainSettings.ROWS])
        assertEquals(true, loaded[MainSettings.SCALE])
        assertEquals(9, loaded[MainSettings.POSITION])
        assertEquals("Own", loaded[MainSettings.FILE_NAME_TEMPLATE])
        assertEquals("1", loaded[MainSettings.COLUMNS])
        assertEquals(0, loaded[MainSettings.SIGNATURE_DPI])
    }

    @Test
    fun theMainScreenReadsTheCurrentKeysWithProfileOnesDefaults() {
        val empty = MainSettings.readCurrent(MapStore(), templates)
        val stored = MainSettings.readCurrent(
            MapStore("rows" to "3", "orientation" to false, "key_last_signature_dpi_index" to 1, "reeprofile1_rows" to "5"),
            templates
        )

        assertEquals(existingTable.associate { it.current to it.firstDefault }, MainSettings.currentValues(empty))
        assertEquals("3", stored[MainSettings.ROWS])
        assertEquals(false, stored[MainSettings.PORTRAIT])
        assertEquals(1, stored[MainSettings.SIGNATURE_DPI])
        assertEquals("1", stored[MainSettings.COLUMNS])
    }

    @Test
    fun aStoredNumberOutOfItsRangeIsReadAsItsDefault() {
        val store = MapStore("position" to 10, "key_last_signature_dpi_index" to 2, "reeprofile2_position" to 0, "reeprofile2_sig_dpi_index" to -1)

        val current = MainSettings.readCurrent(store, templates)
        val second = MainSettings.readProfile(store, SettingsProfile.TWO, templates)

        assertEquals(listOf(5, 0), listOf(current[MainSettings.POSITION], current[MainSettings.SIGNATURE_DPI]))
        assertEquals(listOf(5, 0), listOf(second[MainSettings.POSITION], second[MainSettings.SIGNATURE_DPI]))
    }

    @Test
    fun afterAProfileLoadTheExistingCurrentKeysAreWritten() {
        assertEquals(
            mapOf(
                "file_name_template" to t("Label_ő_ű"),
                "sig_pos_portrait_x" to t("100"),
                "sig_pos_portrait_y" to t("120"),
                "sig_pos_landscape_x" to t("200"),
                "sig_pos_landscape_y" to t("150"),
                "key_last_signature_dpi_index" to n(1),
                "key_last_scan_effect" to f(true),
                "key_last_grayscale_page" to f(true),
                "key_last_loaded_profile" to t("reeprofile2")
            ),
            MainSettings.afterProfileLoad(SettingsProfile.TWO, changedValues())
        )
    }

    @Test
    fun theSignaturePositionKeysFollowTheOrientation() {
        val (portraitX, portraitY) = MainSettings.signaturePosition(landscape = false)
        val (landscapeX, landscapeY) = MainSettings.signaturePosition(landscape = true)

        assertEquals(listOf("sig_pos_portrait_x", "sig_pos_portrait_y"), listOf(portraitX.current, portraitY.current))
        assertEquals(listOf("sig_pos_landscape_x", "sig_pos_landscape_y"), listOf(landscapeX.current, landscapeY.current))
        assertEquals(listOf("155", "245"), listOf(portraitX, portraitY).map { it.default(SettingsProfile.ONE, templates) })
        assertEquals(listOf("235", "165"), listOf(landscapeX, landscapeY).map { it.default(SettingsProfile.ONE, templates) })
    }

    @Test
    fun defaultFileNameTemplatesOfAnyLanguageBecomeTheCurrentLanguages() {
        val english = FileNameTemplates("Profile_1_[YYYY]", "Profile_2_[YYYY]")
        val store = MapStore(
            "file_name_template" to "Profile_2_[YYYY]",
            "reeprofile1_file_name_template" to "Profile_1_[YYYY]",
            "reeprofile2_file_name_template" to "Sheet_2_[YYYY]"
        )

        val changes = MainSettings.localizedTemplates(store, listOf(english, templates), templates)

        assertEquals(
            mapOf("file_name_template" to t("Sheet_2_[YYYY]"), "reeprofile1_file_name_template" to t("Sheet_1_[YYYY]")),
            changes
        )
    }

    @Test
    fun ownOrMissingFileNameTemplatesStayAsTheyAre() {
        val english = FileNameTemplates("Profile_1_[YYYY]", "Profile_2_[YYYY]")
        val store = MapStore("reeprofile1_file_name_template" to "Profile_1_[YYYY]_own", "rows" to "Profile_1_[YYYY]")

        assertTrue(MainSettings.localizedTemplates(store, listOf(english, templates), templates).isEmpty())
    }

    @Test
    fun oneCurrentSettingIsReadWithItsDefaultAndWrittenUnderItsKey() {
        val store = MapStore("key_last_scan_effect" to true)

        assertEquals(0, MainSettings.readCurrent(store, MainSettings.SIGNATURE_DPI, templates))
        assertEquals(true, MainSettings.readCurrent(store, MainSettings.SCAN_EFFECT, templates))
        assertEquals("Sheet_1_[YYYY]", MainSettings.readCurrent(store, MainSettings.FILE_NAME_TEMPLATE, templates))
        assertEquals(mapOf("key_last_signature_dpi_index" to n(1)), MainSettings.currentValue(MainSettings.SIGNATURE_DPI, 1))
        assertEquals(mapOf("sig_pos_landscape_y" to t("120")), MainSettings.currentValue(MainSettings.SIGNATURE_LANDSCAPE_Y, "120"))
    }

    @Test
    fun theSignatureDialogValuesAreTakenFromTheStoredOnes() {
        val stored = MainSettings.readCurrent(
            MapStore("key_last_signature_dpi_index" to 1, "key_last_grayscale_page" to true, "rows" to "9"),
            templates
        )
        val values = MainValues().apply { this[MainSettings.ROWS] = "3" }

        values.take(stored, MainSettings.SIGNATURE_DIALOG)

        assertEquals(
            mapOf(
                "rows" to t("3"),
                "key_last_signature_dpi_index" to n(1),
                "key_last_scan_effect" to f(false),
                "key_last_grayscale_page" to f(true)
            ),
            MainSettings.currentValues(values)
        )
    }

    @Test
    fun aSingleTemplateIsLocalizedLikeTheStoredOnes() {
        val languages = listOf(FileNameTemplates("Profile_1_[YYYY]", "Profile_2_[YYYY]"), templates)

        assertEquals("Sheet_2_[YYYY]", MainSettings.localizedTemplate("Profile_2_[YYYY]", languages, templates))
        assertEquals("Sheet_1_[YYYY]", MainSettings.localizedTemplate("Sheet_1_[YYYY]", languages, templates))
        assertEquals("Own_[YYYY]", MainSettings.localizedTemplate("Own_[YYYY]", languages, templates))
    }

    private fun changedValues() = MainValues().apply {
        this[MainSettings.ROWS] = "3"
        this[MainSettings.COLUMNS] = "2"
        this[MainSettings.SCALE] = true
        this[MainSettings.FIT] = true
        this[MainSettings.POSITION] = 7
        this[MainSettings.CROP] = true
        this[MainSettings.MARGIN] = "5"
        this[MainSettings.PORTRAIT] = false
        this[MainSettings.DRAW_FRAME] = true
        this[MainSettings.SIGNATURE_PORTRAIT_X] = "100"
        this[MainSettings.SIGNATURE_PORTRAIT_Y] = "120"
        this[MainSettings.SIGNATURE_LANDSCAPE_X] = "200"
        this[MainSettings.SIGNATURE_LANDSCAPE_Y] = "150"
        this[MainSettings.PASSWORD_OUT] = true
        this[MainSettings.FILE_NAME_TEMPLATE] = "Label_ő_ű"
        this[MainSettings.SIGNATURE_DPI] = 1
        this[MainSettings.SCAN_EFFECT] = true
        this[MainSettings.GRAYSCALE] = true
    }

    private fun <T : Any> MainSetting<T>.encodedDefault(profile: SettingsProfile): SettingsValue =
        encode(default(profile, templates))
}

internal class MapStore(vararg initial: Pair<String, Any>) : SettingsStore {
    val values = LinkedHashMap<String, Any>().apply { putAll(initial) }
    val writes = mutableListOf<Map<String, SettingsValue>>()

    override fun text(key: String): String? = values[key] as String?
    override fun number(key: String): Int? = values[key] as Int?
    override fun flag(key: String): Boolean? = values[key] as Boolean?

    override fun write(values: Map<String, SettingsValue>) {
        writes += values
        for ((key, value) in values) {
            this.values[key] = when (value) {
                is SettingsValue.Text -> value.text
                is SettingsValue.Number -> value.number
                is SettingsValue.Flag -> value.flag
            }
        }
    }
}

private fun t(text: String): SettingsValue = SettingsValue.Text(text)
private fun n(number: Int): SettingsValue = SettingsValue.Number(number)
private fun f(flag: Boolean): SettingsValue = SettingsValue.Flag(flag)
