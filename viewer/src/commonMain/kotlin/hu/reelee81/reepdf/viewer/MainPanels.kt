package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.toSize
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainFieldError
import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.viewer.resources.Res
import hu.reelee81.reepdf.viewer.resources.add_timestamp
import hu.reelee81.reepdf.viewer.resources.column
import hu.reelee81.reepdf.viewer.resources.empty_page
import hu.reelee81.reepdf.viewer.resources.enter_value_0_100
import hu.reelee81.reepdf.viewer.resources.enter_value_0_209
import hu.reelee81.reepdf.viewer.resources.enter_value_0_296
import hu.reelee81.reepdf.viewer.resources.enter_value_1_100
import hu.reelee81.reepdf.viewer.resources.file_name_optional
import hu.reelee81.reepdf.viewer.resources.file_type_text
import hu.reelee81.reepdf.viewer.resources.landscape
import hu.reelee81.reepdf.viewer.resources.load_reeprofile1
import hu.reelee81.reepdf.viewer.resources.load_reeprofile2
import hu.reelee81.reepdf.viewer.resources.margin
import hu.reelee81.reepdf.viewer.resources.margin_xy_hint_text
import hu.reelee81.reepdf.viewer.resources.password_out_text
import hu.reelee81.reepdf.viewer.resources.position_x
import hu.reelee81.reepdf.viewer.resources.position_y
import hu.reelee81.reepdf.viewer.resources.print
import hu.reelee81.reepdf.viewer.resources.print_page_border
import hu.reelee81.reepdf.viewer.resources.print_page_scale
import hu.reelee81.reepdf.viewer.resources.print_page_scale_cell
import hu.reelee81.reepdf.viewer.resources.print_page_scale_content
import hu.reelee81.reepdf.viewer.resources.print_page_scale_off
import hu.reelee81.reepdf.viewer.resources.row
import hu.reelee81.reepdf.viewer.resources.row_column_hint_text
import hu.reelee81.reepdf.viewer.resources.save_pdf_file
import hu.reelee81.reepdf.viewer.resources.save_reeprofile1
import hu.reelee81.reepdf.viewer.resources.save_reeprofile2
import hu.reelee81.reepdf.viewer.resources.select_file
import hu.reelee81.reepdf.viewer.resources.select_signature
import hu.reelee81.reepdf.viewer.resources.share
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

interface MainPanelActions {
    fun print()
    fun save()
    fun share()
    fun focused(field: MainField)
}

object MainPanelTags {
    const val SAVE_ONE = "save_reeprofile1_pages"
    const val SIGNATURE = "add_signature"
    const val LOAD_ONE = "load_reeprofile1_pages"
    const val SAVE_TWO = "save_reeprofile2_pages"
    const val LOAD_TWO = "load_reeprofile2_pages"
    const val ROW_ICON = "row_simple_text"
    const val LANDSCAPE = "landscape"
    const val COLUMN_ICON = "column_simple_text"
    const val SCALE = "scale"
    const val FRAME = "drawframe"
    const val MARGIN_ICON = "border_simple_text"
    const val EMPTY_PAGE = "empty_page"
    const val SELECT_FILE = "select_pdf"
    const val PASSWORD_ICON = "password_out_text"
    const val PASSWORD = "password_out"
    const val TIMESTAMP = "add_time"
    const val FILE_TYPE = "file_type_simple_text"
    const val PRINT = "print_pdf"
    const val SAVE = "save_pdf_file"
    const val SHARE = "send_pdf"

    fun field(field: MainField): String = when (field) {
        MainField.ROWS -> "number_of_rows"
        MainField.COLUMNS -> "number_of_columns"
        MainField.MARGIN -> "margin"
        MainField.X -> "signature_position_x"
        MainField.Y -> "signature_position_y"
        MainField.NAME -> "file_name"
    }
}

@Stable
class MainPanelPlaces {
    private val fieldBoxes = HashMap<MainField, LayoutCoordinates>()
    private val textBoxes = HashMap<MainField, LayoutCoordinates>()
    private val keyboards = HashMap<MainField, SoftwareKeyboardController?>()

    var focused: MainField? = null
        private set

    var free: IntRect? by mutableStateOf(null)

    fun fieldInWindow(field: MainField): Rect? = fieldBoxes[field]?.takeIf { it.isAttached }?.let { Rect(it.positionInWindow(), it.size.toSize()) }

    fun fieldOnScreen(field: MainField): Rect? = fieldBoxes[field]?.takeIf { it.isAttached }?.let { Rect(it.positionOnScreen(), it.size.toSize()) }

    fun textOnScreen(field: MainField): Rect? = textBoxes[field]?.takeIf { it.isAttached }?.let { Rect(it.positionOnScreen(), it.size.toSize()) }

