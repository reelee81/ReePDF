package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfNumber
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfTokens

internal class PdfWrapperForms(part: PdfSourcePart, private val page: PdfSourcePage) {
    private class Wrapper(val name: PdfName, val before: ByteArray, val after: ByteArray, val paints: Boolean)

    class Collapsed(val content: PdfByteText, val innermost: PdfDictionary)

    private val objects = part.objects
    private val borrowedNames = part.borrowedNames
    private val listedForms = part.listedForms

    fun collapse(pageContent: PdfByteText): Collapsed? {
        if (page.isTurned || page.group != null || page.hasUserUnit || !page.hasXObjects) return null
        var wrapper = wrapperOf(pageContent) ?: return null
        var paints = wrapper.paints
        var resources = page.resources
        val content = PdfByteText()
        val endings = ArrayList<ByteArray>()
        val seen = HashSet<Int>()
        repeat(MAX_WRAPPERS) {
            if (PdfFormKeys.hasDefaultColors(resources, objects)) return null
            val form = formIn(resources, wrapper.name)?.takeIf { PdfFormKeys.isPlain(it, objects) && seen.add(it.number) } ?: return null
            val inner = objects.dictionary(form.dictionary[PdfFormKeys.RESOURCES]) ?: return null
            if (borrowedNames.any(form, resources)) return null
            content.add(wrapper.before)
            content.add("\nq\n")
            content.add(placementOf(form) ?: return null)
            endings += wrapper.after

            val formContent = objects.content(form.number, MAX_CONTENT_BYTES) ?: return null
            val holdsForms = !objects.dictionary(inner[PdfFormKeys.X_OBJECT])?.keys.isNullOrEmpty()
            val next = if (holdsForms) wrapperOf(formContent)?.takeIf { formIn(inner, it.name) != null } else null
            val hasGroup = form.dictionary[PdfFormKeys.GROUP] != null
            if (next == null) {
                if (paints && (hasGroup || PdfFormKeys.hasDefaultColors(inner, objects))) return null
                if (!objects.dictionary(inner[PdfFormKeys.PATTERN])?.keys.isNullOrEmpty() || listedForms.leadBack(form.number, seen)) return null
                val unclosed = PdfContentRules.unclosedSaves(formContent) ?: return null
                content.add(formContent.bytes, 0, formContent.size)
                repeat(unclosed) { content.add("\nQ") }
                for (ending in endings.asReversed()) {
                    content.add("\nQ\n")
                    content.add(ending)
                }
                return Collapsed(content, form.dictionary)
            }
            if (hasGroup) return null
            paints = paints || next.paints
            wrapper = next
            resources = inner
        }
        return null
    }

    private fun formIn(resources: PdfDictionary, name: PdfName): PdfSourceForm? =
        objects.form(objects.dictionary(resources[PdfFormKeys.X_OBJECT])?.get(name))

    private fun placementOf(form: PdfSourceForm): String? {
        val written = form.dictionary[PdfFormKeys.MATRIX]
        val matrix = if (written == null) "" else "${(objects.numbers(written, MATRIX_SIZE) ?: return null).joinToString(" ")} cm\n"
        val (left, bottom, right, top) = objects.numbers(form.dictionary[PdfFormKeys.BOX], BOX_SIZE)?.map(PdfNumber::doubleValue) ?: return null
        return "$matrix${PdfNumberText.of(left, bottom, right - left, top - bottom)}re W n\n"
    }

    private fun wrapperOf(content: PdfByteText): Wrapper? {
        var name: PdfName? = null
        var start = 0
        var after = 0
        var end = 0
        var paints = false
        var isPathPending = false
        val operands = ArrayList<PdfObject>()
        val tokens = PdfTokens(content.bytes, content.size)
        while (true) {
            val token = tokens.next() ?: break
            if (token is PdfTokens.Token.Value) {
                operands += token.value
                continue
            }
            val operator = (token as? PdfTokens.Token.Operator ?: return null).name
            if (operator in PdfContentRules.PATH) isPathPending = true
            if (operator in PdfContentRules.PAINT || operator == "n") isPathPending = false
            if (operator == "Do") {
                if (name != null || isPathPending) return null
                name = operands.singleOrNull() as? PdfName ?: return null
                start = end
                after = tokens.position
            } else {
                if (operator !in PdfContentRules.WITHOUT_RESOURCES || !operands.all(PdfContentRules::isNumeric)) return null
                if (operator !in PdfContentRules.STATE) paints = true
            }
            end = tokens.position
            operands.clear()
        }
        if (name == null || operands.isNotEmpty()) return null
        return Wrapper(name, content.bytes.copyOf(start), content.bytes.copyOfRange(after, content.size), paints)
    }

    companion object {
        const val MAX_CONTENT_BYTES = 4 * 1024 * 1024
        private const val MAX_WRAPPERS = 64
        private const val MATRIX_SIZE = 6
        private const val BOX_SIZE = 4
    }
}
