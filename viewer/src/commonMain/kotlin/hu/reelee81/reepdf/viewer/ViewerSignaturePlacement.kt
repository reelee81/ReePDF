package hu.reelee81.reepdf.viewer

import kotlin.math.hypot

class ViewerFramedMark internal constructor(
    val mark: ViewerMark,
    internal val saved: Set<ViewerEditSession.SavedRef>,
    internal val added: ViewerMark = mark
) {
    val box: FloatArray = boxOf(mark)
    val body: FloatArray = if (mark.kind.stretches) ViewerSignaturePlacement.box(mark.path, mark.width) else box

    companion object {
        fun boxOf(mark: ViewerMark): FloatArray =
            if (mark.kind.formMark) ViewerFormMarks.box(mark) else ViewerSignaturePlacement.box(mark.path, mark.width)
    }
}

internal enum class ViewerFrameGrip {
    MOVE,
    CORNER,
    WIDTH,
    HEIGHT;

    val horizontal: Boolean
        get() = this != HEIGHT

    val vertical: Boolean
        get() = this != WIDTH
}

internal object ViewerSignaturePlacement {
    const val MIN_SIDE = 14.173229f
    private const val HALF = 0.5f
    private const val MOVING_SHARE = 0.75f

    fun box(path: ViewerMarkPath, width: Float): FloatArray = box(path.points, width)

    fun box(points: FloatArray, width: Float): FloatArray {
        val box = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        for (index in points.indices step 2) {
            box[0] = minOf(box[0], points[index])
            box[1] = minOf(box[1], points[index + 1])
            box[2] = maxOf(box[2], points[index])
            box[3] = maxOf(box[3], points[index + 1])
        }
        val reach = width / 2
        return floatArrayOf(box[0] - reach, box[1] - reach, box[2] + reach, box[3] + reach)
    }

    fun framed(box: FloatArray, margin: Float): FloatArray = floatArrayOf(box[0] - margin, box[1] - margin, box[2] + margin, box[3] + margin)

    fun holds(outer: FloatArray, inner: FloatArray): Boolean =
        inner[0] >= outer[0] && inner[1] >= outer[1] && inner[2] <= outer[2] && inner[3] <= outer[3]

    fun covers(areas: List<FloatArray>, box: FloatArray): Boolean {
        fun edges(axis: Int): List<Float> =
            (areas.flatMap { listOf(it[axis], it[axis + 2]) } + box[axis] + box[axis + 2]).filter { it >= box[axis] && it <= box[axis + 2] }.distinct().sorted()
        val (xs, ys) = edges(0) to edges(1)
        return xs.zipWithNext().all { (left, right) ->
            ys.zipWithNext().all { (top, bottom) -> areas.any { holds(it, floatArrayOf(left, top, right, bottom)) } }
        }
    }

    fun inside(box: FloatArray, point: ViewerTextPoint, tolerance: Float): Boolean =
        point.x >= box[0] - tolerance && point.x <= box[2] + tolerance && point.y >= box[1] - tolerance && point.y <= box[3] + tolerance

    fun onHandle(box: FloatArray, point: ViewerTextPoint, reach: Float): Boolean = hypot(point.x - box[2], point.y - box[3]) <= reach

    fun gripAt(frame: FloatArray, point: ViewerTextPoint, reach: Float, tolerance: Float, stretches: Boolean): ViewerFrameGrip? {
        val moves = ViewerFrameGrip.MOVE.takeIf { inside(frame, point, tolerance) }
        if (!stretches) return if (onHandle(frame, point, reach)) ViewerFrameGrip.CORNER else moves
        val x = (point.x - frame[0]) / (frame[2] - frame[0])
        val y = (point.y - frame[1]) / (frame[3] - frame[1])
        if (moves != null && x <= MOVING_SHARE && y <= MOVING_SHARE) return moves
        val right = x > HALF
        val below = y > HALF
        val grip = when {
            right && below -> ViewerFrameGrip.CORNER
            right -> ViewerFrameGrip.WIDTH
            below -> ViewerFrameGrip.HEIGHT
            else -> return moves
        }
        val distance = hypot(point.x - frame[if (right) 2 else 0], point.y - frame[if (below) 3 else 1])
        return if (distance <= reach) grip else moves
    }

