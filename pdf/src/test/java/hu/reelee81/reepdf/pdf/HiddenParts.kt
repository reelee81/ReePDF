package hu.reelee81.reepdf.pdf

import java.io.File
import kotlin.random.Random

internal class HiddenParts(seed: Int) {
    private class Area(val left: Int, val bottom: Int, val right: Int, val top: Int) {
        fun moved(right: Int, up: Int) = Area(left + right, bottom + up, this.right + right, top + up)

        fun meeting(other: Area) = Area(maxOf(left, other.left), maxOf(bottom, other.bottom), minOf(right, other.right), minOf(top, other.top))
    }

    private sealed interface Step

    private class Paint(val color: Int, val area: Area) : Step

    private class Section(val name: String, val steps: List<Step>) : Step

    private class Call(val name: String, val right: Int, val up: Int, val color: Int, val area: Area) : Step

    private class Lists(val layers: Map<String, Boolean>, val parts: Map<String, Int>)

    private class Part(val kind: Char, val steps: List<Step>, val lists: Lists?, val isOn: Boolean?)

    private val random = Random(seed)
    private val kinds = (KINDS + List(random.nextInt(4)) { KINDS.random(random) }).shuffled(random)
    private val names = kinds.toSet().flatMap { kind -> (0..kinds.lastIndexOf(kind)).map { "$kind$it" } }
    private val parts = kinds.mapIndexed { index, kind ->
        Part(kind, steps(kind, index, 0), if (kind == GLYPH || random.nextInt(3) > 0) lists() else null, random.nextBoolean().takeIf { kind in FORMS && random.nextInt(5) == 0 })
    }
    private val pages = List(2) { Part(ANYTHING, steps(ANYTHING, -1, 0), Lists(LAYERS.associateWith { random.nextBoolean() }, names.associateWith(::target)), null) }
    private val objects = ArrayList<String>()
    private val texts = HashMap<Int, String>()

    private fun lists() = Lists(LAYERS.filter { random.nextBoolean() }.associateWith { random.nextBoolean() }, names.filter { random.nextInt(3) == 0 }.associateWith(::target))

    private fun target(name: String): Int = kinds.indices.filter { kinds[it] == name[0] && it >= name.drop(1).toInt() }.random(random)

    private fun mayUse(name: String, kind: Char, index: Int): Boolean {
        val isCircle = kind == SIMPLE && name == "${SIMPLE}0"
        return (isCircle || name.drop(1).toInt() > index) && when (kind) {
            WHITE, MASK -> name[0] == WHITE
            SIMPLE, GLYPH -> name[0] == SIMPLE
            else -> true
        }
    }

    private fun steps(kind: Char, index: Int, depth: Int): List<Step> = List(random.nextInt(1, 4)) {
        val usable = names.filter { mayUse(it, kind, index) }
        when {
            depth < 2 && random.nextInt(2) == 0 -> Section((LAYERS + "Missing").random(random), steps(kind, index, depth + 1))
            usable.isNotEmpty() && random.nextInt(3) > 0 -> Call(usable.random(random), random.nextInt(-20, 40), random.nextInt(-20, 40), color(kind), area())
            else -> Paint(color(kind), area())
        }
    }

    private fun area(): Area {
        val left = random.nextInt(0, 80)
        val bottom = random.nextInt(0, 80)
        return Area(left, bottom, left + random.nextInt(5, 50), bottom + random.nextInt(5, 50))
    }

    private fun color(kind: Char): Int =
        if (kind == WHITE || kind == MASK) listOf(0, 0xFFFFFF).random(random) else List(3) { listOf(0, 0x33, 0x99, 0xFF).random(random) }.fold(0) { sum, value -> sum shl 8 or value }

    fun expected(page: Int): IntArray {
        val picture = IntArray(SIZE * SIZE) { 0xFFFFFF }
        draw(pages[page].steps, listOf(checkNotNull(pages[page].lists)), 0, 0, PAGE, emptySet()) { x, y, color -> picture[y * SIZE + x] = color }
        return picture
    }

