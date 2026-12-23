package hu.reelee81.reepdf

import android.content.Context
import hu.reelee81.reepdf.core.FormerSettings
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.viewer.EditorSettings
import hu.reelee81.reepdf.viewer.ViewerEditSettings
import hu.reelee81.reepdf.viewer.ViewerEditTool
import hu.reelee81.reepdf.viewer.ViewerFormSymbol
import hu.reelee81.reepdf.viewer.ViewerUnderlineStyle
import java.io.File
import java.io.IOException

class FormerPreferences(
    data: File,
    private val load: (String) -> Map<String, *>,
    private val drop: (String) -> Unit
) : FormerSettings {
    private val preferences = File(data, "shared_prefs")
    private val files = File(data, "files")
    private val liveSignatures = signatures("Signatures")
    private val profileSignatures = signatures("ProfileSignatures")

    constructor(context: Context) : this(
        File(context.applicationInfo.dataDir),
        { name -> context.getSharedPreferences(name, Context.MODE_PRIVATE).all },
        { name -> context.deleteSharedPreferences(name) }
    )

    override fun read(): Map<String, SettingsValue>? {
        if (!exists(APP) && !exists(EDITOR) && (liveSignatures + profileSignatures).none(File::exists)) return null
        return buildMap {
            if (exists(APP)) {
                val app = load(APP)
                putAll(MainSettings.known(typed(app)))
                (app[EditorSettings.PROFILE] as? String)?.let { put(EditorSettings.PROFILE, SettingsValue.Text(it)) }
            }
            if (exists(EDITOR)) putAll(EditorSettings.values(editor(load(EDITOR))))
            for ((slot, file) in liveSignatures.withIndex()) text(file)?.let { put(EditorSettings.signature(slot), it) }
            for ((slot, file) in profileSignatures.withIndex()) text(file)?.let { put(EditorSettings.profileSignature(slot), it) }
        }
    }

    override fun delete() {
        for (name in listOf(APP, EDITOR)) if (exists(name)) drop(name)
        for (file in liveSignatures + profileSignatures + File(files, "editor_transfer")) {
            file.delete()
            File(file.path + ".tmp").delete()
        }
        File(files, "ProfileSignatures").delete()
    }

    private fun exists(name: String): Boolean = listOf("$name.xml", "$name.xml.bak").any { File(preferences, it).exists() }

    private fun signatures(folder: String): List<File> = List(2) { slot -> File(File(files, folder), "vector_signature_${slot + 1}.txt") }

    private fun text(file: File): SettingsValue? = try {
        if (file.isFile && file.length() <= MAX_SIGNATURE) SettingsValue.Text(file.readText(Charsets.UTF_8)) else null
    } catch (_: IOException) {
        null
    }

    private fun typed(stored: Map<String, *>): Map<String, SettingsValue> = buildMap {
        for ((key, value) in stored) {
            when (value) {
                is String -> put(key, SettingsValue.Text(value))
                is Int -> put(key, SettingsValue.Number(value))
                is Boolean -> put(key, SettingsValue.Flag(value))
            }
        }
    }

    private fun editor(stored: Map<String, *>): ViewerEditSettings {
        val defaults = ViewerEditSettings()
        fun number(key: String, default: Int): Int = stored[key] as? Int ?: default
        fun tool(key: String, default: ViewerEditTool): ViewerEditTool = ViewerEditTool.entries.firstOrNull { it.name == stored[key] } ?: default
        return ViewerEditSettings(
            tool = tool("tool", defaults.tool),
            drawingTool = tool("drawing_tool", defaults.drawingTool),
            penColor = number("pen_color", defaults.penColor),
            penWidth = number("pen_width", defaults.penWidth),
            highlighterColor = number("highlighter_color", defaults.highlighterColor),
            highlighterWidth = number("highlighter_width", defaults.highlighterWidth),
            underlineColor = number("underline_color", defaults.underlineColor),
            strikethroughColor = number("strikethrough_color", defaults.strikethroughColor),
            underlineStyle = ViewerUnderlineStyle.entries.firstOrNull { it.name == stored["underline_style"] } ?: defaults.underlineStyle,
            signatureColor = number("signature_color", defaults.signatureColor),
            signatureWidth = number("signature_width", defaults.signatureWidth),
            signatureSlot = number("signature_slot", defaults.signatureSlot),
            textColor = number("text_color", defaults.textColor),
            textWeight = number("text_weight", defaults.textWeight),
            formSymbol = ViewerFormSymbol.entries.firstOrNull { it.name == stored["form_mark_symbol"] } ?: defaults.formSymbol,
            formColor = number("form_mark_color", defaults.formColor),
            formWidth = number("form_mark_width", defaults.formWidth)
        )
    }

    private companion object {
        const val APP = "ReePDFPrefs"
        const val EDITOR = "viewer_edit"
        const val MAX_SIGNATURE = 512L * 1024
    }
}
