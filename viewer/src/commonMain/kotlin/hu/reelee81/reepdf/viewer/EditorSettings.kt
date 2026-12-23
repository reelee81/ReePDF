package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.InvalidSettingsValue
import hu.reelee81.reepdf.core.SettingsReader
import hu.reelee81.reepdf.core.SettingsValue

object EditorSettings {
    const val LIVE = "viewer_edit"
    const val PROFILE = "reeprofile_editor"
    private val slots = 0 until ViewerSignature.SLOTS

    fun signature(slot: Int): String = "vector_signature_${slot + 1}"

    fun profileSignature(slot: Int): String = "reeprofile_vector_signature_${slot + 1}"

    fun read(settings: SettingsReader): ViewerEditSettings =
        ViewerEditSettingsFormat.decode(settings.text(LIVE).orEmpty(), ViewerEditSettings()).settings

    fun values(settings: ViewerEditSettings): Map<String, SettingsValue> =
        mapOf(LIVE to SettingsValue.Text(ViewerEditSettingsFormat.encode(settings)))

    fun toProfile(settings: SettingsReader): Map<String, SettingsValue?> = buildMap {
        put(PROFILE, SettingsValue.Text(ViewerEditSettingsFormat.encode(read(settings))))
        for (slot in slots) put(profileSignature(slot), signature(settings.text(signature(slot))))
    }

    fun toEditor(settings: SettingsReader): Map<String, SettingsValue> {
        val profile = settings.text(PROFILE) ?: return emptyMap()
        return toEditor(profile, slots.map { signature(settings.text(profileSignature(it))) }, read(settings))
    }

    fun toFile(settings: SettingsReader): Map<String, SettingsValue> = buildMap {
        val profile = settings.text(PROFILE) ?: return@buildMap
        put(PROFILE, SettingsValue.Text(ViewerEditSettingsFormat.encode(ViewerEditSettingsFormat.decode(profile, ViewerEditSettings()).settings)))
        for (slot in slots) signature(settings.text(profileSignature(slot)))?.let { put(profileSignature(slot), it) }
    }

    fun fromFile(values: Map<String, SettingsValue>, settings: SettingsReader): Map<String, SettingsValue?> {
        val signatures = slots.map { slot -> values.checked(profileSignature(slot), ::signature) }
        val profile = values.checked(PROFILE) { text -> SettingsValue.Text(text).takeIf { ViewerEditSettingsFormat.decode(text, ViewerEditSettings()).isValid } }
            ?: return emptyMap()
        return buildMap {
            put(PROFILE, profile)
            for (slot in slots) put(profileSignature(slot), signatures[slot])
            putAll(toEditor(profile.text, signatures, read(settings)))
        }
    }

    private fun toEditor(profile: String, signatures: List<SettingsValue.Text?>, live: ViewerEditSettings): Map<String, SettingsValue> = buildMap {
        putAll(values(ViewerEditSettingsFormat.decode(profile, live).settings))
        for (slot in slots) signatures[slot]?.let { put(signature(slot), it) }
    }

    private fun signature(text: String?): SettingsValue.Text? =
        text?.let(ViewerSignatureFormat::decode)?.let { SettingsValue.Text(ViewerSignatureFormat.encode(it)) }

    private fun Map<String, SettingsValue>.checked(key: String, accept: (String) -> SettingsValue.Text?): SettingsValue.Text? {
        val value = this[key] ?: return null
        return (value as? SettingsValue.Text)?.let { accept(it.text) } ?: throw InvalidSettingsValue(key)
    }
}
