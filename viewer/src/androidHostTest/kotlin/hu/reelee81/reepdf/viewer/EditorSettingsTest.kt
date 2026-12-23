package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.InvalidSettingsValue
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSettingsTest {
    private val drawn = ViewerEditSettings(tool = ViewerEditTool.TEXT, drawingTool = ViewerEditTool.TEXT, penColor = 3, penWidth = 4, textWeight = 1, signatureSlot = 1)
    private val saved = ViewerEditSettings(tool = ViewerEditTool.HIGHLIGHTER, drawingTool = ViewerEditTool.HIGHLIGHTER, penColor = 5, highlighterWidth = 0)
    private val drawnText = ViewerEditSettingsFormat.encode(drawn)
    private val savedText = ViewerEditSettingsFormat.encode(saved)

    private fun assertRefused(key: String, value: SettingsValue) {
        val file = texts("reeprofile_editor" to savedText) + (key to value)
        val error = assertThrows("$key $value", InvalidSettingsValue::class.java) { EditorSettings.fromFile(file, texts().reader()) }
        assertEquals(key, error.key)
    }

    @Test
    fun theKeysOfTheEditorAndOfTheProfileDiffer() {
        assertEquals(listOf("viewer_edit", "reeprofile_editor"), listOf(EditorSettings.LIVE, EditorSettings.PROFILE))
        assertEquals(listOf("vector_signature_1", "vector_signature_2"), List(2, EditorSettings::signature))
        assertEquals(listOf("reeprofile_vector_signature_1", "reeprofile_vector_signature_2"), List(2, EditorSettings::profileSignature))
    }

    @Test
    fun theEditorsSettingsAreReadBackAndAnythingBrokenIsItsDefault() {
        assertEquals(drawn, EditorSettings.read(EditorSettings.values(drawn).reader()))
        assertEquals(ViewerEditSettings(), EditorSettings.read(texts().reader()))
        assertEquals(ViewerEditSettings(), EditorSettings.read(texts("viewer_edit" to "something else").reader()))
        assertEquals(ViewerEditSettings(), EditorSettings.read(mapOf("viewer_edit" to SettingsValue.Number(3)).reader()))
        assertEquals(
            ViewerEditSettings(penWidth = 2),
            EditorSettings.read(texts("viewer_edit" to "ReePDF editor settings 1\npen_color=#123456\npen_width=3\n").reader())
        )
    }

    @Test
    fun aNewEditorDrawsWithABlueThinPenAYellowHighlighterAndBlackRegularText() {
        val settings = ViewerEditSettings()

        assertEquals(listOf(0x3D5FEC, 0xFFFF00, 0), listOf(ViewerEditTool.PEN, ViewerEditTool.HIGHLIGHTER, ViewerEditTool.TEXT).map(settings::color))
        assertEquals(1f, settings.width(ViewerEditTool.PEN), 0f)
        assertEquals(400, settings.weight)
    }

    @Test
    fun savingIntoTheProfileMakesItHoldExactlyWhatTheEditorHas() {
        val settings = texts("viewer_edit" to drawnText, "vector_signature_1" to FIRST, "reeprofile_vector_signature_1" to THIRD, "reeprofile_vector_signature_2" to SECOND)

        val changes = EditorSettings.toProfile(settings.reader())

        assertEquals(
            texts("reeprofile_editor" to drawnText, "reeprofile_vector_signature_1" to FIRST) + ("reeprofile_vector_signature_2" to null),
            changes
        )
    }

    @Test
    fun aBrokenSignatureIsSavedIntoTheProfileAsAnEmptySlot() {
        val changes = EditorSettings.toProfile(texts("vector_signature_1" to "broken", "vector_signature_2" to SECOND).reader())

        assertEquals(
            texts("reeprofile_editor" to ViewerEditSettingsFormat.encode(ViewerEditSettings()), "reeprofile_vector_signature_2" to SECOND) +
                ("reeprofile_vector_signature_1" to null),
            changes
        )
    }

    @Test
    fun loadingIntoTheEditorLeavesASlotAloneWhenTheProfileHasNothingThere() {
        val settings = texts(
            "viewer_edit" to drawnText, "vector_signature_1" to FIRST, "vector_signature_2" to SECOND,
            "reeprofile_editor" to savedText, "reeprofile_vector_signature_1" to THIRD, "reeprofile_vector_signature_2" to "broken"
        )

        assertEquals(texts("viewer_edit" to savedText, "vector_signature_1" to THIRD), EditorSettings.toEditor(settings.reader()))
    }

    @Test
    fun whatTheProfileDoesNotSayStaysAsTheEditorHasIt() {
        val settings = texts("viewer_edit" to drawnText, "reeprofile_editor" to "ReePDF editor settings 1\npen_color=#DD0000\n")

        val changes = EditorSettings.toEditor(settings.reader())

        assertEquals(drawn.copy(penColor = 2), EditorSettings.read(changes.reader()))
    }

    @Test
    fun aProfileWithoutAnEditorPartChangesNothing() {
        val settings = texts("viewer_edit" to drawnText, "reeprofile_vector_signature_1" to THIRD).reader()

        assertTrue(EditorSettings.toEditor(settings).isEmpty())
        assertTrue(EditorSettings.toFile(settings).isEmpty())
    }

    @Test
    fun aFileCarriesTheProfilesPartOnlyAndAlwaysAValidOne() {
        val settings = texts(
            "viewer_edit" to drawnText, "vector_signature_1" to FIRST, "vector_signature_2" to SECOND,
            "reeprofile_editor" to "$savedText    \n  pen_color=#123456\n", "reeprofile_vector_signature_1" to "broken", "reeprofile_vector_signature_2" to THIRD
        )

        assertEquals(texts("reeprofile_editor" to savedText, "reeprofile_vector_signature_2" to THIRD), EditorSettings.toFile(settings.reader()))
    }

    @Test
    fun aLoadedFileGoesIntoTheProfileAndTheEditorAtOnce() {
        val settings = texts(
            "viewer_edit" to drawnText, "vector_signature_1" to FIRST, "vector_signature_2" to SECOND,
            "reeprofile_editor" to drawnText, "reeprofile_vector_signature_1" to FIRST, "reeprofile_vector_signature_2" to SECOND
        )
        val file = texts("reeprofile_editor" to savedText, "reeprofile_vector_signature_1" to THIRD, "rows" to "3", "viewer_edit" to "x", "vector_signature_2" to "x")

        val changes = EditorSettings.fromFile(file, settings.reader())

        assertEquals(
            texts("reeprofile_editor" to savedText, "reeprofile_vector_signature_1" to THIRD, "viewer_edit" to savedText, "vector_signature_1" to THIRD) +
                ("reeprofile_vector_signature_2" to null),
            changes
        )
    }

    @Test
    fun aLoadedSignatureIsStoredInItsOwnForm() {
        val file = texts("reeprofile_editor" to savedText, "reeprofile_vector_signature_1" to "ReePDF signature 1\r\n width 1 \r\n 0.10  0.2 0.30 0.1 \r\n")

        val changes = EditorSettings.fromFile(file, texts().reader())

        assertEquals(SettingsValue.Text(FIRST), changes["reeprofile_vector_signature_1"])
        assertEquals(SettingsValue.Text(FIRST), changes["vector_signature_1"])
    }

    @Test
    fun aFileWithoutAnEditorPartLeavesTheEditorAndTheSignaturesAlone() {
        val settings = texts("viewer_edit" to drawnText).reader()

        assertTrue(EditorSettings.fromFile(texts("reeprofile1_rows" to "2", "reeprofile_vector_signature_1" to FIRST), settings).isEmpty())
        assertThrows(InvalidSettingsValue::class.java) { EditorSettings.fromFile(texts("reeprofile_vector_signature_1" to "broken"), settings) }
    }

    @Test
    fun aWrongEditorPartRefusesTheFile() {
        assertRefused("reeprofile_editor", SettingsValue.Number(1))
        assertRefused("reeprofile_editor", SettingsValue.Text(""))
        assertRefused("reeprofile_editor", SettingsValue.Text(savedText.replace("#", "")))
        assertRefused("reeprofile_editor", SettingsValue.Text("ReePDF editor settings 2\n"))
        for (key in listOf("reeprofile_vector_signature_1", "reeprofile_vector_signature_2")) {
            assertRefused(key, SettingsValue.Flag(true))
            assertRefused(key, SettingsValue.Text("broken"))
        }
    }

    @Test
    fun whateverTheProfileHoldsItsFileCanBeLoadedBack() {
        val random = Random(11)
        val editorTexts = listOf(drawnText, savedText, "", "broken", "ReePDF editor settings 1\npen_color=#123456\ntool=NOTHING\n", "$savedText\nnew=1\n")
        val signatureTexts = listOf(FIRST, SECOND, THIRD, "", "broken", FIRST.trimEnd())
        repeat(300) {
            val settings = buildMap {
                for (key in listOf("viewer_edit", "reeprofile_editor")) if (random.nextInt(4) > 0) putAll(texts(key to editorTexts.random(random)))
                for (slot in 0 until 2) {
                    if (random.nextBoolean()) putAll(texts(EditorSettings.signature(slot) to signatureTexts.random(random)))
                    if (random.nextBoolean()) putAll(texts(EditorSettings.profileSignature(slot) to signatureTexts.random(random)))
                }
            }
            val file = EditorSettings.toFile(settings.reader())
            val other = settings.with(EditorSettings.fromFile(file, settings.reader()))

            assertEquals(file, EditorSettings.toFile(other.reader()))
        }
    }

    private companion object {
        const val FIRST = "ReePDF signature 1\nwidth 1\n0.1 0.2 0.3 0.1\n"
        const val SECOND = "ReePDF signature 1\nwidth 2\n0.5 0.1\n"
        const val THIRD = "ReePDF signature 1\nwidth 0.5\n0.2 0.2 0.4 0.3\n0.9 0.1\n"
    }
}
