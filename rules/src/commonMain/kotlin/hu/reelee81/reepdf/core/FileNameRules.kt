package hu.reelee81.reepdf.core

object FileNameRules {
    private const val PDF_ENDING = ".pdf"
    private val FORBIDDEN = setOf('"', '<', '>', '|', ':', '*', '?', '/', '\\')
    private val DEVICE_NUMBERS = ('1'..'9') + listOf('¹', '²', '³')
    private val RESERVED = setOf("CON", "PRN", "AUX", "NUL") + listOf("COM", "LPT").flatMap { device -> DEVICE_NUMBERS.map { "$device$it" } }

    fun forbidden(char: Char): Boolean = control(char) || char in FORBIDDEN

    fun valid(typed: String): String {
        val name = typed.trim()
        return if (name.endsWith(PDF_ENDING, ignoreCase = true)) name.dropLast(PDF_ENDING.length) else name
    }

    fun reserved(name: String): Boolean = name.substringBefore('.').trimEnd(' ').uppercase() in RESERVED

    fun hidden(name: String): Boolean = name.startsWith('.')

    fun replaced(name: String): String = buildString(name.length) {
        for (char in name) append(if (forbidden(char)) '_' else char)
    }

    fun shown(refused: CharSequence): String = refused.filterNot(::control).toSet().joinToString(" ")

    private fun control(char: Char): Boolean = char.code < 0x20 || char.code == 0x7F
}
