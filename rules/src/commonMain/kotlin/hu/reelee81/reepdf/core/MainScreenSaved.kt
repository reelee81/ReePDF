package hu.reelee81.reepdf.core

sealed interface MainSavedValue {
    data class Flag(val value: Boolean) : MainSavedValue
    data class Whole(val value: Int) : MainSavedValue
    data class Fraction(val value: Float) : MainSavedValue
    data class Exact(val value: Double) : MainSavedValue
    data class Text(val value: String) : MainSavedValue
    data class Texts(val value: List<String>) : MainSavedValue
    class Bytes(val value: ByteArray) : MainSavedValue
    class Wholes(val value: IntArray) : MainSavedValue
    class Fractions(val value: FloatArray) : MainSavedValue
}

class MainSavedEntry(val key: String, val value: MainSavedValue)

interface MainSavedReader {
    fun has(key: String): Boolean
    fun flag(key: String): Boolean
    fun whole(key: String, default: Int): Int
    fun fraction(key: String): Float
    fun exact(key: String): Double
    fun text(key: String): String?
    fun texts(key: String): List<String>?
    fun bytes(key: String): ByteArray?
    fun wholes(key: String): IntArray?
    fun fractions(key: String): FloatArray?
}

class MainPlacerResult(
    val saved: Boolean,
    val xMm: Float,
    val yMm: Float,
    val signaturePath: String,
    val dpiIndex: Int,
    val scanEffect: Boolean,
    val grayscale: Boolean
) {
    companion object {
        fun cancelled(signaturePath: String) = MainPlacerResult(
            saved = false,
            xMm = 0f,
            yMm = 0f,
            signaturePath = signaturePath,
            dpiIndex = 0,
            scanEffect = false,
            grayscale = false
        )
    }
}

class MainCropResult(val group: Int, val quarterTurns: Int, val allPages: Boolean, val frame: FloatArray?)

class MainSavedFields(
    val rows: String,
    val columns: String,
    val margin: String,
    val x: String,
    val y: String,
    val name: String,
    val landscape: Boolean,
    val frame: Boolean,
    val scale: ScaleMode,
    val password: Boolean,
    val focus: MainField?,
    val entered: String?,
    val rebuilds: Boolean
)

class MainSavedOperation(val id: Long, val rebuilds: Boolean, val cancelled: Boolean, val position: Int? = null, val edited: String? = null)

