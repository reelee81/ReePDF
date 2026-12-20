package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainOperations
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.about_contact
import hu.reelee81.reepdf.viewer.resources.about_license
import hu.reelee81.reepdf.viewer.resources.about_privacy
import hu.reelee81.reepdf.viewer.resources.about_readme
import hu.reelee81.reepdf.viewer.resources.about_source
import hu.reelee81.reepdf.viewer.resources.about_third_party
import hu.reelee81.reepdf.viewer.resources.add_signature_image
import hu.reelee81.reepdf.viewer.resources.add_text
import hu.reelee81.reepdf.viewer.resources.add_timestamp
import hu.reelee81.reepdf.viewer.resources.allow_notifications
import hu.reelee81.reepdf.viewer.resources.allow_notifications_text
import hu.reelee81.reepdf.viewer.resources.allow_text
import hu.reelee81.reepdf.viewer.resources.app_name
import hu.reelee81.reepdf.viewer.resources.battery_optimization
import hu.reelee81.reepdf.viewer.resources.battery_optimization_text
import hu.reelee81.reepdf.viewer.resources.cancel_text
import hu.reelee81.reepdf.viewer.resources.choose_text
import hu.reelee81.reepdf.viewer.resources.close_text
import hu.reelee81.reepdf.viewer.resources.delete_signature_image
import hu.reelee81.reepdf.viewer.resources.dpi_144
import hu.reelee81.reepdf.viewer.resources.dpi_300
import hu.reelee81.reepdf.viewer.resources.enter_pdf_password
import hu.reelee81.reepdf.viewer.resources.exit_app_question
import hu.reelee81.reepdf.viewer.resources.exit_text
import hu.reelee81.reepdf.viewer.resources.import_warning_earlier_revision
import hu.reelee81.reepdf.viewer.resources.import_warning_missing_content
import hu.reelee81.reepdf.viewer.resources.import_warning_skipped_pages
import hu.reelee81.reepdf.viewer.resources.import_warnings_title
import hu.reelee81.reepdf.viewer.resources.in_progress_my
import hu.reelee81.reepdf.viewer.resources.max_coordinates_x_y_mm
import hu.reelee81.reepdf.viewer.resources.ok_text
import hu.reelee81.reepdf.viewer.resources.opt_day_dd
import hu.reelee81.reepdf.viewer.resources.opt_hour_hh
import hu.reelee81.reepdf.viewer.resources.opt_minute_mm
import hu.reelee81.reepdf.viewer.resources.opt_month_mm
import hu.reelee81.reepdf.viewer.resources.opt_second_ss
import hu.reelee81.reepdf.viewer.resources.opt_year_yy
import hu.reelee81.reepdf.viewer.resources.opt_year_yyyy
import hu.reelee81.reepdf.viewer.resources.password_again
import hu.reelee81.reepdf.viewer.resources.password_do_not_match
import hu.reelee81.reepdf.viewer.resources.password_empty
import hu.reelee81.reepdf.viewer.resources.password_hint
import hu.reelee81.reepdf.viewer.resources.password_unsupported
import hu.reelee81.reepdf.viewer.resources.position_bottom_center
import hu.reelee81.reepdf.viewer.resources.position_bottom_left
import hu.reelee81.reepdf.viewer.resources.position_bottom_right
import hu.reelee81.reepdf.viewer.resources.position_center
import hu.reelee81.reepdf.viewer.resources.position_middle_left
import hu.reelee81.reepdf.viewer.resources.position_middle_right
import hu.reelee81.reepdf.viewer.resources.position_on_page
import hu.reelee81.reepdf.viewer.resources.position_selected_pages
import hu.reelee81.reepdf.viewer.resources.position_text
import hu.reelee81.reepdf.viewer.resources.position_top_center
import hu.reelee81.reepdf.viewer.resources.position_top_left
import hu.reelee81.reepdf.viewer.resources.position_top_right
import hu.reelee81.reepdf.viewer.resources.print_page_grayscale
import hu.reelee81.reepdf.viewer.resources.progress_percent
import hu.reelee81.reepdf.viewer.resources.scan_effect
import hu.reelee81.reepdf.viewer.resources.sign_text
import hu.reelee81.reepdf.viewer.resources.signature_image_too_large
import hu.reelee81.reepdf.viewer.resources.signature_position
import hu.reelee81.reepdf.viewer.resources.toggle_password_visibility
import hu.reelee81.reepdf.viewer.resources.work_loading_profile
import hu.reelee81.reepdf.viewer.resources.work_loading_profile_settings
import hu.reelee81.reepdf.viewer.resources.work_reading_file
import hu.reelee81.reepdf.viewer.resources.work_reading_signature_image
import hu.reelee81.reepdf.viewer.resources.work_saving_profile
import hu.reelee81.reepdf.viewer.resources.work_saving_profile_settings
import hu.reelee81.reepdf.viewer.resources.wrong_password
import org.jetbrains.compose.resources.StringResource

