package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerColorsTest {
    @Test
    fun theProgressAndTextButtonColorsKeepTheirLightValues() {
        val colors = ViewerColors.light
        assertEquals(
            listOf("#FF000000", "#FF03DAC5", "#FFFFFFFF", "#FF000000", "#FFA6A6A6", "#FF404040", "#FFA6A6A6"),
            listOf(
                colors.progressText,
                colors.progressIndicator,
                colors.progressTrack,
                colors.textButton.default,
                colors.textButton.of(ReeColorState.DISABLED),
                colors.textButton.of(ReeColorState.PRESSED),
                colors.textButtonPressed
            ).map(::hex)
        )
    }

    @Test
    fun theProgressAndTextButtonColorsKeepTheirDarkValues() {
        val colors = ViewerColors.dark
        assertEquals(
            listOf("#FFFFFFFF", "#FF03DAC5", "#FF404040", "#FFFFFFFF", "#FF808080", "#FFBFBFBF", "#FF808080"),
            listOf(
                colors.progressText,
                colors.progressIndicator,
                colors.progressTrack,
                colors.textButton.default,
                colors.textButton.of(ReeColorState.DISABLED),
                colors.textButton.of(ReeColorState.PRESSED),
                colors.textButtonPressed
            ).map(::hex)
        )
    }

    @Test
    fun theListColorsKeepTheirLightValues() {
        assertEquals(
            listOf(
                "#FF808080", "#FFFFFFFF", "#FFFFFFFF", "#FFFFFFFF", "#FF686868",
                "#FF808080", "#FFC5C5C5", "#FFF59393"
            ),
            listColors(ViewerColors.light)
        )
    }

    @Test
    fun theListColorsKeepTheirDarkValues() {
        assertEquals(
            listOf(
                "#FF333333", "#FFFFFFFF", "#FFFFFFFF", "#FFFFFFFF", "#FF1A1A1A",
                "#FF808080", "#FF898989", "#FFF59393"
            ),
            listColors(ViewerColors.dark)
        )
    }

    @Test
    fun theLandscapeThumbnailIconsMatchTheSomeSelectedCheck() {
        for (colors in listOf(ViewerColors.light, ViewerColors.dark)) {
            assertEquals(colors.listSomeSelected, colors.thumbIconLandscape)
        }
    }

    @Test
    fun theSomeSelectedColorIsOpaqueBetweenTheCardAndTheButtons() {
        for (colors in listOf(ViewerColors.light, ViewerColors.dark)) {
            val shown = colors.listSomeSelected
            assertEquals(1f, shown.alpha, 0f)
            assertTrue(shown.luminance() > colors.listCard.luminance())
            assertTrue(shown.luminance() < colors.listButton.default.luminance())
        }
    }

    private fun listColors(colors: ViewerColors): List<String> =
        listOf(
            colors.listCard,
            colors.thumbText,
            colors.listScroller,
            colors.listButton.default,
            colors.listButton.of(ReeColorState.DISABLED),
            colors.thumbIcon,
            colors.thumbIconLandscape,
            colors.thumbCropped
        ).map(::hex)

    @Test
    fun theDialogPanelAndRowColorsKeepTheirLightValues() {
        val colors = ViewerColors.light
        assertEquals(
            listOf("#FFFFFFFF", "#FF000000"),
            listOf(colors.popupBackground, colors.listText).map(::hex)
        )
    }

    @Test
    fun theDialogPanelAndRowColorsKeepTheirDarkValues() {
        val colors = ViewerColors.dark
        assertEquals(
            listOf("#FF404040", "#FFFFFFFF"),
            listOf(colors.popupBackground, colors.listText).map(::hex)
        )
    }

    @Test
    fun theTopPanelColorsKeepTheirLightValues() {
        assertEquals(
            listOf(
                "#FF0062FF", "#FF7FB0FF", "#FF0049BF", "#FFFFFFFF", "#FFDADADA", "#FF000000", "#FF000000",
                "#FFBFBFBF", "#FFA6A6A6", "#FF03DAC5", "#FFEE6014", "#FFFF0030", "#E6000000", "#FFE6E0E9"
            ),
            panelColors(ViewerColors.light)
        )
    }

    @Test
    fun theTopPanelColorsKeepTheOldDarkValues() {
        assertEquals(
            listOf(
                "#FF003EA2", "#FF001F51", "#FF406EB9", "#FFFFFFFF", "#FF808080", "#FFFFFFFF", "#FFFFFFFF",
                "#FF404040", "#FF616161", "#FF02564D", "#FFEE6014", "#FFFF0030", "#FFF3F3F3", "#FF1D1B20"
            ),
            panelColors(ViewerColors.dark)
        )
    }

    private fun panelColors(colors: ViewerColors): List<String> =
        listOf(
            colors.panelButton.default,
            colors.panelButton.of(ReeColorState.DISABLED, ReeColorState.PRESSED),
            colors.panelButton.of(ReeColorState.PRESSED),
            colors.panelButtonIcon.default,
            colors.panelButtonIcon.of(ReeColorState.DISABLED),
            colors.panelLabel,
            colors.panelAddIcon,
            colors.fieldHint,
            colors.switchMark.default,
            colors.switchMark.of(ReeColorState.CHECKED),
            colors.fieldErrorIcon,
            colors.errorBubbleBar,
            colors.errorBubbleBody,
            colors.errorBubbleText
        ).map(::hex)

    @Test
    fun theFieldSwitchAndCheckColorsKeepTheOldLightValues() {
        assertEquals(
            listOf(
                "#FF000000", "#FFA6A6A6",
                "#FF000000", "#FFA6A6A6", "#FF03DAC5",
                "#FFF2F2F2", "#FFCCCCCC", "#FF03DAC5",
                "#FFBFBFBF", "#FFA6A6A6", "#FF81ECE2",
                "#FF404040", "#FFA6A6A6", "#FF03DAC5"
            ),
            fieldColors(ViewerColors.light)
        )
    }

    @Test
    fun theFieldSwitchAndCheckColorsKeepTheOldDarkValues() {
        assertEquals(
            listOf(
                "#FFFFFFFF", "#FF808080",
                "#FFFFFFFF", "#FF808080", "#FF03DAC5",
                "#FFFFFFFF", "#FF808080", "#FF03DAC5",
                "#FF808080", "#FF404040", "#FF026D63",
                "#FFFFFFFF", "#FF808080", "#FF03DAC5"
            ),
            fieldColors(ViewerColors.dark)
        )
    }

    private fun fieldColors(colors: ViewerColors): List<String> =
        listOf(
            colors.fieldText.default,
            colors.fieldText.of(ReeColorState.DISABLED),
            colors.fieldLine.default,
            colors.fieldLine.of(ReeColorState.DISABLED),
            colors.fieldLine.of(ReeColorState.FOCUSED),
            colors.switchThumb.default,
            colors.switchThumb.of(ReeColorState.DISABLED),
            colors.switchThumb.of(ReeColorState.CHECKED),
            colors.switchTrack.default,
            colors.switchTrack.of(ReeColorState.DISABLED),
            colors.switchTrack.of(ReeColorState.CHECKED),
            colors.check.default,
            colors.check.of(ReeColorState.DISABLED),
            colors.check.of(ReeColorState.CHECKED)
        ).map(::hex)

    @Test
    fun theTextCursorAndSelectionColorsKeepTheOldValues() {
        assertEquals(
            listOf("#FF03DAC5", "#FF81ECE2", "#FF03DAC5", "#FF026D63"),
            listOf(
                ViewerColors.light.textCursor,
                ViewerColors.light.textSelection,
                ViewerColors.dark.textCursor,
                ViewerColors.dark.textSelection
            ).map(::hex)
        )
    }

    @Test
    fun theTextAndBackgroundColorsKeepTheOldValues() {
        assertEquals(
            listOf("#FF000000", "#FFE5E5E5", "#FFFFFFFF", "#FF000000"),
            listOf(ViewerColors.light, ViewerColors.dark).flatMap { listOf(it.text, it.background) }.map(::hex)
        )
    }

    @Test
    fun theTopBarAndMenuColorsKeepTheOldValues() {
        assertEquals(
            listOf("#FF000000", "#FF000000", "#FFFF5C00", "#FFFFFFFF", "#FFFFFFFF", "#FFFF5C00"),
            listOf(ViewerColors.light, ViewerColors.dark).flatMap { listOf(it.toolbarIcon, it.toolbarTitle, it.menuMark) }.map(::hex)
        )
    }

    @Test
    fun theTooltipColorsKeepTheOldMenuValues() {
        assertEquals(
            listOf("#FFFFFFFF", "#FF000000", "#FF404040", "#FFFFFFFF"),
            listOf(ViewerColors.light, ViewerColors.dark).flatMap { listOf(it.tooltipBackground, it.tooltipText) }.map(::hex)
        )
    }

    @Test
    fun stateRulesApplyInOrderBeforeTheDefault() {
        val color = ViewerColors.light.switchThumb
        assertEquals(ReePalette.light.darkLight095, color.of())
        assertEquals(ReePalette.light.teal100, color.of(ReeColorState.CHECKED))
        assertEquals(ReePalette.light.darkLight080, color.of(ReeColorState.CHECKED, ReeColorState.DISABLED))
    }

    private fun hex(color: Color): String = "#%08X".format(color.toArgb())
}
