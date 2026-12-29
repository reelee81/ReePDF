package hu.reelee81.reepdf.pdf

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal object RawPdf {
    fun write(file: File, vararg objects: String, trailer: String = "/Root 1 0 R"): File {
        val out = ByteArrayOutputStream()
        fun add(text: String) = out.write(text.toByteArray(Charsets.ISO_8859_1))
        add("%PDF-1.7\n")
        val places = objects.mapIndexed { index, body -> out.size().also { add("${index + 1} 0 obj\n$body\nendobj\n") } }
        val xref = out.size()
        add("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (place in places) add("${"$place".padStart(10, '0')} 00000 n \n")
        add("trailer\n<</Size ${objects.size + 1}$trailer>>\nstartxref\n$xref\n%%EOF\n")
        return file.apply { writeBytes(out.toByteArray()) }
    }

    fun stream(content: String, entries: String = "", length: String = "${content.length}") = "<<$entries/Length $length>>\nstream\n$content\nendstream"

    fun assertStrict(file: File) {
        val text = file.readText(Charsets.ISO_8859_1)
        val lengths = LENGTH.findAll(text).toList()
        for (match in lengths) {
            val place = match.range.first
            assertTrue("The stream at $place has another length", text.startsWith(STREAM_END, match.range.last + 1 + match.groupValues[1].toInt()))
            assertEquals("Lengths of the stream at $place", 1, text.substring(text.lastIndexOf(" obj\n", place), match.range.last).split("/Length ").size - 1)
        }
        assertEquals("Streams with a length", text.split(STREAM_END).size - 1, lengths.size)
        assertTrue("The end of the file", text.endsWith("%%EOF\n"))
        assertTable(text)
    }

    private fun assertTable(text: String) {
        val start = checkNotNull(TABLE_PLACE.find(text)) { "No place of the table" }.groupValues[1].toInt()
        val head = text.substring(start, text.indexOf(STREAM_START, start))
        assertTrue("The identifier in $head", IDENTIFIER.containsMatchIn(head))
        val table = unpacked(text, start)
        val size = table.size / ENTRY_BYTES
        assertTrue("The size in $head", "/W[1 5 2]/Size $size/" in head)

        fun value(number: Int, from: Int, count: Int) = (0 until count).fold(0L) { sum, at -> sum * 256 + (table[number * ENTRY_BYTES + from + at].toInt() and 0xFF) }
        val members = HashMap<Int, List<Int>>()
        for (number in 0 until size) {
            val place = value(number, 1, 5).toInt()
            val last = value(number, 6, 2).toInt()
            when (value(number, 0, 1)) {
                0L -> assertEquals("The free object $number", 0 to 65_535, place to last)
                1L -> assertTrue("The object $number is at $place", last == 0 && text.startsWith("$number 0 obj\n", place))
                else -> if ("/Encrypt " !in head) assertEquals("The object $number in $place", number, members.getOrPut(place) { membersOf(text, value(place, 1, 5).toInt()) }[last])
            }
        }
    }

    private fun membersOf(text: String, place: Int): List<Int> {
        val head = text.substring(place, text.indexOf(STREAM_START, place))
        val (count, first) = checkNotNull(MEMBERS.find(head)) { "No object stream: $head" }.destructured
        val index = String(unpacked(text, place), 0, first.toInt(), Charsets.ISO_8859_1).trim().split(" ").map(String::toInt)
        assertEquals("The members of $head", count.toInt() * 2, index.size)
        return index.filterIndexed { at, _ -> at % 2 == 0 }
    }

    private fun unpacked(text: String, place: Int): ByteArray {
        val length = checkNotNull(LENGTH.find(text, place)) { "No stream at $place" }
        val content = text.substring(length.range.last + 1, length.range.last + 1 + length.groupValues[1].toInt()).toByteArray(Charsets.ISO_8859_1)
        val out = ByteArrayOutputStream()
        val block = ByteArray(64 * 1024)
        Inflater().run {
            setInput(content)
            while (!finished()) {
                val count = inflate(block)
                check(count > 0 || finished()) { "The stream at $place is cut" }
                out.write(block, 0, count)
            }
            end()
        }
        return out.toByteArray()
    }

    private const val ENTRY_BYTES = 8
    private const val STREAM_START = "\nstream\n"
    private const val STREAM_END = "\nendstream\nendobj\n"
    private val TABLE_PLACE = Regex("startxref\n(\\d+)\n%%EOF\n$")
    private val IDENTIFIER = Regex("/ID\\[<([0-9A-F]{32})><\\1>]")
    private val MEMBERS = Regex("/Type/ObjStm/N (\\d+)/First (\\d+)")
    private val LENGTH = Regex("/Length (\\d+) *>>\nstream\n")
}
