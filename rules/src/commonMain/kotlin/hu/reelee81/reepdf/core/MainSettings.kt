package hu.reelee81.reepdf.core

interface SettingsStore {
    fun text(key: String): String?
    fun number(key: String): Int?
    fun flag(key: String): Boolean?
    fun write(values: Map<String, EditorTransfer.Value>)
}

enum class SettingsProfile(val id: String) {
    ONE("reeprofile1"),
    TWO("reeprofile2");

    fun key(setting: MainSetting<*>): String = "${id}_${setting.suffix}"

    companion object {
        fun of(id: String): SettingsProfile? = entries.firstOrNull { it.id == id }
    }
}

class FileNameTemplates(val first: String, val second: String) {
    fun of(profile: SettingsProfile): String = if (profile == SettingsProfile.ONE) first else second
}

sealed class MainSetting<T : Any>(val current: String, val suffix: String, val currentInXml: Boolean) {
    abstract fun default(profile: SettingsProfile, templates: FileNameTemplates): T
    internal abstract fun encode(value: T): EditorTransfer.Value
    internal abstract fun decode(value: EditorTransfer.Value): T
    internal abstract fun read(store: SettingsStore, key: String): T?
    internal abstract fun fromXml(type: String, text: String): EditorTransfer.Value?
}

sealed class TextSetting(current: String, suffix: String) : MainSetting<String>(current, suffix, false) {
    override fun encode(value: String): EditorTransfer.Value = EditorTransfer.Value.Text(value)
    override fun decode(value: EditorTransfer.Value): String = (value as EditorTransfer.Value.Text).text
    override fun read(store: SettingsStore, key: String): String? = store.text(key)
    override fun fromXml(type: String, text: String): EditorTransfer.Value? = textFromXml(type, text)
}

class PlainTextSetting(current: String, suffix: String, private val first: String, private val second: String) :
    TextSetting(current, suffix) {
    override fun default(profile: SettingsProfile, templates: FileNameTemplates): String =
        if (profile == SettingsProfile.ONE) first else second
}

class TemplateSetting(current: String, suffix: String) : TextSetting(current, suffix) {
    override fun default(profile: SettingsProfile, templates: FileNameTemplates): String = templates.of(profile)
}

class FlagSetting(
    current: String,
    suffix: String,
    private val first: Boolean,
    private val second: Boolean,
    currentInXml: Boolean = false
) : MainSetting<Boolean>(current, suffix, currentInXml) {
    override fun default(profile: SettingsProfile, templates: FileNameTemplates): Boolean =
        if (profile == SettingsProfile.ONE) first else second
    override fun encode(value: Boolean): EditorTransfer.Value = EditorTransfer.Value.Flag(value)
    override fun decode(value: EditorTransfer.Value): Boolean = (value as EditorTransfer.Value.Flag).flag
    override fun read(store: SettingsStore, key: String): Boolean? = store.flag(key)
    override fun fromXml(type: String, text: String): EditorTransfer.Value? = flagFromXml(type, text)
}

class NumberSetting(
    current: String,
    suffix: String,
    private val first: Int,
    private val second: Int,
    private val valid: (Int) -> Boolean,
    currentInXml: Boolean = false
) : MainSetting<Int>(current, suffix, currentInXml) {
    override fun default(profile: SettingsProfile, templates: FileNameTemplates): Int =
        if (profile == SettingsProfile.ONE) first else second
    override fun encode(value: Int): EditorTransfer.Value = EditorTransfer.Value.Number(value)
    override fun decode(value: EditorTransfer.Value): Int = (value as EditorTransfer.Value.Number).number
    override fun read(store: SettingsStore, key: String): Int? = store.number(key)
    override fun fromXml(type: String, text: String): EditorTransfer.Value? {
        val value = text.toIntOrNull()
        return if (type == SettingsXml.INT && value != null && valid(value)) EditorTransfer.Value.Number(value) else null
    }
}

private fun textFromXml(type: String, text: String): EditorTransfer.Value? =
    if (type == SettingsXml.STRING) EditorTransfer.Value.Text(text) else null

private fun flagFromXml(type: String, text: String): EditorTransfer.Value? {
    val value = text.lowercase().toBooleanStrictOrNull()
    return if (type == SettingsXml.BOOLEAN && value != null) EditorTransfer.Value.Flag(value) else null
}

class MainValues {
    private val values = LinkedHashMap<MainSetting<*>, EditorTransfer.Value>()

    val settings: Set<MainSetting<*>> get() = values.keys

    operator fun <T : Any> get(setting: MainSetting<T>): T = setting.decode(values.getValue(setting))

    operator fun <T : Any> set(setting: MainSetting<T>, value: T) {
        values[setting] = setting.encode(value)
    }