    fun place(signature: ViewerSignature, color: Int, page: Int, point: ViewerTextPoint, pageWidth: Float, pageHeight: Float): ViewerMark {
        val bounds = signature.bounds()
        val boundsWidth = bounds[2] - bounds[0]
        val boundsHeight = bounds[3] - bounds[1]
        val fit = minOf(1f, pageWidth / (boundsWidth * ViewerSignature.PAD_WIDTH_ON_PAGE), pageHeight / (boundsHeight * ViewerSignature.PAD_WIDTH_ON_PAGE))
        val scale = ViewerSignature.PAD_WIDTH_ON_PAGE * fit
        val width = boundsWidth * scale
        val height = boundsHeight * scale
        val left = within(point.x - width / 2, 0f, pageWidth - width)
        val top = within(point.y - height / 2, 0f, pageHeight - height)
        val path = signature.path(scale, left - bounds[0] * scale, top - bounds[1] * scale)
        return ViewerMark(page, ViewerMarkKind.SIGNATURE, color, signature.width * fit, path)
    }

    fun moved(mark: ViewerMark, box: FloatArray, dx: Float, dy: Float, pageWidth: Float, pageHeight: Float): ViewerMark =
        shifted(mark, within(dx, -box[0], pageWidth - box[2]), within(dy, -box[1], pageHeight - box[3]))

    fun intoPage(mark: ViewerMark, body: FloatArray, at: ViewerTextPoint, pageWidth: Float, pageHeight: Float): ViewerMark {
        val width = body[2] - body[0]
        val height = body[3] - body[1]
        if (width <= pageWidth + ViewerMarkPath.SAME_PLACE && height <= pageHeight + ViewerMarkPath.SAME_PLACE) return mark
        val least = when {
            mark.kind.stretches -> 0f
            mark.kind.formMark -> ViewerFormMarks.MIN_SIZE / ViewerFormMarks.size(mark)
            else -> MIN_SIDE / maxOf(width, height)
        }
        val factor = maxOf(minOf(pageWidth / width, pageHeight / height), least)
        if (factor >= 1f) return mark
        val shrunk = FloatArray(body.size) { index ->
            val center = if (index % 2 == 0) at.x else at.y
            center + (body[index] - center) * factor
        }
        return moved(scaled(mark, at.x, at.y, factor), shrunk, 0f, 0f, pageWidth, pageHeight)
    }

    private fun shifted(mark: ViewerMark, dx: Float, dy: Float): ViewerMark {
        val points = mark.path.points
        val shifted = FloatArray(points.size) { if (it % 2 == 0) points[it] + dx else points[it] + dy }
        return ViewerMark(
            mark.page, mark.kind, mark.color, mark.width, ViewerMarkPath(mark.path.verbs, shifted), mark.text?.let { ViewerTypedPlacement.shifted(it, dx, dy) }
        )
    }

    fun resized(mark: ViewerMark, box: FloatArray, point: ViewerTextPoint, pageWidth: Float, pageHeight: Float): ViewerMark {
        val left = box[0]
        val top = box[1]
        val width = box[2] - left
        val height = box[3] - top
        if (width <= 0f || height <= 0f) return mark
        val wanted = ((point.x - left) * width + (point.y - top) * height) / (width * width + height * height)
        val factor = factorWithin(wanted, MIN_SIDE / maxOf(width, height), minOf((pageWidth - left) / width, (pageHeight - top) / height))
        return scaled(mark, left, top, factor)
    }

    fun factorWithin(wanted: Float, smallest: Float, largest: Float): Float =
        if (largest < smallest) minOf(smallest, maxOf(largest, 1f)) else wanted.coerceIn(smallest, largest)

    fun scaled(mark: ViewerMark, left: Float, top: Float, factor: Float): ViewerMark {
        val points = mark.path.points
        val scaled = FloatArray(points.size) { if (it % 2 == 0) left + (points[it] - left) * factor else top + (points[it] - top) * factor }
        return ViewerMark(mark.page, mark.kind, mark.color, mark.width * factor, ViewerMarkPath(mark.path.verbs, scaled))
    }

    private fun within(value: Float, low: Float, high: Float): Float = if (high < low) low else value.coerceIn(low, high)
}
