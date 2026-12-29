package hu.reelee81.reepdf.pdf

internal class PdfByteText(capacity: Int = 1024) {
    var bytes = ByteArray(capacity)
        private set
    var size = 0
        private set

    fun clear() {
        size = 0
    }

    fun add(value: Byte) {
        ensure(1)
        bytes[size++] = value
    }

    fun add(from: ByteArray, start: Int = 0, count: Int = from.size) {
        ensure(count)
        System.arraycopy(from, start, bytes, size, count)
        size += count
    }

    fun add(text: String) = add(text.toByteArray(Charsets.ISO_8859_1))

    fun add(number: Int) {
        ensure(MAX_DIGITS)
        size = writeDigits(number.toLong(), bytes, size)
    }

    private fun ensure(extra: Int) {
        if (size + extra > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, size + extra))
    }

    companion object {
        const val MAX_DIGITS = 20
        private const val ZERO = '0'.code

        fun writeDigits(number: Long, into: ByteArray, from: Int): Int {
            var end = from + 1
            var rest = number
            while (rest > 9) {
                rest /= 10
                end++
            }
            rest = number
            for (index in end - 1 downTo from) {
                into[index] = (ZERO + rest % 10).toByte()
                rest /= 10
            }
            return end
        }
    }
}
