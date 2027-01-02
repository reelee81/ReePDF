package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNull
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens
import java.util.BitSet

internal class PdfPageCopier(
    private val source: PdfObjectSource,
    private val target: PdfDocumentWriter,
    private val sharing: PdfContentTable?,
    private val ensureActive: () -> Unit = {},
    private val isSourceKept: Boolean = false,
    private val changes: PdfSourceChanges? = null,
    private val onBroken: (PdfObjectSource.BrokenObjectException) -> Unit = { throw it }
) {
    private class Level {
        val loaded = PdfObjectSource.Loaded()
        val text = PdfByteText()
    }

    private class Postponed(val number: Int, val reserved: Int)

    private val levels = ArrayList<Level>()
    private val postponed = ArrayDeque<Postponed>()
    private val small by lazy { PdfObjectSource.Loaded() }
    private val streams = BitSet()
    private val formsWithoutAList = BitSet()
    private var latestLists: Pair<PdfDictionary, PdfDictionary>? = null
    private val variants = HashMap<Any, Int>()
    private var states = IntArray(source.objectCount)
    private var isPage = false

    init {
        for (page in source.pages) setState(page, NOTHING)
    }

    fun copyPage(index: Int): Boolean {
        ensureActive()
        val loaded = level(0).loaded
        if (!load { source.loadPage(index, loaded) }) return false
        val traits = traitsOf(loaded)
        if (traits and DICTIONARY == 0) {
            onBroken(PdfObjectSource.BrokenObjectException("Page ${index + 1} is missing"))
            return false
        }
        writePage(traits, if (traits and BOXED == 0) "/MediaBox[0 0 612 792]" else "")
        return true
    }

    fun takePage(index: Int): PdfDictionary? {
        ensureActive()
        val level = level(0)
        source.loadPage(index, level.loaded)
        val text = level.loaded.bytes
        if (text[0] != LESS) return null
        val isListNeeded = changes != null && (changes.mayHide || traitsOf(level.loaded) and INSIDE != 0)
        val end = level.loaded.textSize - 2
        level.text.clear()
        level.text.add("<<")
        var at = 2
        var left = 2
        while (at < end) {
            val next = nextKey(text, at + 1, end)
            val isTaken = TAKEN_KEYS.any { isNameAt(text, at + 2, it) }
            if (isTaken || isListNeeded && isNameAt(text, at + 2, RESOURCE_LIST)) level.text.add(text, at, next - at)
            if (!isTaken) {
                System.arraycopy(text, at, text, left, next - at)
                left += next - at
            }
            at = next
        }
        System.arraycopy(text, end, text, left, 2)
        level.loaded.textSize = left + 2
        level.text.add(">>")
        return PdfTokens.objectOf(level.text.bytes, level.text.size) as? PdfDictionary
    }

    fun writeTakenPage(entries: PdfDictionary, contents: List<Int>) {
        val written = copied(entries) as PdfDictionary
        val references = contents.map(::PdfIndirectReference)
        if (references.isNotEmpty()) written.put(CONTENTS, references.singleOrNull() ?: PdfArray(references))
        writePage(traitsOf(level(0).loaded), textOf(written), leftOut = if (written[PdfFormKeys.RESOURCES] == null) 0 else RESOURCES)
    }

    fun copyStream(number: Int): Int = copy(number, 1, isStreamWanted = true).also { copyPostponed() }

    private fun writePage(traits: Int, entries: String, leftOut: Int = 0) {
        val level = level(0)
        isPage = true
        describe(level, 0, traits, PAGE_KEYS_LEFT_OUT or leftOut)
        isPage = false
        level.text.add("/Type/Page")
        level.text.add(entries)
        if (traits or leftOut and RESOURCES == 0) level.text.add("/Resources<<>>")
        target.writePage(level.text)
        copyPostponed()
    }

    fun loadPage(index: Int): PdfObjectSource.Loaded {
        ensureActive()
        return level(0).loaded.also { source.loadPage(index, it) }
    }

    fun copyLoadedPageAsForm(box: String, content: PdfPageContent, whole: PdfByteText?, resources: PdfDictionary? = null): Int {
        val level = level(0)
        val traits = traitsOf(level.loaded)
        describe(level, 0, traits, leftOut = 0, kept = if (resources == null) RESOURCES or GROUP else GROUP)
        level.text.add("/Type/XObject/Subtype/Form/BBox[$box]")
        if (resources != null) level.text.add("/Resources${copied(resources)}") else if (traits and RESOURCES == 0) level.text.add("/Resources<<>>")
        copyPostponed()
        if (whole != null) return writeStream(level.text, whole)
        return writeBlocks(level.text, UNKNOWN_LENGTH, 0, sharing, compresses = true) { use ->
            content.forEachBlock { bytes, count ->
                ensureActive()
                use(bytes, count)
                true
            }
        }
    }

    fun writeStream(head: PdfByteText, content: PdfByteText, isShared: Boolean = true): Int =
        writeData(head, content.bytes, 0, content.size, 0, sharing.takeIf { isShared }, compresses = true)

    fun writeChanged(change: PdfSourceChanges.Change, depth: Int): PdfObject = PdfIndirectReference(-writeVariant(change, depth) { 0 })

    fun variantOf(key: Any, depth: Int, make: () -> PdfSourceChanges.Change?): PdfObject? {
        val known = variants[key]
        val written = when {
            known == null -> {
                ensureActive()
                variants[key] = ACTIVE
                val result = make()?.let { change -> writeVariant(change, depth) { ACTIVE - variants.getValue(key) } } ?: NEW
                result.also { variants[key] = it }
            }
            known == ACTIVE -> target.newNumber().also { variants[key] = ACTIVE - it }
            known < ACTIVE -> ACTIVE - known
            else -> known
        }
        return if (written > 0) PdfIndirectReference(-written) else null
    }

    private inline fun writeVariant(change: PdfSourceChanges.Change, depth: Int, given: () -> Int): Int {
        val head = headOf(change.dictionary, if (change.content == null) emptySet() else PdfSourceChanges.STREAM_KEYS, depth)
        val level = level(depth)
        level.text.clear()
        level.text.add(head)
        val number = given()
        return writeChange(change, level, number, sharing?.takeIf { number == 0 && LAYER_IN_USE !in "${change.dictionary[PIECE_INFO]}" })
    }

    private fun headOf(entries: PdfDictionary, leftOut: Set<PdfName>, depth: Int): String =
        "<<" + textOf(entries.copy(leftOut).withReferences { referred(it, depth) } as PdfDictionary)

    private fun writeChange(change: PdfSourceChanges.Change, level: Level, given: Int, table: PdfContentTable?): Int {
        val content = change.content ?: return level.text.add(">>").let { writeOther(level, given, table) }
        return writeData(level.text, content.bytes, 0, content.size, given, table, compresses = true)
    }

    fun copyObject(number: Int): Int = copy(number, 1).also { copyPostponed() }

    fun hasNoListOfItsOwn(copiedForm: Int): Boolean = formsWithoutAList[copiedForm]

    fun resourcesWith(parts: PdfDictionary, others: PdfDictionary): PdfDictionary {
        val lists = latestLists?.takeIf { (source) -> source === others }?.second ?: PdfDictionary().also { lists ->
            for (key in others.keys - PdfFormKeys.X_OBJECT) others[key]?.let { lists.put(key, if (it is PdfDictionary) writeChanged(PdfSourceChanges.Change(it), 1) else it) }
            latestLists = others to lists
        }
        return lists.copy().also { it.put(PdfFormKeys.X_OBJECT, parts) }
    }

    fun copied(value: PdfObject): PdfObject = value.withReferences { referred(it, 1) }.also { copyPostponed() }

    fun copyMarked(number: Int, marks: String) {
        val level = level(1)
        if (load { source.loadObject(number, level.loaded) }) write(number, level, 1, 0, marks)
        copyPostponed()
    }

    private fun copyPostponed() {
        while (postponed.isNotEmpty()) postponed.removeFirst().let { follow(it.number, 1, it.reserved) }
    }

    private fun copy(number: Int, depth: Int, isStreamWanted: Boolean = false): Int {
        val state = stateOf(number)
        return when {
            state == NEW -> follow(number, depth, 0, isStreamWanted)
            isStreamWanted && !streams[number] -> 0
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

    private fun follow(first: Int, depth: Int, reserved: Int, isStreamWanted: Boolean = false): Int {
        val level = level(depth)
        var number = first
        repeat(MAX_REFERENCES) {
            if (!load { source.loadObject(number, level.loaded) }) {
                if (reserved == 0) setState(number, NOTHING)
                return 0
            }
            if (level.loaded.bytes[0].toInt() != PdfTokens.REFERENCE) return when {
                isStreamWanted && !level.loaded.isStream -> 0
                depth > MAX_DEPTH -> postpone(number)
                else -> write(number, level, depth, reserved)
            }
            number = numberAt(level.loaded.bytes, 1)
            if (reserved == 0 && stateOf(number) != NEW) return copy(number, depth, isStreamWanted)
        }
        return 0
    }

    private fun write(number: Int, level: Level, depth: Int, reserved: Int, marks: String? = null): Int {
        val loaded = level.loaded
        val traits = traitsOf(loaded)
        val filter = if (loaded.isStream) filterOf(loaded, traits) else null
        val isUnreadable = filter?.isLocked == true && !load { source.openStream(number, isDecoded = true) }
        if (isUnreadable || traits and (PAGE_NODE or NULL) != 0) {
            if (reserved == 0) setState(number, NOTHING)
            return 0
        }
        if (reserved == 0) setState(number, ACTIVE)
        val change = if (marks == null && isAsked(traits, loaded.isStream)) {
            changes?.of(number, loaded.toObject() as PdfDictionary, loaded.isStream, this, depth + 1)
        } else null
        val dataFilter = filter.takeIf { change?.content == null }
        if (change == null) {
            val leftOut = if (filter == null) 0 else if (filter === PdfStreamFilter.KEPT) LENGTH else LENGTH or FILTER or PARAMETERS
            describe(level, depth, traits, if (marks == null) leftOut else leftOut or PRIVATE)
        } else {
            val head = headOf(change.dictionary, if (filter == null) emptySet() else if (dataFilter === PdfStreamFilter.KEPT) LENGTH_KEY else PdfSourceChanges.STREAM_KEYS, depth + 1)
            level.text.clear()
            level.text.add(head)
        }
        dataFilter?.entries?.let { entries -> level.text.add(textOf(entries.withReferences { referred(it, depth + 1) } as PdfDictionary)) }
        if (marks != null) level.text.add(marks)

        val state = stateOf(number)
        val given = if (reserved > 0) reserved else if (state < ACTIVE) ACTIVE - state else 0
        val isPageArray = isPage && depth == 1 && !loaded.isStream && traits and DICTIONARY == 0
        val table = sharing?.takeIf { given == 0 && marks == null && !isPageArray && isShareable(traits, loaded.isStream) }
        if (filter != null) streams.set(number)
        val written = if (dataFilter != null) {
            val compresses = !dataFilter.isPacked && traits and METADATA == 0
            if (dataFilter.isLocked || loaded.isLarge) {
                val length = if (dataFilter.isLocked) UNKNOWN_LENGTH else loaded.length
                writeBlocks(level.text, length, given, table, compresses, table?.takeIf { isSourceKept }?.let { readingAgain(number, dataFilter.isLocked, it) }) { use ->
                    forEachBlock(number, dataFilter.isLocked, use)
                }
            } else {
                writeData(level.text, loaded.bytes, loaded.textSize, loaded.dataSize, given, table, compresses)
            }
        } else if (change != null) {
            writeChange(change, level, given, table)
        } else {
            if (traits and DICTIONARY != 0) level.text.add(">>")
            writeOther(level, given, table)
        }
        if (reserved == 0) setState(number, written)
        if (traits and (FORM or RESOURCES) == FORM) formsWithoutAList.set(written)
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
        head: PdfByteText, data: ByteArray, from: Int, count: Int, given: Int, table: PdfContentTable?, compresses: Boolean
    ): Int {
        if (table != null) {
            table.begin(head, isStream = true)
            table.update(data, from, count)
            table.finish()
            table.number().takeIf { it > 0 }?.let { return it }
        }
        val number = if (given > 0) given else target.newNumber()
        target.beginStream(number, head, compresses, encrypts = true, size = count)
        target.append(data, from, count)
        target.endStream()
        table?.remember(number)
        return number
    }

    private inline fun writeBlocks(
        head: PdfByteText, length: Long, given: Int, table: PdfContentTable?, compresses: Boolean, noinline readAgain: (() -> Boolean)? = null,
        forEachBlock: (use: (bytes: ByteArray, count: Int) -> Unit) -> Unit
    ): Int {
        val isNew = table == null || table.isNewOutline(head, length)
        if (table != null && !isNew) {
            table.begin(head, isStream = true)
            forEachBlock { bytes, count -> table.update(bytes, 0, count) }
            table.finish()
            table.number().takeIf { it > 0 }?.let { return it }
        }
        val passing = table.takeIf { isNew && readAgain == null }
        passing?.begin(head, isStream = true)
        val number = if (given > 0) given else target.newNumber()
        target.beginStream(number, head, compresses, encrypts = true)
        forEachBlock { bytes, count ->
            passing?.update(bytes, 0, count)
            target.append(bytes, 0, count)
        }
        target.endStream()
        passing?.finish()
        if (isNew && readAgain != null) table?.readLater(head, length, number, readAgain) else table?.remember(number)
        return number
    }

    private fun forEachBlock(number: Int, isDecoded: Boolean, use: (bytes: ByteArray, count: Int) -> Unit) {
        source.openStream(number, isDecoded)
        while (true) {
            ensureActive()
            val count = source.readBlock()
            if (count == 0) return
            use(source.block, count)
        }
    }

    private fun readingAgain(number: Int, isDecoded: Boolean, table: PdfContentTable): () -> Boolean = {
        load { forEachBlock(number, isDecoded) { bytes, count -> table.update(bytes, 0, count) } }
    }

    private inline fun load(read: () -> Unit): Boolean = try {
        read()
        true
    } catch (e: PdfObjectSource.BrokenObjectException) {
        onBroken(e)
        false
    }

    private fun isAsked(traits: Int, isStream: Boolean): Boolean {
        if (changes == null) return false
        if (traits and (INSIDE or SIMPLE_FONT) == INSIDE) return true
        return (traits and LISTS != 0 || isStream && traits and RESOURCES != 0) && changes.mayHide
    }

    private fun isShareable(traits: Int, isStream: Boolean): Boolean =
        traits and UNSHAREABLE_TYPE == 0 && traits and (if (isStream) PRIVATE else PRIVATE or OWNED or NAVIGATION) == 0

    private fun filterOf(loaded: PdfObjectSource.Loaded, traits: Int): PdfStreamFilter = when {
        traits and FILTERED == 0 -> PdfStreamFilter.NONE
        traits and UNUSUAL_FILTER == 0 -> PdfStreamFilter.KEPT
        else -> PdfStreamFilter.of(loaded.toObject() as PdfDictionary, ::resolved)
    }

    private fun resolved(value: PdfObject?): PdfObject? {
        var result = value
        repeat(MAX_REFERENCES) {
            val number = (result as? PdfIndirectReference ?: return result).objNumber
            result = if (load { source.loadObject(number, small) }) small.toObject() else null
        }
        return result
    }

    private fun referred(reference: PdfIndirectReference, depth: Int): PdfObject {
        val written = if (reference.objNumber < 0) -reference.objNumber else copy(reference.objNumber, depth)
        return if (written > 0) PdfIndirectReference(written) else PdfNull
    }

    private fun textOf(entries: PdfDictionary): String = entries.keys.joinToString("") { "$it${entries[it]}" }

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
            var next = at + 1
            while (next < end - 2 && text[next].toInt() != PdfTokens.KEY) {
                if (isTelling(text, next)) traits = traits or INSIDE
                next++
            }
            traits = traits or when (key) {
                TYPED -> TYPED or typeAt(text, at + TYPE_VALUE)
                KIND -> kindAt(text, at + SUBTYPE_VALUE)
                ACTION -> if (isNameAt(text, at + ACTION_VALUE, GO_TO)) NAVIGATION else 0
                PRIVATE -> if (isLayerInUse(text, at, next)) PRIVATE else 0
                FILTER -> FILTERED or if (isUsualFilter(text, at + FILTER_VALUE, next)) 0 else UNUSUAL_FILTER
                else -> key
            }
            at = next
        }
        return traits
    }

    private fun isLayerInUse(text: ByteArray, from: Int, to: Int): Boolean =
        (from + LAYER_BYTES.size..to).any { isBefore(text, it, LAYER_BYTES) }

    private fun isTelling(text: ByteArray, at: Int): Boolean = when (text[at]) {
        SLASH -> TELLING_NAMES.any { isNameAt(text, at + 1, it) }
        REFERENCE_MARK -> REFERRING_KEYS.any { isBefore(text, at, it) }
        else -> false
    }

    private fun isBefore(text: ByteArray, end: Int, name: ByteArray): Boolean {
        val from = end - name.size
        if (from < 0) return false
        for (index in name.indices.reversed()) if (text[from + index] != name[index]) return false
        return true
    }

    private fun kindAt(text: ByteArray, from: Int): Int = when {
        isNameAt(text, from, LINK) -> NAVIGATION
        isNameAt(text, from, FORM_KIND) -> FORM
        SIMPLE_FONTS.any { isNameAt(text, from, it) } -> SIMPLE_FONT
        else -> 0
    }

    private fun typeAt(text: ByteArray, from: Int): Int = when {
        text[from - 1].toInt() == PdfTokens.REFERENCE -> typeAt(latin("${resolved(PdfIndirectReference(numberAt(text, from)))}".padEnd(LONGEST_TYPE)), 1)
        isNameAt(text, from, PAGE) || isNameAt(text, from, PAGES) || isNameAt(text, from, CATALOG) -> PAGE_NODE
        isNameAt(text, from, METADATA_TYPE) -> METADATA
        else -> {
            var result = 0
            for (type in UNSHAREABLE_TYPES) if (isNameAt(text, from, type)) result = UNSHAREABLE_TYPE
            result
        }
    }

    private fun isUsualFilter(text: ByteArray, from: Int, to: Int): Boolean {
        if (text[from] != SLASH && text[from] != BRACKET) return false
        for (at in from until to) if (text[at].toInt() == PdfTokens.REFERENCE || text[at] == SLASH && isNameAt(text, at + 1, CRYPT)) return false
        return true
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
        const val METADATA = 1 shl 3
        const val UNSHAREABLE_TYPE = 1 shl 4
        const val NAVIGATION = 1 shl 5
        const val UNUSUAL_FILTER = 1 shl 6
        const val FILTERED = 1 shl 7
        const val TYPED = 1 shl 8
        const val KIND = 1 shl 9
        const val ACTION = 1 shl 10
        const val FILTER = 1 shl 11
        const val PARAMETERS = 1 shl 12
        const val LENGTH = 1 shl 13
        const val PRIVATE = 1 shl 14
        const val OWNED = 1 shl 15
        const val BOXED = 1 shl 16
        const val RESOURCES = 1 shl 17
        const val PARENT = 1 shl 18
        const val ANNOTATIONS = 1 shl 19
        const val PAGE_ONLY = 1 shl 20
        const val GROUP = 1 shl 21
        const val LISTS = 1 shl 22
        const val INSIDE = 1 shl 23
        const val SIMPLE_FONT = 1 shl 24
        const val FORM = 1 shl 25
        const val PAGE_KEYS_LEFT_OUT = TYPED or PARENT or ANNOTATIONS or PAGE_ONLY

        val KEYS = listOf(
            "Type", "Subtype", "S", "Filter", "DecodeParms", "Length", "PieceInfo", "P", "Kids", "FT", "Rect",
            "MediaBox", "Resources", "Parent", "Annots", "StructParents", "B", "Group", "XObject"
        ).map(::latin).toTypedArray()
        val KEY_TRAITS = intArrayOf(
            TYPED, KIND, ACTION, FILTER, PARAMETERS, LENGTH, PRIVATE, OWNED, OWNED, OWNED, OWNED,
            BOXED, RESOURCES, PARENT or OWNED, ANNOTATIONS or OWNED, PAGE_ONLY, PAGE_ONLY, GROUP, LISTS
        )
        const val TYPE_VALUE = 8
        const val LONGEST_TYPE = 32
        const val SUBTYPE_VALUE = 11
        const val ACTION_VALUE = 5
        const val FILTER_VALUE = 9

        val PAGE = latin("Page")
        val PAGES = latin("Pages")
        val CATALOG = latin("Catalog")
        val METADATA_TYPE = latin("Metadata")
        val UNSHAREABLE_TYPES = listOf("OCG", "OCMD", "Annot", "StructElem", "StructTreeRoot", "Outlines", "Sig").map(::latin).toTypedArray()
        val SIMPLE_FONTS = listOf("TrueType", "Type1", "MMType1").map(::latin).toTypedArray()
        val TELLING_NAMES = listOf("OCG", "OCMD", "Usage", "CharProcs").map(::latin).toTypedArray()
        val REFERRING_KEYS = listOf("/Encoding ", "/Type ").map(::latin).toTypedArray()
        val LINK = latin("Link")
        val FORM_KIND = latin("Form")
        val GO_TO = latin("GoTo")
        val CRYPT = latin("Crypt")
        val TAKEN_KEYS = PdfImportedPage.TAKEN_KEYS.map { latin(it.value) }.toTypedArray()
        val RESOURCE_LIST = latin("Resources")
        const val LAYER_IN_USE = "/Private <</${PdfPrivateNames.LAYER} true>>"
        val LAYER_BYTES = latin(LAYER_IN_USE)
        val PIECE_INFO = PdfName("PieceInfo")
        val CONTENTS = PdfName("Contents")
        val LENGTH_KEY = setOf(PdfFormKeys.LENGTH)

        val NULL_TEXT = latin("null")
        const val SPACE = ' '.code.toByte()
        const val SLASH = '/'.code.toByte()
        const val BRACKET = '['.code.toByte()
        const val LESS = '<'.code.toByte()
        const val ZERO = '0'.code.toByte()
        const val REFERENCE_MARK = PdfTokens.REFERENCE.toByte()

        fun latin(text: String) = text.toByteArray(Charsets.ISO_8859_1)
    }
}