    fun showKeyboard(field: MainField) {
        keyboards[field]?.show()
    }

    internal fun fieldPlaced(field: MainField, coordinates: LayoutCoordinates) {
        fieldBoxes[field] = coordinates
    }

    internal fun textPlaced(field: MainField, coordinates: LayoutCoordinates) {
        textBoxes[field] = coordinates
    }

    internal fun keyboard(field: MainField, controller: SoftwareKeyboardController?) {
        if (controller == null) keyboards.remove(field) else keyboards[field] = controller
    }

    internal fun focusChanged(field: MainField, focused: Boolean) {
        if (focused) this.focused = field else if (this.focused == field) this.focused = null
    }
}

internal class MainFieldPress {
    private val presses = mutableListOf<PressInteraction.Press>()

    val pressed: Boolean
        get() = presses.isNotEmpty()

    fun take(interaction: Interaction) {
        when (interaction) {
            is PressInteraction.Press -> presses += interaction
            is PressInteraction.Release -> presses -= interaction.press
            is PressInteraction.Cancel -> presses -= interaction.press
        }
    }
}

@Composable
fun MainTopPanel(
    screen: MainScreenState,
    places: MainPanelPlaces,
    actions: MainPanelActions,
    fontFamily: FontFamily,
    gap: Dp,
    tooltip: (String, IntRect) -> Unit,
    modifier: Modifier = Modifier
) {
    val style = rememberMainPanelStyle(fontFamily)
    val fields = screen.fields
    val buttons = screen.list.buttons
    val rowColumnHint = stringResource(Res.string.row_column_hint_text)
    val marginPositionHint = stringResource(Res.string.margin_xy_hint_text)
    MainPanelHost(places, tooltip, modifier) {
        ButtonRow {
            PanelButton(ViewerIcons.profile1Save, stringResource(Res.string.save_reeprofile1), true, style, MainPanelTags.SAVE_ONE) {
                fields.saveProfile(SettingsProfile.ONE)
            }
            Spacer(Modifier.width(gap))
            PanelButton(ViewerIcons.signatureSeal, stringResource(Res.string.select_signature), buttons.selectionActions, style, MainPanelTags.SIGNATURE) {
                screen.signatures.open()
            }
            Spacer(Modifier.width(gap))
            PanelButton(ViewerIcons.profile1Load, stringResource(Res.string.load_reeprofile1), true, style, MainPanelTags.LOAD_ONE) {
                fields.loadProfile(SettingsProfile.ONE)
            }
        }
        Spacer(Modifier.height(ROW_GAP))
        Row(Modifier.fillMaxWidth().height(SIGNATURE_ROW), verticalAlignment = Alignment.CenterVertically) {
            PanelButton(ViewerIcons.profile2Save, stringResource(Res.string.save_reeprofile2), true, style, MainPanelTags.SAVE_TWO) {
                fields.saveProfile(SettingsProfile.TWO)
            }
            Spacer(Modifier.width(gap))
            Row(
                Modifier.weight(1f)
                    .fillMaxHeight()
                    .padding(bottom = SIGNATURE_FIELD_BOTTOM)
                    .wrapContentHeight(Alignment.Bottom, unbounded = true)
            ) {
                PanelField(
                    screen, places, actions, MainField.X, MainFieldKind.FRAMED, marginPositionHint, style, Modifier.weight(1f),
                    stringResource(Res.string.position_x)
                )
                Spacer(Modifier.width(PAIR_GAP))
                PanelField(
                    screen, places, actions, MainField.Y, MainFieldKind.FRAMED, marginPositionHint, style, Modifier.weight(1f),
                    stringResource(Res.string.position_y)
                )
            }
            Spacer(Modifier.width(gap))
            PanelButton(ViewerIcons.profile2Load, stringResource(Res.string.load_reeprofile2), true, style, MainPanelTags.LOAD_TWO) {
                fields.loadProfile(SettingsProfile.TWO)
            }
        }
        Spacer(Modifier.height(ROW_GAP))
        Row(Modifier.fillMaxWidth().height(ROW), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                PanelField(screen, places, actions, MainField.ROWS, MainFieldKind.NUMBER, rowColumnHint, style, Modifier.weight(1f))
                Spacer(Modifier.width(PAIR_GAP))
                PanelIcon(ViewerIcons.row, stringResource(Res.string.row), MainIconSide.START, style, MainPanelTags.ROW_ICON)
            }
            Spacer(Modifier.width(PAIR_GAP))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                MainPanelSwitch(
                    ViewerIcons.landscape, stringResource(Res.string.landscape), { if (fields.landscape) 1 else 0 }, 1, style,
                    { fields.onLandscape(it == 1) }, Modifier.testTag(MainPanelTags.LANDSCAPE)
                )
            }
            Spacer(Modifier.width(PAIR_GAP))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                PanelIcon(ViewerIcons.column, stringResource(Res.string.column), MainIconSide.END, style, MainPanelTags.COLUMN_ICON)
                Spacer(Modifier.width(PAIR_GAP))
                PanelField(screen, places, actions, MainField.COLUMNS, MainFieldKind.NUMBER, rowColumnHint, style, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(SWITCH_GAP))
        Row(Modifier.fillMaxWidth().height(ROW), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight().padding(start = SCALE_START), contentAlignment = Alignment.CenterStart) {
                MainPanelSwitch(
                    ViewerIcons.scale, stringResource(Res.string.print_page_scale), { fields.scale.ordinal }, ScaleMode.FIT.ordinal, style,
                    { fields.onScale(ScaleMode.at(it)) }, Modifier.testTag(MainPanelTags.SCALE),
                    listOf(
                        stringResource(Res.string.print_page_scale_off),
                        stringResource(Res.string.print_page_scale_cell),
                        stringResource(Res.string.print_page_scale_content)
                    )
                )
            }
            Spacer(Modifier.width(PAIR_GAP))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                MainPanelSwitch(
                    ViewerIcons.frame, stringResource(Res.string.print_page_border), { if (fields.frame) 1 else 0 }, 1, style,
                    { fields.onFrame(it == 1) }, Modifier.testTag(MainPanelTags.FRAME)
                )
            }
            Spacer(Modifier.width(PAIR_GAP))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                PanelIcon(ViewerIcons.margin, stringResource(Res.string.margin), MainIconSide.END, style, MainPanelTags.MARGIN_ICON)
                Spacer(Modifier.width(PAIR_GAP))
                PanelField(screen, places, actions, MainField.MARGIN, MainFieldKind.NUMBER, marginPositionHint, style, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(SWITCH_GAP))
        ButtonRow {
            PanelButton(ViewerIcons.addEmptyPage, stringResource(Res.string.empty_page), buttons.hasPages, style, MainPanelTags.EMPTY_PAGE) {
                screen.operations.emptyPage()
            }
            Spacer(Modifier.width(gap))
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(gap))
            PanelButton(ViewerIcons.addPdfImage, stringResource(Res.string.select_file), true, style, MainPanelTags.SELECT_FILE) {
                fields.chooseFile()
            }
        }
    }
}

