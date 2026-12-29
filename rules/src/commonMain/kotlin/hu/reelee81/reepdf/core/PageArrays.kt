package hu.reelee81.reepdf.core

class PageArrays(val rotation: IntArray, val position: IntArray, val crops: Map<Int, PdfCropRect>) {
    override fun equals(other: Any?): Boolean =
        other is PageArrays && rotation.contentEquals(other.rotation) && position.contentEquals(other.position) && crops == other.crops

    override fun hashCode(): Int = (rotation.contentHashCode() * 31 + position.contentHashCode()) * 31 + crops.hashCode()
}

data class PagesShown(val operation: Long, val selected: Set<Int>, val built: NupConfig?, val defaultPosition: Int)

class SavedPages(val arrays: PageArrays, val shown: PagesShown?)
