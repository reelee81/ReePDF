package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.about_contact
import hu.reelee81.reepdf.viewer.resources.about_license
import hu.reelee81.reepdf.viewer.resources.about_privacy
import hu.reelee81.reepdf.viewer.resources.about_readme
import hu.reelee81.reepdf.viewer.resources.about_source
import hu.reelee81.reepdf.viewer.resources.about_third_party
import hu.reelee81.reepdf.viewer.resources.allow_notifications
import hu.reelee81.reepdf.viewer.resources.allow_notifications_text
import hu.reelee81.reepdf.viewer.resources.app_name
import hu.reelee81.reepdf.viewer.resources.battery_optimization
import hu.reelee81.reepdf.viewer.resources.battery_optimization_text
import hu.reelee81.reepdf.viewer.resources.cancel_text
import hu.reelee81.reepdf.viewer.resources.exit_app_question
import hu.reelee81.reepdf.viewer.resources.exit_text
import hu.reelee81.reepdf.viewer.resources.import_warning_earlier_revision
import hu.reelee81.reepdf.viewer.resources.import_warning_missing_content
import hu.reelee81.reepdf.viewer.resources.import_warning_skipped_pages
import hu.reelee81.reepdf.viewer.resources.import_warnings_title
import hu.reelee81.reepdf.viewer.resources.max_coordinates_x_y_mm
import hu.reelee81.reepdf.viewer.resources.ok_text
import hu.reelee81.reepdf.viewer.resources.position_bottom_center
import hu.reelee81.reepdf.viewer.resources.position_bottom_left
import hu.reelee81.reepdf.viewer.resources.position_bottom_right
import hu.reelee81.reepdf.viewer.resources.position_center
import hu.reelee81.reepdf.viewer.resources.position_middle_left
import hu.reelee81.reepdf.viewer.resources.position_middle_right
import hu.reelee81.reepdf.viewer.resources.position_on_page
import hu.reelee81.reepdf.viewer.resources.position_top_center
import hu.reelee81.reepdf.viewer.resources.position_top_left
import hu.reelee81.reepdf.viewer.resources.position_top_right
import hu.reelee81.reepdf.viewer.resources.signature_image_too_large
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun MainDialogLayer(dialogs: MainScreenDialogs, fontFamily: FontFamily, mainPanelWidth: Dp) {
    val dark = isSystemInDarkTheme()
    val style = MainDialogStyle(
        colors = if (dark) ReeColors.dark else ReeColors.light,
        viewerColors = if (dark) ViewerColors.dark else ViewerColors.light,
        palette = if (dark) ReePalette.dark else ReePalette.light,
        fontFamily = fontFamily,
        mainPanelWidth = mainPanelWidth
    )
    MainDialogWarmUp(fontFamily)
    for (dialog in dialogs.shown) {
        key(dialog) {
            when (dialog) {
                MainScreenDialog.ExitApp -> ExitQuestion(dialogs, style)
                is MainScreenDialog.MaxCoordinates -> MaxCoordinates(dialog, dialogs, style)
                is MainScreenDialog.ImportWarnings -> ImportWarnings(dialog, dialogs, style)
                MainScreenDialog.BatteryOptimization -> BatteryOptimization(dialogs, style)
                MainScreenDialog.Notifications -> Notifications(dialogs, style)
                MainScreenDialog.About -> About(dialogs, style)
                is MainScreenDialog.Position -> Position(dialog, dialogs, style)
            }
        }
    }
}

@Composable
private fun MainDialogWarmUp(fontFamily: FontFamily) {
    val measurer = rememberTextMeasurer()
    val question = stringResource(Res.string.exit_app_question)
    val button = stringResource(Res.string.cancel_text)
    val text = dialogTextStyle(QUESTION_SIZE, Color.Unspecified, fontFamily)
    LaunchedEffect(measurer, question, button, text) {
        measurer.measure(question, text)
        measurer.measure(button, text.copy(fontWeight = FontWeight.Medium))
    }
}

private class MainDialogStyle(
    val colors: ReeColors,
    val viewerColors: ViewerColors,
    val palette: ReePalette,
    val fontFamily: FontFamily,
    val mainPanelWidth: Dp
)

