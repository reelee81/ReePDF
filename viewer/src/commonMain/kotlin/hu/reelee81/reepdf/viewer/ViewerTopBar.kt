package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.viewer_back
import org.jetbrains.compose.resources.stringResource

internal class ViewerBarAction(
    val icon: ImageVector,
    val label: String,
    val tint: Color? = null,
    val checked: Boolean? = null,
    val onClick: () -> Unit
)

@Composable
internal fun ViewerTopBar(
    title: String,
    actions: List<ViewerBarAction>,
    colors: ReeColors,
    fontFamily: FontFamily,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val iconTint = ColorFilter.tint(colors.toolbarNavigationIconColor.default)
    val backLabel = stringResource(Res.string.viewer_back)
    val count = actions.size
    ViewerBarRow(modifier.fillMaxWidth().height(BAR_HEIGHT).background(colors.pdfViewerSbBgColor.default)) {
        Box(
            Modifier.barSpan(0f, ViewerTopBarLayout.BACK)
                .viewerTooltip(backLabel)
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onBack)
                .semantics { contentDescription = backLabel },
            contentAlignment = Alignment.Center
        ) {
            Image(rememberVectorPainter(ViewerIcons.arrowBack), null, Modifier.size(ICON_SIZE), colorFilter = iconTint)
        }
        BasicText(
            text = title,
            modifier = Modifier.barSpan(fill = false) { width ->
                ViewerTopBarLayout.TITLE_START..ViewerTopBarLayout.TITLE_START + ViewerTopBarLayout.titleWidth(count, width)
            },
            style = TextStyle(
                color = colors.toolbarTitleTextColor.default,
                fontSize = with(density) { TITLE_SIZE.toSp() },
                lineHeight = with(density) { TITLE_LINE_HEIGHT.toSp() },
                fontFamily = fontFamily,
                fontWeight = FontWeight.Normal,
                letterSpacing = TITLE_LETTER_SPACING
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        actions.forEachIndexed { index, action ->
            val checked = action.checked
            val press = if (checked == null) {
                Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = action.onClick)
            } else {
                Modifier.toggleable(checked, interactionSource = null, indication = null, role = Role.Switch) { action.onClick() }
            }
            ViewerBarCell(
                0f,
                ViewerTopBarLayout.STEP,
                Modifier.barSpan { width -> ViewerTopBarLayout.actionLeft(index, count, width)..ViewerTopBarLayout.actionRight(index, count, width) }
                    .viewerTooltip(action.label, center = (ViewerTopBarLayout.STEP / 2).dp)
                    .then(press)
                    .semantics { contentDescription = action.label }
            ) {
                val tint = action.tint?.let(ColorFilter::tint) ?: iconTint
                Image(rememberVectorPainter(action.icon), null, Modifier.size(ICON_SIZE), colorFilter = tint)
            }
        }
    }
}

internal object ViewerTopBarLayout {
    const val ICON = 24f
    const val GAP = 20f
    const val STEP = ICON + GAP
    const val EDGE = 16f
    const val BACK = (EDGE + ICON / 2) * 2
    const val TITLE_START = BACK / 2 + ICON / 2 + GAP

    fun actionCenter(index: Int, count: Int, width: Float): Float = width - EDGE - ICON / 2 - STEP * (count - 1 - index)

    fun actionLeft(index: Int, count: Int, width: Float): Float = actionCenter(index, count, width) - STEP / 2

    fun actionRight(index: Int, count: Int, width: Float): Float =
        if (index == count - 1) width else actionCenter(index, count, width) + STEP / 2

    fun titleEnd(count: Int, width: Float): Float =
        if (count == 0) width - EDGE else actionCenter(0, count, width) - ICON / 2 - GAP

    fun titleWidth(count: Int, width: Float): Float = (titleEnd(count, width) - TITLE_START).coerceAtLeast(0f)
}

private val BAR_HEIGHT = 56.dp
private val ICON_SIZE = ViewerTopBarLayout.ICON.dp
private val TITLE_SIZE = 20.dp
private val TITLE_LINE_HEIGHT = 24.dp
private val TITLE_LETTER_SPACING = 0.009375.em
