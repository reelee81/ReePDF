package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.StringResource

class WaitingFilesNotice internal constructor(private val isSettled: () -> Boolean, private val hasUnsaved: () -> Boolean) {
    var isDue by mutableStateOf(false)
        private set

    suspend fun follow(waiting: StateFlow<Int>, leave: () -> Unit) {
        var told = 0
        while (true) {
            val count = waiting.first { it != told }
            if (count > told) {
                snapshotFlow(isSettled).first { it }
                if (!hasUnsaved()) {
                    leave()
                    return
                }
                isDue = true
            }
            told = count
        }
    }

    internal fun shown() {
        isDue = false
    }
}

@Composable
internal fun TellOfWaitingFiles(notice: WaitingFilesNotice, text: StringResource, onMessage: (String) -> Unit) {
    val message = if (notice.isDue) stringResource(text) else null
    LaunchedEffect(message) {
        if (message != null) {
            onMessage(message)
            notice.shown()
        }
    }
}
