package hu.reelee81.reepdf.core

import java.util.BitSet
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainScreenSavedTest {
    private val layout = NupConfig(
        rows = 2,
        cols = 3,
        marginMm = 5,
        isLandscape = true,
        drawFrame = false,
        scaleIndividually = true,
        fitIndividually = false
    )

    private val full = MainScreenSaved(
        spot = MainScreenSaved.Spot(12, -240, 291),
        selection = PageSelection.of(20, listOf(1, 3, 17)).toLongArray(),
        built = layout,
        savePath = "/cache/out.pdf",
        saveName = "Label_1.pdf",
        placer = MainPlacerResult(
            saved = true,
            xMm = 12.5f,
            yMm = 30f,
            signaturePath = "/files/Signatures/sign_label.png",
            dpiIndex = 1,
            scanEffect = true,
            grayscale = false
        ),
        crop = MainCropResult(group = 4, quarterTurns = 3, allPages = true, frame = floatArrayOf(0f, 0.5f, 1f, 1f)),
        viewerResult = "content://example/cache/edited.pdf",
        fields = MainSavedFields(
            rows = "2",
            columns = "3",
            margin = "5",
            x = "12",
            y = "30",
            name = "Label_[YYYY]",
            landscape = true,
            frame = false,
            scale = ScaleMode.SCALE,
            password = true,
            focus = MainField.COLUMNS,
            entered = "1",
            rebuilds = true
        ),
        away = true,
        awaySeen = true
    )

    @Test
    fun aFullRecordWritesTheSameKeysInTheSameOrder() {
        assertKeys(
            listOf(
                "state_selected_bits", "state_last_built_nup", "state_pending_save_path", "state_pending_save_name",
                "state_placer_saved", "state_placer_x", "state_placer_y", "state_placer_signature", "state_placer_dpi",
                "state_placer_scan", "state_placer_gray",
                "state_crop_group", "state_crop_turns", "state_crop_all_pages", "state_crop_frame",
                "state_viewer_result", "state_list_first", "state_list_offset", "state_root_scroll",
                "state_field_rows", "state_field_columns", "state_field_margin", "state_field_x", "state_field_y", "state_field_name",
                "state_field_landscape", "state_field_frame", "state_field_scale", "state_field_password",
                "state_field_focus", "state_field_entered", "state_field_rebuilds", "state_away", "state_away_seen"
            ),
            full.entries().map { it.key }
        )
    }

    @Test
    fun theValuesKeepTheirTypesAndEncoding() {
        val written = written(full)
        assertArrayEquals(intArrayOf(2, 3, 5, 1, 0, 1, 0), (written.getValue(MainScreenSaved.BUILT) as MainSavedValue.Wholes).value)
        assertArrayEquals(
            BitSet().apply { set(1); set(3); set(17) }.toByteArray(),
            (written.getValue(MainScreenSaved.SELECTED) as MainSavedValue.Bytes).value
        )
        assertValue(MainSavedValue.Fraction(12.5f), written.getValue(MainScreenSaved.PLACER_X))
        assertValue(MainSavedValue.Whole(1), written.getValue(MainScreenSaved.PLACER_DPI))
        assertValue(MainSavedValue.Flag(true), written.getValue(MainScreenSaved.CROP_ALL_PAGES))
        assertValue(MainSavedValue.Whole(-240), written.getValue(MainScreenSaved.LIST_OFFSET))
        assertValue(MainSavedValue.Text("content://example/cache/edited.pdf"), written.getValue(MainScreenSaved.VIEWER_RESULT))
        assertValue(MainSavedValue.Text("3"), written.getValue(MainScreenSaved.FIELD_COLUMNS))
        assertValue(MainSavedValue.Flag(true), written.getValue(MainScreenSaved.FIELD_LANDSCAPE))
        assertValue(MainSavedValue.Whole(ScaleMode.SCALE.ordinal), written.getValue(MainScreenSaved.FIELD_SCALE))
        assertValue(MainSavedValue.Text("COLUMNS"), written.getValue(MainScreenSaved.FIELD_FOCUS))
    }

    @Test
    fun fieldsWithoutAFocusWriteNoFocusKeys() {
        val unfocused = MainScreenSaved(
            spot = null,
            selection = null,
            built = null,
            savePath = null,
            saveName = null,
            placer = null,
            crop = null,
            viewerResult = null,
            fields = MainSavedFields(
                rows = "1",
                columns = "1",
                margin = "0",
                x = "",
                y = "7",
                name = "",
                landscape = false,
                frame = true,
                scale = ScaleMode.FIT,
                password = false,
                focus = null,
                entered = null,
                rebuilds = false
            ),
            away = false,
            awaySeen = false
        )
        val keys = unfocused.entries().map { it.key }
        assertEquals(10, keys.size)
        assertFalse(MainScreenSaved.FIELD_FOCUS in keys)
        assertFalse(MainScreenSaved.FIELD_ENTERED in keys)
        assertFalse(MainScreenSaved.FIELD_REBUILDS in keys)
        val read = requireNotNull(MainScreenSaved.read(MapReader(written(unfocused))).fields)
        assertEquals(listOf("1", "1", "0", "", "7", ""), listOf(read.rows, read.columns, read.margin, read.x, read.y, read.name))
        assertEquals(listOf(false, true, false), listOf(read.landscape, read.frame, read.password))
        assertEquals(ScaleMode.FIT, read.scale)
        assertNull(read.focus)
        assertNull(read.entered)
        assertFalse(read.rebuilds)
    }

    @Test
    fun missingPartsAreNotWritten() {
        val bare = MainScreenSaved(
            spot = null,
            selection = LongArray(3),
            built = null,
            savePath = null,
            saveName = null,
            placer = null,
            crop = MainCropResult(group = 0, quarterTurns = 0, allPages = false, frame = null),
            viewerResult = null,
            fields = null,
            away = false,
            awaySeen = false
        )
        assertKeys(listOf("state_crop_group", "state_crop_turns", "state_crop_all_pages"), bare.entries().map { it.key })
    }

    @Test
    fun theDefaultPositionAndTheRunningOperationComeBack() {
        for (operation in listOf(
            MainSavedOperation(1_798_502_400_123, rebuilds = true, cancelled = false, position = 0),
            MainSavedOperation(2, rebuilds = false, cancelled = true, position = null),
            MainSavedOperation(3, rebuilds = false, cancelled = false, edited = "/cache/work/edited_1.pdf")
        )) {
            val saved = MainScreenSaved(
                spot = null, selection = null, built = null, savePath = null, saveName = null, placer = null, crop = null, viewerResult = null, fields = null,
                away = false, awaySeen = false, defaultPosition = 3, operation = operation
            )
            val read = MainScreenSaved.read(MapReader(written(saved)))
            assertEquals(3, read.defaultPosition)
            assertEquals(
                listOf(operation.id, operation.rebuilds, operation.cancelled, operation.position, operation.edited),
                read.operation?.let { listOf(it.id, it.rebuilds, it.cancelled, it.position, it.edited) }
            )
        }
        val empty = MainScreenSaved.read(MapReader(emptyMap()))
        assertEquals(listOf(null, null), listOf(empty.defaultPosition, empty.operation))
    }

    @Test
    fun theSelectionBytesAreTheBitSetBytes() {
        val random = Random(20261201)
        val patterns = listOf(
            listOf(0), listOf(7), listOf(8), listOf(63), listOf(64), listOf(1, 3), listOf(127, 128), (0 until 11_008).toList()
        ) + List(200) { List(random.nextInt(1, 40)) { random.nextInt(0, 3_000) } }
        for (pattern in patterns) {
            val words = PageSelection.of(3_000.coerceAtLeast(pattern.max() + 1), pattern).toLongArray()
            val bitSet = BitSet.valueOf(words)
            val bytes = MainScreenSaved.selectionBytes(words)
            assertArrayEquals(bitSet.toByteArray(), bytes)
            assertEquals(bitSet, BitSet.valueOf(MainScreenSaved.selectionWords(requireNotNull(bytes))))
        }
        assertNull(MainScreenSaved.selectionBytes(LongArray(4)))
        assertNull(MainScreenSaved.selectionBytes(LongArray(0)))
    }

    @Test
    fun theRecordReadsBackWhatItWrote() {
        val read = MainScreenSaved.read(MapReader(written(full)))
        val spot = requireNotNull(read.spot)
        assertEquals(listOf(12, -240, 291), listOf(spot.first, spot.offset, spot.rootScroll))
        assertEquals(setOf(1, 3, 17), read.selected)
        assertEquals(layout, read.built)
        assertEquals(listOf("/cache/out.pdf", "Label_1.pdf", "content://example/cache/edited.pdf"), listOf(read.savePath, read.saveName, read.viewerResult))
        val placer = requireNotNull(read.placer)
        assertEquals(
            listOf(true, 12.5f, 30f, "/files/Signatures/sign_label.png", 1, true, false),
            listOf(placer.saved, placer.xMm, placer.yMm, placer.signaturePath, placer.dpiIndex, placer.scanEffect, placer.grayscale)
        )
        val crop = requireNotNull(read.crop)
        assertEquals(listOf(4, 3, true), listOf(crop.group, crop.quarterTurns, crop.allPages))
        assertArrayEquals(floatArrayOf(0f, 0.5f, 1f, 1f), crop.frame, 0f)
        val fields = requireNotNull(read.fields)
        assertEquals(listOf("2", "3", "5", "12", "30", "Label_[YYYY]"), listOf(fields.rows, fields.columns, fields.margin, fields.x, fields.y, fields.name))
        assertEquals(listOf(true, false, true), listOf(fields.landscape, fields.frame, fields.password))
        assertEquals(ScaleMode.SCALE, fields.scale)
        assertEquals(MainField.COLUMNS, fields.focus)
        assertEquals("1", fields.entered)
        assertTrue(fields.rebuilds)
        assertTrue(read.away)
        assertTrue(read.awaySeen)
    }

    @Test
    fun aWindowTheSystemDidNotTellAboutIsRememberedAsSuch() {
        val read = MainScreenSaved.read(MapReader(written(full) - MainScreenSaved.AWAY_SEEN))

        assertTrue(read.away)
        assertFalse(read.awaySeen)
    }

    @Test
    fun missingKeysReadAsTheBundleDefaults() {
        val read = MainScreenSaved.read(MapReader(emptyMap()))
        val spot = requireNotNull(read.spot)
        assertEquals(listOf(MainScreenSaved.NO_POSITION, 0, MainScreenSaved.NO_POSITION), listOf(spot.first, spot.offset, spot.rootScroll))
        assertNull(read.selected)
        assertNull(read.built)
        assertNull(read.savePath)
        assertNull(read.placer)
        assertNull(read.crop)
        assertNull(read.viewerResult)
        assertNull(read.fields)
        assertFalse(read.away)
        assertFalse(read.awaySeen)
    }

    @Test
    fun anUnknownFocusReadsAsNoFocus() {
        val read = MainScreenSaved.read(
            MapReader(
                mapOf(
                    MainScreenSaved.FIELD_ROWS to MainSavedValue.Text("4"),
                    MainScreenSaved.FIELD_FOCUS to MainSavedValue.Text("PAGES"),
                    MainScreenSaved.FIELD_ENTERED to MainSavedValue.Text("2")
                )
            )
        )
        val fields = requireNotNull(read.fields)
        assertEquals("4", fields.rows)
        assertEquals("", fields.columns)
        assertEquals(ScaleMode.OFF, fields.scale)
        assertNull(fields.focus)
        assertEquals("2", fields.entered)
    }

    @Test
    fun aBuiltLayoutNeedsAllSevenValues() {
        val read = MainScreenSaved.read(MapReader(mapOf(MainScreenSaved.BUILT to MainSavedValue.Wholes(intArrayOf(2, 3, 5, 1, 0, 1)))))
        assertNull(read.built)
    }

    @Test
    fun aCropNeedsItsAllPagesKeyAndKeepsOnlyAFrameOfFour() {
        val withoutKey = MainScreenSaved.read(
            MapReader(mapOf(MainScreenSaved.CROP_GROUP to MainSavedValue.Whole(2), MainScreenSaved.CROP_TURNS to MainSavedValue.Whole(1)))
        )
        assertNull(withoutKey.crop)
        val shortFrame = MainScreenSaved.read(
            MapReader(
                mapOf(
                    MainScreenSaved.CROP_ALL_PAGES to MainSavedValue.Flag(false),
                    MainScreenSaved.CROP_FRAME to MainSavedValue.Fractions(floatArrayOf(0f, 0f, 1f))
                )
            )
        )
        val crop = requireNotNull(shortFrame.crop)
        assertEquals(listOf(0, 0, false), listOf(crop.group, crop.quarterTurns, crop.allPages))
        assertNull(crop.frame)
    }

    @Test
    fun aPlacerResultNeedsItsSignatureAndDefaultsTheRest() {
        assertNull(MainScreenSaved.read(MapReader(mapOf(MainScreenSaved.PLACER_SAVED to MainSavedValue.Flag(true)))).placer)
        val placer = requireNotNull(
            MainScreenSaved.read(MapReader(mapOf(MainScreenSaved.PLACER_SIGNATURE to MainSavedValue.Text("/files/Signatures/sign_own.png")))).placer
        )
        assertFalse(placer.saved)
        assertEquals(listOf(0f, 0f, 0, false, false), listOf(placer.xMm, placer.yMm, placer.dpiIndex, placer.scanEffect, placer.grayscale))
    }

    @Test
    fun aCancelledPlacerResultKeepsOnlyTheSignature() {
        val cancelled = MainPlacerResult.cancelled("/files/Signatures/sign_label.png")
        assertFalse(cancelled.saved)
        assertTrue(cancelled.signaturePath.endsWith("sign_label.png"))
        assertEquals(listOf(0f, 0f, 0, false, false), listOf(cancelled.xMm, cancelled.yMm, cancelled.dpiIndex, cancelled.scanEffect, cancelled.grayscale))
    }

    private fun assertKeys(expected: List<String>, actual: List<String>) = assertEquals(expected, actual)

    private fun assertValue(expected: MainSavedValue, actual: MainSavedValue) = assertEquals(expected, actual)

    private fun written(saved: MainScreenSaved): Map<String, MainSavedValue> = saved.entries().associate { it.key to it.value }
}

internal class MapReader(private val values: Map<String, MainSavedValue>) : MainSavedReader {
    override fun has(key: String): Boolean = key in values

    override fun flag(key: String): Boolean = (values[key] as? MainSavedValue.Flag)?.value ?: false

    override fun whole(key: String, default: Int): Int = (values[key] as? MainSavedValue.Whole)?.value ?: default

    override fun fraction(key: String): Float = (values[key] as? MainSavedValue.Fraction)?.value ?: 0f

    override fun exact(key: String): Double = (values[key] as? MainSavedValue.Exact)?.value ?: 0.0

    override fun text(key: String): String? = (values[key] as? MainSavedValue.Text)?.value

    override fun texts(key: String): List<String>? = (values[key] as? MainSavedValue.Texts)?.value

    override fun bytes(key: String): ByteArray? = (values[key] as? MainSavedValue.Bytes)?.value

    override fun wholes(key: String): IntArray? = (values[key] as? MainSavedValue.Wholes)?.value

    override fun fractions(key: String): FloatArray? = (values[key] as? MainSavedValue.Fractions)?.value
}
