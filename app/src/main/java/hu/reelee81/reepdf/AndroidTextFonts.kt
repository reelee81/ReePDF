package hu.reelee81.reepdf

import android.content.res.Resources
import hu.reelee81.reepdf.pdf.PdfTextFonts
import hu.reelee81.reepdf.viewer.RobotoFonts
import hu.reelee81.reepdf.viewer.ViewerMarkText
import hu.reelee81.reepdf.viewer.ViewerTextFontSource
import hu.reelee81.reepdf.viewer.ViewerTextFonts

class AndroidTextFonts(private val resources: Resources) : PdfTextFonts, ViewerTextFontSource {
    override fun bytes(weight: Int): ByteArray = RobotoFonts.bytes(resources, weight)

    fun preloaded(): ViewerTextFonts = ViewerTextFonts(this).also { fonts -> ViewerMarkText.WEIGHTS.forEach { fonts.font(it) } }
}
