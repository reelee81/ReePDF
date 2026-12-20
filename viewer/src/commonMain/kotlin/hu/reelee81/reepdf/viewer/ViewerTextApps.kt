package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ViewerTextApp(val label: String, val target: String)

class ViewerTextApps(private val scope: CoroutineScope) {
    private var job: Job? = null

    var list by mutableStateOf<List<ViewerTextApp>?>(null)
        private set

    fun refresh(actions: ViewerActions) {
        job?.cancel()
        job = scope.launch {
            val limit = launch {
                delay(FIRST_WAIT_MS.milliseconds)
                if (list == null) list = emptyList()
            }
            val found = try {
                actions.textApps()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                list.orEmpty()
            }
            limit.cancel()
            list = found
        }
    }

    fun open(app: ViewerTextApp, text: String, actions: ViewerActions) {
        if (text.isNotEmpty() && !actions.openTextApp(app, text)) refresh(actions)
    }

    companion object {
        const val FIRST_WAIT_MS = 1_000L
    }
}
