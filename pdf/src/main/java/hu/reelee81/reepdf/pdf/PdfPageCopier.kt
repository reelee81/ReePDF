package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNull
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens

internal class PdfPageCopier(
    private val source: PdfObjectSource,
    private val target: PdfDocumentWriter,
    private val sharing: PdfContentTable?,
    private val ensureActive: () -> Unit = {},
    private val onBroken: (PdfObjectSource.BrokenObjectException) -> Unit = { throw it }
) {
    private class Level {
        val loaded = PdfObjectSource.Loaded()
        val text = PdfByteText()
    }

    private class Postponed(val number: Int, val reserved: Int)

    private val levels = ArrayList<Level>()
    private val postponed = ArrayDeque<Postponed>()
    private var states = IntArray(source.objectCount)
    private var hasLayers = false
    private var isPage = false

    init {
        for (page in source.pages) setState(page, NOTHING)
    }

    fun copyPage(index: Int): Boolean {
        ensureActive()
        val level = level(0)
        if (!load { source.loadPage(index, level.loaded) }) return false
        val traits = traitsOf(level.loaded)
        if (traits and DICTIONARY == 0) {
            onBroken(PdfObjectSource.BrokenObjectException("Page ${index + 1} is missing"))
            return false
        }
        isPage = true
        describe(level, 0, traits, PAGE_KEYS_LEFT_OUT)
        isPage = false
        level.text.add("/Type/Page")
        if (traits and BOXED == 0) level.text.add("/MediaBox[0 0 612 792]")
        if (traits and RESOURCES == 0) level.text.add("/Resources<<>>")
        target.writePage(level.text)
        copyPostponed()
        return true
    }

    fun loadPage(index: Int): PdfObjectSource.Loaded {
        ensureActive()
        return level(0).loaded.also { source.loadPage(index, it) }
    }

    fun copyLoadedPageAsForm(box: String, content: PdfPageContent, whole: PdfByteText?): Int {
        val level = level(0)
        val traits = traitsOf(level.loaded)
        describe(level, 0, traits, leftOut = 0, kept = RESOURCES or GROUP)
        level.text.add("/Type/XObject/Subtype/Form/BBox[$box]")
        if (traits and RESOURCES == 0) level.text.add("/Resources<<>>")
        copyPostponed()
        if (whole != null) return writeStream(level.text, whole)
        return writeBlocks(level.text, UNKNOWN_LENGTH, 0, sharing, compresses = true, encrypts = true) { use ->
            content.forEachBlock { bytes, count ->
                ensureActive()
                use(bytes, count)
                true
            }
        }
    }

    fun writeStream(head: PdfByteText, content: PdfByteText, isShared: Boolean = true): Int =
        writeData(head, content.bytes, 0, content.size, 0, sharing.takeIf { isShared }, compresses = true, encrypts = true)

    fun copyObject(number: Int): Int = copy(number, 1).also { copyPostponed() }

    fun isCopied(number: Int): Boolean = stateOf(number) != NEW

    fun copied(value: PdfObject): PdfObject = value.withReferences { reference ->
        copy(reference.objNumber, 1).takeIf { it > 0 }?.let(::PdfIndirectReference) ?: PdfNull
    }.also { copyPostponed() }

    fun copyMarked(number: Int, marks: String) {
        val level = level(1)
        if (load { source.loadObject(number, level.loaded) }) write(number, level, 1, 0, marks)
        copyPostponed()
    }

    fun finish() {
        if (!hasLayers) return
        val properties = source.catalogEntry(LAYER_PROPERTIES) as? PdfDictionary ?: return
        target.layers.add(properties, ::stateOf)
    }

    private fun copyPostponed() {
        while (postponed.isNotEmpty()) postponed.removeFirst().let { follow(it.number, 1, it.reserved) }
    }

    private fun copy(number: Int, depth: Int): Int {
        val state = stateOf(number)
        return when {
            state == NEW -> follow(number, depth, 0)
            state == ACTIVE -> target.newNumber().also { setState(number, ACTIVE - it) }
            state == NOTHING -> 0
            state < ACTIVE -> ACTIVE - state
            else -> state
        }
    }

    private fun postpone(number: Int): Int {
        val reserved = target.newNumber()
        setState(number, reserved)
        postponed += Postponed(number, reserved)
        return reserved
    }

    private fun follow(first: Int, depth: Int, reserved: Int): Int {
        val level = level(depth)
        var number = first
        repeat(MAX_REFERENCES) {
            if (!load { source.loadObject(number, level.loaded) }) {
                if (reserved == 0) setState(number, NOTHING)
                return 0
            }
            if (level.loaded.bytes[0].toInt() != PdfTokens.REFERENCE) return if (depth > MAX_DEPTH) postpone(number) else write(number, level, depth, reserved)
            number = numberAt(level.loaded.bytes, 1)
            if (reserved == 0 && stateOf(number) != NEW) return copy(number, depth)
        }
        return 0
    }

    private fun write(number: Int, level: Level, depth: Int, reserved: Int, marks: String? = null): Int {
        val loaded = level.loaded
        val traits = traitsOf(loaded)
        if (traits and (PAGE_NODE or NULL) != 0) {
            if (reserved == 0) setState(number, NOTHING)
            return 0
        }
        if (reserved == 0) setState(number, ACTIVE)
        val isFiltered = loaded.isStream && isFiltered(loaded, traits)
        val leftOut = if (!loaded.isStream) 0 else if (isFiltered) LENGTH else LENGTH or FILTER or PARAMETERS
        describe(level, depth, traits, if (marks == null) leftOut else leftOut or PRIVATE)
        if (marks != null) level.text.add(marks)
        if (traits and LAYER != 0) hasLayers = true

        val state = stateOf(number)
        val given = if (reserved > 0) reserved else if (state < ACTIVE) ACTIVE - state else 0
        val isPageArray = isPage && depth == 1 && !loaded.isStream && traits and DICTIONARY == 0
        val table = sharing?.takeIf { given == 0 && marks == null && !isPageArray && isShareable(traits, loaded.isStream) }
        val written = if (loaded.isStream) {
            val compresses = !isFiltered && traits and METADATA == 0
            val encrypts = traits and OWN_CRYPT == 0
            if (loaded.isLarge) {
                writeBlocks(level.text, loaded.length, given, table, compresses, encrypts) { use -> forEachRawBlock(number, use) }
            } else {
                writeData(level.text, loaded.bytes, loaded.textSize, loaded.dataSize, given, table, compresses, encrypts)
            }
        } else {
            if (traits and DICTIONARY != 0) level.text.add(">>")
            writeOther(level, given, table)
        }
        if (reserved == 0) setState(number, written)
        return written
    }

    private fun writeOther(level: Level, given: Int, table: PdfContentTable?): Int {
        if (table != null) {
            table.begin(level.text, isStream = false)
            table.finish()
            table.number().takeIf { it > 0 }?.let { return it }
        }
        val number = if (given > 0) given else target.newNumber()
        target.writeObject(number, level.text)
        table?.remember(number)
        return number
    }

    private fun writeData(
        head: PdfByteText, data: ByteArray, from: Int, count: Int, given: Int, table: PdfContentTable?, compresses: Boolean, encrypts: Boolean
    ): Int {
        if (table != null) {
            table.begin(head, isStream = true)
            table.update(data, from, count)
            table.finish()
            table.number().takeIf { it > 0 }?.let { return it }
        }
        val number = if (given > 0) given else target.newNumber()
        target.beginStream(number, head, compresses, encrypts, count)
        target.append(data, from, count)
        target.endStream()
        table?.remember(number)
        return number
    }

    private inline fun writeBlocks(
        head: PdfByteText, length: Long, given: Int, table: PdfContentTable?, compresses: Boolean, encrypts: Boolean,
        forEachBlock: (use: (bytes: ByteArray, count: Int) -> Unit) -> Unit
    ): Int {
        val isHashed = table != null && !table.isNewOutline(head, length)
        table?.begin(head, isStream = true)
        if (table != null && isHashed) {
            forEachBlock { bytes, count -> table.update(bytes, 0, count) }
            table.finish()
            table.number().takeIf { it > 0 }?.let { return it }
        }
        val number = if (given > 0) given else target.newNumber()
        target.beginStream(number, head, compresses, encrypts)
        forEachBlock { bytes, count ->
            if (!isHashed) table?.update(bytes, 0, count)
            target.append(bytes, 0, count)
        }
        target.endStream()
        if (!isHashed) table?.finish()
        table?.remember(number)
        return number
    }

    private fun forEachRawBlock(number: Int, use: (bytes: ByteArray, count: Int) -> Unit) {
        source.openStream(number, isDecoded = false)
        while (true) {
            ensureActive()
            val count = source.readBlock()
            if (count == 0) return
            use(source.block, count)
        }
    }

    private inline fun load(read: () -> Unit): Boolean = try {
        read()
        true
    } catch (e: PdfObjectSource.BrokenObjectException) {
        onBroken(e)
        false
    }

    private fun isShareable(traits: Int, isStream: Boolean): Boolean =
        traits and UNSHAREABLE_TYPE == 0 && traits and (if (isStream) PRIVATE else PRIVATE or OWNED or NAVIGATION) == 0

    private fun isFiltered(loaded: PdfObjectSource.Loaded, traits: Int): Boolean {
        if (traits and FILTERED == 0) return false
        val from = filterOf(loaded)
        if (loaded.bytes[from].toInt() != PdfTokens.REFERENCE) return loaded.bytes[from] == SLASH || loaded.bytes[from] == BRACKET
        val filter = PdfObjectSource.Loaded()
        return load { source.loadObject(numberAt(loaded.bytes, from + 1), filter) } && (filter.bytes[0] == SLASH || filter.bytes[0] == BRACKET)
    }

    private fun describe(level: Level, depth: Int, traits: Int, leftOut: Int, kept: Int = EVERYTHING) {
        val text = level.loaded.bytes
        val end = level.loaded.textSize
        level.text.clear()
        if (traits and DICTIONARY == 0) return copyValue(level, 0, end, depth)
        level.text.add(LESS)
        level.text.add(LESS)
        var at = 2
        while (at < end - 2) {
            val next = nextKey(text, at + 1, end - 2)
            val key = keyAt(text, at + 2)
            if (key and leftOut == 0 && (kept == EVERYTHING || key and kept != 0)) copyValue(level, at + 1, next, depth)
            at = next
        }
    }

    private fun copyValue(level: Level, from: Int, to: Int, depth: Int) {
        val text = level.loaded.bytes
        var start = from
        for (at in from until to) {
            if (text[at].toInt() != PdfTokens.REFERENCE) continue
            level.text.add(text, start, at - start)
            val copied = copy(numberAt(text, at + 1), depth + 1)
            if (copied > 0) level.text.add(copied) else level.text.add(NULL_TEXT)
            start = at + 1
            while (text[start] != SPACE) start++
            if (copied <= 0) start += REFERENCE_END
        }
        level.text.add(text, start, to - start)
    }

    private fun numberAt(text: ByteArray, from: Int): Int {
        var number = 0
        var at = from
        while (text[at] != SPACE) number = number * 10 + (text[at++] - ZERO)
        return number
    }

    private fun nextKey(text: ByteArray, from: Int, end: Int): Int {
        var at = from
        while (at < end && text[at].toInt() != PdfTokens.KEY) at++
        return at
    }

    private fun filterOf(loaded: PdfObjectSource.Loaded): Int {
        val text = loaded.bytes
        var at = 2
        while (keyAt(text, at + 2) != FILTER) at = nextKey(text, at + 1, loaded.textSize)
        return at + FILTER_VALUE
    }

    private fun isNameAt(text: ByteArray, from: Int, name: ByteArray): Boolean {
        for (index in name.indices) if (text[from + index] != name[index]) return false
        return text[from + name.size] == SPACE
    }

    private fun keyAt(text: ByteArray, from: Int): Int {
        for (index in KEYS.indices) if (isNameAt(text, from, KEYS[index])) return KEY_TRAITS[index]
        return 0
    }

    private fun traitsOf(loaded: PdfObjectSource.Loaded): Int {
        val text = loaded.bytes
        val end = loaded.textSize
        if (text[0] == NULL_TEXT[0]) return NULL
        if (end < 4 || text[0] != LESS || text[1] != LESS) return 0
        var traits = DICTIONARY
        var at = 2
        while (at < end - 2) {
            val key = keyAt(text, at + 2)
            val next = nextKey(text, at + 1, end - 2)
            traits = traits or when (key) {
                TYPED -> TYPED or typeAt(text, at + TYPE_VALUE)
                KIND -> if (isNameAt(text, at + SUBTYPE_VALUE, LINK)) NAVIGATION else 0
                ACTION -> if (isNameAt(text, at + ACTION_VALUE, GO_TO)) NAVIGATION else 0
                FILTER -> FILTERED or if (hasOwnCrypt(text, at, next)) OWN_CRYPT else 0
                else -> key
            }
            at = next
        }
        return traits
    }

    private fun typeAt(text: ByteArray, from: Int): Int = when {
        isNameAt(text, from, PAGE) || isNameAt(text, from, PAGES) || isNameAt(text, from, CATALOG) -> PAGE_NODE
        isNameAt(text, from, LAYER_GROUP) || isNameAt(text, from, LAYER_MEMBERSHIP) -> LAYER or UNSHAREABLE_TYPE
        isNameAt(text, from, METADATA_TYPE) -> METADATA
        else -> {
            var result = 0
            for (type in UNSHAREABLE_TYPES) if (isNameAt(text, from, type)) result = UNSHAREABLE_TYPE
            result
        }
    }

    private fun hasOwnCrypt(text: ByteArray, from: Int, to: Int): Boolean {
        for (at in from until to - CRYPT.size) if (text[at] == SLASH && isNameAt(text, at + 1, CRYPT)) return true
        return false
    }

    private fun level(depth: Int): Level {
        while (levels.size <= depth) levels += Level()
        return levels[depth]
    }

    private fun stateOf(number: Int): Int = if (number > 0) states.getOrElse(number) { NEW } else NOTHING

    private fun setState(number: Int, state: Int) {
        if (number >= states.size) states = states.copyOf(maxOf(number + 1, source.objectCount))
        states[number] = state
    }

    private companion object {
        const val NEW = 0
        const val ACTIVE = -1
        const val NOTHING = Int.MIN_VALUE
        const val MAX_DEPTH = 100
        const val MAX_REFERENCES = 10
        const val REFERENCE_END = 4
        const val UNKNOWN_LENGTH = -1L
        const val EVERYTHING = 0

        const val DICTIONARY = 1
        const val NULL = 1 shl 1
        const val PAGE_NODE = 1 shl 2
        const val LAYER = 1 shl 3
        const val METADATA = 1 shl 4
        const val UNSHAREABLE_TYPE = 1 shl 5
        const val NAVIGATION = 1 shl 6
        const val OWN_CRYPT = 1 shl 7
        const val FILTERED = 1 shl 8
        const val TYPED = 1 shl 9
        const val KIND = 1 shl 10
        const val ACTION = 1 shl 11
        const val FILTER = 1 shl 12
        const val PARAMETERS = 1 shl 13
        const val LENGTH = 1 shl 14
        const val PRIVATE = 1 shl 15
        const val OWNED = 1 shl 16
        const val BOXED = 1 shl 17
        const val RESOURCES = 1 shl 18
        const val PARENT = 1 shl 19
        const val ANNOTATIONS = 1 shl 20
        const val PAGE_ONLY = 1 shl 21
        const val GROUP = 1 shl 22
        const val PAGE_KEYS_LEFT_OUT = TYPED or PARENT or ANNOTATIONS or PAGE_ONLY

        val KEYS = listOf(
            "Type", "Subtype", "S", "Filter", "DecodeParms", "Length", "PieceInfo", "P", "Kids", "FT", "Rect",
            "MediaBox", "Resources", "Parent", "Annots", "StructParents", "B", "Group"
        ).map(::latin).toTypedArray()
        val KEY_TRAITS = intArrayOf(
            TYPED, KIND, ACTION, FILTER, PARAMETERS, LENGTH, PRIVATE, OWNED, OWNED, OWNED, OWNED,
            BOXED, RESOURCES, PARENT or OWNED, ANNOTATIONS or OWNED, PAGE_ONLY, PAGE_ONLY, GROUP
        )
        const val TYPE_VALUE = 8
        const val SUBTYPE_VALUE = 11
        const val ACTION_VALUE = 5
        const val FILTER_VALUE = 9

        val PAGE = latin("Page")
        val PAGES = latin("Pages")
        val CATALOG = latin("Catalog")
        val LAYER_GROUP = latin("OCG")
        val LAYER_MEMBERSHIP = latin("OCMD")
        val METADATA_TYPE = latin("Metadata")
        val UNSHAREABLE_TYPES = listOf("Annot", "StructElem", "StructTreeRoot", "Outlines", "Sig").map(::latin).toTypedArray()
        val LINK = latin("Link")
        val GO_TO = latin("GoTo")
        val CRYPT = latin("Crypt")
        val LAYER_PROPERTIES = PdfName("OCProperties")

        val NULL_TEXT = latin("null")
        const val SPACE = ' '.code.toByte()
        const val SLASH = '/'.code.toByte()
        const val BRACKET = '['.code.toByte()
        const val LESS = '<'.code.toByte()
        const val ZERO = '0'.code.toByte()

        fun latin(text: String) = text.toByteArray(Charsets.ISO_8859_1)
    }
}