    fun take(from: MainValues, settings: Collection<MainSetting<*>>) {
        for (setting in settings) values[setting] = from.value(setting)
    }

    internal fun value(setting: MainSetting<*>): EditorTransfer.Value = values.getValue(setting)
}

object MainSettings {
    const val STORE_NAME = "ReePDFPrefs"
    const val THEME_MODE = "theme_mode"
    const val LAST_LOADED_PROFILE = "key_last_loaded_profile"
    const val FIRST_RUN = "key_first_run_initialized"
    const val EDITOR = "reeprofile_editor"

    val ROWS = PlainTextSetting("rows", "rows", "1", "2")
    val COLUMNS = PlainTextSetting("columns", "columns", "1", "2")
    val SCALE = FlagSetting("scale", "scale", first = false, second = true)
    val FIT = FlagSetting("fit", "fit", first = false, second = false)
    val POSITION = NumberSetting(
        "position", "position", NupGeometry.DEFAULT_POSITION, NupGeometry.DEFAULT_POSITION,
        valid = { NupGeometry.validPosition(it) == it }
    )
    val CROP = FlagSetting("crop", "crop", first = false, second = false)
    val MARGIN = PlainTextSetting("margin", "margin", "0", "2")
    val PORTRAIT = FlagSetting("orientation", "orientation", first = true, second = true)
    val DRAW_FRAME = FlagSetting("draw_frame", "draw_frame", first = false, second = false)
    val SIGNATURE_PORTRAIT_X = PlainTextSetting("sig_pos_portrait_x", "sig_pos_portrait_x", "155", "155")
    val SIGNATURE_PORTRAIT_Y = PlainTextSetting("sig_pos_portrait_y", "sig_pos_portrait_y", "245", "245")
    val SIGNATURE_LANDSCAPE_X = PlainTextSetting("sig_pos_landscape_x", "sig_pos_landscape_x", "235", "235")
    val SIGNATURE_LANDSCAPE_Y = PlainTextSetting("sig_pos_landscape_y", "sig_pos_landscape_y", "165", "165")
    val PASSWORD_OUT = FlagSetting("password_out", "password_out", first = false, second = false)
    val FILE_NAME_TEMPLATE = TemplateSetting("file_name_template", "file_name_template")
    val SIGNATURE_DPI = NumberSetting(
        "key_last_signature_dpi_index", "sig_dpi_index", 0, 0,
        valid = { it in 0..1 }, currentInXml = true
    )
    val SCAN_EFFECT = FlagSetting("key_last_scan_effect", "scan_effect", first = false, second = false, currentInXml = true)
    val GRAYSCALE = FlagSetting("key_last_grayscale_page", "grayscale", first = false, second = false, currentInXml = true)

    val ALL: List<MainSetting<*>> = listOf(
        ROWS, COLUMNS, SCALE, FIT, POSITION, CROP, MARGIN, PORTRAIT, DRAW_FRAME,
        SIGNATURE_PORTRAIT_X, SIGNATURE_PORTRAIT_Y, SIGNATURE_LANDSCAPE_X, SIGNATURE_LANDSCAPE_Y,
        PASSWORD_OUT, FILE_NAME_TEMPLATE, SIGNATURE_DPI, SCAN_EFFECT, GRAYSCALE
    )

    val SIGNATURE_DIALOG: List<MainSetting<*>> = listOf(SIGNATURE_DPI, SCAN_EFFECT, GRAYSCALE)

    val OBSOLETE_KEYS: List<String> = listOf(
        "key_restore_lock_until_reload",
        "key_theme_restore_first", "key_theme_restore_offset", "key_theme_restore_selected_csv", "key_theme_restore_nsv_y",
        "key_theme_restore_rotation_csv", "key_theme_restore_position_csv", "key_theme_restore_crop",
        "backup_selected", "backup_thumb_first", "backup_thumb_offset",
        "backup_rows", "backup_columns", "backup_margin", "backup_orientation", "backup_draw_frame", "backup_scale", "backup_fit",
        "backup_rotation", "backup_position", "backup_default_position", "backup_crop"
    )

    private val xmlRules: Map<String, (String, String) -> EditorTransfer.Value?> = buildMap {
        for (setting in ALL) {
            for (profile in SettingsProfile.entries) put(profile.key(setting), setting::fromXml)
            if (setting.currentInXml) put(setting.current, setting::fromXml)
        }
        put(LAST_LOADED_PROFILE, ::textFromXml)
        put(FIRST_RUN, ::flagFromXml)
    }

    val xmlKeys: Set<String> get() = xmlRules.keys

    internal fun xmlRule(key: String): ((String, String) -> EditorTransfer.Value?)? = xmlRules[key]