@Composable
fun MainDialogLayer(
    dialogs: MainScreenDialogs,
    menu: MainScreenMenu,
    signatures: MainScreenSignatures,
    operations: MainScreenOperations,
    works: MainScreenWorks,
    fontFamily: FontFamily,
    mainPanelWidth: Dp
) {
    val dark = isSystemInDarkTheme()
    val style = MainDialogStyle(
        colors = if (dark) ReeColors.dark else ReeColors.light,
        viewerColors = if (dark) ViewerColors.dark else ViewerColors.light,
        palette = if (dark) ReePalette.dark else ReePalette.light,
        fontFamily = fontFamily,
        mainPanelWidth = mainPanelWidth
    )
    MainDialogWarmUp(fontFamily)
    ViewerTooltipHost(style.viewerColors, fontFamily) {
        val work = works.current
        var blocked = false
        for (dialog in dialogs.shown) {
            if (work != null && !blocked && dialogs.isOwn(dialog)) {
                blocked = true
                TouchBlocker()
            }
            key(dialog) {
                when (dialog) {
                    is MainScreenDialog.SignatureChooser -> SignatureChooser(dialog, dialogs, signatures, style)
                    MainScreenDialog.Menu -> MainMenu(menu, style.viewerColors, style.fontFamily)
                    MainScreenDialog.ExitApp -> ExitQuestion(dialogs, style)
                    is MainScreenDialog.MaxCoordinates -> MaxCoordinates(dialog, dialogs, style)
                    is MainScreenDialog.ImportWarnings -> ImportWarnings(dialog, dialogs, style)
                    MainScreenDialog.BatteryOptimization -> BatteryOptimization(dialogs, style)
                    MainScreenDialog.Notifications -> Notifications(dialogs, style)
                    MainScreenDialog.About -> About(dialogs, style)
                    is MainScreenDialog.Position -> Position(dialog, dialogs, style)
                    is MainScreenDialog.Timestamp -> Timestamp(dialog, dialogs, style)
                    is MainScreenDialog.Password -> Password(dialog, dialogs, style)
                }
            }
        }
        if (work != null && !blocked) TouchBlocker()
        if (work != null && works.windowShown) key(work) { WorkWindow(work, works, style) }
        operations.operationWindow?.let { window -> key(window) { OperationWindow(window, operations, style) } }
        operations.updateWindow?.let { window -> key(window) { UpdateWindow(window, style) } }
    }
}

@Composable
private fun OperationWindow(window: MainProgressWindow, operations: MainScreenOperations, style: MainDialogStyle) {
    ProgressFrame(style, PROGRESS_BUTTON_PADDING) {
        ViewerProgressContent(
            caption = window.text,
            button = ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), operations::cancelPressed, window.cancelEnabled),
            colors = style.viewerColors,
            fontFamily = style.fontFamily,
            percent = window.percent
        )
    }
}

@Composable
private fun TouchBlocker() {
    Box(Modifier.fillMaxSize().pointerInput(Unit) { blockTouches() })
}

