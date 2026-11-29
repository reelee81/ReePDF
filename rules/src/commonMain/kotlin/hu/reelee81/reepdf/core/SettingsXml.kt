package hu.reelee81.reepdf.core

object SettingsXml {
    const val ROOT = "preferences"
    const val MAP = "map"
    const val MAP_NAME = MainSettings.STORE_NAME
    const val ENTRY = "entry"
    const val NAME = "name"
    const val KEY = "key"
    const val TYPE = "type"
    const val STRING = "string"
    const val INT = "int"
    const val LONG = "long"
    const val FLOAT = "float"
    const val BOOLEAN = "boolean"
    const val STRING_SET = "string_set"
    const val SIGNATURE_PREFIX = "vector_signature_"

    class Entry(val key: String, val type: String?, val text: String?)

    class InvalidValue(val key: String) : IllegalArgumentException("Invalid value for $key")

    class MissingMap : IllegalArgumentException("The $MAP_NAME map is missing")

    class Imported(val values: Map<String, EditorTransfer.Value>, val editor: String?, val signatures: List<String?>)

    fun exported(stored: Map<String, *>, editor: String?, signatures: List<String?>): List<Entry> = buildList {
        val keys = MainSettings.xmlKeys
        for ((key, value) in stored) {
            if (key !in keys) continue
            add(
                when (value) {
                    is String -> Entry(key, STRING, value)
                    is Int -> Entry(key, INT, value.toString())
                    is Long -> Entry(key, LONG, value.toString())
                    is Float -> Entry(key, FLOAT, value.toString())
                    is Boolean -> Entry(key, BOOLEAN, value.toString())
                    is Set<*> -> Entry(key, STRING_SET, value.filterIsInstance<String>().joinToString("\u0001"))
                    else -> Entry(key, null, null)
                }
            )
        }
        if (editor != null) {
            add(Entry(MainSettings.EDITOR, STRING, editor))
            for ((slot, signature) in signatures.withIndex()) {
                if (signature != null) add(Entry(signatureKey(slot), STRING, signature))
            }
        }
    }

    fun signatureKey(slot: Int): String = "$SIGNATURE_PREFIX${slot + 1}"

    class Import(
        private val editorValid: (String) -> Boolean,
        private val signature: (String) -> String?
    ) {
        private val values = LinkedHashMap<String, EditorTransfer.Value>()
        private val signatures = arrayOfNulls<String>(VectorSignatureSlots.COUNT)
        private val slots = (0 until VectorSignatureSlots.COUNT).associateBy(::signatureKey)
        private var editor: String? = null

        fun entry(key: String?, type: String?, text: String) {
            if (key == null || type == null) return
            val rule = MainSettings.xmlRule(key)
            val slot = slots[key]
            when {
                rule != null -> values[key] = rule(type, text) ?: throw InvalidValue(key)
                slot != null -> {
                    val normalized = signature(text)
                    if (type != STRING || normalized == null) throw InvalidValue(key)
                    signatures[slot] = normalized
                }
                key == MainSettings.EDITOR -> {
                    if (type != STRING || !editorValid(text)) throw InvalidValue(key)
                    editor = text
                }
            }
        }

        fun result(foundMap: Boolean): Imported {
            if (!foundMap) throw MissingMap()
            return Imported(LinkedHashMap(values), editor, signatures.toList())
        }
    }
}
