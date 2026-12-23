package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.SettingsValue

class SettingsSignatures(private val settings: AppSettings) : ViewerSignatureStore {
    override suspend fun read(slot: Int): ViewerSignature? = settings.inBackground {
        it.text(EditorSettings.signature(slot))?.let(ViewerSignatureFormat::decode)
    }

    override suspend fun write(slot: Int, signature: ViewerSignature) = settings.commit {
        mapOf(EditorSettings.signature(slot) to SettingsValue.Text(ViewerSignatureFormat.encode(signature)))
    }

    override suspend fun delete(slot: Int) = settings.commit { mapOf(EditorSettings.signature(slot) to null) }
}