@Composable
private fun WorkWindow(work: MainWork, works: MainScreenWorks, style: MainDialogStyle) {
    ProgressFrame(style, PROGRESS_BUTTON_PADDING) {
        ViewerProgressContent(
            caption = stringResource(workText(work.kind)),
            button = ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), works::cancelPressed, work.cancelEnabled),
            colors = style.viewerColors,
            fontFamily = style.fontFamily,
            percent = MainOperations.PROGRESS_INDETERMINATE
        )
    }
}

private fun workText(kind: MainWorkKind): StringResource = when (kind) {
    MainWorkKind.READING_FILE -> Res.string.work_reading_file
    MainWorkKind.SIGNATURE_IMAGE -> Res.string.work_reading_signature_image
    MainWorkKind.PROFILE_SAVE -> Res.string.work_saving_profile
    MainWorkKind.PROFILE_LOAD -> Res.string.work_loading_profile
    MainWorkKind.SETTINGS_SAVE -> Res.string.work_saving_profile_settings
    MainWorkKind.SETTINGS_LOAD -> Res.string.work_loading_profile_settings
    MainWorkKind.MOMENTARY -> Res.string.in_progress_my
}

@Composable
private fun UpdateWindow(window: MainProgressWindow, style: MainDialogStyle) {
    val colors = style.viewerColors
    ProgressFrame(style, PROGRESS_PADDING) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(CIRCLE_SIZE), contentAlignment = Alignment.Center) {
                ViewerProgressCircle(colors.progressIndicator, colors.progressTrack, window.percent, Modifier.matchParentSize().progressShown(window.percent))
                if (window.percent >= 0) {
                    BasicText(
                        text = stringResource(Res.string.progress_percent, window.percent),
                        style = dialogTextStyle(CIRCLE_PERCENT_SIZE, colors.progressText, style.fontFamily)
                    )
                }
            }
            BasicText(
                text = window.text,
                modifier = Modifier.padding(start = CIRCLE_TEXT_GAP),
                style = dialogTextStyle(CAPTION_SIZE, colors.progressText, style.fontFamily).copy(textAlign = TextAlign.Start)
            )
        }
    }
}

@Composable
private fun ProgressFrame(style: MainDialogStyle, padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    ViewerDialog(
        viewerColors = style.viewerColors,
        overlayColor = style.palette.dialogOverlayBackgroundColor,
        mainPanelWidth = style.mainPanelWidth,
        onOutside = null,
        padding = padding,
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content
    )
}

