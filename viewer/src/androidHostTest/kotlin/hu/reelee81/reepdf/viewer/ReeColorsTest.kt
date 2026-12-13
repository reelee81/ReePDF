package hu.reelee81.reepdf.viewer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class ReeColorsTest {
    @Test
    fun theAppHasOnlyTheLightColorsAndroidNeeds() {
        assertEquals(sharedColors(ReePalette.light, ReeColors.light), appColors("values"))
    }

    @Test
    fun theAppHasOnlyTheDarkColorsAndroidNeeds() {
        assertEquals(sharedColors(ReePalette.dark, ReeColors.dark), appColors("values-night"))
    }

    private fun sharedColors(palette: ReePalette, colors: ReeColors): Map<String, String> = mapOf(
        "app_background_color" to hex(palette.appBackgroundColor),
        "normal_text_color" to hex(colors.normalTextColor.default),
        "pdf_viewer_sb_bg_color" to hex(colors.pdfViewerSbBgColor.default)
    )

    private fun appColors(folder: String): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("../app/src/main/res/$folder/colors.xml"))
            .getElementsByTagName("color")
        return (0 until nodes.length).associate { index ->
            val element = nodes.item(index) as Element
            element.getAttribute("name") to element.textContent.trim().uppercase()
        }
    }

    private fun hex(color: Color): String = "#%08X".format(color.toArgb())
}
