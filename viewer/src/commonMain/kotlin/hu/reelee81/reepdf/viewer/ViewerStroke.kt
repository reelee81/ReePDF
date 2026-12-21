package hu.reelee81.reepdf.viewer

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class ViewerStrokeBuilder(private val minDistance: Float) {
    private val xs = ArrayList<Float>()
    private val ys = ArrayList<Float>()

    val size: Int
        get() = xs.size

    fun points(): FloatArray = FloatArray(xs.size * 2) { if (it % 2 == 0) xs[it / 2] else ys[it / 2] }

    fun add(x: Float, y: Float): Boolean {
        if (xs.isNotEmpty() && hypot(x - xs.last(), y - ys.last()) < minDistance) return false
        xs += x
        ys += y
        return true
    }

    fun finish(x: Float, y: Float) {
        if (xs.isEmpty() || x != xs.last() || y != ys.last()) {
            xs += x
            ys += y
        }
    }

    fun path(): ViewerMarkPath {
        val count = xs.size
        require(count > 0) { "The stroke has no points" }
        if (count <= 2) {
            val last = count - 1
            return ViewerMarkPath(
                byteArrayOf(ViewerMarkPath.MOVE, ViewerMarkPath.LINE),
                floatArrayOf(xs[0], ys[0], xs[last], ys[last])
            )
        }
        val verbs = ByteArray(count)
        val points = FloatArray(2 + (count - 2) * 6 + 2)
        verbs[0] = ViewerMarkPath.MOVE
        points[0] = xs[0]
        points[1] = ys[0]
        var startX = xs[0]
        var startY = ys[0]
        var offset = 2
        for (index in 1 until count - 1) {
            val controlX = xs[index]
            val controlY = ys[index]
            val endX = (xs[index] + xs[index + 1]) / 2
            val endY = (ys[index] + ys[index + 1]) / 2
            verbs[index] = ViewerMarkPath.CUBIC
            points[offset] = startX + 2f / 3f * (controlX - startX)
            points[offset + 1] = startY + 2f / 3f * (controlY - startY)
            points[offset + 2] = endX + 2f / 3f * (controlX - endX)
            points[offset + 3] = endY + 2f / 3f * (controlY - endY)
            points[offset + 4] = endX
            points[offset + 5] = endY
            offset += 6
            startX = endX
            startY = endY
        }
        verbs[count - 1] = ViewerMarkPath.LINE
        points[offset] = xs[count - 1]
        points[offset + 1] = ys[count - 1]
        return ViewerMarkPath(verbs, points)
    }
}

internal object ViewerMarkHit {
    private const val CURVE_STEPS = 8

    fun hits(kind: ViewerMarkKind, path: ViewerMarkPath, width: Float, x: Float, y: Float, tolerance: Float): Boolean {
        val polygons = flatten(path)
        if (kind.fills) {
            return polygons.any { inside(it, x, y) || distance(it, x, y, closed = true) <= tolerance }
        }
        val reach = width / 2 + tolerance
        return polygons.any { distance(it, x, y, closed = false) <= reach }
    }

    fun within(clip: FloatArray?, x: Float, y: Float, tolerance: Float): Boolean =
        clip == null || (x >= clip[0] - tolerance && x <= clip[2] + tolerance && y >= clip[1] - tolerance && y <= clip[3] + tolerance)

    fun sweep(fromX: Float, fromY: Float, toX: Float, toY: Float, step: Float): List<Pair<Float, Float>> {
        val length = hypot(toX - fromX, toY - fromY)
        val count = max(1, (length / max(step, 0.001f)).toInt() + 1)
        return (1..count).map { index ->
            val t = index.toFloat() / count
            (fromX + (toX - fromX) * t) to (fromY + (toY - fromY) * t)
        }
    }

    fun flatten(path: ViewerMarkPath): List<FloatArray> {
        val polygons = ArrayList<FloatArray>()
        var current = ArrayList<Float>()
        var index = 0
        fun finish() {
            if (current.isNotEmpty()) polygons += current.toFloatArray()
            current = ArrayList()
        }
        val p = path.points
        for (verb in path.verbs) {
            when (verb) {
                ViewerMarkPath.MOVE -> {
                    finish()
                    current += p[index]
                    current += p[index + 1]
                }
                ViewerMarkPath.LINE -> {
                    current += p[index]
                    current += p[index + 1]
                }
                ViewerMarkPath.CUBIC -> {
                    val x0 = if (current.size >= 2) current[current.size - 2] else p[index]
                    val y0 = if (current.size >= 2) current[current.size - 1] else p[index + 1]
                    for (step in 1..CURVE_STEPS) {
                        val t = step.toFloat() / CURVE_STEPS
                        val u = 1 - t
                        val a = u * u * u
                        val b = 3 * u * u * t
                        val c = 3 * u * t * t
                        val d = t * t * t
                        current += a * x0 + b * p[index] + c * p[index + 2] + d * p[index + 4]
                        current += a * y0 + b * p[index + 1] + c * p[index + 3] + d * p[index + 5]
                    }
                }
                ViewerMarkPath.CLOSE -> finish()
            }
            index += ViewerMarkPath.pointsOf(verb)
        }
        finish()
        return polygons
    }