@Composable
private fun MainDialogWarmUp(fontFamily: FontFamily) {
    val measurer = rememberTextMeasurer()
    val question = stringResource(Res.string.exit_app_question)
    val text = dialogTextStyle(QUESTION_SIZE, Color.Unspecified, fontFamily)
    LaunchedEffect(measurer, question, text) {
        measurer.measure(question, text)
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
        viewerColors = style.viewerColors,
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
    ViewerDialogButtons(buttons.toList(), style.viewerColors)
}

@Composable
private fun SignatureChooser(
    dialog: MainScreenDialog.SignatureChooser,
    dialogs: MainScreenDialogs,
    signatures: MainScreenSignatures,
    style: MainDialogStyle
) {
    val settings = listOf(
        stringResource(Res.string.dpi_144),
        stringResource(Res.string.dpi_300),
        stringResource(Res.string.scan_effect),
        stringResource(Res.string.print_page_grayscale)
    )
    SideEffect { dialog.shownSettings = settings }
    val placeLabel = stringResource(Res.string.signature_position)
    val row = ChooserRowStyle(
        text = dialogTextStyle(BODY_SIZE, style.viewerColors.listText, style.fontFamily).copy(textAlign = TextAlign.Start),
        line = style.viewerColors.chooserLine,
        check = style.viewerColors.check,
        radioOn = rememberVectorPainter(ViewerIcons.radioOn),
        radioOff = rememberVectorPainter(ViewerIcons.radioOff),
        checkOn = rememberVectorPainter(ViewerIcons.checkOn),
        checkOff = rememberVectorPainter(ViewerIcons.checkOff)
    )
    val edit = rememberVectorPainter(ViewerIcons.edit)
    val placeColor = style.viewerColors.placeSignature
    val scroll = rememberDialogScroll()
    LaunchedEffect(dialog.listed) {
        if (dialog.listed > 0) scroll.state.scrollTo(0)
    }
    MainDialogFrame(MainDialog.SIGNATURE_CHOOSER, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.choose_text), style.viewerColors.dialogTitle, style.fontFamily)
        Column(
            Modifier.weight(1f, fill = false)
                .padding(top = CHOOSER_LIST_TOP, start = CHOOSER_LIST_SIDE, end = CHOOSER_LIST_SIDE)
                .dialogScroll(scroll, style.colors.normalTextColor.default)
        ) {
            for (dpi in MainScreenDialog.SignatureChooser.DPI_ROWS) {
                val selected = dialog.dpi == dpi
                ChooserRow(
                    settings[dpi], row, line = dpi == MainScreenDialog.SignatureChooser.DPI_ROWS.last,
                    modifier = Modifier.selectable(selected, interactionSource = null, indication = null, role = Role.RadioButton) { signatures.selectDpi(dpi) }
                ) { ChooserMark(row, radio = true, on = selected) }
                Spacer(Modifier.height(CHOOSER_ROW_GAP))
            }
            ChooserRow(
                settings[MainScreenDialog.SignatureChooser.SCAN_ROW], row, line = false,
                modifier = Modifier.toggleable(dialog.scanEffect, interactionSource = null, indication = null, role = Role.Checkbox) { signatures.toggleScanEffect() }
            ) { ChooserMark(row, radio = false, on = dialog.scanEffect) }
            Spacer(Modifier.height(CHOOSER_ROW_GAP))
            ChooserRow(
                settings[MainScreenDialog.SignatureChooser.GRAY_ROW], row, line = true,
                modifier = Modifier.toggleable(dialog.grayscale, interactionSource = null, indication = null, role = Role.Checkbox) { signatures.toggleGrayscale() }
            ) { ChooserMark(row, radio = false, on = dialog.grayscale) }
            dialog.signatures.forEachIndexed { index, signature ->
                val selected = dialog.selected == index
                val placeable = signatures.canPlace(dialog, index)
                Spacer(Modifier.height(CHOOSER_ROW_GAP))
                ChooserRow(
                    signature.name, row, line = false,
                    modifier = Modifier.selectable(selected, interactionSource = null, indication = null, role = Role.RadioButton) {
                        signatures.selectSignature(index)
                    }
                ) {
                    ChooserMark(row, radio = true, on = selected)
                    Image(
                        edit,
                        null,
                        Modifier.viewerTooltip(placeLabel)
                            .semantics {
                                contentDescription = placeLabel
                                if (!placeable) disabled()
                            }
                            .clickable(interactionSource = null, indication = null, role = Role.Button) { signatures.place(index) }
                            .size(PLACE_SIZE),
                        colorFilter = ColorFilter.tint(if (placeable) placeColor.default else placeColor.of(ReeColorState.DISABLED))
                    )
                }
            }
        }
        val chosen = dialog.selected != null
        MainButtons(
            style,
            ViewerDialogButton(ViewerIcons.popupAdd, stringResource(Res.string.add_signature_image), signatures::pickNew),
            ViewerDialogButton(ViewerIcons.popupDelete, stringResource(Res.string.delete_signature_image), signatures::remove, chosen),
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.SIGNATURE_CHOOSER) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.sign_text), signatures::accept, chosen)
        )
    }
}

private class ChooserRowStyle(
    val text: TextStyle,
    val line: Color,
    val check: ReeColor,
    val radioOn: Painter,
    val radioOff: Painter,
    val checkOn: Painter,
    val checkOff: Painter
)

@Composable
private fun ChooserRow(
    label: String,
    style: ChooserRowStyle,
    line: Boolean,
    modifier: Modifier = Modifier,
    end: @Composable () -> Unit
) {
    Row(
        modifier.fillMaxWidth()
            .drawBehind {
                if (!line) return@drawBehind
                val thickness = CHOOSER_LINE.toPx()
                drawRect(style.line, Offset(0f, size.height - thickness), Size(size.width, thickness))
            }
            .padding(start = SIDE, top = CHOOSER_ROW_PADDING, end = CHOOSER_ROW_END, bottom = CHOOSER_ROW_PADDING),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(label, Modifier.weight(1f), style = style.text)
        end()
    }
}

