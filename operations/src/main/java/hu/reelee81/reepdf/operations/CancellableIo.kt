package hu.reelee81.reepdf.operations

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal const val COPY_BLOCK = 64 * 1024

internal suspend fun <T> cancellableIo(block: suspend CoroutineScope.() -> T): T =
    try {
        withContext(Dispatchers.IO, block)
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        throw e
    }
