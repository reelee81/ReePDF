package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfString
import hu.reelee81.reepdf.core.SourcePageArrays
import kotlin.math.max
import kotlin.math.min

internal class PdfImportedPage(private val taken: PdfDictionary, private val objects: PdfSourceObjects) {
    private class Box(numbers: List<PdfNumber>) {
        val written = PdfArray(numbers)
        private val places = numbers.map { it.doubleValue().toFloat() }
        private val left = min(places[0], places[2])
        private val bottom = min(places[1], places[3])
        private val right = max(places[0], places[2])
        private val top = max(places[1], places[3])

        val isValid: Boolean get() = isLength(right - left) && isLength(top - bottom)

        fun meets(other: Box): Boolean = right > other.left && left < other.right && top > other.bottom && bottom < other.top

        private fun isLength(size: Float) = size > 0f && size < LONGEST_SIDE
    }

    private val rotate = objects.number(taken[ROTATE])
    private val turns = rotate?.intValue()?.let(SourcePageArrays::quarterTurnsOfPageRotate)
    private val page = boxOf(taken[MEDIA_BOX]) ?: LETTER
    private val crop = boxOf(taken[CROP_BOX])
    private val isVisible = crop == null || crop.meets(page)

    val quarterTurns: Int = turns ?: 0

    val contents: PdfObject? get() = taken[CONTENTS].takeIf { isVisible }

    fun entries(now: () -> PdfString): PdfDictionary {
        val entries = PdfDictionary()
        entries.put(MEDIA_BOX, page.written)
        if (crop != null && isVisible) entries.put(CROP_BOX, crop.written)
        if (rotate != null && turns == null) entries.put(ROTATE, rotate)
        addPrivateData(entries, if (quarterTurns == 0) null else now())
        return entries
    }

    private fun addPrivateData(entries: PdfDictionary, turnedAt: PdfString?) {
        val info = objects.dictionary(taken[PIECE_INFO])
        val piece = objects.dictionary(info?.get(APP))
        (turnedAt ?: taken[LAST_MODIFIED])?.let { entries.put(LAST_MODIFIED, it) }
        if (info == null && turnedAt == null) return

        val ownInfo = info?.copy() ?: PdfDictionary()
        if (piece != null || turnedAt != null) {
            val data = objects.dictionary(piece?.get(PRIVATE))?.copy(leftOut = KEYS_OF_THE_WORKSPACE) ?: PdfDictionary()
            val ownPiece = piece?.copy() ?: PdfDictionary()
            if (turnedAt != null) {
                data.put(OWN_ROTATE, PdfNumber((QUARTER_TURNS - quarterTurns) * QUARTER_TURN))
                ownPiece.put(LAST_MODIFIED, turnedAt)
            }
            ownPiece.put(PRIVATE, data)
            ownInfo.put(APP, ownPiece)
        }
        entries.put(PIECE_INFO, ownInfo)
    }

    private fun boxOf(value: PdfObject?): Box? {
        val numbers = (objects.value(value) as? PdfArray)?.take(BOX_SIZE)?.mapNotNull(objects::number) ?: return null
        return if (numbers.size == BOX_SIZE) Box(numbers).takeIf(Box::isValid) else null
    }

    companion object {
        private const val BOX_SIZE = 4
        private const val LONGEST_SIDE = 1e9f
        private const val QUARTER_TURNS = 4
        private const val QUARTER_TURN = 90
        private val LETTER = Box(listOf(0, 0, 612, 792).map(::PdfNumber))
        private val MEDIA_BOX = PdfName("MediaBox")
        private val CROP_BOX = PdfName("CropBox")
        private val ROTATE = PdfName("Rotate")
        private val CONTENTS = PdfName("Contents")
        private val PIECE_INFO = PdfName("PieceInfo")
        private val LAST_MODIFIED = PdfName("LastModified")
        private val APP = PdfName(PdfPrivateNames.APP)
        private val PRIVATE = PdfName("Private")
        private val OWN_ROTATE = PdfName(PdfPrivateNames.OWN_ROTATE)
        private val KEYS_OF_THE_WORKSPACE = setOf(PdfPrivateNames.OWN_ROTATE, PdfPrivateNames.LAYER_FORM, PdfPrivateNames.CONTENT_FORM, PdfPrivateNames.WRAP, PdfPrivateNames.ADDED).map(::PdfName).toSet()
        val TAKEN_KEYS = listOf(MEDIA_BOX, CROP_BOX, ROTATE, CONTENTS, PIECE_INFO, LAST_MODIFIED, PdfName("Kids"), PdfName("Count"))
    }
}
