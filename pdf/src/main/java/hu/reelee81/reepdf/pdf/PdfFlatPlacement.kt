package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens
import kotlin.math.max

internal class PdfFlatPlacement(private val part: PdfSourcePart, private val page: PdfSourcePage, private val base: DoubleArray) {
    sealed class Item(val state: PdfDrawState)

    class FormItem(state: PdfDrawState, val form: PdfSourceForm, val wrapper: FormItem?) : Item(state) {
        var parts: List<Item>? = null
    }

    class PaintItem(state: PdfDrawState, val bytes: ByteArray) : Item(state)

    private class Frames(private val text: PdfByteText) {
        private val ends = ArrayList<Int>()
        private var opened: List<ByteArray> = emptyList()

        fun enter(operations: List<ByteArray>) {
            var common = 0
            while (common < opened.size && common < operations.size && opened[common] === operations[common]) common++
            while (ends.isNotEmpty() && ends.last() > common) {
                ends.removeAt(ends.size - 1)
                text.add("\nQ")
            }
            val kept = ends.lastOrNull() ?: 0
            if (operations.size > kept) {
                text.add("\nq")
                for (operation in operations.subList(kept, operations.size)) text.addLine(operation)
                ends += operations.size
            }
            opened = operations
        }
    }

    private val objects = part.objects
    private val borrowedNames = part.borrowedNames
    private val items = ArrayList<Item>()
    private val takenApart = ArrayList<FormItem>()
    private var own: List<Item> = emptyList()
    private var bytesLeft = MAX_PARSED_BYTES
    private var itemsLeft = MAX_ITEMS

    fun read(content: PdfByteText): Boolean {
        if (page.isTurned || !page.hasXObjects) return false
        val isSheet = page.isSheet(content)
        if (content.size > MAX_PARSED_BYTES && !isSheet) return false
        own = partsOf(content, page.resources, PdfDrawState(base), null, isSheet) ?: return false
        bytesLeft -= content.size
        itemsLeft -= own.size
        val waiting = ArrayDeque(own.filterIsInstance<FormItem>())
        while (bytesLeft > 0 && waiting.isNotEmpty()) {
            val item = waiting.removeFirst()
            item.parts = dissolved(item)?.also { parts ->
                parts.filterIsInstanceTo(waiting)
                takenApart += item
            }
        }
        own.forEach(::take)
        return true
    }

    fun places(form: Int): Boolean = items.any { (it as? FormItem)?.form?.number == form }

    fun write(text: PdfByteText, copier: PdfPageCopier, privateText: PdfPrivateText, nameOf: (number: Int) -> String) {
        keepCirclesWhole(copier)
        text.add("${PdfNumberText.of(base[0], base[1], base[2] - base[0], base[3] - base[1])}re W n\n")
        val frames = Frames(text)
        val layers = PdfLayerMerge(part, copier, privateText, base)
        var index = 0
        while (index < items.size) {
            val end = layersEnd(index)
            val merged = if (end > index) layers.write(items.subList(index, end)) else 0
            if (merged > 0) {
                frames.enter(emptyList())
                text.add("\n/${nameOf(merged)} Do")
                index = end
                continue
            }
            val item = items[index++]
            frames.enter(item.state.operations)
            val body = when (item) {
                is FormItem -> "/${nameOf(copier.copyObject(item.form.number))} Do".toByteArray(Charsets.ISO_8859_1)
                is PaintItem -> item.bytes
            }
            val isFollowed = item is FormItem && index < items.size
            val hasOwnState = isFollowed || item.state.graphics.isNotEmpty()
            if (hasOwnState) text.add("\nq")
            for (operation in item.state.graphics.values) text.addLine(operation)
            text.addLine(body)
            if (isFollowed) text.add("\nBT\nET")
            if (hasOwnState) text.add("\nQ")
        }
        frames.enter(emptyList())
        text.add("\n")
    }

    private fun keepCirclesWhole(copier: PdfPageCopier) {
        var isMerging = false
        var index = 0
        while (index < items.size) {
            val item = items[index]
            val end = layersEnd(index)
            if (end > index) isMerging = true else if (item is FormItem) copier.copyObject(item.form.number)
            index = max(end, index + 1)
        }
        val circles = takenApart.filter { (isMerging || copier.isCopied(it.form.number)) && leadsBack(it) }
        if (circles.isEmpty()) return
        for (wrapper in circles) {
            wrapper.parts = null
            if (wrapper.form.number < part.wrapperSizes.size) part.wrapperSizes[wrapper.form.number] = NEVER
        }
        items.clear()
        own.forEach(::take)
    }

    private fun leadsBack(wrapper: FormItem): Boolean =
        formsIn(wrapper.parts.orEmpty()).any { part.listedForms.areInOneCircle(it.number, wrapper.form.number) }

    private fun take(item: Item) {
        val parts = (item as? FormItem)?.parts
        if (parts == null) items += item else parts.forEach(::take)
    }

    private fun isOldLayer(form: PdfSourceForm): Boolean = form.number != page.layer && part.isLayer(form)

    private fun layersEnd(start: Int): Int {
        if ((items[start] as? FormItem)?.let { isOldLayer(it.form) } != true) return start
        var layers = 0
        var end = start
        for (index in start until items.size) {
            val form = (items[index] as? FormItem)?.form ?: continue
            if (!isOldLayer(form)) break
            layers++
            end = index + 1
        }
        return if (layers >= 2) end else start
    }

