package hu.reelee81.reepdf.operations

import hu.reelee81.reepdf.core.SettingsFileRead
import hu.reelee81.reepdf.core.SettingsFormat
import hu.reelee81.reepdf.core.SettingsValue
import hu.reelee81.reepdf.viewer.ChosenSettingsFile
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ExternalSettingsFile(private val file: ExternalFile, private val platform: OperationPlatform) : ChosenSettingsFile {
    override suspend fun read(): SettingsFileRead = cancellableIo {
        file.open()?.use(SettingsFormat::read) ?: throw IOException(platform.text(OperationText.INPUT_MISSING))
    }

    override suspend fun write(values: Map<String, SettingsValue>) = cancellableIo {
        val bytes = SettingsFormat.encode(values)
        file.openEmptied()?.use { it.write(bytes) } ?: throw IOException(platform.text(OperationText.OUTPUT_MISSING))
    }

    override suspend fun delete() {
        withContext(Dispatchers.IO) { runCatching { file.delete() } }
    }
}
