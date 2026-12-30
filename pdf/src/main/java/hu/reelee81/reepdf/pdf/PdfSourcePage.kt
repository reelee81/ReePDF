package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNull
import hu.reelee81.reepdf.core.PdfObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class PdfSourcePage(private val objects: PdfSourceObjects, loaded: PdfObjectSource.Loaded) {
    private val dictionary = loaded.toObject() as? PdfDictionary ?: throw PdfObjectSource.BrokenObjectException("A page is missing")

    val resources: PdfDictionary by lazy { objects.dictionary(dictionary[RESOURCES]) ?: PdfDictionary() }

    val hasXObjects: Boolean get() = !objects.dictionary(resources[X_OBJECT])?.keys.isNullOrEmpty()

    val group: PdfObject? get() = dictionary[GROUP]?.takeIf { objects.dictionary(it) != null }

    val hasUserUnit: Boolean get() = objects.value(dictionary[USER_UNIT]).let { it != null && it != PdfNull }

    val isTurned: Boolean get() = (objects.number(dictionary[ROTATE])?.intValue() ?: 0) % FULL_TURN != 0

    val streams: List<Int> get() = objects.streams(dictionary[CONTENTS])

    val layer: Int by lazy {
        val number = (objects.privateData(dictionary)?.get(LAYER_FORM) as? PdfIndirectReference)?.objNumber ?: 0
        val forms = if (number > 0) objects.dictionary(resources[X_OBJECT]) else null
        if (forms != null && forms.keys.any { (forms[it] as? PdfIndirectReference)?.objNumber == number }) number else 0
    }

    fun isSheet(content: PdfByteText): Boolean {
        val base = objects.privateData(dictionary)?.let { objects.dictionary(it[BASE]) } ?: return false
        return objects.number(base[LENGTH])?.intValue() == content.size - streams.size
    }

    fun visibleBox(): NupBox {
        val media = validBox(dictionary[MEDIA_BOX]) ?: LETTER
        val crop = validBox(dictionary[CROP_BOX]) ?: return media
        val left = max(media.x, crop.x)
        val bottom = max(media.y, crop.y)
        val right = min(media.x + media.width, crop.x + crop.width)
        val top = min(media.y + media.height, crop.y + crop.height)
        return if (right > left && top > bottom) NupBox(left, bottom, right - left, top - bottom) else media
    }

    fun shownSize(): Pair<Float, Float>? {
        val box = box(dictionary[CROP_BOX]) ?: box(dictionary[MEDIA_BOX]) ?: return null
        val ownRotate = objects.number(objects.privateData(dictionary)?.get(OWN_ROTATE))?.intValue() ?: 0
        return if (ownRotate % HALF_TURN == 0) box.width to box.height else box.height to box.width
    }

    private fun box(of: PdfObject?): NupBox? {
        val (x1, y1, x2, y2) = objects.numbers(of, BOX_SIZE)?.map { it.doubleValue().toFloat() } ?: return null
        return NupBox(min(x1, x2), min(y1, y2), abs(x2 - x1), abs(y2 - y1))
    }

    private fun validBox(of: PdfObject?): NupBox? = box(of)?.takeIf { it.width > 0f && it.height > 0f }

    private companion object {
        const val FULL_TURN = 360
        const val HALF_TURN = 180
        const val BOX_SIZE = 4
        val LETTER = NupBox(0f, 0f, 612f, 792f)
        val RESOURCES = PdfName("Resources")
        val GROUP = PdfName("Group")
        val USER_UNIT = PdfName("UserUnit")
        val ROTATE = PdfName("Rotate")
        val CONTENTS = PdfName("Contents")
        val MEDIA_BOX = PdfName("MediaBox")
        val CROP_BOX = PdfName("CropBox")
        val X_OBJECT = PdfName("XObject")
        val BASE = PdfName(PdfPrivateNames.BASE)
        val LENGTH = PdfName(PdfPrivateNames.LENGTH)
        val LAYER_FORM = PdfName(PdfPrivateNames.LAYER_FORM)
        val OWN_ROTATE = PdfName(PdfPrivateNames.OWN_ROTATE)
    }
}
