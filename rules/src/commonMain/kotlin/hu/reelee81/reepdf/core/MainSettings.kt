package hu.reelee81.reepdf.core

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

sealed class MainSetting<T : Any>(val current: String, val suffix: String) {
    abstract fun default(profile: SettingsProfile, templates: FileNameTemplates): T
    internal abstract fun encode(value: T): SettingsValue
    internal abstract fun decode(value: SettingsValue): T
    internal abstract fun read(store: SettingsReader, key: String): T?
    internal abstract fun accepts(value: SettingsValue): Boolean
}

sealed class TextSetting(current: String, suffix: String) : MainSetting<String>(current, suffix) {
    override fun encode(value: String): SettingsValue = SettingsValue.Text(value)
    override fun decode(value: SettingsValue): String = (value as SettingsValue.Text).text
    override fun read(store: SettingsReader, key: String): String? = store.text(key)
    override fun accepts(value: SettingsValue): Boolean = isText(value)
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
    private val second: Boolean
) : MainSetting<Boolean>(current, suffix) {
    override fun default(profile: SettingsProfile, templates: FileNameTemplates): Boolean =
        if (profile == SettingsProfile.ONE) first else second
    override fun encode(value: Boolean): SettingsValue = SettingsValue.Flag(value)
    override fun decode(value: SettingsValue): Boolean = (value as SettingsValue.Flag).flag
    override fun read(store: SettingsReader, key: String): Boolean? = store.flag(key)
    override fun accepts(value: SettingsValue): Boolean = value is SettingsValue.Flag
}

class NumberSetting(
    current: String,
    suffix: String,
    private val first: Int,
    private val second: Int,
    private val valid: (Int) -> Boolean
) : MainSetting<Int>(current, suffix) {
    override fun default(profile: SettingsProfile, templates: FileNameTemplates): Int =
        if (profile == SettingsProfile.ONE) first else second
    override fun encode(value: Int): SettingsValue = SettingsValue.Number(value)
    override fun decode(value: SettingsValue): Int = (value as SettingsValue.Number).number
    override fun read(store: SettingsReader, key: String): Int? = store.number(key)?.takeIf(valid)
    override fun accepts(value: SettingsValue): Boolean = value is SettingsValue.Number && valid(value.number)
}

private fun isText(value: SettingsValue): Boolean = value is SettingsValue.Text

class MainValues {
    private val values = LinkedHashMap<MainSetting<*>, SettingsValue>()

    val settings: Set<MainSetting<*>> get() = values.keys

    operator fun <T : Any> get(setting: MainSetting<T>): T = setting.decode(values.getValue(setting))

    operator fun <T : Any> set(setting: MainSetting<T>, value: T) {
        values[setting] = setting.encode(value)
    }

    fun take(from: MainValues, settings: Collection<MainSetting<*>>) {
        for (setting in settings) values[setting] = from.value(setting)
    }

    internal fun value(setting: MainSetting<*>): SettingsValue = values.getValue(setting)
}