@Composable
private fun ChooserMark(style: ChooserRowStyle, radio: Boolean, on: Boolean) {
    Box(Modifier.size(CHOOSER_MARK_AREA), contentAlignment = Alignment.Center) {
        Image(
            when {
                radio && on -> style.radioOn
                radio -> style.radioOff
                on -> style.checkOn
                else -> style.checkOff
            },
            null,
            Modifier.size(CHOOSER_MARK_SIZE),
            colorFilter = ColorFilter.tint(if (on) style.check.of(ReeColorState.CHECKED) else style.check.default)
        )
    }
    Spacer(Modifier.width(CHOOSER_MARK_END))
}

@Composable
private fun ExitQuestion(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    MainDialogFrame(MainDialog.EXIT_APP, dialogs, style) {
        MainText(stringResource(Res.string.exit_app_question), QUESTION_SIZE, style, QUESTION_PADDING, QUESTION_MARGIN)
        MainButtons(
            style,
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.EXIT_APP) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.exit_text), dialogs::exit)
        )
    }
}

@Composable
private fun MaxCoordinates(dialog: MainScreenDialog.MaxCoordinates, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val coordinates = stringResource(Res.string.max_coordinates_x_y_mm, dialog.x, dialog.y)
    val text = if (dialog.imageTooLarge) "${stringResource(Res.string.signature_image_too_large)}\n$coordinates" else coordinates
    MainDialogFrame(MainDialog.MAX_COORDINATES, dialogs, style) {
        MainText(text, COORDINATES_SIZE, style, COORDINATES_PADDING, QUESTION_MARGIN)
        MainButtons(style, ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.close_text), { dialogs.close(MainDialog.MAX_COORDINATES) }))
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
        ViewerDialogTitle(stringResource(Res.string.import_warnings_title), style.viewerColors.dialogTitle, style.fontFamily)
        MainText(lines.joinToString("\n\n"), BODY_SIZE, style, BODY_PADDING, BODY_MARGIN)
        MainButtons(style, ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.close_text), { dialogs.close(MainDialog.IMPORT_WARNINGS) }))
    }
}

@Composable
private fun BatteryOptimization(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    MainDialogFrame(MainDialog.BATTERY_OPTIMIZATION, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.battery_optimization), style.viewerColors.dialogTitle, style.fontFamily)
        MainText(stringResource(Res.string.battery_optimization_text), BODY_SIZE, style, BODY_PADDING, BODY_MARGIN)
        MainButtons(
            style,
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.BATTERY_OPTIMIZATION) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.allow_text), dialogs::openBatterySettings)
        )
    }
}

@Composable
private fun Notifications(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    MainDialogFrame(MainDialog.NOTIFICATIONS, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.allow_notifications), style.viewerColors.dialogTitle, style.fontFamily)
        MainText(stringResource(Res.string.allow_notifications_text), BODY_SIZE, style, BODY_PADDING, BODY_MARGIN)
        MainButtons(
            style,
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.NOTIFICATIONS) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.allow_text), dialogs::openNotificationSettings)
        )
    }
}

