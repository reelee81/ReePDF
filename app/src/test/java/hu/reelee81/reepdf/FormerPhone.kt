package hu.reelee81.reepdf

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

internal class FormerPhone(private val data: File) {
    val dropped = mutableListOf<String>()
    val former = FormerPreferences(data, ::stored) { name ->
        dropped += name
        for (file in listOf("$name.xml", "$name.xml.bak")) File(data, "shared_prefs/$file").delete()
    }

    fun file(path: String): File = File(data, path).also { it.parentFile?.mkdirs() }

    fun signature(folder: String, number: Int, text: String) = file("files/$folder/vector_signature_$number.txt").writeText(text)

    fun sample() {
        for (name in listOf("ReePDFPrefs.xml", "viewer_edit.xml")) {
            val text = checkNotNull(FormerPhone::class.java.getResourceAsStream("/settings/$name")).use { it.readBytes() }
            file("shared_prefs/$name").writeBytes(text)
        }
    }

    fun preferences(name: String, values: Map<String, Any>) {
        val entries = values.entries.joinToString("") { (key, value) ->
            when (value) {
                is String -> "<string name=\"$key\">$value</string>"
                is Int -> "<int name=\"$key\" value=\"$value\" />"
                else -> "<boolean name=\"$key\" value=\"$value\" />"
            }
        }
        file("shared_prefs/$name.xml").writeText("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>$entries</map>")
    }

    fun stored(name: String): Map<String, Any> {
        val file = listOf("$name.xml.bak", "$name.xml").map { File(data, "shared_prefs/$it") }.first(File::exists)
        val entries = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
        return (0 until entries.length).mapNotNull { entries.item(it) as? Element }.associate { entry ->
            entry.getAttribute("name") to when (entry.tagName) {
                "string" -> entry.textContent
                "int" -> entry.getAttribute("value").toInt()
                else -> entry.getAttribute("value").toBooleanStrict()
            }
        }
    }

    fun names(): List<String> = data.walkTopDown().filter(File::isFile).map { it.relativeTo(data).path }.sorted().toList()
}
