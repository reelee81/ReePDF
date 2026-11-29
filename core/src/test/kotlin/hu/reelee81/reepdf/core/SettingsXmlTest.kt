package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsXmlTest {
    private val existingStringKeys = setOf(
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
    private val existingBooleanKeys = setOf(
        "reeprofile1_scale", "reeprofile2_scale",
        "reeprofile1_fit", "reeprofile2_fit",
        "reeprofile1_crop", "reeprofile2_crop",
        "reeprofile1_orientation", "reeprofile2_orientation",
        "reeprofile1_draw_frame", "reeprofile2_draw_frame",
        "reeprofile1_password_out", "reeprofile2_password_out",
        "reeprofile1_scan_effect", "reeprofile2_scan_effect",
        "reeprofile1_grayscale", "reeprofile2_grayscale",
        "key_last_scan_effect", "key_last_grayscale_page",
        "key_first_run_initialized"
    )
    private val existingPositionKeys = setOf("reeprofile1_position", "reeprofile2_position")
    private val existingDpiIndexKeys = setOf("reeprofile1_sig_dpi_index", "reeprofile2_sig_dpi_index", "key_last_signature_dpi_index")
    private val existingAllowedKeys = setOf(
        "reeprofile1_rows", "reeprofile2_rows",
        "reeprofile1_columns", "reeprofile2_columns",
        "reeprofile1_scale", "reeprofile2_scale",
        "reeprofile1_fit", "reeprofile2_fit", "reeprofile1_position", "reeprofile2_position",
        "reeprofile1_crop", "reeprofile2_crop",
        "reeprofile1_margin", "reeprofile2_margin",
        "reeprofile1_orientation", "reeprofile2_orientation",
        "reeprofile1_draw_frame", "reeprofile2_draw_frame",
        "reeprofile1_sig_pos_portrait_x", "reeprofile2_sig_pos_portrait_x",
        "reeprofile1_sig_pos_portrait_y", "reeprofile2_sig_pos_portrait_y",
        "reeprofile1_sig_pos_landscape_x", "reeprofile2_sig_pos_landscape_x",
        "reeprofile1_sig_pos_landscape_y", "reeprofile2_sig_pos_landscape_y",
        "reeprofile1_password_out", "reeprofile2_password_out",
        "reeprofile1_file_name_template", "reeprofile2_file_name_template",
        "reeprofile1_sig_dpi_index", "reeprofile2_sig_dpi_index",
        "reeprofile1_scan_effect", "reeprofile2_scan_effect",
        "reeprofile1_grayscale", "reeprofile2_grayscale",
        "key_last_signature_dpi_index", "key_last_scan_effect", "key_last_grayscale_page",
        "key_last_loaded_profile",
        "key_first_run_initialized"
    )

    private val editorSettings = "ReePDF editor settings 1\npen_color=#3D5FEC\n"

    private fun import() = SettingsXml.Import(
        editorValid = { it.startsWith("ReePDF editor settings 1\n") },
        signature = { if (it.startsWith("ReePDF signature 1")) it.trimEnd() + "\n" else null }
    )

    private fun rejected(key: String, type: String, text: String): String =
        assertThrows(SettingsXml.InvalidValue::class.java) { import().entry(key, type, text) }.key

    @Test
    fun theXmlCarriesExactlyTheExistingKeys() {
        assertEquals(41, existingAllowedKeys.size)
        assertEquals(existingAllowedKeys, MainSettings.xmlKeys)
        assertEquals(existingAllowedKeys, existingStringKeys + existingBooleanKeys + existingPositionKeys + existingDpiIndexKeys)
    }

    @Test
    fun textKeysAcceptAnyStringAndOnlyAString() {
        for (key in existingStringKeys) {
            val import = import()
            import.entry(key, "string", " Label ő ű ")
            assertEquals(mapOf(key to t(" Label ő ű ")), import.result(foundMap = true).values)
            assertEquals(key, rejected(key, "int", "1"))
        }
    }

    @Test
    fun booleanKeysAcceptOnlyAStrictBooleanOfAnyCase() {
        for (key in existingBooleanKeys) {
            val import = import()
            import.entry(key, "boolean", "TRUE")
            assertEquals(mapOf(key to f(true)), import.result(foundMap = true).values)
            assertEquals(key, rejected(key, "string", "true"))
            assertEquals(key, rejected(key, "boolean", "yes"))
            assertEquals(key, rejected(key, "boolean", "1"))
        }
        val import = import()
        import.entry("reeprofile1_scale", "boolean", "False")
        assertEquals(mapOf("reeprofile1_scale" to f(false)), import.result(foundMap = true).values)
    }

    @Test
    fun positionKeysAcceptOnlyTheNinePositions() {
        for (key in existingPositionKeys) {
            for (position in 1..9) {
                val import = import()
                import.entry(key, "int", position.toString())
                assertEquals(mapOf(key to n(position)), import.result(foundMap = true).values)
            }
            for (text in listOf("0", "10", "-5", "x", "")) assertEquals(key, rejected(key, "int", text))
            assertEquals(key, rejected(key, "string", "5"))
        }
    }

    @Test
    fun dpiIndexKeysAcceptOnlyZeroAndOne() {
        for (key in existingDpiIndexKeys) {
            val import = import()
            import.entry(key, "int", "1")
            import.entry(key, "int", "0")
            assertEquals(mapOf(key to n(0)), import.result(foundMap = true).values)
            for (text in listOf("2", "-1", "x")) assertEquals(key, rejected(key, "int", text))
            assertEquals(key, rejected(key, "boolean", "0"))
        }
    }

    @Test
    fun otherKeysAndEntriesWithoutKeyOrTypeAreSkipped() {
        val import = import()
        for (key in listOf("rows", "position", "theme_mode", "backup_rows", "key_theme_restore_first", "vector_signature_3")) {
            import.entry(key, "int", "not a number")
        }
        import.entry(null, "string", "x")
        import.entry("reeprofile1_rows", null, "x")

        val imported = import.result(foundMap = true)

        assertTrue(imported.values.isEmpty())
        assertNull(imported.editor)
        assertEquals(listOf(null, null), imported.signatures)
    }

    @Test
    fun theFormerRestoreLockOfAnOlderXmlIsSkippedAndNeverExported() {
        val import = import()
        import.entry("key_restore_lock_until_reload", "boolean", "true")

        assertTrue(import.result(foundMap = true).values.isEmpty())
        val stored = linkedMapOf<String, Any>("key_restore_lock_until_reload" to true, "key_first_run_initialized" to true)
        assertEquals(
            listOf("key_first_run_initialized"),
            SettingsXml.exported(stored, null, listOf(null, null)).map { it.key }
        )
    }

    @Test
    fun aRepeatedKeyKeepsItsFirstPlaceAndTheLastValue() {
        val import = import()
        import.entry("reeprofile1_rows", "string", "2")
        import.entry("reeprofile2_rows", "string", "3")
        import.entry("reeprofile1_rows", "string", "4")

        val values = import.result(foundMap = true).values

        assertEquals(listOf("reeprofile1_rows", "reeprofile2_rows"), values.keys.toList())
        assertEquals(t("4"), values["reeprofile1_rows"])
    }

    @Test
    fun theFirstInvalidEntryInTheDocumentIsReported() {
        val import = import()
        import.entry("reeprofile1_columns", "string", "2")

        val error = assertThrows(SettingsXml.InvalidValue::class.java) {
            import.entry("reeprofile2_position", "int", "0")
            import.entry("reeprofile1_rows", "int", "1")
        }

        assertEquals("reeprofile2_position", error.key)
    }

    @Test
    fun theEditorPartAndTheSignaturesAreCheckedAndNormalized() {
        val import = import()
        import.entry("reeprofile_editor", "string", editorSettings)
        import.entry("vector_signature_2", "string", "ReePDF signature 1\nwidth 1   ")

        val imported = import.result(foundMap = true)

        assertEquals(editorSettings, imported.editor)
        assertEquals(listOf(null, "ReePDF signature 1\nwidth 1\n"), imported.signatures)
        assertTrue(imported.values.isEmpty())
        assertEquals("reeprofile_editor", rejected("reeprofile_editor", "string", "broken"))
        assertEquals("reeprofile_editor", rejected("reeprofile_editor", "int", editorSettings))
        assertEquals("vector_signature_1", rejected("vector_signature_1", "string", "broken"))
        assertEquals("vector_signature_1", rejected("vector_signature_1", "boolean", "ReePDF signature 1"))
    }

    @Test
    fun aFileWithoutTheMapIsRejected() {
        val import = import()
        import.entry("reeprofile1_rows", "string", "2")

        assertThrows(SettingsXml.MissingMap::class.java) { import.result(foundMap = false) }
        assertEquals("ReePDFPrefs", SettingsXml.MAP_NAME)
    }

    @Test
    fun theExportKeepsTheStoredOrderAndTypesOfTheXmlKeysOnly() {
        val stored = linkedMapOf<String, Any>(
            "theme_mode" to "dark",
            "reeprofile2_rows" to "4",
            "rows" to "3",
            "reeprofile1_position" to 7,
            "key_first_run_initialized" to true,
            "reeprofile_editor" to "stored editor key",
            "backup_rows" to "2",
            "key_last_loaded_profile" to "reeprofile2"
        )

        val entries = SettingsXml.exported(stored, editorSettings, listOf(null, "ReePDF signature 1\n"))

        assertEquals(
            listOf(
                Triple("reeprofile2_rows", "string", "4"),
                Triple("reeprofile1_position", "int", "7"),
                Triple("key_first_run_initialized", "boolean", "true"),
                Triple("key_last_loaded_profile", "string", "reeprofile2"),
                Triple("reeprofile_editor", "string", editorSettings),
                Triple("vector_signature_2", "string", "ReePDF signature 1\n")
            ),
            entries.map { Triple(it.key, it.type, it.text) }
        )
    }

    @Test
    fun withoutAnEditorPartNoSignatureIsExported() {
        val entries = SettingsXml.exported(mapOf("reeprofile1_rows" to "2"), null, listOf("ReePDF signature 1\n", null))

        assertEquals(listOf(Triple("reeprofile1_rows", "string", "2")), entries.map { Triple(it.key, it.type, it.text) })
    }

    @Test
    fun unusualStoredTypesKeepTheirExistingEntries() {
        val stored = linkedMapOf<String, Any>(
            "reeprofile1_rows" to 5L,
            "reeprofile1_margin" to 1.5f,
            "reeprofile2_rows" to linkedSetOf("a", "b"),
            "reeprofile2_margin" to 2.0
        )

        assertEquals(
            listOf(
                Triple("reeprofile1_rows", "long", "5"),
                Triple("reeprofile1_margin", "float", "1.5"),
                Triple("reeprofile2_rows", "string_set", "a\u0001b"),
                Triple("reeprofile2_margin", null, null)
            ),
            SettingsXml.exported(stored, null, listOf(null, null)).map { Triple(it.key, it.type, it.text) }
        )
    }

    @Test
    fun aFirstRunStoreWithAnEditorPartAndOneSignatureExportsEveryEntryAndImportsBack() {
        val store = MapStore()
        MainSettings.initialize(store, FileNameTemplates("Sheet_1_[YYYY]", "Sheet_2_[YYYY]"))
        store.values["reeprofile_editor"] = editorSettings

        val entries = SettingsXml.exported(store.values, editorSettings, listOf("ReePDF signature 1\n", null))
        val import = import()
        for (entry in entries) import.entry(entry.key, entry.type, entry.text.orEmpty())
        val imported = import.result(foundMap = true)

        assertEquals(43, entries.size)
        assertEquals(41, imported.values.size)
        assertEquals(store.writes.single().filterKeys { it in existingAllowedKeys }, imported.values)
        assertEquals(editorSettings, imported.editor)
        assertEquals(listOf("ReePDF signature 1\n", null), imported.signatures)
    }
}

private fun t(text: String): EditorTransfer.Value = EditorTransfer.Value.Text(text)
private fun n(number: Int): EditorTransfer.Value = EditorTransfer.Value.Number(number)
private fun f(flag: Boolean): EditorTransfer.Value = EditorTransfer.Value.Flag(flag)
