package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject

internal object PdfFormKeys {
    const val SMALL_BYTES = 16 * 1024
    val MATRIX = PdfName("Matrix")
    val BOX = PdfName("BBox")
    val RESOURCES = PdfName("Resources")
    val GROUP = PdfName("Group")
    val LENGTH = PdfName("Length")
    val OPTIONAL = PdfName("OC")
    val REFERENCE = PdfName("Ref")
    val X_OBJECT = PdfName("XObject")
    val PATTERN = PdfName("Pattern")
    val COLOR_SPACE = PdfName("ColorSpace")
    val GRAPHICS_STATE = PdfName("ExtGState")
    val FONT = PdfName("Font")
    val SHADING = PdfName("Shading")
    val PROPERTIES = PdfName("Properties")
    val CATEGORIES = listOf(X_OBJECT, PATTERN, COLOR_SPACE, GRAPHICS_STATE, FONT, SHADING, PROPERTIES)
    val GLYPHS = PdfName("CharProcs")
    private val SOFT_MASK = PdfName("SMask")
    private val MASK_FORM = PdfName("G")
    private val DEFAULT_COLORS = listOf("DefaultGray", "DefaultRGB", "DefaultCMYK").map(::PdfName)
    private val LAYER = PdfName(PdfPrivateNames.LAYER)
    private val MERGED = PdfName(PdfPrivateNames.MERGED)

    fun bitOf(category: PdfName): Int = 1 shl CATEGORIES.indexOf(category)

    fun hasDefaultColors(resources: PdfDictionary, objects: PdfSourceObjects): Boolean =
        objects.dictionary(resources[COLOR_SPACE])?.let { spaces -> DEFAULT_COLORS.any { spaces[it] != null } } == true

    fun maskOf(graphicsState: PdfObject?, objects: PdfSourceObjects): PdfSourceForm? =
        objects.form(objects.dictionary(objects.dictionary(graphicsState)?.get(SOFT_MASK))?.get(MASK_FORM))

    fun isLayer(form: PdfSourceForm, objects: PdfSourceObjects): Boolean = objects.privateData(form.dictionary)?.let { objects.isTrue(it[LAYER]) } == true

    fun isMerged(form: PdfSourceForm, objects: PdfSourceObjects): Boolean = objects.privateData(form.dictionary)?.let { objects.isTrue(it[MERGED]) } == true

    fun isSmall(form: PdfSourceForm, objects: PdfSourceObjects): Boolean = (objects.number(form.dictionary[LENGTH])?.intValue() ?: 0) <= SMALL_BYTES

    fun isPlain(form: PdfSourceForm, objects: PdfSourceObjects): Boolean =
        form.dictionary[OPTIONAL] == null && form.dictionary[REFERENCE] == null && !isLayer(form, objects)
}
