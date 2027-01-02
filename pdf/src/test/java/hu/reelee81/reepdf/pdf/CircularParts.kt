package hu.reelee81.reepdf.pdf

import com.itextpdf.kernel.pdf.PdfArray
import com.itextpdf.kernel.pdf.PdfDictionary
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.kernel.pdf.PdfName
import com.itextpdf.kernel.pdf.PdfObject
import com.itextpdf.kernel.pdf.PdfStream
import java.io.File
import kotlin.random.Random

internal class CircularParts(seed: Int, allowed: List<Kind>, most: Int) {
    enum class Kind(val category: String) {
        FORM("XObject"), PATTERN("Pattern"), MASK("ExtGState"), BARE_FONT("Font"), FONT("Font"), COLOR_SPACE("ColorSpace"), SHADING("Shading"), PLAIN_FONT("Font")
    }

    private class Name(val kind: Kind, number: Int) {
        val text = "${'A' + kind.ordinal}$number"
    }

    private sealed interface Step

    private class Paint(val color: Int) : Step

    private class Call(val name: Name, val color: Int) : Step

    private class Section(val steps: List<Step>) : Step

    private class Target(val part: Int, val isInPlace: Boolean)

    private class Lists(val parts: Map<Name, Target>, val isShown: Boolean?)

    private class Part(val kind: Kind, val steps: List<Step>, val lists: Lists?)

    class Endless : RuntimeException()

    private val random = Random(seed)
    private val kinds = List(random.nextInt(2, most + 1)) { allowed.random(random) }
    private val names = kinds.distinct().flatMap { kind -> List(if (kinds.count { it == kind } == 1 && random.nextBoolean()) 1 else 2) { Name(kind, it) } }
    private var color = 0
    private val parts = kinds.mapIndexed { index, kind ->
        val own = listOf(Paint(++color))
        when (kind) {
            in LEAVES -> Part(kind, own, null)
            Kind.BARE_FONT -> Part(kind, own + steps(0), null)
            else -> Part(kind, own + steps(0), if (kind == Kind.FONT || random.nextInt(3) > 0) lists(index) else null)
        }
    }
    private val pages = List(2) { Part(Kind.FORM, steps(0), lists(PAGE)) }

    private fun steps(depth: Int): List<Step> = List(random.nextInt(1, if (depth == 0) 4 else 2)) {
        val kind = random.nextInt(6)
        if (kind == 0 || kind == 1 && depth > 0) Paint(++color) else if (kind == 1) Section(steps(1)) else Call(names.random(random), ++color)
    }

    private fun lists(holder: Int): Lists {
        val held = names.filter { holder == PAGE || random.nextInt(5) < 3 }.associateWith { name ->
            kinds.indices.filter { kinds[it] == name.kind }.random(random).let { Target(it, it > holder && name.kind in IN_PLACE && random.nextInt(3) == 0) }
        }
        return Lists(held, if (holder == PAGE) random.nextBoolean() else listOf(null, null, true, false).random(random))
    }

    fun expected(page: Int): List<Int> = ArrayList<Int>().also { draw(pages[page].steps, listOfNotNull(pages[page].lists), emptySet(), 0, it) }

    private fun draw(steps: List<Step>, around: List<Lists>, started: Set<String>, depth: Int, painted: MutableList<Int>) {
        if (painted.size > MOST_PAINTS || depth > MOST_LEVELS) throw Endless()
        for (step in steps) when (step) {
            is Paint -> painted += step.color
            is Section -> if (around.firstNotNullOfOrNull { it.isShown } != false) draw(step.steps, around, started, depth, painted)
            is Call -> {
                around.firstNotNullOfOrNull { it.parts[step.name] }?.let { call(it, around, started, depth, painted) }
                if (step.name.kind == Kind.MASK) painted += step.color
            }
        }
    }

    private fun call(target: Target, around: List<Lists>, started: Set<String>, depth: Int, painted: MutableList<Int>) {
        val part = parts[target.part]
        val isFont = part.kind in FONTS
        val mark = (if (isFont) "font " else "") + (if (isFont && target.isInPlace) "in place " else "") + target.part
        if (mark in started) return
        val now = if (isFont) started.filterTo(HashSet()) { it.startsWith("font ") } else started
        draw(part.steps, listOfNotNull(part.lists) + if (part.kind == Kind.FONT) emptyList() else around, if (part.kind == Kind.PATTERN) now else now + mark, depth + 1, painted)
    }

