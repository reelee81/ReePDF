package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.ImageBitmap

interface MainThumbnailRenderer {
    fun request(key: String, page: Int)
    fun isPending(key: String): Boolean
    fun hasFailed(key: String): Boolean
    fun image(key: String): ImageBitmap?
    fun retainOnly(keys: Set<String>)
    fun focus(keys: List<String>)
    fun cancelAll()
    fun closeDocuments()
    fun clear()
    fun shutdown()
}

class MainThumbnailLook(val key: String, val group: Int, val image: ImageBitmap?, val pending: Boolean)

class MainThumbnails internal constructor(
    private val list: MainScreenList,
    private val renderer: MainThumbnailRenderer,
    private val listShell: MainListShell
) {
    private var document = "init"
    private var resets = 0
    private var paused = false
    private var stopped = false

    internal var arrived: ((String) -> Unit)? = null

    internal val isStopped: Boolean
        get() = stopped

    fun key(slot: Int): String = keyOf(list.group(slot))

    fun look(group: Int): MainThumbnailLook {
        val key = keyOf(group)
        val pending = renderer.isPending(key)
        return MainThumbnailLook(key, group, renderer.image(key), pending)
    }

    fun request(look: MainThumbnailLook) = request(look.key, look.group)

    fun image(key: String): ImageBitmap? = renderer.image(key)

    fun isPending(key: String): Boolean = renderer.isPending(key)

    fun hasFailed(key: String): Boolean = renderer.hasFailed(key)

    fun requestFirst() {
        val shown = listShell.visible()
        prefetch(window(shown?.first ?: 0, shown?.last ?: 0))
    }

    fun requestShown() {
        val shown = listShell.visible() ?: return
        prefetch(window(shown.first, shown.last))
    }

    fun finished(key: String, image: ImageBitmap?) {
        if (image != null) listShell.arrived(key, image)
        arrived?.invoke(key)
    }

    internal fun isReady(key: String): Boolean = renderer.image(key) != null

    internal fun window(first: Int, last: Int): IntRange =
        (first - AROUND).coerceAtLeast(0)..(last + AROUND).coerceAtMost(list.count - 1)

    internal fun prefetch(range: IntRange) {
        if (paused) return
        val count = list.count
        val start = range.first.coerceAtLeast(0)
        val end = range.last.coerceAtMost(count - 1)
        if (start > end) return

        val keptStart = (start - KEPT).coerceAtLeast(0)
        val keptEnd = (end + KEPT).coerceAtMost(count - 1)
        val kept = HashSet<String>()
        for (slot in keptStart..keptEnd) kept += key(slot)

        renderer.retainOnly(kept)
        renderer.focus((start..end).map(::key))

        for (slot in start..end) {
            if (paused) break
            val group = list.group(slot)
            val key = keyOf(group)
            if (renderer.isPending(key) || renderer.hasFailed(key)) continue
            if (renderer.image(key) != null) continue
            request(key, group)
        }
    }

    internal fun pause() {
        paused = true
        renderer.cancelAll()
    }

    internal fun resume() {
        paused = false
    }

    internal fun stop() {
        stopped = true
        renderer.closeDocuments()
    }

    internal fun start() {
        stopped = false
    }

    internal fun reset(reason: String) {
        val wasPaused = paused
        paused = true
        renderer.closeDocuments()
        listShell.thumbnailsReset()
        renderer.clear()
        document = "$reason|${++resets}"
        paused = wasPaused
    }

    internal fun close() {
        paused = true
        renderer.shutdown()
    }

    private fun keyOf(group: Int): String = "$document|$group"

    private fun request(key: String, group: Int) {
        if (stopped) return
        renderer.request(key, group)
    }

    private companion object {
        const val AROUND = 4
        const val KEPT = 6
    }
}
