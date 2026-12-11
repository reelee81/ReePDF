package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun MainPanelButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    style: MainPanelStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectPressedLookAsState()
    val colors = style.viewerColors
    val fill = when {
        !enabled -> colors.panelButton.of(ReeColorState.DISABLED)
        pressed -> colors.panelButton.of(ReeColorState.PRESSED)
        else -> colors.panelButton.default
    }
    val tint = if (enabled) colors.panelButtonIcon.default else colors.panelButtonIcon.of(ReeColorState.DISABLED)
    Box(
        modifier.viewerTooltip(label, yieldsToScroll = true)
            .semantics { contentDescription = label }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(vertical = INSET)
            .background(fill, RoundedCornerShape(RADIUS)),
        contentAlignment = Alignment.Center
    ) {
        Image(rememberVectorPainter(icon), null, colorFilter = ColorFilter.tint(tint))
    }
}

private val INSET = 4.dp
private val RADIUS = 8.dp
