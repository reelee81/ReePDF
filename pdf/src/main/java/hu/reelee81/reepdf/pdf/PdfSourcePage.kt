package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class PdfSourcePage(private val objects: PdfSourceObjects, loaded: PdfObjectSource.Loaded) {
    private val dictionary = loaded.toObject() as? PdfDictionary ?: throw PdfObjectSource.BrokenObjectException("A page is missing")

    private val privateData: PdfDictionary? by lazy { objects.privateData(dictionary) }

    private val resources: PdfDictionary by lazy { objects.dictionary(dictionary[PdfFormKeys.RESOURCES]) ?: PdfDictionary() }

    private val parts: PdfDictionary by lazy { objects.dictionary(resources[PdfFormKeys.X_OBJECT]) ?: PdfDictionary() }

    val group: PdfObject? get() = dictionary[PdfFormKeys.GROUP]?.takeIf { objects.dictionary(it) != null }

    val hasColorSpaces: Boolean get() = resources[PdfFormKeys.COLOR_SPACE] != null

    val streams: List<Int> get() = objects.streams(dictionary[CONTENTS])

    val layer: Int by lazy { ownPart(LAYER_FORM) }

    val isContentMoved: Boolean get() = ownPart(CONTENT_FORM) > 0

    fun isSheet(content: PdfByteText): Boolean {
        val length = objects.number(objects.dictionary(privateData?.get(BASE))?.get(LENGTH))?.intValue() ?: return false
        val added = objects.number(privateData?.get(ADDED))?.intValue() ?: 0
        return length + added == content.size - streams.size
    }

    fun part(name: PdfName): Int = (parts[name] as? PdfIndirectReference)?.objNumber ?: 0

    fun resourcesOfThePlaced(content: PdfByteText, copier: PdfPageCopier): PdfDictionary? {
        if (parts.keys.size < 2) return null
        val placed = PdfContentRules.placedParts(content) ?: return null
        if (placed.size == parts.keys.size || placed.any { copier.hasNoListOfItsOwn(copier.copyObject(part(it))) }) return null
        val kept = PdfDictionary()
        for (name in placed) parts[name]?.let { kept.put(name, it) }
        return copier.resourcesWith(kept, resources)
    }

    private fun ownPart(key: PdfName): Int {
        val number = (privateData?.get(key) as? PdfIndirectReference)?.objNumber ?: return 0
        return if (parts.keys.any { part(it) == number }) number else 0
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
        val ownRotate = objects.number(privateData?.get(OWN_ROTATE))?.intValue() ?: 0
        return if (ownRotate % HALF_TURN == 0) box.width to box.height else box.height to box.width
    }

    private fun box(of: PdfObject?): NupBox? {
        val (x1, y1, x2, y2) = objects.numbers(of, BOX_SIZE)?.map { it.doubleValue().toFloat() } ?: return null
        return NupBox(min(x1, x2), min(y1, y2), abs(x2 - x1), abs(y2 - y1))
    }

    private fun validBox(of: PdfObject?): NupBox? = box(of)?.takeIf { it.width > 0f && it.height > 0f }

    private companion object {
        const val HALF_TURN = 180
        const val BOX_SIZE = 4
        val LETTER = NupBox(0f, 0f, 612f, 792f)
        val CONTENTS = PdfName("Contents")
        val MEDIA_BOX = PdfName("MediaBox")
        val CROP_BOX = PdfName("CropBox")
        val BASE = PdfName(PdfPrivateNames.BASE)
        val LENGTH = PdfName(PdfPrivateNames.LENGTH)
        val LAYER_FORM = PdfName(PdfPrivateNames.LAYER_FORM)
        val CONTENT_FORM = PdfName(PdfPrivateNames.CONTENT_FORM)
        val ADDED = PdfName(PdfPrivateNames.ADDED)
        val OWN_ROTATE = PdfName(PdfPrivateNames.OWN_ROTATE)
    }
}
