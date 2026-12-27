package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

internal enum class TextMenuAction {
    CUT, COPY, PASTE, SELECT_ALL;

    companion object {
        fun ofPage(isWholePage: Boolean): List<TextMenuAction> = if (isWholePage) listOf(COPY) else listOf(COPY, SELECT_ALL)

        fun ofTyped(anchor: Int, cursor: Int, length: Int, hasClip: Boolean): List<TextMenuAction> = buildList {
            if (anchor != cursor) {
                add(CUT)
                add(COPY)
            }
            if (hasClip) add(PASTE)
            if (min(anchor, cursor) > 0 || max(anchor, cursor) < length) add(SELECT_ALL)
        }
    }
}

@Composable
internal expect fun TextMenu(
    actions: List<TextMenuAction>,
    onAction: (TextMenuAction) -> Unit,
    apps: List<ViewerTextApp>,
    onApp: (ViewerTextApp) -> Unit,
    owner: Any,
    made: () -> Any?,
    content: () -> Rect?
)

@Composable
internal expect fun TextMenuClaim(owner: Any, isActive: Boolean, asked: Any?, made: Any?, touched: Any?)

internal expect fun Modifier.withoutTextApps(): Modifier

@Composable
internal expect fun WithoutTextClassifier(content: @Composable () -> Unit)

internal object TextMenuPlacement {
    val ROOM = 64.dp

    fun content(selection: Rect, area: Rect, handles: ViewerHandleReach, room: Float): Rect? {
        if (selection.right < area.left || selection.left > area.right || selection.bottom < area.top || selection.top > area.bottom) return null
        val shown = selection.intersect(area)
        val top = shown.top - handles.above
        val bottom = shown.bottom + handles.below
        return when {
            top - area.top >= room -> shown.copy(top = top, bottom = bottom)
            area.bottom - bottom >= room -> shown.copy(top = 0f, bottom = bottom)
            else -> shown.copy(top = area.top + room, bottom = max(bottom, area.top + room))
        }
    }
}
