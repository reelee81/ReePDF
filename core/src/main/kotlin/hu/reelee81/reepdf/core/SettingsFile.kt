package hu.reelee81.reepdf.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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

    override fun write(values: Map<String, SettingsValue>) {
        val bytes = SettingsFormat.encode(values)
        val dir = file.absoluteFile.parentFile
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create ${dir.name}")
        val temporary = File(dir, file.name + TEMPORARY_SUFFIX)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.channel.force(true)
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            temporary.delete()
            throw e
        }
    }

    private companion object {
        const val TEMPORARY_SUFFIX = ".tmp"
    }
}
