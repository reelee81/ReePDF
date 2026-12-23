package hu.reelee81.reepdf.core

sealed interface SettingsValue {
    data class Text(val text: String) : SettingsValue
    data class Number(val number: Int) : SettingsValue
    data class Flag(val flag: Boolean) : SettingsValue
}

interface SettingsReader {
    fun text(key: String): String?
    fun number(key: String): Int?
    fun flag(key: String): Boolean?
}

interface SettingsStore : SettingsReader {
    fun write(values: Map<String, SettingsValue>)
}

interface AppSettings {
    fun <T> locked(block: (SettingsStore) -> T): T

    suspend fun <T> inBackground(block: (SettingsReader) -> T): T

    suspend fun commit(change: (SettingsReader) -> Map<String, SettingsValue?>)
}

class InvalidSettingsValue(val key: String) : IllegalArgumentException("Invalid value for $key")

sealed interface SettingsFileRead {
    class Values(val values: Map<String, SettingsValue>) : SettingsFileRead
    data object Foreign : SettingsFileRead
    data object Damaged : SettingsFileRead
    data object TooLarge : SettingsFileRead
}
