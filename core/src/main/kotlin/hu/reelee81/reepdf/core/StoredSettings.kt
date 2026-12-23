package hu.reelee81.reepdf.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

interface FormerSettings {
    fun read(): Map<String, SettingsValue>?

    fun delete()
}

class StoredSettings(scope: CoroutineScope, private val disk: SettingsDisk, private val former: FormerSettings? = null) : AppSettings {
    private val tasks = Channel<() -> Unit>(Channel.UNLIMITED)
    private val lock = Any()
    private var current: Map<String, SettingsValue>? = null
    private var changes = 0L
    private var saved = 0L
    private var saving = false
    private var takingOver = false

    private val store = object : ValuesReader(), SettingsStore {
        override fun value(key: String): SettingsValue? = loaded()[key]

        override fun write(values: Map<String, SettingsValue>) {
            put(values)
            if (changes != saved) save()
        }
    }

    init {
        scope.launch {
            for (task in tasks) {
                try {
                    task()
                } catch (_: CancellationException) {
                    currentCoroutineContext().ensureActive()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun <T> locked(block: (SettingsStore) -> T): T = synchronized(lock) { block(store) }

    override suspend fun <T> inBackground(block: (SettingsReader) -> T): T = queued { block(Snapshot(synchronized(lock) { loaded() })) }

    private suspend fun <T> queued(block: () -> T): T {
        val result = CompletableDeferred<T>()
        tasks.trySend {
            try {
                result.complete(block())
            } catch (e: Exception) {
                result.completeExceptionally(e)
            }
        }
        return result.await()
    }

    override suspend fun commit(change: (SettingsReader) -> Map<String, SettingsValue?>) = queued {
        val (before, started, unsaved) = synchronized(lock) { Triple(loaded(), changes, changes != saved) }
        val changed = change(Snapshot(before))
        val next = before.with(changed)
        if (unsaved || next != before) replace(next)
        synchronized(lock) {
            val untouched = changes == started
            put(changed)
            if (untouched) saved = changes
        }
    }

    private fun loaded(): Map<String, SettingsValue> {
        current?.let { return it }
        val stored = disk.read()
        val taken = if (stored == null) former?.read() else null
        val found = stored ?: taken ?: emptyMap()
        current = found
        if (taken != null) {
            takingOver = true
            changes++
            save()
        }
        if (stored != null && former != null) tasks.trySend(former::delete)
        return found
    }

    private fun put(changed: Map<String, SettingsValue?>) {
        val before = loaded()
        val next = before.with(changed)
        if (next == before) return
        current = next
        changes++
    }

    private fun save() {
        if (saving) return
        saving = true
        tasks.trySend {
            val (next, change) = synchronized(lock) {
                saving = false
                if (changes == saved) null else loaded() to changes
            } ?: return@trySend
            replace(next)
            synchronized(lock) { saved = change }
        }
    }

    private fun replace(next: Map<String, SettingsValue>) {
        disk.write(next)
        if (synchronized(lock) { takingOver }) tasks.trySend { takeOver(next) }
    }

    private fun takeOver(written: Map<String, SettingsValue>) {
        if (disk.read() != written) return
        former?.delete()
        synchronized(lock) { takingOver = false }
    }

    private fun Map<String, SettingsValue>.with(changed: Map<String, SettingsValue?>): Map<String, SettingsValue> {
        val next = LinkedHashMap(this)
        for ((key, value) in changed) if (value == null) next.remove(key) else next[key] = value
        return next
    }

    private abstract class ValuesReader : SettingsReader {
        abstract fun value(key: String): SettingsValue?

        override fun text(key: String): String? = (value(key) as? SettingsValue.Text)?.text

        override fun number(key: String): Int? = (value(key) as? SettingsValue.Number)?.number

        override fun flag(key: String): Boolean? = (value(key) as? SettingsValue.Flag)?.flag
    }

    private class Snapshot(private val values: Map<String, SettingsValue>) : ValuesReader() {
        override fun value(key: String): SettingsValue? = values[key]
    }
}