    private fun draw(steps: List<Step>, around: List<Lists>, right: Int, up: Int, clip: Area, drawing: Set<Int>, paint: (Int, Int, Int) -> Unit) {
        for (step in steps) when (step) {
            is Paint -> fill(step.area.moved(right, up).meeting(clip)) { x, y -> paint(x, y, step.color) }
            is Section -> if (around.firstNotNullOfOrNull { it.layers[step.name] } != false) draw(step.steps, around, right, up, clip, drawing, paint)
            is Call -> {
                val number = around.firstNotNullOfOrNull { it.parts[step.name] }
                if (number != null && number !in drawing && parts[number].isOn != false) call(step, number, around, right, up, clip, drawing, paint)
            }
        }
    }

    private fun call(step: Call, number: Int, around: List<Lists>, right: Int, up: Int, clip: Area, drawing: Set<Int>, paint: (Int, Int, Int) -> Unit) {
        val part = parts[number]
        val inside = listOfNotNull(part.lists) + if (part.kind == GLYPH) emptyList() else around
        val movedRight = right + step.right
        val movedUp = up + step.up
        val drawn = HashMap<Pair<Int, Int>, Int>()
        when (part.kind) {
            PATTERN -> {
                draw(part.steps, inside, right, up, PAGE.moved(right, up), drawing) { x, y, color -> drawn[x to y] = color }
                fill(step.area.moved(movedRight, movedUp).meeting(clip)) { x, y -> drawn[x to y]?.let { paint(x, y, it) } }
            }
            MASK -> {
                draw(part.steps, inside, movedRight, movedUp, PAGE.moved(movedRight, movedUp), drawing) { x, y, color -> drawn[x to y] = color }
                fill(step.area.moved(movedRight, movedUp).meeting(clip)) { x, y -> if (drawn[x to y] == 0xFFFFFF) paint(x, y, step.color) }
            }
            GLYPH -> draw(part.steps, inside, movedRight, movedUp, clip, drawing, paint)
            else -> draw(part.steps, inside, movedRight, movedUp, clip.meeting(PAGE.moved(movedRight, movedUp)), drawing + number, paint)
        }
    }

    private fun fill(area: Area, paint: (Int, Int) -> Unit) {
        for (y in area.bottom until area.top) for (x in area.left until area.right) paint(x, y)
    }

    fun write(file: File): File {
        objects += listOf("<</Type/Catalog/Pages 2 0 R/OCProperties<</OCGs[3 0 R 4 0 R]/D<</OFF[4 0 R]>>>>>>", "", "<</Type/OCG/Name(On)>>", "<</Type/OCG/Name(Off)>>")
        objects += listOf("3 0 R", "4 0 R", "<</Type/OCMD/OCGs 3 0 R>>", "<</Type/OCMD/OCGs[3 0 R]/P/AllOff>>")
        val first = objects.size + 1
        objects += parts.map { "" }
        for (index in parts.indices.reversed()) {
            val text = written(parts[index], first)
            objects[first - 1 + index] = text
            if (parts[index].kind in DICTIONARIES) texts[index] = text
        }
        val kids = pages.map { page ->
            objects += RawPdf.stream(textOf(page.steps))
            val contents = objects.size
            objects += "<</Type/Page/Parent 2 0 R/MediaBox[0 0 $SIZE $SIZE]/Contents $contents 0 R/Resources${listed(page.lists, first)}>>"
            objects.size
        }
        objects[1] = "<</Type/Pages/Kids[${kids.joinToString(" ") { "$it 0 R" }}]/Count ${kids.size}>>"
        return RawPdf.write(file, *objects.toTypedArray())
    }

    private fun written(part: Part, first: Int): String {
        val resources = part.lists?.let { "/Resources${listed(it, first)}" }.orEmpty()
        val content = textOf(part.steps)
        return when (part.kind) {
            PATTERN -> RawPdf.stream(content, "/Type/Pattern/PatternType 1/PaintType 1/TilingType 1/BBox[0 0 $SIZE $SIZE]/XStep 400/YStep 400$resources${unheard()}")
            MASK -> {
                objects += RawPdf.stream(content, "$FORM/Group<</S/Transparency/CS/DeviceRGB>>$resources${unheard()}")
                "<</Type/ExtGState/SMask${put("<</S/Luminosity/G ${objects.size} 0 R>>")}>>"
            }
            GLYPH -> {
                objects += RawPdf.stream("0 0 d0 $content", unheard())
                "<</Type/Font/Subtype/Type3/FontBBox[-500 -500 600 600]/FontMatrix[1 0 0 1 0 0]/FirstChar 97/LastChar 97/Widths[0]/Encoding<</Differences[97/a]>>" +
                    "/CharProcs${put("<</a ${objects.size} 0 R>>")}$resources>>"
            }
            else -> RawPdf.stream(content, FORM + part.isOn?.let { "/OC ${layer(it)}" }.orEmpty() + resources)
        }
    }