    fun write(file: File): File {
        val objects = arrayListOf("<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[3 0 R 4 0 R]/D<</OFF[4 0 R]>>>>>>", "", "<</Type/OCG/Name(On)>>", "<</Type/OCG/Name($OFF)>>")
        val first = objects.size + 1
        objects += parts.map { "" }
        val written = HashMap<Int, String>()
        fun put(value: String): String {
            if (random.nextBoolean()) return value
            objects += value
            return " ${objects.size} 0 R"
        }

        fun listed(lists: Lists): String {
            val categories = lists.parts.entries.groupBy({ it.key.kind.category }) { (name, target) ->
                "/${name.text} " + if (!target.isInPlace) "${first + target.part} 0 R" else if (name.kind in FONTS) written.getValue(target.part).dropLast(2) + "/Name/InPlace>>" else written.getValue(target.part)
            }
            val layer = lists.isShown?.let { "/Properties<</P ${if (it) 3 else 4} 0 R>>" }.orEmpty()
            return "/Resources" + put("<<" + categories.entries.joinToString("") { (category, entries) -> "/$category" + put(entries.joinToString("", "<<", ">>")) } + layer + ">>")
        }
        for (index in parts.indices.reversed()) {
            val part = parts[index]
            val content = textOf(part.steps)
            val resources = part.lists?.let(::listed).orEmpty()
            val color = (part.steps.first() as Paint).color
            objects[first - 1 + index] = when (part.kind) {
                Kind.FORM -> RawPdf.stream(content, "$FORM_ENTRIES$resources")
                Kind.PATTERN -> RawPdf.stream(content, "/Type/Pattern/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 9 9]/XStep 9/YStep 9$resources")
                Kind.MASK -> {
                    objects += RawPdf.stream(content, "$FORM_ENTRIES/Group<</S/Transparency>>$resources")
                    "<</Type/ExtGState/SMask<</S/Luminosity/G ${objects.size} 0 R>>>>"
                }
                Kind.COLOR_SPACE -> "[/Separation/K$color/DeviceGray<</FunctionType 2/Domain[0 1]/C0[0]/C1[1]/N 1>>]"
                Kind.SHADING -> "<</ShadingType 2/Color $color>>"
                Kind.PLAIN_FONT -> "<</Type/Font/Subtype/Type1/BaseFont/K$color>>"
                else -> {
                    objects += RawPdf.stream("0 0 d0 $content")
                    "<</Type/Font/Subtype/Type3/FontBBox[0 0 9 9]/FontMatrix[1 0 0 1 0 0]/FirstChar 97/LastChar 97/Widths[0]/Encoding<</Differences[97/a]>>/CharProcs<</a ${objects.size} 0 R>>$resources>>"
                }
            }.also { written[index] = it }
        }
        val kids = pages.map { page ->
            objects += RawPdf.stream(textOf(page.steps))
            val contents = objects.size
            objects += "<</Type/Page/Parent 2 0 R/MediaBox[0 0 9 9]/Contents $contents 0 R${listed(checkNotNull(page.lists))}>>"
            objects.size
        }
        objects[1] = "<</Type/Pages/Kids[${kids.joinToString(" ") { "$it 0 R" }}]/Count ${kids.size}>>"
        return RawPdf.write(file, *objects.toTypedArray())
    }

    private fun textOf(steps: List<Step>): String = steps.joinToString(" ") { step ->
        when (step) {
            is Paint -> "${step.color} g $AREA f"
            is Section -> "/OC /P BDC ${textOf(step.steps)} EMC"
            is Call -> when (step.name.kind) {
                Kind.FORM -> "/${step.name.text} Do"
                Kind.PATTERN -> "q /Pattern cs /${step.name.text} scn $AREA f Q"
                Kind.MASK -> "q /${step.name.text} gs ${step.color} g $AREA f Q"
                Kind.COLOR_SPACE -> "q /${step.name.text} cs 1 scn $AREA f Q"
                Kind.SHADING -> "/${step.name.text} sh"
                else -> "BT /${step.name.text} 1 Tf (a) Tj ET"
            }
        }
    }

    class Reader(private val pdf: PdfDocument) {
        private class State(val color: Int = NO_COLOR, val pattern: String? = null, val mask: String? = null, val font: String = "")

        private val painted = ArrayList<Int>()

        fun paintsOf(page: Int): List<Int> {
            painted.clear()
            val read = pdf.getPage(page + 1)
            run(String(read.contentBytes, Charsets.ISO_8859_1), listOfNotNull(read.pdfObject.getAsDictionary(PdfName.Resources)), emptySet(), 0)
            return painted.toList()
        }

