package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfArray
import hu.reelee81.reepdf.core.PdfDictionary
import hu.reelee81.reepdf.core.PdfIndirectReference
import hu.reelee81.reepdf.core.PdfName
import hu.reelee81.reepdf.core.PdfObject
import hu.reelee81.reepdf.core.PdfString
import java.util.BitSet

internal class PdfOptionalContent private constructor(
    private val objects: PdfSourceObjects, private val listed: Map<Int, Int>, private val judged: PdfKnownAnswers, private val untyped: BitSet
) {
    fun isUntyped(layer: Int): Boolean = untyped[layer]

    fun isHidden(content: PdfObject?): Boolean = when (content) {
        null -> false
        is PdfIndirectReference -> judged.of(content.objNumber) { viewsOf(content) == NOWHERE }
        else -> viewsOf(content) == NOWHERE
    }

    private fun viewsOf(content: PdfObject): Int {
        val membership = (objects.value(content) as? PdfDictionary)?.takeIf { objects.name(it[TYPE]) == MEMBERSHIP } ?: return viewsOfLayer(content)
        (objects.value(membership[EXPRESSION]) as? PdfArray)?.let { return viewsOf(it, HashMap(), depth = 0) }
        val layers = objects.dictionaries(membership[LAYERS]).map(::viewsOfLayer)
        if (layers.isEmpty()) return EVERYWHERE
        return when (objects.name(membership[POLICY])) {
            "AllOn" -> layers.reduce(Int::and)
            "AnyOff" -> EVERYWHERE and layers.reduce(Int::and).inv()
            "AllOff" -> EVERYWHERE and layers.reduce(Int::or).inv()
            else -> layers.reduce(Int::or)
        }
    }

    private fun viewsOfLayer(layer: PdfObject): Int = listed[objects.placeOf(layer)] ?: EVERYWHERE

    private fun viewsOf(expression: PdfArray, known: MutableMap<Int, Int>, depth: Int): Int {
        if (depth >= MAX_DEPTH) return EVERYWHERE
        val operands = expression.drop(1).mapNotNull { operand ->
            when (val value = objects.value(operand)) {
                is PdfArray -> {
                    val place = objects.placeOf(operand)
                    known[place] ?: viewsOf(value, known, depth + 1).also { if (place > 0) known[place] = it }
                }
                is PdfDictionary -> viewsOfLayer(operand)
                else -> null
            }
        }
        return when (objects.name(expression.firstOrNull())) {
            "And" -> operands.fold(EVERYWHERE, Int::and)
            "Or" -> operands.fold(NOWHERE, Int::or)
            "Not" -> EVERYWHERE and (operands.firstOrNull() ?: NOWHERE).inv()
            else -> EVERYWHERE
        }
    }

    companion object {
        private const val NOWHERE = 0
        private const val EVERYWHERE = 15
        private const val MAX_DEPTH = 256
        private const val MEMBERSHIP = "OCMD"
        private const val VIEW = "View"
        private const val PRINT = "Print"
        private const val ON = "ON"
        private const val OFF = "OFF"
        private val TYPE = PdfName("Type")
        private val NAME = PdfName("Name")
        private val LAYERS = PdfName("OCGs")
        private val EXPRESSION = PdfName("VE")
        private val POLICY = PdfName("P")
        private val PROPERTIES = PdfName("OCProperties")
        private val CONFIGURATION = PdfName("D")
        private val BASE_STATE = PdfName("BaseState")
        private val AUTOMATION = PdfName("AS")
        private val EVENT = PdfName("Event")
        private val CATEGORY = PdfName("Category")
        private val USAGE = PdfName("Usage")
        private val INTENT = PdfName("Intent")
        private val FOR_VIEWING = setOf(VIEW, "All")

        fun of(objects: PdfSourceObjects): PdfOptionalContent? {
            val properties = objects.catalogEntry(PROPERTIES) as? PdfDictionary
            val layers = (objects.value(properties?.get(LAYERS)) as? PdfArray)?.takeIf { it.size > 0 } ?: return null
            val configuration = objects.value(properties?.get(CONFIGURATION)) as? PdfDictionary
            val isOffAtFirst = objects.name(configuration?.get(BASE_STATE)) == OFF
            val (on, off) = listOf(ON, OFF).map { (objects.value(configuration?.get(PdfName(it))) as? PdfArray).references() }
            val onScreen = automatedFor(VIEW, configuration, objects)
            val onPaper = automatedFor(PRINT, configuration, objects)

            val judged = PdfKnownAnswers()
            val untyped = BitSet()
            val listed = layers.references().associateWith { number ->
                val reference = PdfIndirectReference(number)
                val layer = objects.value(reference) as? PdfDictionary ?: return@associateWith EVERYWHERE
                val screen = stateOf(layer, VIEW, objects)
                val paper = stateOf(layer, PRINT, objects)
                val states = listOf(screen.takeIf { number in onScreen }, paper.takeIf { number in onPaper }, screen, paper ?: screen)
                val views = if (isForViewing(layer[INTENT], objects)) viewsIn(states, isOn = number !in off && (!isOffAtFirst || number in on)) else EVERYWHERE
                if (objects.placeOf(reference) == number) {
                    val type = objects.name(layer[TYPE])
                    if (type != MEMBERSHIP) judged.keep(number, views == NOWHERE)
                    if (type == null && objects.value(layer[NAME]) is PdfString) untyped.set(number)
                }
                views
            }
            return PdfOptionalContent(objects, listed, judged, untyped)
        }

        private fun viewsIn(states: List<String?>, isOn: Boolean): Int = states.foldIndexed(NOWHERE) { view, views, state ->
            if (state == ON || state != OFF && isOn) views or (1 shl view) else views
        }

        private fun automatedFor(event: String, configuration: PdfDictionary?, objects: PdfSourceObjects): Set<Int> =
            (objects.value(configuration?.get(AUTOMATION)) as? PdfArray)?.mapNotNull { objects.value(it) as? PdfDictionary }.orEmpty().filter { usage ->
                objects.name(usage[EVENT]) == event && (objects.value(usage[CATEGORY]) as? PdfArray)?.any { objects.name(it) == event } == true
            }.flatMapTo(HashSet()) { usage -> (objects.value(usage[LAYERS]) as? PdfArray ?: PdfArray(listOfNotNull(usage[LAYERS]))).references() }

        private fun stateOf(layer: PdfDictionary, event: String, objects: PdfSourceObjects): String? {
            val usage = objects.value(layer[USAGE]) as? PdfDictionary
            return objects.name((objects.value(usage?.get(PdfName(event))) as? PdfDictionary)?.get(PdfName("${event}State")))
        }

        private fun isForViewing(intent: PdfObject?, objects: PdfSourceObjects): Boolean = when (val value = objects.value(intent)) {
            is PdfName -> value.value in FOR_VIEWING
            is PdfArray -> value.any { objects.name(it) in FOR_VIEWING }
            else -> true
        }

        private fun PdfArray?.references(): Set<Int> = this?.filterIsInstance<PdfIndirectReference>().orEmpty().mapTo(LinkedHashSet()) { it.objNumber }
    }
}