object MainSettings {
    const val THEME_MODE = "theme_mode"
    const val LAST_LOADED_PROFILE = "key_last_loaded_profile"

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
        valid = { it in 0..1 }
    )
    val SCAN_EFFECT = FlagSetting("key_last_scan_effect", "scan_effect", first = false, second = false)
    val GRAYSCALE = FlagSetting("key_last_grayscale_page", "grayscale", first = false, second = false)

    val ALL: List<MainSetting<*>> = listOf(
        ROWS, COLUMNS, SCALE, FIT, POSITION, CROP, MARGIN, PORTRAIT, DRAW_FRAME,
        SIGNATURE_PORTRAIT_X, SIGNATURE_PORTRAIT_Y, SIGNATURE_LANDSCAPE_X, SIGNATURE_LANDSCAPE_Y,
        PASSWORD_OUT, FILE_NAME_TEMPLATE, SIGNATURE_DPI, SCAN_EFFECT, GRAYSCALE
    )

    val SIGNATURE_DIALOG: List<MainSetting<*>> = listOf(SIGNATURE_DPI, SCAN_EFFECT, GRAYSCALE)

    private val rules: Map<String, (SettingsValue) -> Boolean> = buildMap {
        for (setting in ALL) {
            put(setting.current, setting::accepts)
            for (profile in SettingsProfile.entries) put(profile.key(setting), setting::accepts)
        }
        put(THEME_MODE, ::isText)
        put(LAST_LOADED_PROFILE, ::isText)
    }

    private val fileKeys: Set<String> = buildSet {
        for (setting in ALL) for (profile in SettingsProfile.entries) add(profile.key(setting))
        for (setting in SIGNATURE_DIALOG) add(setting.current)
        add(LAST_LOADED_PROFILE)
    }

    fun known(values: Map<String, SettingsValue>): Map<String, SettingsValue> =
        values.filter { (key, value) -> rules[key]?.invoke(value) == true }

    fun toFile(store: SettingsReader, templates: FileNameTemplates): Map<String, SettingsValue> = buildMap {
        for (profile in SettingsProfile.entries) putAll(profileValues(profile, readProfile(store, profile, templates)))
        val current = readCurrent(store, templates)
        for (setting in SIGNATURE_DIALOG) put(setting.current, current.value(setting))
        put(LAST_LOADED_PROFILE, SettingsValue.Text(store.text(LAST_LOADED_PROFILE) ?: SettingsProfile.ONE.id))
    }

    fun fromFile(values: Map<String, SettingsValue>): Map<String, SettingsValue> {
        val taken = values.filterKeys { it in fileKeys }
        for ((key, value) in taken) if (!rules.getValue(key)(value)) throw InvalidSettingsValue(key)
        return taken
    }

    fun signaturePosition(landscape: Boolean): Pair<PlainTextSetting, PlainTextSetting> =
        if (landscape) SIGNATURE_LANDSCAPE_X to SIGNATURE_LANDSCAPE_Y else SIGNATURE_PORTRAIT_X to SIGNATURE_PORTRAIT_Y

    fun theme(store: SettingsReader): MainTheme = MainTheme.of(store.text(THEME_MODE))

    fun themeValue(theme: MainTheme): Map<String, SettingsValue> = mapOf(THEME_MODE to SettingsValue.Text(theme.stored))

    fun readCurrent(store: SettingsReader, templates: FileNameTemplates): MainValues =
        read(store, templates, SettingsProfile.ONE) { it.current }

    fun <T : Any> readCurrent(store: SettingsReader, setting: MainSetting<T>, templates: FileNameTemplates): T =
        setting.read(store, setting.current) ?: setting.default(SettingsProfile.ONE, templates)

    fun <T : Any> currentValue(setting: MainSetting<T>, value: T): Map<String, SettingsValue> =
        mapOf(setting.current to setting.encode(value))

    fun readProfile(store: SettingsReader, profile: SettingsProfile, templates: FileNameTemplates): MainValues =
        read(store, templates, profile) { profile.key(it) }

    fun currentValues(values: MainValues): Map<String, SettingsValue> =
        values.settings.associate { it.current to values.value(it) }

    fun profileValues(profile: SettingsProfile, values: MainValues): Map<String, SettingsValue> =
        ALL.associate { profile.key(it) to values.value(it) }

    fun afterProfileLoad(profile: SettingsProfile, values: MainValues): Map<String, SettingsValue> =
        buildMap {
            for (setting in AFTER_PROFILE_LOAD) put(setting.current, values.value(setting))
            put(LAST_LOADED_PROFILE, SettingsValue.Text(profile.id))
        }

    fun localizedTemplates(
        store: SettingsReader,
        languages: List<FileNameTemplates>,
        current: FileNameTemplates
    ): Map<String, SettingsValue> = buildMap {
        val keys = listOf(FILE_NAME_TEMPLATE.current) + SettingsProfile.entries.map { it.key(FILE_NAME_TEMPLATE) }
        for (key in keys) {
            val value = store.text(key) ?: continue
            val localized = localizedTemplate(value, languages, current)
            if (localized != value) put(key, SettingsValue.Text(localized))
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

    private fun read(
        store: SettingsReader,
        templates: FileNameTemplates,
        defaults: SettingsProfile,
        key: (MainSetting<*>) -> String
    ): MainValues = MainValues().also { values ->
        for (setting in ALL) values.readInto(setting, store, key(setting), defaults, templates)
    }

    private fun <T : Any> MainValues.readInto(
        setting: MainSetting<T>,
        store: SettingsReader,
        key: String,
        defaults: SettingsProfile,
        templates: FileNameTemplates
    ) {
        this[setting] = setting.read(store, key) ?: setting.default(defaults, templates)
    }
}