    fun seen(kind: ViewerMarkKind, path: ViewerMarkPath, width: Float, clip: FloatArray): FloatArray? {
        val seen = Seen(clip)
        for (points in flatten(path)) if (kind.fills) seen.polygon(points) else seen.stroke(points, width / 2)
        return seen.box
    }

    private class Seen(private val clip: FloatArray) {
        private val area = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

        val box: FloatArray?
            get() = area.takeIf { it[0] <= it[2] }

        fun polygon(points: FloatArray) {
            for (index in points.indices step 2) edge(points, index, (index + 2) % points.size)
            for (x in floatArrayOf(clip[0], clip[2])) {
                for (y in floatArrayOf(clip[1], clip[3])) if (inside(points, x, y)) include(x, y, x, y)
            }
        }

        fun stroke(points: FloatArray, reach: Float) {
            val last = points.size - 2
            for (from in 0..max(last - 2, 0) step 2) line(points, from, min(from + 2, last), reach)
        }

        private fun line(points: FloatArray, from: Int, to: Int, reach: Float) {
            val ax = points[from]
            val ay = points[from + 1]
            val bx = points[to]
            val by = points[to + 1]
            val left = min(ax, bx) - reach
            val top = min(ay, by) - reach
            val right = max(ax, bx) + reach
            val bottom = max(ay, by) + reach
            if (right <= clip[0] || left >= clip[2] || bottom <= clip[1] || top >= clip[3]) return
            if (left >= clip[0] && right <= clip[2] && top >= clip[1] && bottom <= clip[3]) {
                include(left, top, right, bottom)
                return
            }
            disk(ax, ay, reach)
            disk(bx, by, reach)
            val length = hypot(bx - ax, by - ay)
            if (length == 0f) return
            val x = (ay - by) / length * reach
            val y = (bx - ax) / length * reach
            polygon(floatArrayOf(ax + x, ay + y, bx + x, by + y, bx - x, by - y, ax - x, ay - y))
        }

        private fun disk(x: Float, y: Float, reach: Float) {
            val besideX = max(max(clip[0] - x, x - clip[2]), 0f)
            val besideY = max(max(clip[1] - y, y - clip[3]), 0f)
            if (besideX * besideX + besideY * besideY >= reach * reach) return
            val halfWidth = sqrt(reach * reach - besideY * besideY)
            val halfHeight = sqrt(reach * reach - besideX * besideX)
            include(max(clip[0], x - halfWidth), max(clip[1], y - halfHeight), min(clip[2], x + halfWidth), min(clip[3], y + halfHeight))
        }

        private fun edge(points: FloatArray, from: Int, to: Int) {
            var enter = 0f
            var leave = 1f
            for (axis in 0..1) {
                val start = points[from + axis]
                val length = points[to + axis] - start
                if (length == 0f) {
                    if (start < clip[axis] || start > clip[axis + 2]) return
                    continue
                }
                val first = (clip[axis] - start) / length
                val second = (clip[axis + 2] - start) / length
                enter = max(enter, min(first, second))
                leave = min(leave, max(first, second))
            }
            if (enter > leave) return
            for (t in floatArrayOf(enter, leave)) {
                val x = points[from] + (points[to] - points[from]) * t
                val y = points[from + 1] + (points[to + 1] - points[from + 1]) * t
                include(x, y, x, y)
            }
        }

        private fun include(left: Float, top: Float, right: Float, bottom: Float) {
            area[0] = min(area[0], left)
            area[1] = min(area[1], top)
            area[2] = max(area[2], right)
            area[3] = max(area[3], bottom)
        }
    }

    private fun distance(points: FloatArray, x: Float, y: Float, closed: Boolean): Float {
        val count = points.size / 2
        if (count == 1) return hypot(points[0] - x, points[1] - y)
        var best = Float.MAX_VALUE
        val segments = if (closed) count else count - 1
        for (index in 0 until segments) {
            val next = (index + 1) % count
            best = min(best, segment(points[index * 2], points[index * 2 + 1], points[next * 2], points[next * 2 + 1], x, y))
        }
        return best
    }

    private fun segment(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
        return hypot(ax + t * dx - x, ay + t * dy - y)
    }

    private fun inside(points: FloatArray, x: Float, y: Float): Boolean {
        val count = points.size / 2
        if (count < 3) return false
        var inside = false
        var previous = count - 1
        for (index in 0 until count) {
            val xi = points[index * 2]
            val yi = points[index * 2 + 1]
            val xj = points[previous * 2]
            val yj = points[previous * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            previous = index
        }
        return inside
    }
}
