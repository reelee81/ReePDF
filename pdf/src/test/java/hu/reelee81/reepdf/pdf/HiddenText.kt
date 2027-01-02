package hu.reelee81.reepdf.pdf

import kotlin.random.Random

internal class HiddenText(seed: Int) {
    private class State(
        var x: Int = 0, var y: Int = 0, var color: Int = 0, var size: Int = 1, var mode: Int = 0, var letters: Int = 0, var words: Int = 0, var lead: Int = 0, var rise: Int = 0,
        var left: Int = 0, var bottom: Int = 0, var right: Int = SIZE, var top: Int = SIZE
    ) {
        fun copy() = State(x, y, color, size, mode, letters, words, lead, rise, left, bottom, right, top)
    }

    private val random = Random(seed)
    private val content = StringBuilder()
    private val marks = ArrayList<Boolean>()
    private val saved = ArrayList<State>()
    private val waiting = ArrayList<String>()
    private var state = State()
    private var lineX = 0
    private var lineY = 0
    private var textX = 0
    private var textY = 0
    private var isInText = false

    val picture = IntArray(SIZE * SIZE) { 0xFFFFFF }
    val kept = ArrayList<String>()
    val dropped = ArrayList<String>()
    val text: String

    init {
        repeat(random.nextInt(10, 60)) { if (isInText) stepInText() else step() }
        if (isInText) write("ET")
        text = content.toString()
        dropped += waiting
    }

    private val isHidden get() = marks.any { it }

    private fun write(text: String) {
        content.append(text).append(listOf(" ", "\n", "  ", " % a remark (\n").random(random))
    }

    private fun stepAnywhere(): Boolean {
        when (random.nextInt(9)) {
            0 -> mark("P", isHiding = true)
            1 -> mark(listOf("Q", "Missing").random(random), isHiding = false)
            2 -> {
                write("/Span <</A(EMC)>> BDC".takeIf { random.nextBoolean() } ?: "/Artifact BMC")
                marks += false
            }
            3, 4 -> {
                write("EMC")
                marks.removeLastOrNull()
            }
            5 -> {
                state.color = List(3) { listOf(0, 0x33, 0x99, 0xFF).random(random) }.fold(0) { sum, value -> sum shl 8 or value }
                write(listOf(16, 8, 0).joinToString(" ") { "${(state.color shr it and 255) / 255.0}" } + " rg")
            }
            else -> return false
        }
        return true
    }

    private fun mark(name: String, isHiding: Boolean) {
        write(listOf("/OC /$name BDC", "/OC/$name BDC", "5 /OC /$name BDC").random(random))
        marks += isHiding
    }

    private fun step() {
        if (stepAnywhere()) return
        when (random.nextInt(8)) {
            0 -> {
                write("q")
                saved += state.copy()
            }
            1 -> if (saved.isNotEmpty()) {
                write("Q")
                state = saved.removeAt(saved.lastIndex)
            }
            2 -> {
                val (right, up) = random.nextInt(-9, 20) to random.nextInt(-9, 20)
                write("1 0 0 1 $right $up cm")
                state.x += right
                state.y += up
            }
            3 -> {
                val (x, y) = random.nextInt(0, 60) to random.nextInt(0, 60)
                write("$x $y 90 70 re W")
                write(if (random.nextBoolean()) "n" else "f".also { paint(x, y, 90, 70) })
                clip(x, y, x + 90, y + 70)
            }
            4, 5 -> {
                val (x, y) = random.nextInt(0, 90) to random.nextInt(0, 90)
                write("$x $y 9 7 re")
                if (random.nextInt(3) == 0) stepAnywhere()
                write(listOf("f", "F", "f*").random(random))
                paint(x, y, 9, 7)
            }
            else -> {
                write("BT")
                write("/F ${state.size} Tf")
                isInText = true
                moveTo(0, 0)
                move(random.nextInt(0, 90), random.nextInt(0, 90))
            }
        }
    }

    private fun clip(left: Int, bottom: Int, right: Int, top: Int) {
        state.left = maxOf(state.left, left + state.x)
        state.bottom = maxOf(state.bottom, bottom + state.y)
        state.right = minOf(state.right, right + state.x)
        state.top = minOf(state.top, top + state.y)
    }

