package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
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
    fun theListColorsKeepTheOldLightValues() {
        assertEquals(
            listOf(
                "#FF808080", "#FFFFFFFF", "#FFFFFFFF", "#FFFFFFFF", "#FFA6A6A6",
                "#FFE5E5E5", "#FFA6A6A6", "#FFFFFFFF", "#FF808080", "#FFFFFFFF", "#FFF59393"
            ),
            listColors(ViewerColors.light)
        )
    }

    @Test
    fun theListColorsKeepTheOldDarkValues() {
        assertEquals(
            listOf(
                "#FF333333", "#FFFFFFFF", "#FFFFFFFF", "#FFFFFFFF", "#FF1A1A1A",
                "#FF808080", "#FF1A1A1A", "#FFFFFFFF", "#FF808080", "#FF808080", "#FFF59393"
            ),
            listColors(ViewerColors.dark)
        )
    }

    private fun listColors(colors: ViewerColors): List<String> =
        listOf(
            colors.listCard,
            colors.thumbText,
            colors.listScroller,
            colors.listButton.default,
            colors.listButton.of(ReeColorState.DISABLED),
            colors.listCheck.default,
            colors.listCheck.of(ReeColorState.DISABLED, ReeColorState.CHECKED),
            colors.listCheck.of(ReeColorState.CHECKED),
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

    private fun hex(color: Color): String = "#%08X".format(color.toArgb())
}
