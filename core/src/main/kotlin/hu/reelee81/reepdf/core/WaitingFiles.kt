package hu.reelee81.reepdf.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

interface SharedFileAccess {
    fun keep(address: String)

    fun giveBack(address: String)
}

class WaitingFiles(scope: CoroutineScope, private val file: File, private val access: SharedFileAccess) {
    private val tasks = Channel<() -> Unit>(Channel.UNLIMITED)
    private val lock = Any()
    private val current = ArrayDeque<SharedFiles>()
    private val next = ArrayDeque<SharedFiles>()
    private val taken = mutableListOf<SharedFiles>()
    private var known = false
    private var stored: List<SharedFiles>? = null
    private val counted = MutableStateFlow(0)

    val count: StateFlow<Int> = counted.asStateFlow()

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
        tasks.trySend(::readFormer)
    }

    internal fun begin(fresh: Boolean) = change {
        if (fresh) dropCurrent()
        current += next
        next.clear()
    }

    internal fun clear() = change(::dropCurrent)

    internal fun add(files: SharedFiles, forOpen: Boolean) {
        change {
            files.addresses.forEach(access::keep)
            (if (forOpen) current else next).add(files)
        }
    }

    internal fun take(): SharedFiles? = change { if (known) current.removeFirstOrNull()?.also(taken::add) else null }

    fun done(files: SharedFiles) = synchronized(lock) {
        taken -= files
        release(files.addresses)
    }

    private inline fun <T> change(block: () -> T): T = synchronized(lock) {
        val result = block()
        tasks.trySend(::save)
        publish()
        result
    }

    private fun dropCurrent() {
        known = true
        val dropped = current.flatMap { it.addresses }
        current.clear()
        release(dropped)
    }

    private fun release(addresses: List<String>) {
        val needed = (taken + current + next).flatMapTo(HashSet()) { it.addresses }
        for (address in addresses.toSet() - needed) access.giveBack(address)
    }

    private fun publish() {
        counted.value = if (known) current.size + next.size else 0
    }

    private fun readFormer() {
        stored = read()
        val former = stored.orEmpty()
        synchronized(lock) {
            val unwanted = known
            known = true
            if (unwanted) release(former.flatMap { it.addresses }) else current.addAll(0, former)
            publish()
        }
    }

    private fun read(): List<SharedFiles>? {
        if (!file.exists()) return emptyList()
        return try {
            WaitingFilesFormat.decode(file.readBytes())
        } catch (_: IOException) {
            null
        }
    }

    private fun save() {
        val now = synchronized(lock) { current + next }
        if (now == stored) return
        if (now.isEmpty()) Files.deleteIfExists(file.toPath()) else WorkFiles.write(file, WaitingFilesFormat.encode(now))
        stored = now
    }
}
