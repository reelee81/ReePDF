package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.SettingsReader
import hu.reelee81.reepdf.core.SettingsStore
import hu.reelee81.reepdf.core.SettingsValue
import kotlinx.coroutines.CompletableDeferred

internal class MemorySettings(var values: Map<String, SettingsValue> = emptyMap()) : AppSettings {
    val commits = mutableListOf<Map<String, SettingsValue?>>()
    var gate: CompletableDeferred<Unit>? = null
    var failure: Exception? = null

    private val store = object : SettingsStore, SettingsReader by MemoryReader({ values }) {
        override fun write(values: Map<String, SettingsValue>) {
            this@MemorySettings.values += values
        }
    }

    override fun <T> locked(block: (SettingsStore) -> T): T = block(store)

    override suspend fun <T> inBackground(block: (SettingsReader) -> T): T = block(values.reader())

    override suspend fun commit(change: (SettingsReader) -> Map<String, SettingsValue?>) {
        val changed = change(values.reader())
        gate?.await()
        failure?.let { throw it }
        commits += changed
        values = values.with(changed)
    }
}

internal class MemoryReader(private val values: () -> Map<String, SettingsValue>) : SettingsReader {
    override fun text(key: String): String? = (values()[key] as? SettingsValue.Text)?.text

    override fun number(key: String): Int? = (values()[key] as? SettingsValue.Number)?.number

    override fun flag(key: String): Boolean? = (values()[key] as? SettingsValue.Flag)?.flag
}

internal fun Map<String, SettingsValue>.reader(): SettingsReader = MemoryReader { this }

internal fun Map<String, SettingsValue>.with(changed: Map<String, SettingsValue?>): Map<String, SettingsValue> =
    (this - changed.keys) + changed.mapNotNull { (key, value) -> value?.let { key to it } }

internal fun texts(vararg entries: Pair<String, String>): Map<String, SettingsValue> = entries.associate { it.first to SettingsValue.Text(it.second) }