    fun signaturePosition(landscape: Boolean): Pair<PlainTextSetting, PlainTextSetting> =
        if (landscape) SIGNATURE_LANDSCAPE_X to SIGNATURE_LANDSCAPE_Y else SIGNATURE_PORTRAIT_X to SIGNATURE_PORTRAIT_Y

    fun firstRun(templates: FileNameTemplates): Map<String, EditorTransfer.Value> = buildMap {
        for (setting in ALL) {
            put(setting.current, setting.defaultValue(SettingsProfile.ONE, templates))
            for (profile in SettingsProfile.entries) put(profile.key(setting), setting.defaultValue(profile, templates))
        }
        put(LAST_LOADED_PROFILE, EditorTransfer.Value.Text(SettingsProfile.ONE.id))
        put(THEME_MODE, EditorTransfer.Value.Text(MainTheme.SYSTEM.stored))
        put(FIRST_RUN, EditorTransfer.Value.Flag(true))
    }

    fun initialize(store: SettingsStore, templates: FileNameTemplates): Boolean {
        if (store.flag(FIRST_RUN) == true) return false
        store.write(firstRun(templates))
        return true
    }

    fun theme(store: SettingsStore): MainTheme = MainTheme.of(store.text(THEME_MODE))

    fun themeValue(theme: MainTheme): Map<String, EditorTransfer.Value> = mapOf(THEME_MODE to EditorTransfer.Value.Text(theme.stored))

    fun readCurrent(store: SettingsStore, templates: FileNameTemplates): MainValues =
        read(store, templates, SettingsProfile.ONE) { it.current }

    fun <T : Any> readCurrent(store: SettingsStore, setting: MainSetting<T>, templates: FileNameTemplates): T =
        setting.read(store, setting.current) ?: setting.default(SettingsProfile.ONE, templates)

    fun <T : Any> currentValue(setting: MainSetting<T>, value: T): Map<String, EditorTransfer.Value> =
        mapOf(setting.current to setting.encode(value))

    fun readProfile(store: SettingsStore, profile: SettingsProfile, templates: FileNameTemplates): MainValues =
        read(store, templates, profile) { profile.key(it) }

    fun currentValues(values: MainValues): Map<String, EditorTransfer.Value> =
        values.settings.associate { it.current to values.value(it) }

    fun profileValues(profile: SettingsProfile, values: MainValues): Map<String, EditorTransfer.Value> =
        ALL.associate { profile.key(it) to values.value(it) }

    fun afterProfileLoad(profile: SettingsProfile, values: MainValues): Map<String, EditorTransfer.Value> =
        buildMap {
            for (setting in AFTER_PROFILE_LOAD) put(setting.current, values.value(setting))
            put(LAST_LOADED_PROFILE, EditorTransfer.Value.Text(profile.id))
        }

    fun localizedTemplates(
        store: SettingsStore,
        languages: List<FileNameTemplates>,
        current: FileNameTemplates
    ): Map<String, EditorTransfer.Value> = buildMap {
        val keys = listOf(FILE_NAME_TEMPLATE.current) + SettingsProfile.entries.map { it.key(FILE_NAME_TEMPLATE) }
        for (key in keys) {
            val value = store.text(key) ?: continue
            val localized = localizedTemplate(value, languages, current)
            if (localized != value) put(key, EditorTransfer.Value.Text(localized))
        }
    }

    fun localizedTemplate(value: String, languages: List<FileNameTemplates>, current: FileNameTemplates): String = when {
        languages.any { it.first == value } -> current.first
        languages.any { it.second == value } -> current.second
        else -> value
    }

    private val AFTER_PROFILE_LOAD: List<MainSetting<*>> = listOf(
        FILE_NAME_TEMPLATE, SIGNATURE_PORTRAIT_X, SIGNATURE_PORTRAIT_Y, SIGNATURE_LANDSCAPE_X, SIGNATURE_LANDSCAPE_Y
    ) + SIGNATURE_DIALOG

    private fun <T : Any> MainSetting<T>.defaultValue(profile: SettingsProfile, templates: FileNameTemplates): EditorTransfer.Value =
        encode(default(profile, templates))

    private fun read(
        store: SettingsStore,
        templates: FileNameTemplates,
        defaults: SettingsProfile,
        key: (MainSetting<*>) -> String
    ): MainValues = MainValues().also { values ->
        for (setting in ALL) values.readInto(setting, store, key(setting), defaults, templates)
    }

    private fun <T : Any> MainValues.readInto(
        setting: MainSetting<T>,
        store: SettingsStore,
        key: String,
        defaults: SettingsProfile,
        templates: FileNameTemplates
    ) {
        this[setting] = setting.read(store, key) ?: setting.default(defaults, templates)
    }
}
