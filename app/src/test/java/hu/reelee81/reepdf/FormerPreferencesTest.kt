package hu.reelee81.reepdf

import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.viewer.EditorSettings
import hu.reelee81.reepdf.viewer.ViewerEditPalettes
import hu.reelee81.reepdf.viewer.ViewerEditSettings
import hu.reelee81.reepdf.viewer.ViewerEditSettingsFormat
import hu.reelee81.reepdf.viewer.ViewerEditTool
import hu.reelee81.reepdf.viewer.ViewerFormSymbol
import hu.reelee81.reepdf.viewer.ViewerSignature
import hu.reelee81.reepdf.viewer.ViewerUnderlineStyle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FormerPreferencesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val phone by lazy { FormerPhone(temp.root) }

    private fun taken(): Map<String, SettingsValue> = checkNotNull(phone.former.read())

    private fun editorOf(vararg stored: Pair<String, Any>): String {
        phone.preferences("viewer_edit", mapOf(*stored))
        return (taken().getValue("viewer_edit") as SettingsValue.Text).text
    }

    @Test
    fun theStoreOfARealPhoneComesOver() {
        phone.sample()

        val taken = taken()

        val main = phone.stored("ReePDFPrefs") - setOf("key_first_run_initialized", "key_last_inner_pdf_reader")
        assertEquals(57, main.size)
        assertEquals(main.mapValues { (_, value) -> value(value) }, taken - "viewer_edit")
        assertEquals("[YYYY].[MM].[DD]_Own_ő&_()", (taken.getValue("file_name_template") as SettingsValue.Text).text)
        assertEquals(SettingsValue.Text(EDITOR_OF_THE_SAMPLE), taken["viewer_edit"])
        assertEquals(EDITOR_OF_THE_SAMPLE, (taken.getValue("reeprofile_editor") as SettingsValue.Text).text.trimEnd(' '))
    }

    @Test
    fun everyKeyOfTheMainScreenComesOverWithItsOwnValue() {
        val expected = LinkedHashMap<String, SettingsValue>()
        for ((index, setting) in MainSettings.ALL.withIndex()) {
            for ((place, key) in (listOf(setting.current) + SettingsProfile.entries.map { it.key(setting) }).withIndex()) {
                expected[key] = when (key.substringAfter("reeprofile1_").substringAfter("reeprofile2_")) {
                    "position" -> SettingsValue.Number(place + 6)
                    "key_last_signature_dpi_index", "sig_dpi_index" -> SettingsValue.Number(1)
                    in FLAGS -> SettingsValue.Flag(true)
                    else -> SettingsValue.Text("$index.$place")
                }
            }
        }
        expected["theme_mode"] = SettingsValue.Text("dark")
        expected["key_last_loaded_profile"] = SettingsValue.Text("reeprofile2")
        assertEquals(56, expected.size)
        phone.preferences("ReePDFPrefs", expected.mapValues { (_, value) -> raw(value) })

        assertEquals(expected, taken())
    }

    @Test
    fun aValueOfAnotherKindAnUnknownKeyOrAWrongNumberStaysBehind() {
        phone.preferences(
            "ReePDFPrefs",
            mapOf("rows" to 3, "position" to "2", "fit" to "true", "reeprofile1_position" to 10, "backup_rows" to "2", "undo_panel_top" to 8, "columns" to "4")
        )

        assertEquals(mapOf("columns" to SettingsValue.Text("4")), taken())
    }

    @Test
    fun everyColorAndWidthOfTheEditorComesOver() {
        val pen = ViewerEditPalettes.pen
        for (index in 0 until pen.size) {
            val text = editorOf(
                "pen_color" to index, "underline_color" to index, "strikethrough_color" to index, "signature_color" to index, "text_color" to index,
                "form_mark_color" to index
            )
            for (key in listOf("pen", "underline", "strikethrough", "signature", "text", "form_mark")) {
                assertTrue("$key $index", "\n${key}_color=${pen.hex(index)}\n" in text)
            }
        }
        for (index in 0 until ViewerEditPalettes.highlighter.size) {
            assertTrue("\nhighlighter_color=${ViewerEditPalettes.highlighter.hex(index)}\n" in editorOf("highlighter_color" to index))
        }
        val widths = mapOf(
            "pen_width" to listOf("1", "2", "3", "5", "10"), "highlighter_width" to listOf("14", "20", "24", "38", "48"),
            "signature_width" to listOf("0.5", "1", "1.5", "2", "2.5"), "form_mark_width" to listOf("0.5", "1", "1.5", "2", "2.5"),
            "text_weight" to listOf("100", "200", "300", "400", "500", "600", "700", "800", "900"), "signature_slot" to listOf("1", "2")
        )
        for ((key, shown) in widths) for ((index, width) in shown.withIndex()) assertTrue("$key $width", "\n$key=$width\n" in editorOf(key to index))
    }

    @Test
    fun everyToolStyleAndSignComesOver() {
        for (tool in ViewerEditTool.entries) assertTrue("\ntool=${tool.name}\n" in editorOf("tool" to tool.name))
        for (tool in ViewerEditTool.entries.filter { it.palette != null }) assertTrue("\ndrawing_tool=${tool.name}\n" in editorOf("drawing_tool" to tool.name))
        for (style in ViewerUnderlineStyle.entries) assertTrue("\nunderline_style=${style.name}\n" in editorOf("underline_style" to style.name))
        for (symbol in ViewerFormSymbol.entries) assertTrue("\nform_mark_symbol=${symbol.name}\n" in editorOf("form_mark_symbol" to symbol.name))
    }

    @Test
    fun whatTheEditorNeverStoredOrStoredWronglyIsItsDefault() {
        val defaults = ViewerEditSettingsFormat.encode(ViewerEditSettings())

        assertEquals(defaults, editorOf("pen_color" to 1000, "pen_width" to -1, "tool" to "NOTHING", "signature_slot" to 2, "text_weight" to "3", "undo_panel_top" to 5))
        assertEquals(defaults, editorOf("form_mark_size" to 5))
    }

    @Test
    fun anEditorNeverOpenedIsNotStored() {
        phone.preferences("ReePDFPrefs", mapOf("rows" to "3"))

        assertEquals(setOf("rows"), taken().keys)
    }

    @Test
    fun theSignaturesComeOverAsTheyAre() {
        phone.signature("Signatures", 1, "live first")
        phone.signature("Signatures", 2, "x".repeat(512 * 1024 + 1))
        phone.signature("ProfileSignatures", 2, "profile ő second")

        assertEquals(
            mapOf(EditorSettings.signature(0) to SettingsValue.Text("live first"), EditorSettings.profileSignature(1) to SettingsValue.Text("profile ő second")),
            taken()
        )
        assertEquals(2, ViewerSignature.SLOTS)
    }

    @Test
    fun aPhoneWithoutTheFormerStoreHasNothingToTakeOver() {
        assertNull(phone.former.read())
        phone.file("files/Signatures/sign_Stamp.png").writeText("picture")
        phone.file("files/editor_transfer").writeText("record")
        phone.file("shared_prefs/other.xml").writeText("<map />")

        assertNull(phone.former.read())
    }

    @Test
    fun aStoreWhoseLastWriteWasInterruptedIsTakenFromItsBackup() {
        phone.preferences("ReePDFPrefs", mapOf("rows" to "3"))
        phone.file("shared_prefs/ReePDFPrefs.xml").renameTo(phone.file("shared_prefs/ReePDFPrefs.xml.bak"))

        assertEquals(mapOf("rows" to SettingsValue.Text("3")), taken())
        phone.former.delete()
        assertNull(phone.former.read())
    }

    @Test
    fun theDeletionTakesTheWholeFormerStoreAndNothingElse() {
        phone.sample()
        for (slot in 1..2) {
            phone.signature("Signatures", slot, "live")
            phone.signature("ProfileSignatures", slot, "profile")
        }
        phone.file("files/Signatures/vector_signature_1.txt.tmp").writeText("half")
        phone.file("files/ProfileSignatures/vector_signature_2.txt.tmp").writeText("half")
        phone.file("files/editor_transfer").writeText("record")
        phone.file("files/editor_transfer.tmp").writeText("half")
        phone.file("files/Signatures/sign_Stamp.png").writeText("picture")
        phone.file("files/settings.reepdf").writeText("new")
        phone.file("shared_prefs/other.xml").writeText("<map />")

        phone.former.delete()
        phone.former.delete()

        assertEquals(listOf("files/Signatures/sign_Stamp.png", "files/settings.reepdf", "shared_prefs/other.xml"), phone.names())
        assertTrue(!File(temp.root, "files/ProfileSignatures").exists())
        assertEquals(listOf("ReePDFPrefs", "viewer_edit"), phone.dropped)
    }

    private fun raw(value: SettingsValue): Any = when (value) {
        is SettingsValue.Text -> value.text
        is SettingsValue.Number -> value.number
        is SettingsValue.Flag -> value.flag
    }

    private fun value(raw: Any): SettingsValue = when (raw) {
        is String -> SettingsValue.Text(raw)
        is Int -> SettingsValue.Number(raw)
        else -> SettingsValue.Flag(raw as Boolean)
    }

    private companion object {
        val FLAGS = setOf(
            "scale", "fit", "crop", "orientation", "draw_frame", "password_out", "scan_effect", "grayscale", "key_last_scan_effect", "key_last_grayscale_page"
        )
        const val EDITOR_OF_THE_SAMPLE = "ReePDF editor settings 1\ntool=TEXT\ndrawing_tool=TEXT\npen_color=#3D5FEC\npen_width=1\nhighlighter_color=#FFFF00\n" +
            "highlighter_width=24\nunderline_color=#35C369\nstrikethrough_color=#DD0000\nunderline_style=STRAIGHT\nsignature_color=#202FB0\nsignature_width=1\n" +
            "signature_slot=1\ntext_color=#000000\ntext_weight=400\nform_mark_symbol=X\nform_mark_color=#202FB0\nform_mark_width=1\n"
    }
}
