package hu.reelee81.reepdf.core

import java.io.File
import java.io.IOException

interface SettingsDisk {
    fun read(): Map<String, SettingsValue>?

    fun write(values: Map<String, SettingsValue>)
}

class SettingsFile(private val file: File) : SettingsDisk {
    override fun read(): Map<String, SettingsValue>? {
        if (!file.isFile || file.length() > SettingsFormat.MAX_BYTES) return null
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            return null
        }
        return (SettingsFormat.decode(bytes) as? SettingsFileRead.Values)?.values
    }

    override fun write(values: Map<String, SettingsValue>) = WorkFiles.write(file, SettingsFormat.encode(values))
}