    private fun partsOf(content: PdfByteText, resources: PdfDictionary, outer: PdfDrawState, wrapper: FormItem?, isSheet: Boolean = false): List<Item>? {
        if (PdfFormKeys.hasDefaultColors(resources, objects)) return null
        var state = outer
        val parts = ArrayList<Item>()
        val saved = ArrayList<PdfDrawState>()
        val path = PdfDrawPath()
        val operands = ArrayList<PdfObject>()
        val tokens = PdfTokens(content.bytes, content.size)
        var start = 0
        while (true) {
            val token = tokens.next() ?: break
            if (token is PdfTokens.Token.Value) {
                operands += token.value
                continue
            }
            val operator = (token as? PdfTokens.Token.Operator ?: return null).name
            val bytes = content.bytes.copyOfRange(start, tokens.position)
            start = tokens.position
            if (operator != "Do" && !operands.all(PdfContentRules::isNumeric)) return null
            when (operator) {
                "q" -> {
                    if (!path.isEmpty) return null
                    saved += state.copy()
                }
                "Q" -> {
                    if (!path.isEmpty || saved.isEmpty()) return null
                    state = saved.removeAt(saved.size - 1)
                }
                "cm" -> {
                    if (operands.size != MATRIX_SIZE || !path.isEmpty) return null
                    state.concat(valuesOf(operands) ?: return null, bytes)
                }
                in PdfContentRules.GRAPHICS -> {
                    if (!path.isEmpty) return null
                    state.graphics[PdfContentRules.GRAPHICS.getValue(operator)] = bytes
                }
                in PdfContentRules.PATH -> {
                    if (path.clip != null) return null
                    path.operations += PdfDrawPath.Operation(operator, valuesOf(operands) ?: return null, bytes)
                }
                "W", "W*" -> {
                    if (path.isEmpty || path.clip != null) return null
                    path.clip = operator
                }
                "n" -> {
                    if (path.clip != null) state.clip(path)
                    path.clear()
                }
                in PdfContentRules.PAINT -> {
                    if (!path.isEmpty) {
                        val drawn = PdfByteText()
                        path.addTo(drawn)
                        drawn.add(bytes)
                        parts += PaintItem(state.copy(), drawn.toByteArray())
                        if (path.clip != null) state.clip(path)
                    }
                    path.clear()
                }
                in PdfContentRules.TEXT_BOUNDS -> Unit
                "Do" -> {
                    if (!path.isEmpty) return null
                    val name = operands.singleOrNull() as? PdfName ?: return null
                    val form = objects.form(objects.dictionary(resources[PdfFormKeys.X_OBJECT])?.get(name)) ?: return null
                    parts += FormItem(state.copy(), form, wrapper)
                }
                else -> return null
            }
            operands.clear()
            if (parts.size > MAX_ITEMS && !isSheet) return null
        }
        if (!path.isEmpty || operands.isNotEmpty()) return null
        val forms = formsIn(parts)
        return parts.takeIf { forms.isNotEmpty() && (isSheet || forms.none { borrowedNames.any(it, resources) }) }
    }

    private fun dissolved(item: FormItem): List<Item>? {
        val form = item.form
        val wrappers = generateSequence(item.wrapper) { it.wrapper }
        if (wrappers.count() >= MAX_DEPTH) return null
        val known = part.wrapperSizes.getOrElse(form.number) { UNKNOWN }
        if (known == NEVER || known > itemsLeft + 1) return null
        val parts = partsOf(item)
        if (form.number < part.wrapperSizes.size) part.wrapperSizes[form.number] = parts?.size ?: NEVER
        if (parts == null || parts.size > itemsLeft + 1) return null
        itemsLeft -= parts.size - 1
        return parts
    }

    private fun partsOf(wrapper: FormItem): List<Item>? {
        val form = wrapper.form
        if (!PdfFormKeys.isSmall(form, objects) || !PdfFormKeys.isPlain(form, objects) || form.dictionary[PdfFormKeys.GROUP] != null) return null
        val resources = objects.dictionary(form.dictionary[PdfFormKeys.RESOURCES]) ?: return null
        val content = objects.content(form.number, PdfFormKeys.SMALL_BYTES) ?: return null
        val state = wrapper.state.copy()
        if (!state.enter(form, objects)) return null
        bytesLeft -= content.size
        return partsOf(content, resources, state, wrapper)
    }

    private fun formsIn(parts: List<Item>): List<PdfSourceForm> = parts.mapNotNull { (it as? FormItem)?.form }.distinctBy { it.number }

    private fun valuesOf(operands: List<PdfObject>): DoubleArray? =
        operands.filterIsInstance<PdfNumber>().takeIf { it.size == operands.size }?.let { numbers -> DoubleArray(numbers.size) { numbers[it].doubleValue() } }

    private companion object {
        const val MAX_PARSED_BYTES = 256 * 1024
        const val MAX_ITEMS = 512
        const val MAX_DEPTH = 64
        const val MATRIX_SIZE = 6
        const val UNKNOWN = 0
        const val NEVER = -1
    }
}
