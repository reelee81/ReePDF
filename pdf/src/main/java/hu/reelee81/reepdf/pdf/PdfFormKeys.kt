package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject

internal object PdfFormKeys {
    val BOX = PdfName("BBox")
    val RESOURCES = PdfName("Resources")
    val GROUP = PdfName("Group")
    val LENGTH = PdfName("Length")
    val OPTIONAL = PdfName("OC")
    val X_OBJECT = PdfName("XObject")
    val PATTERN = PdfName("Pattern")
    val COLOR_SPACE = PdfName("ColorSpace")
    val GRAPHICS_STATE = PdfName("ExtGState")
    val FONT = PdfName("Font")
    val SHADING = PdfName("Shading")
    val PROPERTIES = PdfName("Properties")
    val CATEGORIES = listOf(X_OBJECT, PATTERN, COLOR_SPACE, GRAPHICS_STATE, FONT, SHADING, PROPERTIES)
    val HOLDING = listOf(X_OBJECT, PATTERN, GRAPHICS_STATE, FONT).map(CATEGORIES::indexOf)
    val GLYPHS = PdfName("CharProcs")
    val SOFT_MASK = PdfName("SMask")
    val MASK_FORM = PdfName("G")
    val DEFAULT_COLORS = listOf("DefaultGray", "DefaultRGB", "DefaultCMYK").map(::PdfName)

    fun bitOf(category: PdfName): Int = 1 shl CATEGORIES.indexOf(category)

    fun hasBit(bits: Int, category: Int): Boolean = bits shr category and 1 == 1

    fun partsOf(category: Int, value: PdfObject, objects: PdfSourceObjects): List<PdfSourceForm> = when (CATEGORIES[category]) {
        X_OBJECT -> listOfNotNull(objects.form(value))
        PATTERN -> listOfNotNull(objects.stream(value))
        GRAPHICS_STATE -> listOfNotNull(maskOf(value, objects))
        FONT -> glyphsOf(value, objects)
        else -> emptyList()
    }

    private fun glyphsOf(value: PdfObject, objects: PdfSourceObjects): List<PdfSourceForm> {
        val font = objects.value(value) as? PdfDictionary
        val glyphs = objects.value(font?.get(GLYPHS)) as? PdfDictionary
        if (glyphs == null || objects.value(font?.get(RESOURCES)) is PdfDictionary) return emptyList()
        return glyphs.keys.mapNotNull { objects.stream(glyphs[it]) }
    }

    fun maskOf(graphicsState: PdfObject?, objects: PdfSourceObjects): PdfSourceForm? =
        objects.form(((objects.value(graphicsState) as? PdfDictionary)?.get(SOFT_MASK)?.let(objects::value) as? PdfDictionary)?.get(MASK_FORM))
}