@Composable
private fun MainDialogFrame(
    kind: MainDialog,
    dialogs: MainScreenDialogs,
    style: MainDialogStyle,
    content: @Composable ColumnScope.() -> Unit
) {
    ViewerDialog(
        colors = style.colors,
        overlayColor = style.palette.dialogOverlayBackgroundColor,
        mainPanelWidth = style.mainPanelWidth,
        onOutside = { dialogs.close(kind) },
        content = content
    )
}

@Composable
private fun ColumnScope.MainText(text: String, size: Dp, style: MainDialogStyle, padding: PaddingValues, margin: PaddingValues) {
    ViewerDialogText(text, size, style.colors.normalTextColor.default, style.fontFamily, padding, margin)
}

@Composable
private fun MainButtons(style: MainDialogStyle, vararg buttons: ViewerDialogButton) {
    ViewerDialogButtons(buttons.toList(), style.colors, style.fontFamily)
}

@Composable
private fun ExitQuestion(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    MainDialogFrame(MainDialog.EXIT_APP, dialogs, style) {
        MainText(stringResource(Res.string.exit_app_question), QUESTION_SIZE, style, QUESTION_PADDING, QUESTION_MARGIN)
        MainButtons(
            style,
            ViewerDialogButton(stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.EXIT_APP) }),
            ViewerDialogButton(stringResource(Res.string.exit_text), dialogs::exit)
        )
    }
}

@Composable
private fun MaxCoordinates(dialog: MainScreenDialog.MaxCoordinates, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val coordinates = stringResource(Res.string.max_coordinates_x_y_mm, dialog.x, dialog.y)
    val text = if (dialog.imageTooLarge) "${stringResource(Res.string.signature_image_too_large)}\n$coordinates" else coordinates
    MainDialogFrame(MainDialog.MAX_COORDINATES, dialogs, style) {
        MainText(text, COORDINATES_SIZE, style, COORDINATES_PADDING, QUESTION_MARGIN)
        MainButtons(style, ViewerDialogButton(stringResource(Res.string.ok_text), { dialogs.close(MainDialog.MAX_COORDINATES) }))
    }
}

@Composable
private fun ImportWarnings(dialog: MainScreenDialog.ImportWarnings, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val lines = dialog.lines.map { line ->
        when (line.kind) {
            MainWarningKind.SKIPPED_PAGES -> pluralStringResource(Res.plurals.import_warning_skipped_pages, line.pages, line.name, line.pages)
            MainWarningKind.MISSING_CONTENT -> stringResource(Res.string.import_warning_missing_content, line.name)
            MainWarningKind.EARLIER_REVISION -> stringResource(Res.string.import_warning_earlier_revision, line.name)
        }
    }
    MainDialogFrame(MainDialog.IMPORT_WARNINGS, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.import_warnings_title), style.colors, style.fontFamily)
        MainText(lines.joinToString("\n\n"), BODY_SIZE, style, BODY_PADDING, BODY_MARGIN)
        MainButtons(style, ViewerDialogButton(stringResource(Res.string.ok_text), { dialogs.close(MainDialog.IMPORT_WARNINGS) }))
    }
}

@Composable
private fun BatteryOptimization(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    MainDialogFrame(MainDialog.BATTERY_OPTIMIZATION, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.battery_optimization), style.colors, style.fontFamily)
        MainText(stringResource(Res.string.battery_optimization_text), BODY_SIZE, style, BODY_PADDING, BODY_MARGIN)
        MainButtons(
            style,
            ViewerDialogButton(stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.BATTERY_OPTIMIZATION) }),
            ViewerDialogButton(stringResource(Res.string.ok_text), dialogs::openBatterySettings)
        )
    }
}

@Composable
private fun Notifications(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    MainDialogFrame(MainDialog.NOTIFICATIONS, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.allow_notifications), style.colors, style.fontFamily)
        MainText(stringResource(Res.string.allow_notifications_text), BODY_SIZE, style, BODY_PADDING, BODY_MARGIN)
        MainButtons(
            style,
            ViewerDialogButton(stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.NOTIFICATIONS) }),
            ViewerDialogButton(stringResource(Res.string.ok_text), dialogs::openNotificationSettings)
        )
    }
}

