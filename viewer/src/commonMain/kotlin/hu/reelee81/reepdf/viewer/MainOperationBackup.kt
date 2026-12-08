package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.NupConfig
import kotlin.concurrent.Volatile

class MainOperationBackup {
    class Snapshot(
        val selected: Set<Int>,
        val first: Int?,
        val offset: Int,
        val rows: String,
        val columns: String,
        val margin: String,
        val isPortrait: Boolean,
        val drawFrame: Boolean,
        val scale: Boolean,
        val fit: Boolean,
        val defaultPosition: Int
    )

    private class Selection(val selected: Set<Int>, val first: Int?, val offset: Int)

    private class Layout(val config: NupConfig?, val defaultPosition: Int?)

    @Volatile private var selection = NO_SELECTION

    @Volatile private var layout = NO_LAYOUT

    @Volatile var owner = 0L
        private set

    fun take(selected: Collection<Int>, first: Int?, offset: Int, config: NupConfig, defaultPosition: Int) {
        owner++
        saveSelection(selected, first, offset)
        saveLayout(config, defaultPosition)
    }

    fun release(owner: Long): Boolean {
        if (owner != this.owner) return false
        clear()
        return true
    }

    fun owns(owner: Long): Boolean = owner == this.owner

    fun saveSelection(selected: Collection<Int>, first: Int?, offset: Int) {
        selection = Selection(selected.toSet(), first, offset)
    }

    fun saveLayout(config: NupConfig, defaultPosition: Int) {
        layout = Layout(config, defaultPosition)
    }

    fun read(defaultPosition: Int): Snapshot {
        val selection = selection
        val layout = layout
        val config = layout.config
        return Snapshot(
            selected = selection.selected,
            first = selection.first,
            offset = selection.offset,
            rows = config?.rows?.toString() ?: "1",
            columns = config?.cols?.toString() ?: "1",
            margin = config?.marginMm?.toString() ?: "0",
            isPortrait = config?.isLandscape?.not() ?: true,
            drawFrame = config?.drawFrame ?: false,
            scale = config?.scaleIndividually ?: false,
            fit = config?.fitIndividually ?: false,
            defaultPosition = layout.defaultPosition ?: defaultPosition
        )
    }

    fun clear() {
        selection = NO_SELECTION
        layout = NO_LAYOUT
    }

    private companion object {
        val NO_SELECTION = Selection(emptySet(), null, 0)
        val NO_LAYOUT = Layout(null, null)
    }
}