@Composable
private fun About(dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val text = dialogTextStyle(BODY_SIZE, style.colors.normalTextColor.default, style.fontFamily)
    val link = style.viewerColors.aboutLink
    MainDialogFrame(MainDialog.ABOUT, dialogs, style) {
        ViewerDialogTitle("${stringResource(Res.string.app_name)} ${dialogs.version}", style.viewerColors.dialogTitle, style.fontFamily)
        BasicText(AUTHOR, Modifier.fillMaxWidth().padding(top = AUTHOR_TOP), style = text)
        Column(
            Modifier.weight(1f, fill = false)
                .padding(top = LINKS_TOP)
                .dialogScroll(rememberDialogScroll(), style.colors.normalTextColor.default, LINKS_PADDING)
                .padding(LINKS_PADDING)
        ) {
            for ((label, url) in ABOUT_LINKS) {
                BasicText(stringResource(label), Modifier.fillMaxWidth(), style = text)
                ViewerDialogLink(url, link, style.fontFamily) { dialogs.openLink(url) }
            }
            BasicText(stringResource(Res.string.about_contact), Modifier.fillMaxWidth(), style = text)
            ViewerDialogLink(CONTACT_EMAIL, link, style.fontFamily) { dialogs.writeEmail(CONTACT_EMAIL) }
        }
        MainButtons(style, ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.close_text), { dialogs.close(MainDialog.ABOUT) }))
    }
}

@Composable
private fun Position(dialog: MainScreenDialog.Position, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val names = POSITION_CELLS.map { stringResource(it) }
    MainDialogFrame(MainDialog.POSITION, dialogs, style) {
        val title = if (dialog.fromMainWindow) Res.string.position_selected_pages else Res.string.position_on_page
        ViewerDialogTitle(stringResource(title), style.viewerColors.dialogTitle, style.fontFamily)
        Box(
            Modifier.weight(1f, fill = false)
                .padding(top = GRID_TOP)
                .dialogScroll(rememberDialogScroll(), style.colors.normalTextColor.default)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(GRID_SIZE)) {
                Image(
                    rememberVectorPainter(ViewerIcons.position(dialog.mark)),
                    null,
                    Modifier.matchParentSize(),
                    colorFilter = ColorFilter.tint(style.viewerColors.check.default)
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
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.POSITION) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.position_text), dialogs::acceptPosition, dialog.accepted)
        )
    }
}

@Composable
private fun Timestamp(dialog: MainScreenDialog.Timestamp, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val text = dialogTextStyle(BODY_SIZE, style.viewerColors.listText, style.fontFamily).copy(textAlign = TextAlign.Start)
    val check = style.viewerColors.check
    val checkedIcon = rememberVectorPainter(ViewerIcons.checkOn)
    val uncheckedIcon = rememberVectorPainter(ViewerIcons.checkOff)
    MainDialogFrame(MainDialog.TIMESTAMP, dialogs, style) {
        ViewerDialogTitle(stringResource(Res.string.add_timestamp), style.viewerColors.dialogTitle, style.fontFamily)
        Column(
            Modifier.weight(1f, fill = false)
                .padding(top = TIME_LIST_TOP, start = TIME_LIST_SIDE, end = TIME_LIST_SIDE)
                .dialogScroll(rememberDialogScroll(), style.colors.normalTextColor.default)
        ) {
            TIME_ROWS.forEachIndexed { row, label ->
                if (row > 0) Spacer(Modifier.height(TIME_ROW_GAP))
                val checked = dialog.checked[row]
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(checked, interactionSource = null, indication = null, role = Role.Checkbox) { dialogs.toggleTimestamp(row) }
                        .padding(horizontal = SIDE, vertical = TIME_ROW_PADDING),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText(stringResource(label), Modifier.weight(1f), style = text)
                    Box(Modifier.size(TIME_CHECK_AREA), contentAlignment = Alignment.Center) {
                        Image(
                            if (checked) checkedIcon else uncheckedIcon,
                            null,
                            Modifier.size(TIME_CHECK_SIZE),
                            colorFilter = ColorFilter.tint(if (checked) check.of(ReeColorState.CHECKED) else check.default)
                        )
                    }
                }
            }
        }
        MainButtons(
            style,
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.TIMESTAMP) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.add_text), dialogs::acceptTimestamp, dialog.accepted)
        )
    }
}