    private fun stepInText() {
        if (stepAnywhere()) return
        when (random.nextInt(18)) {
            0 -> {
                write("ET")
                isInText = false
            }
            1 -> state.mode = listOf(0, 3, 1, 2).random(random).also { write("$it Tr") }
            2 -> state.letters = random.nextInt(0, 4).also { write("$it Tc") }
            3 -> state.words = random.nextInt(0, 6).also { write("$it Tw") }
            4 -> state.lead = random.nextInt(-9, 12).also { write("$it TL") }
            5 -> state.rise = random.nextInt(-5, 6).also { write("$it Ts") }
            6 -> state.size = random.nextInt(1, 3).also { write("/F $it Tf") }
            7 -> move(random.nextInt(-40, 40), random.nextInt(-20, 20))
            8 -> {
                val (right, up) = random.nextInt(-40, 40) to random.nextInt(-20, 20)
                write("$right $up TD")
                state.lead = -up
                moveTo(lineX + right, lineY + up)
            }
            9 -> {
                val (x, y) = random.nextInt(0, 90) to random.nextInt(0, 90)
                write("1 0 0 1 $x $y Tm")
                moveTo(x, y)
            }
            10 -> {
                write("T*")
                moveTo(lineX, lineY - state.lead)
            }
            11 -> newLine("'")
            12 -> {
                val (words, letters) = random.nextInt(0, 6) to random.nextInt(0, 4)
                state.words = words
                state.letters = letters
                newLine("$words $letters", "\"")
            }
            13 -> {
                val (first, second) = name() to name()
                val gap = random.nextInt(-9, 9)
                write("[($first) ${gap * 1000} ($second)] TJ")
                show(first)
                textX -= gap * state.size
                show(second)
            }
            else -> name().let {
                write("($it) Tj")
                show(it)
            }
        }
    }

    private fun name(): String = List(random.nextInt(3, 7)) { if (random.nextInt(6) == 0) ' ' else ('a'..'z').random(random) }.joinToString("") + "z"

    private fun move(right: Int, up: Int) {
        write("$right $up Td")
        moveTo(lineX + right, lineY + up)
    }

    private fun moveTo(x: Int, y: Int) {
        lineX = x
        lineY = y
        textX = x
        textY = y
        dropped += waiting
        waiting.clear()
    }

    private fun newLine(before: String, operator: String = "") {
        val name = name()
        write(if (operator.isEmpty()) "($name) $before" else "$before ($name) $operator")
        moveTo(lineX, lineY - state.lead)
        show(name)
    }

    private fun show(name: String) {
        if (isHidden) {
            waiting += name
        } else {
            kept += waiting + name
            waiting.clear()
        }
        for (letter in name) {
            if (state.mode != 3 && letter != ' ') paint(textX, textY + state.rise, 3 * state.size, 5 * state.size)
            textX += 4 * state.size + state.letters + if (letter == ' ') state.words else 0
        }
    }

    private fun paint(x: Int, y: Int, width: Int, height: Int) {
        if (isHidden) return
        for (up in maxOf(y + state.y, state.bottom) until minOf(y + state.y + height, state.top)) {
            for (right in maxOf(x + state.x, state.left) until minOf(x + state.x + width, state.right)) picture[up * SIZE + right] = state.color
        }
    }

    companion object {
        const val SIZE = 100
        const val FONT = "<</Type/Font/Subtype/Type3/FontBBox[0 0 4 5]/FontMatrix[1 0 0 1 0 0]/FirstChar 32/LastChar 122/Widths 6 0 R/Encoding 7 0 R/CharProcs 8 0 R/Resources<<>>>>"
        val WIDTHS = List(91) { 4 }.joinToString(" ", "[", "]")
        val ENCODING = "<</Type/Encoding/Differences[32/space 97${('a'..'z').joinToString("") { "/$it" }}]>>"
        val GLYPHS = "<</space 10 0 R${('a'..'z').joinToString("") { "/$it 9 0 R" }}>>"
        const val LETTER = "4 0 0 0 4 5 d1 0 0 3 5 re f"
        const val SPACE = "4 0 0 0 4 5 d1"
    }
}