        private fun find(around: List<PdfDictionary>, category: PdfName, name: String): PdfObject? = around.firstNotNullOfOrNull { it.getAsDictionary(category)?.get(PdfName(name)) }

        private fun part(stream: PdfStream, around: List<PdfDictionary>, started: Set<String>, depth: Int) {
            val own = listOfNotNull(stream.getAsDictionary(PdfName.Resources))
            if (stream.containsKey(PdfName.PatternType)) return run(textOf(stream), own + around, started, depth + 1)
            val mark = "${stream.indirectReference.objNumber}"
            if (mark !in started) run(textOf(stream), own + around, started + mark, depth + 1)
        }

        private fun letter(font: PdfDictionary, around: List<PdfDictionary>, started: Set<String>, depth: Int) {
            font.getAsName(PdfName.BaseFont)?.let { painted += it.value.drop(1).toInt() }
            val glyph = font.getAsDictionary(PdfName.CharProcs)?.getAsStream(PdfName("a")) ?: return
            val mark = "font " + (font.indirectReference?.objNumber ?: font)
            if (mark in started) return
            run(textOf(glyph), font.getAsDictionary(PdfName.Resources)?.let(::listOf) ?: around, started.filterTo(HashSet()) { it.startsWith("font ") } + mark, depth + 1)
        }

        private fun textOf(stream: PdfStream) = String(stream.bytes, Charsets.ISO_8859_1)

        private fun run(content: String, around: List<PdfDictionary>, started: Set<String>, depth: Int) {
            if (painted.size > MOST_PAINTS || depth > MOST_LEVELS) throw Endless()
            var state = State()
            val saved = ArrayDeque<State>()
            val hidden = ArrayList<Boolean>()
            var before = ""
            var name = ""
            for (word in content.split(' ', '\n').filter { it.isNotEmpty() }) {
                val isShown = hidden.none { it }
                when (word) {
                    "q" -> saved.addLast(state)
                    "Q" -> state = saved.removeLastOrNull() ?: state
                    "g" -> state = State(before.toInt(), null, state.mask, state.font)
                    "cs" -> if (name != "Pattern") state = State((find(around, PdfName.ColorSpace, name) as? PdfArray)?.getAsName(1)?.value?.drop(1)?.toInt() ?: NO_COLOR, null, state.mask, state.font)
                    "scn" -> if (before.startsWith("/")) state = State(state.color, name, state.mask, state.font)
                    "gs" -> state = State(state.color, state.pattern, name, state.font)
                    "Tf" -> state = State(state.color, state.pattern, state.mask, name)
                    "BDC" -> hidden += (find(around, PdfName.Properties, name) as? PdfDictionary)?.getAsString(PdfName.Name)?.toString() == OFF
                    "EMC" -> hidden.removeLastOrNull()
                    "Do" -> if (isShown) (find(around, PdfName.XObject, name) as? PdfStream)?.let { part(it, around, started, depth) }
                    "sh" -> if (isShown) (find(around, PdfName.Shading, name) as? PdfDictionary)?.let { painted += it.getAsInt(PdfName.Color) }
                    "Tj" -> if (isShown) (find(around, PdfName.Font, state.font) as? PdfDictionary)?.let {
                        check(it !is PdfStream) { "${state.font} is no font" }
                        letter(it, around, started, depth)
                    }
                    "f" -> if (isShown) {
                        state.mask?.let { (find(around, PdfName.ExtGState, it) as? PdfDictionary)?.getAsDictionary(PdfName.SMask)?.getAsStream(PdfName.G) }?.let { part(it, around, started, depth) }
                        val pattern = state.pattern
                        if (pattern != null) (find(around, PdfName.Pattern, pattern) as? PdfStream)?.let { part(it, around, started, depth) } else if (state.color != NO_COLOR) painted += state.color
                    }
                }
                before = word
                if (word.startsWith("/")) name = word.drop(1)
            }
        }
    }

    companion object {
        private const val PAGE = -1
        private const val NO_COLOR = -1
        private val FONTS = setOf(Kind.BARE_FONT, Kind.FONT)
        private val LEAVES = setOf(Kind.COLOR_SPACE, Kind.SHADING, Kind.PLAIN_FONT)
        private val IN_PLACE = LEAVES + FONTS + Kind.MASK
        private const val OFF = "Off"
        private const val MOST_PAINTS = 4_000
        private const val MOST_LEVELS = 14
        private const val AREA = "0 0 1 1 re"
        private const val FORM_ENTRIES = "/Type/XObject/Subtype/Form/BBox[0 0 9 9]"
    }
}