class MainScreenSaved(
    val spot: Spot?,
    val selection: LongArray?,
    val built: NupConfig?,
    val savePath: String?,
    val saveName: String?,
    val placer: MainPlacerResult?,
    val crop: MainCropResult?,
    val viewerResult: String?,
    val fields: MainSavedFields?,
    val away: Boolean,
    val awaySeen: Boolean,
    val defaultPosition: Int? = null,
    val operation: MainSavedOperation? = null
) {
    class Spot(val first: Int, val offset: Int, val rootScroll: Int)

    val selected: Set<Int>?
        get() = selection?.let(::indices)?.takeIf { it.isNotEmpty() }

    fun entries(): List<MainSavedEntry> = buildList {
        selection?.let(::selectionBytes)?.let { add(MainSavedEntry(SELECTED, MainSavedValue.Bytes(it))) }
        built?.let { add(MainSavedEntry(BUILT, MainSavedValue.Wholes(layoutValues(it)))) }
        savePath?.let { add(MainSavedEntry(SAVE_PATH, MainSavedValue.Text(it))) }
        saveName?.let { add(MainSavedEntry(SAVE_NAME, MainSavedValue.Text(it))) }
        placer?.let { result ->
            add(MainSavedEntry(PLACER_SAVED, MainSavedValue.Flag(result.saved)))
            add(MainSavedEntry(PLACER_X, MainSavedValue.Fraction(result.xMm)))
            add(MainSavedEntry(PLACER_Y, MainSavedValue.Fraction(result.yMm)))
            add(MainSavedEntry(PLACER_SIGNATURE, MainSavedValue.Text(result.signaturePath)))
            add(MainSavedEntry(PLACER_DPI, MainSavedValue.Whole(result.dpiIndex)))
            add(MainSavedEntry(PLACER_SCAN, MainSavedValue.Flag(result.scanEffect)))
            add(MainSavedEntry(PLACER_GRAY, MainSavedValue.Flag(result.grayscale)))
        }
        crop?.let { result ->
            add(MainSavedEntry(CROP_GROUP, MainSavedValue.Whole(result.group)))
            add(MainSavedEntry(CROP_TURNS, MainSavedValue.Whole(result.quarterTurns)))
            add(MainSavedEntry(CROP_ALL_PAGES, MainSavedValue.Flag(result.allPages)))
            result.frame?.let { add(MainSavedEntry(CROP_FRAME, MainSavedValue.Fractions(it))) }
        }
        viewerResult?.let { add(MainSavedEntry(VIEWER_RESULT, MainSavedValue.Text(it))) }
        spot?.let {
            add(MainSavedEntry(LIST_FIRST, MainSavedValue.Whole(it.first)))
            add(MainSavedEntry(LIST_OFFSET, MainSavedValue.Whole(it.offset)))
            add(MainSavedEntry(ROOT_SCROLL, MainSavedValue.Whole(it.rootScroll)))
        }
        fields?.let {
            add(MainSavedEntry(FIELD_ROWS, MainSavedValue.Text(it.rows)))
            add(MainSavedEntry(FIELD_COLUMNS, MainSavedValue.Text(it.columns)))
            add(MainSavedEntry(FIELD_MARGIN, MainSavedValue.Text(it.margin)))
            add(MainSavedEntry(FIELD_X, MainSavedValue.Text(it.x)))
            add(MainSavedEntry(FIELD_Y, MainSavedValue.Text(it.y)))
            add(MainSavedEntry(FIELD_NAME, MainSavedValue.Text(it.name)))
            add(MainSavedEntry(FIELD_LANDSCAPE, MainSavedValue.Flag(it.landscape)))
            add(MainSavedEntry(FIELD_FRAME, MainSavedValue.Flag(it.frame)))
            add(MainSavedEntry(FIELD_SCALE, MainSavedValue.Whole(it.scale.ordinal)))
            add(MainSavedEntry(FIELD_PASSWORD, MainSavedValue.Flag(it.password)))
            it.focus?.let { focus -> add(MainSavedEntry(FIELD_FOCUS, MainSavedValue.Text(focus.name))) }
            it.entered?.let { entered -> add(MainSavedEntry(FIELD_ENTERED, MainSavedValue.Text(entered))) }
            if (it.rebuilds) add(MainSavedEntry(FIELD_REBUILDS, MainSavedValue.Flag(true)))
        }
        if (away) add(MainSavedEntry(AWAY, MainSavedValue.Flag(true)))
        if (awaySeen) add(MainSavedEntry(AWAY_SEEN, MainSavedValue.Flag(true)))
        defaultPosition?.let { add(MainSavedEntry(DEFAULT_POSITION, MainSavedValue.Whole(it))) }
        operation?.let {
            add(MainSavedEntry(OPERATION, MainSavedValue.Text(it.id.toString())))
            if (it.rebuilds) add(MainSavedEntry(OPERATION_REBUILDS, MainSavedValue.Flag(true)))
            if (it.cancelled) add(MainSavedEntry(OPERATION_CANCELLED, MainSavedValue.Flag(true)))
            it.position?.let { position -> add(MainSavedEntry(OPERATION_POSITION, MainSavedValue.Whole(position))) }
            it.edited?.let { edited -> add(MainSavedEntry(OPERATION_EDITED, MainSavedValue.Text(edited))) }
        }
    }

    companion object {
        const val NO_POSITION = -1
        const val SELECTED = "state_selected_bits"
        const val BUILT = "state_last_built_nup"
        const val SAVE_PATH = "state_pending_save_path"
        const val SAVE_NAME = "state_pending_save_name"
        const val PLACER_SAVED = "state_placer_saved"
        const val PLACER_X = "state_placer_x"
        const val PLACER_Y = "state_placer_y"
        const val PLACER_SIGNATURE = "state_placer_signature"
        const val PLACER_DPI = "state_placer_dpi"
        const val PLACER_SCAN = "state_placer_scan"
        const val PLACER_GRAY = "state_placer_gray"
        const val CROP_GROUP = "state_crop_group"
        const val CROP_TURNS = "state_crop_turns"
        const val CROP_ALL_PAGES = "state_crop_all_pages"
        const val CROP_FRAME = "state_crop_frame"
        const val VIEWER_RESULT = "state_viewer_result"
        const val LIST_FIRST = "state_list_first"
        const val LIST_OFFSET = "state_list_offset"
        const val ROOT_SCROLL = "state_root_scroll"
        const val FIELD_ROWS = "state_field_rows"
        const val FIELD_COLUMNS = "state_field_columns"
        const val FIELD_MARGIN = "state_field_margin"
        const val FIELD_X = "state_field_x"
        const val FIELD_Y = "state_field_y"
        const val FIELD_NAME = "state_field_name"
        const val FIELD_LANDSCAPE = "state_field_landscape"
        const val FIELD_FRAME = "state_field_frame"
        const val FIELD_SCALE = "state_field_scale"
        const val FIELD_PASSWORD = "state_field_password"
        const val FIELD_FOCUS = "state_field_focus"
        const val FIELD_ENTERED = "state_field_entered"
        const val FIELD_REBUILDS = "state_field_rebuilds"
        const val AWAY = "state_away"
        const val AWAY_SEEN = "state_away_seen"
        const val DEFAULT_POSITION = "state_default_position"
        const val OPERATION = "state_operation"
        const val OPERATION_REBUILDS = "state_operation_rebuilds"
        const val OPERATION_CANCELLED = "state_operation_cancelled"
        const val OPERATION_POSITION = "state_operation_position"
        const val OPERATION_EDITED = "state_operation_edited"
        const val LAYOUT_VALUES = 7
        private const val FRAME_VALUES = 4

        fun read(reader: MainSavedReader): MainScreenSaved = MainScreenSaved(
            spot = Spot(
                reader.whole(LIST_FIRST, NO_POSITION),
                reader.whole(LIST_OFFSET, 0),
                reader.whole(ROOT_SCROLL, NO_POSITION)
            ),
            selection = reader.bytes(SELECTED)?.let(::selectionWords),
            built = reader.wholes(BUILT)?.takeIf { it.size == LAYOUT_VALUES }?.let(::layoutOf),
            savePath = reader.text(SAVE_PATH),
            saveName = reader.text(SAVE_NAME),
            placer = reader.text(PLACER_SIGNATURE)?.let { path ->
                MainPlacerResult(
                    saved = reader.flag(PLACER_SAVED),
                    xMm = reader.fraction(PLACER_X),
                    yMm = reader.fraction(PLACER_Y),
                    signaturePath = path,
                    dpiIndex = reader.whole(PLACER_DPI, 0),
                    scanEffect = reader.flag(PLACER_SCAN),
                    grayscale = reader.flag(PLACER_GRAY)
                )
            },
            crop = if (reader.has(CROP_ALL_PAGES)) {
                MainCropResult(
                    group = reader.whole(CROP_GROUP, 0),
                    quarterTurns = reader.whole(CROP_TURNS, 0),
                    allPages = reader.flag(CROP_ALL_PAGES),
                    frame = reader.fractions(CROP_FRAME)?.takeIf { it.size == FRAME_VALUES }
                )
            } else {
                null
            },
            viewerResult = reader.text(VIEWER_RESULT),
            fields = reader.text(FIELD_ROWS)?.let { rows ->
                MainSavedFields(
                    rows = rows,
                    columns = reader.text(FIELD_COLUMNS).orEmpty(),
                    margin = reader.text(FIELD_MARGIN).orEmpty(),
                    x = reader.text(FIELD_X).orEmpty(),
                    y = reader.text(FIELD_Y).orEmpty(),
                    name = reader.text(FIELD_NAME).orEmpty(),
                    landscape = reader.flag(FIELD_LANDSCAPE),
                    frame = reader.flag(FIELD_FRAME),
                    scale = ScaleMode.at(reader.whole(FIELD_SCALE, ScaleMode.OFF.ordinal)),
                    password = reader.flag(FIELD_PASSWORD),
                    focus = reader.text(FIELD_FOCUS)?.let { focus -> MainField.entries.firstOrNull { it.name == focus } },
                    entered = reader.text(FIELD_ENTERED),
                    rebuilds = reader.flag(FIELD_REBUILDS)
                )
            },
            away = reader.flag(AWAY),
            awaySeen = reader.flag(AWAY_SEEN),
            defaultPosition = reader.optional(DEFAULT_POSITION),
            operation = reader.text(OPERATION)?.toLongOrNull()?.let { id ->
                MainSavedOperation(
                    id, reader.flag(OPERATION_REBUILDS), reader.flag(OPERATION_CANCELLED), reader.optional(OPERATION_POSITION), reader.text(OPERATION_EDITED)
                )
            }
        )

        private fun MainSavedReader.optional(key: String): Int? = if (has(key)) whole(key, 0) else null

        fun selectionBytes(words: LongArray): ByteArray? {
            var last = words.size - 1
            while (last >= 0 && words[last] == 0L) last--
            if (last < 0) return null
            val topBytes = (Long.SIZE_BITS - words[last].countLeadingZeroBits() + Byte.SIZE_BITS - 1) / Byte.SIZE_BITS
            val bytes = ByteArray(last * Long.SIZE_BYTES + topBytes)
            for (i in bytes.indices) {
                bytes[i] = (words[i / Long.SIZE_BYTES] ushr (Byte.SIZE_BITS * (i % Long.SIZE_BYTES))).toByte()
            }
            return bytes
        }

        fun selectionWords(bytes: ByteArray): LongArray {
            val words = LongArray((bytes.size + Long.SIZE_BYTES - 1) / Long.SIZE_BYTES)
            for (i in bytes.indices) {
                words[i / Long.SIZE_BYTES] = words[i / Long.SIZE_BYTES] or
                    ((bytes[i].toLong() and 0xFF) shl (Byte.SIZE_BITS * (i % Long.SIZE_BYTES)))
            }
            return words
        }

        private fun indices(words: LongArray): Set<Int> = buildSet {
            for (w in words.indices) {
                var bits = words[w]
                while (bits != 0L) {
                    add(w * Long.SIZE_BITS + bits.countTrailingZeroBits())
                    bits = bits and (bits - 1)
                }
            }
        }

        fun layoutValues(config: NupConfig): IntArray = intArrayOf(
            config.rows,
            config.cols,
            config.marginMm,
            if (config.isLandscape) 1 else 0,
            if (config.drawFrame) 1 else 0,
            if (config.scaleIndividually) 1 else 0,
            if (config.fitIndividually) 1 else 0
        )

        fun layoutOf(values: IntArray): NupConfig = NupConfig(
            rows = values[0],
            cols = values[1],
            marginMm = values[2],
            isLandscape = values[3] != 0,
            drawFrame = values[4] != 0,
            scaleIndividually = values[5] != 0,
            fitIndividually = values[6] != 0
        )
    }
}