@Composable
fun MainBottomPanel(
    screen: MainScreenState,
    places: MainPanelPlaces,
    actions: MainPanelActions,
    fontFamily: FontFamily,
    gap: Dp,
    tooltip: (String, IntRect) -> Unit,
    modifier: Modifier = Modifier
) {
    val style = rememberMainPanelStyle(fontFamily)
    val fields = screen.fields
    val buttons = screen.list.buttons
    val density = LocalDensity.current
    val fileType = remember(style, density) {
        TextStyle(
            color = style.colors.normalTextColor.default,
            fontSize = with(density) { FILE_TYPE_TEXT.toSp() },
            fontFamily = style.fontFamily,
            letterSpacing = FILE_TYPE_SPACING.em
        )
    }
    MainPanelHost(places, tooltip, modifier) {
        Row(Modifier.fillMaxWidth().height(NAME_ROW), verticalAlignment = Alignment.CenterVertically) {
            val passwordLabel = stringResource(Res.string.password_out_text)
            MainPanelIcon(
                ViewerIcons.password, passwordLabel, style.viewerColors.panelLabel, MainIconSide.START,
                Modifier.size(ICON).testTag(MainPanelTags.PASSWORD_ICON)
            )
            Spacer(Modifier.width(NAME_ICON_GAP))
            MainPanelCheck(
                fields.password, passwordLabel, style, { fields.onPassword(!fields.password) }, Modifier.size(ICON).testTag(MainPanelTags.PASSWORD)
            )
            Spacer(Modifier.width(NAME_ICON_GAP))
            MainPanelIcon(
                ViewerIcons.add, stringResource(Res.string.add_timestamp), style.viewerColors.panelAddIcon, MainIconSide.START,
                Modifier.size(ICON).testTag(MainPanelTags.TIMESTAMP)
            ) { screen.dialogs.openTimestamp() }
            PanelField(screen, places, actions, MainField.NAME, MainFieldKind.NAME, fields.hint, style, Modifier.weight(1f))
            Spacer(Modifier.width(FILE_TYPE_GAP))
            BasicText(
                stringResource(Res.string.file_type_text),
                Modifier.align(Alignment.Bottom).padding(bottom = FILE_TYPE_BOTTOM).testTag(MainPanelTags.FILE_TYPE),
                style = fileType
            )
        }
        Spacer(Modifier.height(SWITCH_GAP))
        ButtonRow {
            PanelButton(ViewerIcons.print, stringResource(Res.string.print), buttons.hasPages, style, MainPanelTags.PRINT, actions::print)
            Spacer(Modifier.width(gap))
            PanelButton(ViewerIcons.download, stringResource(Res.string.save_pdf_file), buttons.hasPages, style, MainPanelTags.SAVE, actions::save)
            Spacer(Modifier.width(gap))
            PanelButton(ViewerIcons.share, stringResource(Res.string.share), buttons.hasPages, style, MainPanelTags.SHARE, actions::share)
        }
    }
}

