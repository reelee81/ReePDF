package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens
import kotlin.math.max

internal class PdfLayerMerge(
    private val part: PdfSourcePart,
    private val copier: PdfPageCopier,
    private val privateText: PdfPrivateText,
    private val base: DoubleArray
) {
    private class Layer(val content: PdfByteText, val unclosed: Int)

    private val objects = part.objects

    fun write(run: List<PdfFlatPlacement.Item>): Int {
        val layers = HashMap<Int, Layer>()
        for (item in run) {
            if (item is PdfFlatPlacement.FormItem) layers.getOrPut(item.form.number) { layerOf(item.form) ?: return 0 }
        }
        val names = Names()
        val content = PdfByteText()
        for (item in run) when (item) {
            is PdfFlatPlacement.PaintItem -> content.addItem(item.state, item.bytes, isPlain = item.state.operations.isEmpty() && item.state.graphics.isEmpty())
            is PdfFlatPlacement.FormItem -> add(content, item, layers.getValue(item.form.number), names)
        }
        if (layers.keys.any { copier.isCopied(it) && part.listedForms.isInCircle(it) }) return 0
        val margin = max(max(base[2] - base[0], base[3] - base[1]), 1.0)
        val box = PdfNumberText.of(base[0] - margin, base[1] - margin, base[2] + margin, base[3] + margin).trimEnd()
        val head = PdfByteText()
        head.add("<</Type/XObject/Subtype/Form/BBox[$box]/Resources${names.resources}")
        head.add(privateText.of("/${PdfPrivateNames.LAYER} true/${PdfPrivateNames.MERGED} true"))
        head.add(privateText.modified)
        return copier.writeStream(head, content, isShared = false)
    }

    private fun layerOf(form: PdfSourceForm): Layer? {
        val dictionary = form.dictionary
        if (dictionary[PdfFormKeys.GROUP] != null || dictionary[PdfFormKeys.OPTIONAL] != null) return null
        if (!PdfDrawState(base).enter(form, objects)) return null
        val resources = resourcesOf(form)
        if (!objects.dictionary(resources[PdfFormKeys.PATTERN])?.keys.isNullOrEmpty() || PdfFormKeys.hasDefaultColors(resources, objects)) return null
        val content = objects.content(form.number, MAX_LAYER_BYTES)?.takeIf(PdfContentRules::isValid) ?: return null
        return Layer(content, PdfContentRules.unclosedSaves(content) ?: return null)
    }

    private fun resourcesOf(form: PdfSourceForm): PdfDictionary = objects.dictionary(form.dictionary[PdfFormKeys.RESOURCES]) ?: PdfDictionary()

    private fun add(content: PdfByteText, item: PdfFlatPlacement.FormItem, layer: Layer, names: Names) {
        val state = item.state.copy()
        state.enter(item.form, objects)
        val renamed = names.renamed(layer.content, resourcesOf(item.form))
        if (PdfFormKeys.isMerged(item.form, objects) && layer.unclosed == 0) {
            val blocks = blocks(renamed, state)
            if (blocks != null) return content.add(blocks.bytes, 0, blocks.size)
        }
        repeat(layer.unclosed) { renamed.add("\nQ") }
        content.addItem(state, renamed.toByteArray(), isPlain = false)
    }

    private fun blocks(content: PdfByteText, outer: PdfDrawState): PdfByteText? {
        val result = PdfByteText()
        val tokens = PdfTokens(content.bytes, content.size)
        val operands = ArrayList<PdfObject>()
        val path = PdfDrawPath()
        var state = outer
        var depth = 0
        var isPrefix = false
        var bodyStart = 0
        var pathStart = 0
        var end = 0
        while (true) {
            val token = tokens.next() ?: break
            if (token is PdfTokens.Token.Value) {
                operands += token.value
                continue
            }
            val start = end
            end = tokens.position
            val operator = (token as? PdfTokens.Token.Operator)?.name ?: ""
            if (depth == 0) {
                if (operator != "q") return null
                depth = 1
                state = outer.copy()
                isPrefix = true
                path.clear()
            } else {
                if (isPrefix) {
                    if (path.isEmpty) pathStart = start
                    val bytes = content.bytes.copyOfRange(start, end)
                    if (!absorb(operator, operands, bytes, state, path)) {
                        if (operator == "Q" && !path.isEmpty) return null
                        isPrefix = false
                        bodyStart = pathStart
                    }
                }
                if (operator == "q") depth++
                if (operator == "Q" && --depth == 0) result.addItem(state, content.bytes.copyOfRange(bodyStart, start), isPlain = false)
            }
            operands.clear()
        }
        return result
    }

    private fun absorb(operator: String, operands: List<PdfObject>, bytes: ByteArray, state: PdfDrawState, path: PdfDrawPath): Boolean {
        val numbers = operands.filterIsInstance<PdfNumber>()
        val values = DoubleArray(numbers.size) { numbers[it].doubleValue() }
        val isNumeric = operands.all(PdfContentRules::isNumeric)
        when {
            operator == "cm" && values.size == MATRIX_SIZE && operands.size == MATRIX_SIZE && path.isEmpty -> state.concat(values, bytes)
            operator in PdfContentRules.GRAPHICS && isNumeric && path.isEmpty -> state.graphics[PdfContentRules.GRAPHICS.getValue(operator)] = bytes
            operator in PdfContentRules.PATH && values.size == operands.size && path.clip == null ->
                path.operations += PdfDrawPath.Operation(operator, values, bytes)
            (operator == "W" || operator == "W*") && !path.isEmpty && path.clip == null -> path.clip = operator
            operator == "n" && !path.isEmpty -> {
                if (path.clip != null) state.clip(path)
                path.clear()
            }
            else -> return false
        }
        return true
    }

    private fun PdfByteText.addItem(state: PdfDrawState, body: ByteArray, isPlain: Boolean) {
        if (isPlain) return addLine(body)
        add("\nq")
        for (operation in state.operations) addLine(operation)
        for (operation in state.graphics.values) addLine(operation)
        addLine(body)
        add("\nQ")
    }

    private inner class Names {
        val resources = PdfDictionary()
        private var count = 0

        fun renamed(content: PdfByteText, from: PdfDictionary): PdfByteText {
            val names = HashMap<Pair<PdfName, PdfName>, PdfName>()
            fun nameOf(category: PdfName, name: PdfName): PdfName? {
                val value = objects.dictionary(from[category])?.get(name) ?: return null
                return names.getOrPut(category to name) {
                    val bucket = resources[category] as? PdfDictionary ?: PdfDictionary().also { resources.put(category, it) }
                    PdfName("$NAME${++count}").also { bucket.put(it, copier.copied(value)) }
                }
            }

            val result = PdfByteText(content.size + SPARE_BYTES)
            val tokens = PdfTokens(content.bytes, content.size)
            val operands = ArrayList<PdfObject>()
            var start = 0
            while (true) {
                val token = tokens.next() ?: break
                if (token is PdfTokens.Token.Value) {
                    operands += token.value
                    continue
                }
                val operator = (token as? PdfTokens.Token.Operator)?.name
                val (index, category) = operator?.let { PdfContentRules.nameIn(it, operands) } ?: NOWHERE
                val name = category?.let { nameOf(it, operands[index] as PdfName) }
                if (name == null) {
                    result.add(content.bytes, start, tokens.position - start)
                } else {
                    operands[index] = name
                    result.add("\n${operands.joinToString(" ")} $operator")
                }
                start = tokens.position
                operands.clear()
            }
            result.add(content.bytes, start, content.size - start)
            return result
        }
    }

    private companion object {
        const val NAME = "NUE"
        val NOWHERE = 0 to null
        const val SPARE_BYTES = 64
        const val MATRIX_SIZE = 6
        const val MAX_LAYER_BYTES = 16 * 1024 * 1024
    }
}