@Composable
private fun Password(dialog: MainScreenDialog.Password, dialogs: MainScreenDialogs, style: MainDialogStyle) {
    val title = stringResource(if (dialog.title == MainPasswordTitle.AGAIN) Res.string.password_again else Res.string.enter_pdf_password)
    val hint = stringResource(
        when (dialog.error) {
            MainPasswordError.WRONG -> Res.string.wrong_password
            MainPasswordError.EMPTY -> Res.string.password_empty
            MainPasswordError.UNSUPPORTED -> Res.string.password_unsupported
            MainPasswordError.MISMATCH -> Res.string.password_do_not_match
            null -> Res.string.password_hint
        }
    )
    SideEffect {
        dialog.shownTitle = title
        dialog.shownHint = hint
    }
    LaunchedEffect(dialog) {
        snapshotFlow { dialog.input.text.isNotEmpty() }.collect { dialogs.passwordChanged() }
    }
    MainDialogFrame(MainDialog.PASSWORD, dialogs, style) {
        ViewerDialogTitle(title, style.viewerColors.dialogTitle, style.fontFamily)
        dialog.fileName?.let { name ->
            BasicText(
                name,
                Modifier.fillMaxWidth().padding(start = SIDE, top = FILE_TOP, end = SIDE),
                style = dialogTextStyle(FILE_SIZE, style.viewerColors.dialogTitle, style.fontFamily),
                onTextLayout = { layout ->
                    dialog.fileLines = layout.lineCount
                    dialog.fileCut = layout.isLineEllipsized(layout.lineCount - 1)
                },
                overflow = TextOverflow.Ellipsis,
                maxLines = FILE_LINES
            )
        }
        PasswordField(dialog, dialogs, style, hint)
        MainButtons(
            style,
            ViewerDialogButton(ViewerIcons.popupCancel, stringResource(Res.string.cancel_text), { dialogs.close(MainDialog.PASSWORD) }),
            ViewerDialogButton(ViewerIcons.popupOk, stringResource(Res.string.ok_text), dialogs::acceptPassword)
        )
    }
}