@Composable
private fun About(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val text = dialogTextStyle(BODY_SIZE, style.colors.normalTextColor.default, style.fontFamily)
    val link = style.viewerColors.aboutLink
    MainDialogFrame(MainDialog.ABOUT, dialogs, style) {
        ViewerDialogTitle("${stringResource(Res.string.app_name)} ${dialogs.version}", style.colors, style.fontFamily)
        BasicText(AUTHOR, Modifier.fillMaxWidth().padding(top = AUTHOR_TOP), style = text)
        Column(
            Modifier.weight(1f, fill = false)
                .padding(top = LINKS_TOP)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SIDE)
        ) {
            for ((label, url) in ABOUT_LINKS) {
                BasicText(stringResource(label), Modifier.fillMaxWidth(), style = text)
                ViewerDialogLink(url, link, style.fontFamily) { dialogs.openLink(url) }
            }
            BasicText(stringResource(Res.string.about_contact), Modifier.fillMaxWidth(), style = text)
            ViewerDialogLink(CONTACT_EMAIL, link, style.fontFamily) { dialogs.writeEmail(CONTACT_EMAIL) }
        }
        MainButtons(style, ViewerDialogButton(stringResource(Res.string.ok_text), { dialogs.close(MainDialog.ABOUT) }))
    }
}

@Composable
private fun Position(dialog: MainScreenDialog.Position, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val names = POSITION_CELLS.map { stringResource(it) }
    MainDialogFrame(MainDialog.POSITION, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.position_on_page), style.colors, style.fontFamily)
        Box(
            Modifier.weight(1f, fill = false)
                .padding(top = GRID_TOP)
                .verticalScroll(rememberScrollState())
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(GRID_SIZE)) {
                Image(
                    rememberVectorPainter(ViewerIcons.position(dialog.mark)),
                    null,
                    Modifier.matchParentSize(),
                    colorFilter = ColorFilter.tint(style.colors.icCheckboxFilenameColor.default)
                )
                Column(Modifier.matchParentSize()) {
                    for (row in 0 until GRID_LINES) {
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            for (column in 0 until GRID_LINES) {
                                val cell = row * GRID_LINES + column + 1
                                Box(
                                    Modifier.weight(1f)
                                        .fillMaxHeight()
                                        .semantics { contentDescription = names[cell - 1] }
                                        .clickable(interactionSource = null, indication = null) { dialogs.selectPosition(cell) }
                                )
                            }
                        }
                    }
                }
            }
        }
        MainButtons(
            style,
            ViewerDialogButton(stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.POSITION) }),
            ViewerDialogButton(stringResource(Res.string.ok_text), dialogs::acceptPosition, dialog.accepted)
        )
    }
}

private val POSITION_CELLS = listOf(
    Res.string.position_top_left,
    Res.string.position_top_center,
    Res.string.position_top_right,
    Res.string.position_middle_left,
    Res.string.position_center,
    Res.string.position_middle_right,
    Res.string.position_bottom_left,
    Res.string.position_bottom_center,
    Res.string.position_bottom_right
)
private const val GRID_LINES = 3
private val GRID_SIZE = 158.dp
private val GRID_TOP = 16.dp
private val ABOUT_LINKS = listOf(
    Res.string.about_readme to "https://github.com/reelee81/ReePDF/blob/main/README.md",
    Res.string.about_privacy to "https://github.com/reelee81/ReePDF/blob/main/PRIVACY_POLICY.md",
    Res.string.about_license to "https://github.com/reelee81/ReePDF/blob/main/LICENSE",
    Res.string.about_third_party to "https://github.com/reelee81/ReePDF/blob/main/THIRD_PARTY_LICENSES.md",
    Res.string.about_source to "https://github.com/reelee81/ReePDF"
)
private const val CONTACT_EMAIL = "reelee81@gmail.com"
private const val AUTHOR = "by reelee81"
private val SIDE = 16.dp
private val QUESTION_SIZE = 18.dp
private val COORDINATES_SIZE = 13.dp
private val BODY_SIZE = 14.dp
private val QUESTION_MARGIN = PaddingValues(top = 20.dp)
private val QUESTION_PADDING = PaddingValues(start = SIDE, end = SIDE, bottom = 12.dp)
private val COORDINATES_PADDING = PaddingValues(start = SIDE, end = SIDE, bottom = 4.dp)
private val BODY_MARGIN = PaddingValues(top = 16.dp)
private val BODY_PADDING = PaddingValues(horizontal = SIDE)
private val AUTHOR_TOP = 4.dp
private val LINKS_TOP = 32.dp
