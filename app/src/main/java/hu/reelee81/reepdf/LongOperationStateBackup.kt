package hu.reelee81.reepdf

import androidx.recyclerview.widget.RecyclerView
import hu.reelee81.reepdf.core.NupConfig

class LongOperationStateBackup {
    class Snapshot(
        val selected: Set<Int>,
        val thumbFirst: Int,
        val thumbOffset: Int,
        val rows: String,
        val columns: String,
        val margin: String,
        val isPortrait: Boolean,
        val drawFrame: Boolean,
        val scale: Boolean,
        val fit: Boolean,
        val defaultPosition: Int
    )

    private var selected: Set<Int> = emptySet()
    private var thumbFirst = RecyclerView.NO_POSITION
    private var thumbOffset = 0
    private var layout: NupConfig? = null
    private var defaultPosition: Int? = null

    @Synchronized
    fun saveSelection(selected: Collection<Int>, firstPos: Int, topOffset: Int) {
        this.selected = selected.toSet()
        thumbFirst = firstPos
        thumbOffset = topOffset
    }

    @Synchronized
    fun saveLayout(cfg: NupConfig, defaultPosition: Int) {
        layout = cfg
        this.defaultPosition = defaultPosition
    }

    @Synchronized
    fun read(defaultPosition: Int): Snapshot {
        val cfg = layout
        return Snapshot(
            selected = selected,
            thumbFirst = thumbFirst,
            thumbOffset = thumbOffset,
            rows = cfg?.rows?.toString() ?: "1",
            columns = cfg?.cols?.toString() ?: "1",
            margin = cfg?.marginMm?.toString() ?: "0",
            isPortrait = cfg?.isLandscape?.not() ?: true,
            drawFrame = cfg?.drawFrame ?: false,
            scale = cfg?.scaleIndividually ?: false,
            fit = cfg?.fitIndividually ?: false,
            defaultPosition = this.defaultPosition ?: defaultPosition
        )
    }

    @Synchronized
    fun clear() {
        selected = emptySet()
        thumbFirst = RecyclerView.NO_POSITION
        thumbOffset = 0
        layout = null
        defaultPosition = null
    }
}
