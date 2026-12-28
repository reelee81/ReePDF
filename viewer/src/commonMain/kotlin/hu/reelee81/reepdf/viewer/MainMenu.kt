package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.core.MainMenuItem
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.about_app
import hu.reelee81.reepdf.viewer.resources.allow_notifications
import hu.reelee81.reepdf.viewer.resources.allow_notifications_turned_off
import hu.reelee81.reepdf.viewer.resources.battery_optimization
import hu.reelee81.reepdf.viewer.resources.load_settings_from_storage
import hu.reelee81.reepdf.viewer.resources.save_settings_to_storage
import hu.reelee81.reepdf.viewer.resources.theme_dark
import hu.reelee81.reepdf.viewer.resources.theme_light
import hu.reelee81.reepdf.viewer.resources.theme_phone
import org.jetbrains.compose.resources.StringResource

object MainMenuTags {
    const val PANEL = "main_menu"
}

@Composable
internal fun MainMenu(menu: MainScreenMenu, colors: ViewerColors, fontFamily: FontFamily) {
    val text = dialogTextStyle(TEXT_SIZE, colors.listText, fontFamily).copy(textAlign = TextAlign.Start)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        Box(Modifier.fillMaxSize().pointerInput(menu) { closeOnTouch(menu::close) })
        Column(
            Modifier.padding(DIALOG_EDGE)
                .testTag(MainMenuTags.PANEL)
                .widthIn(min = MIN_WIDTH)
                .width(IntrinsicSize.Max)
                .viewerShadow(PANEL_SHAPE, ViewerShadow.WIDE)
                .clip(PANEL_SHAPE)
                .background(colors.popupBackground)
                .pointerInput(Unit) { detectTapGestures { } }
                .dialogScroll(rememberDialogScroll(), colors.listText, PANEL_PADDING)
                .padding(PANEL_PADDING)
        ) {
            MainMenuItem.GROUPS.forEachIndexed { index, group ->
                if (index > 0) {
                    Box(Modifier.padding(vertical = LINE_GAP).fillMaxWidth().height(LINE).background(colors.chooserLine))
                }
                for (item in group) MenuRow(item, menu, colors, text)
            }
        }
    }
}

@Composable
private fun MenuRow(item: MainMenuItem, menu: MainScreenMenu, colors: ViewerColors, text: TextStyle) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectPressedLookAsState()
    val choose = { menu.choose(item) }
    val chosen = item.theme == menu.theme
    val marked = item == MainMenuItem.NOTIFICATIONS && menu.notificationsOff
    val turnedOff = stringResource(Res.string.allow_notifications_turned_off)
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .background(if (pressed) colors.pressedBackground else Color.Transparent)
            .then(
                if (item.theme == null) Modifier.clickable(interactionSource = interaction, indication = null, onClick = choose)
                else Modifier.selectable(chosen, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = choose)
            )
            .padding(horizontal = SIDE, vertical = ROW_PADDING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = stringResource(label(item)),
            modifier = Modifier.weight(1f, fill = chosen)
                .then(if (marked) Modifier.clearAndSetSemantics { contentDescription = turnedOff } else Modifier),
            style = text
        )
        if (chosen) MenuMark(ViewerIcons.check, colors.signatureCheck)
        if (marked) MenuMark(ViewerIcons.exclamation, colors.menuMark)
    }
}

@Composable
private fun MenuMark(icon: ImageVector, color: Color) {
    Image(rememberVectorPainter(icon), null, Modifier.padding(start = MARK_GAP).size(MARK_SIZE), colorFilter = ColorFilter.tint(color))
}

private fun label(item: MainMenuItem): StringResource = when (item) {
    MainMenuItem.THEME_LIGHT -> Res.string.theme_light
    MainMenuItem.THEME_DARK -> Res.string.theme_dark
    MainMenuItem.THEME_SYSTEM -> Res.string.theme_phone
    MainMenuItem.BATTERY_OPTIMIZATION -> Res.string.battery_optimization
    MainMenuItem.NOTIFICATIONS -> Res.string.allow_notifications
    MainMenuItem.SAVE_SETTINGS -> Res.string.save_settings_to_storage
    MainMenuItem.LOAD_SETTINGS -> Res.string.load_settings_from_storage
    MainMenuItem.ABOUT -> Res.string.about_app
}

private val TEXT_SIZE = 14.dp
private val MIN_WIDTH = 196.dp
private val PANEL_PADDING = PaddingValues(vertical = 6.dp)
private val ROW_HEIGHT = 48.dp
private val ROW_PADDING = 8.dp
private val SIDE = 16.dp
private val LINE = 1.dp
private val LINE_GAP = 4.dp
private val MARK_GAP = 8.dp
private val MARK_SIZE = 24.dp
