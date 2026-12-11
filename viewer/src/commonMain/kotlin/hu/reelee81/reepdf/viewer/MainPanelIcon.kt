package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

enum class MainIconSide { START, END }

@Composable
fun MainPanelIcon(
    icon: ImageVector,
    label: String,
    tint: Color,
    side: MainIconSide,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier.viewerTooltip(label, yieldsToScroll = true)
            .semantics { contentDescription = label }
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            ),
        contentAlignment = if (side == MainIconSide.START) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(tint))
    }
}

@Composable
fun MainPanelCheck(checked: Boolean, label: String, style: MainPanelStyle, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val colors = style.viewerColors.check
    Image(
        rememberVectorPainter(if (checked) ViewerIcons.checkOn else ViewerIcons.checkOff),
        null,
        modifier.semantics { contentDescription = label }
            .toggleable(checked, interactionSource = null, indication = null, role = Role.Checkbox) { onToggle() },
        colorFilter = ColorFilter.tint(if (checked) colors.of(ReeColorState.CHECKED) else colors.default)
    )
}
