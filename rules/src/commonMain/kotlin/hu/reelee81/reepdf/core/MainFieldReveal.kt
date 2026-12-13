package hu.reelee81.reepdf.core

object MainFieldReveal {
    fun scroll(top: Int, bottom: Int, visible: Int): Int = when {
        bottom > visible -> minOf(bottom - visible, maxOf(0, top))
        top < 0 -> maxOf(top, minOf(0, bottom - visible))
        else -> 0
    }

    fun position(start: Int, top: Int, bottom: Int, visible: Int): Int = start + scroll(top - start, bottom - start, visible)
}

class MainAutoScroll(private val from: Int, private val to: Int) {
    fun before(now: Int, maximum: Int): Int = if (now == minOf(to, maximum)) from else now
}