    private fun unheard(): String = if (random.nextInt(3) == 0) "/OC ${layer(random.nextBoolean())}" else ""

    private fun layer(isOn: Boolean): String =
        (if (isOn) listOf("3 0 R", "5 0 R", "7 0 R", "<</Type/OCMD/OCGs[3 0 R 4 0 R]>>") else listOf("4 0 R", "6 0 R", "8 0 R", "<</Type/OCMD/OCGs 4 0 R>>")).random(random)

    private fun listed(lists: Lists?, first: Int): String {
        val categories = lists?.parts.orEmpty().entries.groupBy({ categoryOf(it.key[0]) }) { (name, number) -> "/$name ${texts[number]?.takeIf { random.nextInt(3) == 0 } ?: "${first + number} 0 R"}" } +
            ("Properties" to lists?.layers.orEmpty().map { (name, isOn) -> "/$name ${layer(isOn)}" })
        return put(categories.filterValues { it.isNotEmpty() }.entries.joinToString("", "<<", ">>") { (category, entries) -> "/$category${put(entries.joinToString("", "<<", ">>"))}" })
    }

    private fun put(value: String): String {
        val way = random.nextInt(4)
        if (way == 0) return value
        objects += if (way == 3) RawPdf.stream("", value.removeSurrounding("<<", ">>")) else value
        if (way == 2) objects += "${objects.size} 0 R"
        return " ${objects.size} 0 R"
    }

    private fun categoryOf(kind: Char): String = when (kind) {
        PATTERN -> "Pattern"
        MASK -> "ExtGState"
        GLYPH -> "Font"
        else -> "XObject"
    }

    private fun textOf(steps: List<Step>): String = steps.joinToString(" ") { step ->
        when (step) {
            is Paint -> "${colorOf(step.color)} ${areaOf(step.area)} f"
            is Section -> "/OC /${step.name} BDC ${textOf(step.steps)} EMC"
            is Call -> "q " + when (step.name[0]) {
                GLYPH -> "BT /${step.name} 1 Tf ${step.right} ${step.up} Td (a) Tj ET"
                PATTERN -> "1 0 0 1 ${step.right} ${step.up} cm /Pattern cs /${step.name} scn ${areaOf(step.area)} f"
                MASK -> "1 0 0 1 ${step.right} ${step.up} cm /${step.name} gs ${colorOf(step.color)} ${areaOf(step.area)} f"
                else -> "1 0 0 1 ${step.right} ${step.up} cm /${step.name} Do"
            } + " Q"
        }
    }

    private fun colorOf(color: Int): String = listOf(16, 8, 0).joinToString(" ", postfix = " rg") { shift -> "${(color shr shift and 255) / 255.0}" }

    private fun areaOf(area: Area): String = "${area.left} ${area.bottom} ${area.right - area.left} ${area.top - area.bottom} re"

    companion object {
        const val SIZE = 100
        private const val ANYTHING = 'X'
        private const val SIMPLE = 'S'
        private const val WHITE = 'W'
        private const val PATTERN = 'M'
        private const val MASK = 'G'
        private const val GLYPH = 'F'
        private val FORMS = listOf(ANYTHING, SIMPLE, WHITE)
        private val DICTIONARIES = listOf(MASK, GLYPH)
        private val KINDS = FORMS + PATTERN + DICTIONARIES
        private const val FORM = "/Type/XObject/Subtype/Form/BBox[0 0 $SIZE $SIZE]"
        private val LAYERS = listOf("P", "Q")
        private val PAGE = Area(0, 0, SIZE, SIZE)
    }
}