@Composable
private fun PasswordField(dialog: MainScreenDialog.Password, dialogs: MainScreenDialogs, style: MainDialogStyle, hint: String) {
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val autofill = LocalAutofillManager.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val toggle = stringResource(Res.string.toggle_password_visibility)
    val hiddenIcon = rememberVectorPainter(ViewerIcons.visibilityOff)
    val shownIcon = rememberVectorPainter(ViewerIcons.visibilityOn)
    val text = TextStyle(
        color = style.viewerColors.fieldText.default,
        fontSize = with(density) { FIELD_TEXT_SIZE.toSp() },
        fontFamily = style.fontFamily,
        textAlign = TextAlign.Center
    )
    val hintColor = if (dialog.error == null) style.viewerColors.passwordHint else style.viewerColors.passwordError
    val line = style.viewerColors.fieldLine
    val selection = TextSelectionColors(
        handleColor = style.viewerColors.textCursor,
        backgroundColor = style.viewerColors.textSelection
    )
    val finger = remember { ViewerFieldFinger() }
    val tab = rememberFieldTab(null)
    LaunchedEffect(dialog) {
        focus.requestFocus()
        keyboard?.hide()
    }
    DisposableEffect(dialog, autofill) {
        dialog.autofillCancel = autofill?.let { it::cancel }
        onDispose { dialog.autofillCancel = null }
    }
    Row(
        Modifier.fillMaxWidth()
            .padding(start = SIDE, top = SIDE, end = SIDE)
            .padding(horizontal = FIELD_INSET_SIDE)
            .drawBehind {
                val thickness = (if (focused) FIELD_LINE_FOCUSED else FIELD_LINE).toPx()
                val bottom = size.height - FIELD_INSET_BOTTOM.toPx()
                drawRect(
                    if (focused) line.of(ReeColorState.FOCUSED) else line.default,
                    Offset(0f, bottom - thickness),
                    Size(size.width, thickness)
                )
            },
        verticalAlignment = Alignment.Bottom
    ) {
        CompositionLocalProvider(LocalTextSelectionColors provides selection) {
            WithoutTextClassifier {
                BasicSecureTextField(
                    state = dialog.input,
                    modifier = Modifier.weight(1f)
                        .focusRequester(focus)
                        .textFieldInView()
                        .onFocusChanged {
                            focused = it.isFocused
                            dialog.focused = it.isFocused
                        }
                        .fieldKeys(null)
                        .fieldFinger(finger)
                        .withoutTextApps()
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(toggle) {
                                    dialogs.togglePasswordVisible()
                                    true
                                }
                            )
                        },
                    inputTransformation = finger.then(tab),
                    textStyle = text,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        showKeyboardOnFocus = false
                    ),
                    onKeyboardAction = { dialogs.acceptPassword() },
                    cursorBrush = SolidColor(style.viewerColors.textCursor),
                    decorator = { field ->
                        Box(Modifier.padding(FIELD_INSETS).fillMaxWidth().heightIn(min = FIELD_HEIGHT), contentAlignment = Alignment.BottomCenter) {
                            if (dialog.input.text.isEmpty()) {
                                BasicText(hint, Modifier.fillMaxWidth(), style = text.copy(color = hintColor))
                            }
                            Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) { field() }
                        }
                    },
                    textObfuscationMode = if (dialog.visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                    textObfuscationCharacter = OBFUSCATION
                )
            }
        }
        Spacer(Modifier.width(EYE_GAP))
        Box(
            Modifier.viewerTooltip(toggle)
                .clearAndSetSemantics { }
                .clickable(interactionSource = null, indication = null) { dialogs.togglePasswordVisible() }
                .padding(FIELD_INSETS)
                .size(EYE_SIZE)
        ) {
            Image(
                if (dialog.visible) shownIcon else hiddenIcon,
                null,
                Modifier.matchParentSize(),
                colorFilter = ColorFilter.tint(if (dialog.visible) style.viewerColors.visibilityOn else style.viewerColors.visibilityOff)
            )
        }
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
private val CHOOSER_LIST_TOP = 16.dp
private val CHOOSER_LIST_SIDE = 10.dp
private val CHOOSER_ROW_PADDING = 8.dp
private val CHOOSER_ROW_END = 12.dp
private val CHOOSER_ROW_GAP = 1.dp
private val CHOOSER_LINE = 1.dp
private val CHOOSER_MARK_AREA = 48.dp
private val CHOOSER_MARK_SIZE = 24.dp
private val CHOOSER_MARK_END = 8.dp
private val PLACE_SIZE = 24.dp
private val TIME_ROWS = listOf(
    Res.string.opt_year_yyyy,
    Res.string.opt_year_yy,
    Res.string.opt_month_mm,
    Res.string.opt_day_dd,
    Res.string.opt_hour_hh,
    Res.string.opt_minute_mm,
    Res.string.opt_second_ss
)
private val TIME_LIST_TOP = 16.dp
private val TIME_LIST_SIDE = 10.dp
private val TIME_ROW_PADDING = 8.dp
private val TIME_ROW_GAP = 1.dp
private val TIME_CHECK_AREA = 48.dp
private val TIME_CHECK_SIZE = 24.dp
private val GRID_SIZE = 158.dp
private const val FILE_LINES = 2
private val FILE_TOP = 8.dp
private val FILE_SIZE = 16.dp
private val FIELD_TEXT_SIZE = 17.dp
private val FIELD_INSET_SIDE = 4.dp
private val FIELD_INSET_TOP = 10.dp
private val FIELD_INSET_BOTTOM = 7.dp
private val FIELD_PADDING_BOTTOM = 4.dp
private val FIELD_INSETS = PaddingValues(top = FIELD_INSET_TOP, bottom = FIELD_PADDING_BOTTOM + FIELD_INSET_BOTTOM)
private val FIELD_LINE = 1.dp
private val FIELD_LINE_FOCUSED = 2.dp
private val EYE_GAP = 8.dp
private val EYE_SIZE = 24.dp
private val FIELD_HEIGHT = EYE_SIZE
private const val OBFUSCATION = '*'
private val GRID_TOP = 16.dp
private val CIRCLE_SIZE = 48.dp
private val CIRCLE_PERCENT_SIZE = 11.dp
private val CIRCLE_TEXT_GAP = 14.dp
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
private val LINKS_PADDING = PaddingValues(horizontal = SIDE)
