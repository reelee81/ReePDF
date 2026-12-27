package hu.reelee81.reepdf.pdf

import com.itextpdf.io.source.PdfTokenizer
import com.itextpdf.io.source.RandomAccessFileOrArray
import com.itextpdf.io.source.RandomAccessSourceFactory
import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfIndirectReference
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfPage
import com.itextpdf.kernel.pdf.PdfResources
import com.itextpdf.kernel.pdf.PdfStream
import com.itextpdf.kernel.pdf.canvas.parser.util.PdfCanvasParser
import java.io.ByteArrayOutputStream

internal class PdfOptionalContentFilter private constructor(
    private val groups: Set<Long>,
    private val switched: Set<Long>,
    private val baseOff: Boolean,
    private val views: List<Map<Long, Boolean>>
) {
    private val filteredForms = HashSet<Long>()

    fun isHidden(oc: PdfDictionary?): Boolean = oc != null && views.none { isVisible(oc, it) }

    fun filterPage(fromPage: PdfPage, toPage: PdfPage) {
        if (!toPage.pdfObject.containsKey(PdfName.Contents)) return
        val content = try {
            filter(fromPage.contentBytes, fromPage.resources.pdfObject, toPage.resources.pdfObject, 0)
        } catch (_: Exception) {
            null
        } ?: return
        toPage.pdfObject.put(PdfName.Contents, PdfStream(content).makeIndirect(toPage.document))
    }

    fun filterAppearance(source: PdfStream, target: PdfStream) = filterStream(source, target, null, null, 0)

    private fun filter(bytes: ByteArray, source: PdfDictionary?, target: PdfDictionary?, depth: Int): ByteArray? {
        val tokenizer = PdfTokenizer(RandomAccessFileOrArray(RandomAccessSourceFactory().createSource(bytes)))
        tokenizer.use {
            val parser = PdfCanvasParser(tokenizer, PdfResources(source ?: PdfDictionary()))
            val output = ByteArrayOutputStream(bytes.size + 64)
            val operands = ArrayList<PdfObject>()
            val marked = ArrayList<Boolean>()
            val savedModes = ArrayList<String>()
            var renderMode = "0"
            var hiddenDepth = 0
            var changed = false
            var start = 0
            while (parser.parse(operands).isNotEmpty()) {
                val operator = operands.last().toString()
                val hidden = hiddenDepth > 0
                var keep = true
                when (operator) {
                    "BDC" -> {
                        val oc = if (operands.size >= 3 && operands[0] == PdfName.OC) properties(operands[1], source) else null
                        val hides = isHidden(oc)
                        marked += hides
                        if (hides) hiddenDepth++
                    }
                    "BMC" -> marked += false
                    "EMC" -> if (marked.isNotEmpty() && marked.removeAt(marked.lastIndex)) hiddenDepth--
                    "q" -> savedModes += renderMode
                    "Q" -> if (savedModes.isNotEmpty()) renderMode = savedModes.removeAt(savedModes.lastIndex)
                    "Tr" -> if (operands.size >= 2) renderMode = operands[0].toString()
                    "EI", "sh" -> keep = !hidden
                    "Do" -> {
                        val name = operands.getOrNull(0) as? PdfName
                        val xObject = name?.let { source?.getAsDictionary(PdfName.XObject)?.getAsStream(it) }
                        keep = !hidden && !isHidden(xObject?.getAsDictionary(PdfName.OC))
                        if (keep && name != null && xObject != null) filterForm(name, xObject, source, target, depth)
                    }
                }
                val end = tokenizer.position.toInt()
                when {
                    hidden && operator in paintingOperators -> {
                        output.write(END_PATH)
                        changed = true
                    }
                    hidden && operator in textOperators -> {
                        output.write(INVISIBLE_TEXT)
                        output.write(bytes, start, end - start)
                        output.write("\n$renderMode Tr\n".toByteArray(Charsets.ISO_8859_1))
                        changed = true
                    }
                    keep -> output.write(bytes, start, end - start)
                    else -> changed = true
                }
                start = end
            }
            if (!changed) return null
            output.write(bytes, start, bytes.size - start)
            return output.toByteArray()
        }
    }

    private fun filterForm(
        name: PdfName,
        sourceForm: PdfStream,
        sourceResources: PdfDictionary?,
        targetResources: PdfDictionary?,
        depth: Int
    ) {
        if (depth >= MAX_DEPTH || sourceForm.getAsName(PdfName.Subtype) != PdfName.Form) return
        val targetForm = targetResources?.getAsDictionary(PdfName.XObject)?.getAsStream(name) ?: return
        val reference = targetForm.indirectReference ?: return
        if (filteredForms.add(key(reference))) filterStream(sourceForm, targetForm, sourceResources, targetResources, depth + 1)
    }

    private fun filterStream(
        source: PdfStream,
        target: PdfStream,
        sourceResources: PdfDictionary?,
        targetResources: PdfDictionary?,
        depth: Int
    ) {
        val content = try {
            filter(
                source.bytes,
                source.getAsDictionary(PdfName.Resources) ?: sourceResources,
                target.getAsDictionary(PdfName.Resources) ?: targetResources,
                depth
            )
        } catch (_: Exception) {
            null
        } ?: return
        target.remove(PdfName.Filter)
        target.remove(PdfName.DecodeParms)
        target.setData(content)
    }

    private fun properties(operand: PdfObject, resources: PdfDictionary?): PdfDictionary? = when (operand) {
        is PdfDictionary -> operand
        is PdfName -> resources?.getAsDictionary(PdfName.Properties)?.getAsDictionary(operand)
        else -> null
    }

    private fun isMembership(oc: PdfDictionary): Boolean = oc.getAsName(PdfName.Type) == OCMD

    private fun isVisible(oc: PdfDictionary, states: Map<Long, Boolean>): Boolean {
        if (!isMembership(oc)) return isOn(oc, states)
        oc.getAsArray(VE)?.let { return expression(it, 0, states) }
        val members = when (val value = oc.get(PdfName.OCGs)) {
            is PdfDictionary -> listOf(value)
            is PdfArray -> (0 until value.size()).mapNotNull { value.getAsDictionary(it) }
            else -> emptyList()
        }
        if (members.isEmpty()) return true
        val on = members.map { isOn(it, states) }
        return when (oc.getAsName(POLICY)) {
            ALL_ON -> on.all { it }
            ANY_OFF -> on.any { !it }
            ALL_OFF -> on.none { it }
            else -> on.any { it }
        }
    }

    private fun expression(ve: PdfArray, depth: Int, states: Map<Long, Boolean>): Boolean {
        if (depth >= MAX_DEPTH || ve.isEmpty) return true
        val values = (1 until ve.size()).mapNotNull { index ->
            when (val operand = ve.get(index)) {
                is PdfArray -> expression(operand, depth + 1, states)
                is PdfDictionary -> isOn(operand, states)
                else -> null
            }
        }
        return when (ve.getAsName(0)) {
            AND -> values.all { it }
            OR -> values.any { it }
            NOT -> values.firstOrNull()?.not() ?: true
            else -> true
        }
    }

    private fun isOn(group: PdfDictionary, states: Map<Long, Boolean>): Boolean {
        val key = key(group.indirectReference ?: return true)
        if (key !in groups || !isForViewing(group)) return true
        states[key]?.let { return it }
        return if (baseOff) key in switched else key !in switched
    }

    private fun isForViewing(group: PdfDictionary): Boolean = when (val intent = group.get(PdfName.Intent)) {
        is PdfName -> intent == PdfName.View || intent == PdfName.All
        is PdfArray -> intent.contains(PdfName.View) || intent.contains(PdfName.All)
        else -> true
    }

    companion object {
        private const val MAX_DEPTH = 16
        private val OCMD = PdfName("OCMD")
        private val VE = PdfName("VE")
        private val POLICY = PdfName("P")
        private val ALL_ON = PdfName("AllOn")
        private val ANY_OFF = PdfName("AnyOff")
        private val ALL_OFF = PdfName("AllOff")
        private val AND = PdfName("And")
        private val OR = PdfName("Or")
        private val NOT = PdfName("Not")
        private val BASE_STATE = PdfName("BaseState")
        private val ON = PdfName("ON")
        private val AUTO_STATE = PdfName("AS")
        private val EVENT = PdfName("Event")
        private val CATEGORY = PdfName("Category")
        private val USAGE = PdfName("Usage")
        private val VIEW = PdfName("View")
        private val PRINT = PdfName("Print")
        private val paintingOperators = setOf("S", "s", "f", "F", "f*", "B", "B*", "b", "b*")
        private val textOperators = setOf("Tj", "TJ", "'", "\"")
        private val END_PATH = "\nn\n".toByteArray(Charsets.ISO_8859_1)
        private val INVISIBLE_TEXT = "\n3 Tr".toByteArray(Charsets.ISO_8859_1)

        fun of(document: PdfDocument): PdfOptionalContentFilter? = try {
            val properties = document.catalog.pdfObject.getAsDictionary(PdfName.OCProperties)
            val all = properties?.getAsArray(PdfName.OCGs)
            if (all == null || all.isEmpty) {
                null
            } else {
                val config = properties.getAsDictionary(PdfName.D)
                val baseOff = config?.getAsName(BASE_STATE) == PdfName.OFF
                val switched = references(config?.getAsArray(if (baseOff) ON else PdfName.OFF))
                val layers = (0 until all.size()).mapNotNull { all.getAsDictionary(it) }
                val views = listOf(
                    states(config, VIEW),
                    states(config, PRINT),
                    ownStates(layers) { stateOf(it, VIEW) },
                    ownStates(layers) { stateOf(it, PRINT) ?: stateOf(it, VIEW) }
                )
                PdfOptionalContentFilter(references(all), switched, baseOff, views)
            }
        } catch (_: Exception) {
            null
        }

        private fun states(config: PdfDictionary?, event: PdfName): Map<Long, Boolean> {
            val usages = config?.getAsArray(AUTO_STATE) ?: return emptyMap()
            val result = HashMap<Long, Boolean>()
            for (index in 0 until usages.size()) {
                val usage = usages.getAsDictionary(index) ?: continue
                if (usage.getAsName(EVENT) != event || usage.getAsArray(CATEGORY)?.contains(event) != true) continue
                val members = when (val value = usage.get(PdfName.OCGs)) {
                    is PdfDictionary -> listOf(value)
                    is PdfArray -> (0 until value.size()).mapNotNull { value.getAsDictionary(it) }
                    else -> emptyList()
                }
                for (group in members) {
                    val reference = group.indirectReference ?: continue
                    val state = stateOf(group, event) ?: continue
                    if (state == ON || state == PdfName.OFF) result[key(reference)] = state == ON
                }
            }
            return result
        }

        private fun ownStates(layers: List<PdfDictionary>, stateOf: (PdfDictionary) -> PdfName?): Map<Long, Boolean> {
            val result = HashMap<Long, Boolean>()
            for (layer in layers) {
                val state = stateOf(layer)
                if (state == ON || state == PdfName.OFF) layer.indirectReference?.let { result[key(it)] = state == ON }
            }
            return result
        }

        private fun stateOf(group: PdfDictionary, event: PdfName): PdfName? =
            group.getAsDictionary(USAGE)?.getAsDictionary(event)?.getAsName(PdfName("${event.value}State"))

        private fun references(array: PdfArray?): Set<Long> {
            if (array == null) return emptySet()
            val result = HashSet<Long>()
            for (index in 0 until array.size()) {
                val reference = array.get(index, false) as? PdfIndirectReference
                    ?: array.get(index)?.indirectReference
                    ?: continue
                result += key(reference)
            }
            return result
        }

        private fun key(reference: PdfIndirectReference): Long =
            (reference.objNumber.toLong() shl 20) or reference.genNumber.toLong()
    }
}
