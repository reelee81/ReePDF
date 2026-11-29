package hu.reelee81.reepdf.core

class EditorTransfer(
    val target: Target,
    val settings: String?,
    val signatures: List<String?>,
    val values: Map<String, Value> = emptyMap()
) {
    enum class Target { PROFILE, LIVE }

    sealed interface Value {
        data class Text(val text: String) : Value
        data class Number(val number: Int) : Value
        data class Flag(val flag: Boolean) : Value
    }

    init {
        require(signatures.size == VectorSignatureSlots.COUNT) { "A transfer needs every signature slot" }
        require(target == Target.PROFILE || (settings != null && values.isEmpty())) { "The editor takes only its settings" }
    }
}
