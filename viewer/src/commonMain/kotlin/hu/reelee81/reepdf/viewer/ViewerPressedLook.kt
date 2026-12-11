package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun InteractionSource.collectPressedLookAsState(): State<Boolean> {
    val pressed = remember { mutableStateOf(false) }
    LaunchedEffect(this) { showPresses(this@collectPressedLookAsState) { pressed.value = it } }
    return pressed
}

internal suspend fun showPresses(source: InteractionSource, show: (Boolean) -> Unit): Unit = coroutineScope {
    val presses = mutableListOf<PressInteraction.Press>()
    var shortest: Job? = null
    var hiding: Job? = null
    source.interactions.collect { interaction ->
        when (interaction) {
            is PressInteraction.Press -> {
                presses += interaction
                hiding?.cancel()
                shortest?.cancel()
                shortest = this@coroutineScope.launch { delay(SHORTEST_PRESS) }
                show(true)
            }
            is PressInteraction.Release -> {
                presses -= interaction.press
                if (presses.isEmpty()) {
                    val wait = shortest
                    hiding?.cancel()
                    hiding = this@coroutineScope.launch {
                        wait?.join()
                        show(false)
                    }
                }
            }
            is PressInteraction.Cancel -> {
                presses -= interaction.press
                if (presses.isEmpty()) {
                    hiding?.cancel()
                    show(false)
                }
            }
        }
    }
}

private val SHORTEST_PRESS = 100.milliseconds
