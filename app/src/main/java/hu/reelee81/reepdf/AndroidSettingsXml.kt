package hu.reelee81.reepdf

import android.util.Xml
import hu.reelee81.reepdf.core.SettingsXml
import java.io.StringReader
import java.io.StringWriter
import org.xmlpull.v1.XmlPullParser

object AndroidSettingsXml {
    fun write(entries: List<SettingsXml.Entry>): String {
        val serializer = Xml.newSerializer()
        val sw = StringWriter()

        serializer.setOutput(sw)
        serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true)
        serializer.startDocument("UTF-8", true)
        serializer.startTag(null, SettingsXml.ROOT)
        serializer.startTag(null, SettingsXml.MAP)
        serializer.attribute(null, SettingsXml.NAME, SettingsXml.MAP_NAME)
        for (entry in entries) {
            serializer.startTag(null, SettingsXml.ENTRY)
            serializer.attribute(null, SettingsXml.KEY, entry.key)
            if (entry.type != null) {
                serializer.attribute(null, SettingsXml.TYPE, entry.type)
                serializer.text(entry.text.orEmpty())
            }
            serializer.endTag(null, SettingsXml.ENTRY)
        }
        serializer.endTag(null, SettingsXml.MAP)
        serializer.endTag(null, SettingsXml.ROOT)
        serializer.endDocument()

        return sw.toString()
    }

    fun read(xml: String, import: SettingsXml.Import): SettingsXml.Imported {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))

        var inTargetMap = false
        var foundTargetMap = false
        var currentKey: String? = null
        var currentType: String? = null
        val textBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        SettingsXml.MAP -> {
                            inTargetMap = parser.attribute(SettingsXml.NAME) == SettingsXml.MAP_NAME
                            if (inTargetMap) foundTargetMap = true
                        }
                        SettingsXml.ENTRY -> {
                            if (inTargetMap) {
                                currentKey = parser.attribute(SettingsXml.KEY)
                                currentType = parser.attribute(SettingsXml.TYPE)
                                textBuf.setLength(0)
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inTargetMap) textBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        SettingsXml.ENTRY -> {
                            if (inTargetMap) {
                                import.entry(currentKey, currentType, textBuf.toString())
                                currentKey = null
                                currentType = null
                                textBuf.setLength(0)
                            }
                        }
                        SettingsXml.MAP -> inTargetMap = false
                    }
                }
            }
            event = parser.next()
        }

        return import.result(foundTargetMap)
    }

    private fun XmlPullParser.attribute(name: String): String? =
        (0 until attributeCount).firstOrNull { getAttributeName(it) == name }?.let { getAttributeValue(it) }
}