@Composable
private fun MainPanelHost(places: MainPanelPlaces, tooltip: (String, IntRect) -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val tooltips = remember(tooltip) { ViewerTooltipState(tooltip) }
    var column by remember { mutableStateOf<IntRect?>(null) }
    val area = remember(places) { MainPanelArea({ column }, { places.free }) }
    CompositionLocalProvider(LocalViewerTooltip provides tooltips, LocalMainPanelArea provides area) {
        Column(
            modifier.fillMaxWidth()
                .onPlaced { tooltips.host = it }
                .onGloballyPositioned {
                    val left = it.positionInWindow().x.roundToInt()
                    column = IntRect(left, 0, left + it.size.width, 0)
                },
            content = content
        )
    }
}

@Composable
private fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(ROW), content = content)
}

@Composable
private fun RowScope.PanelButton(icon: ImageVector, label: String, enabled: Boolean, style: MainPanelStyle, tag: String, onClick: () -> Unit) {
    MainPanelButton(icon, label, enabled, style, onClick, Modifier.weight(1f).height(ROW).testTag(tag))
}

@Composable
private fun RowScope.PanelIcon(icon: ImageVector, label: String, side: MainIconSide, style: MainPanelStyle, tag: String) {
    MainPanelIcon(icon, label, style.viewerColors.panelLabel, side, Modifier.weight(1f).height(ICON).testTag(tag))
}

@Composable
private fun PanelField(
    screen: MainScreenState,
    places: MainPanelPlaces,
    actions: MainPanelActions,
    field: MainField,
    kind: MainFieldKind,
    hint: String,
    style: MainPanelStyle,
    modifier: Modifier,
    label: String? = null
) {
    val fields = screen.fields
    val interaction = remember { MutableInteractionSource() }
    val press = remember { MainFieldPress() }
    LaunchedEffect(interaction, press) { interaction.interactions.collect { press.take(it) } }
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(places, field, keyboard) {
        places.keyboard(field, keyboard)
        onDispose { places.keyboard(field, null) }
    }
    val input = remember(fields, places, actions, field, interaction, press) {
        MainFieldInput(
            state = fields.state(field),
            keyboardOptions = if (field == MainField.NAME) NAME_KEYBOARD else NUMBER_KEYBOARD,
            onClose = { fields.done(field) },
            interactionSource = interaction,
            onFocusChanged = { focused ->
                places.focusChanged(field, focused)
                fields.onFocus(field, focused, press.pressed)
                if (focused && fields.focused == field) actions.focused(field)
            },
            inputTransformation = fields.typing(field)
        )
    }
    val error = fields.error(field)?.let { stringResource(errorText(it)) }
    MainPanelField(
        kind, input, hint, error, style, modifier, label,
        fieldModifier = Modifier.testTag(MainPanelTags.field(field)).onGloballyPositioned { places.fieldPlaced(field, it) },
        onTextPlaced = { places.textPlaced(field, it) }
    )
}

private fun errorText(error: MainFieldError): StringResource = when (error) {
    MainFieldError.RANGE_1_100 -> Res.string.enter_value_1_100
    MainFieldError.RANGE_0_100 -> Res.string.enter_value_0_100
    MainFieldError.RANGE_0_209 -> Res.string.enter_value_0_209
    MainFieldError.RANGE_0_296 -> Res.string.enter_value_0_296
    MainFieldError.NO_FILE_NAME -> Res.string.file_name_optional
}

private val NUMBER_KEYBOARD = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
private val NAME_KEYBOARD = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Done)
private val ROW = 48.dp
private val ROW_GAP = 10.dp
private val SWITCH_GAP = 3.dp
private val SIGNATURE_ROW = 51.dp
private val SIGNATURE_FIELD_BOTTOM = 5.5.dp
private val PAIR_GAP = 4.dp
private val SCALE_START = 5.dp
private val ICON = 24.dp
private val NAME_ROW = 50.dp
private val NAME_ICON_GAP = 8.dp
private val FILE_TYPE_GAP = 2.dp
private val FILE_TYPE_BOTTOM = 10.dp
private val FILE_TYPE_TEXT = 13.dp
private const val FILE_TYPE_SPACING = 0.01785714f
