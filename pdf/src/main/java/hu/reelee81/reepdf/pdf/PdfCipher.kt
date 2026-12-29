package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.PdfString
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal class PdfCipher(password: ByteArray) {
    private val random = SecureRandom()
    private val start = ByteArray(BLOCK_BYTES)
    private val block = ByteArray(BLOCK_BYTES)
    private val cipher = Cipher.getInstance("AES/CBC/NoPadding")
    private var used = 0

    val dictionary: String

    init {
        val values = PdfObjectSource.encryption(password.copyOf(minOf(password.size, MAX_PASSWORD_BYTES)), EVERYTHING_ALLOWED)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(values, 0, KEY_BYTES, "AES"), IvParameterSpec(start))
        var from = KEY_BYTES
        fun entry(name: String, size: Int): String {
            from += size
            return "/$name${PdfString(values.copyOfRange(from - size, from))}"
        }
        dictionary = "<</Filter/Standard/V 5/R 6/Length 256" +
            entry("O", HASH_BYTES) + entry("U", HASH_BYTES) + entry("OE", KEY_BYTES) + entry("UE", KEY_BYTES) + entry("Perms", BLOCK_BYTES) +
            "/P ${ByteBuffer.wrap(values, from, Int.SIZE_BYTES).int}" +
            "/CF<</StdCF<</AuthEvent/DocOpen/CFM/AESV3/Length 32>>>>/StmF/StdCF/StrF/StdCF>>"
    }

    fun start(): ByteArray {
        random.nextBytes(block)
        cipher.update(block, 0, BLOCK_BYTES, start)
        used = 0
        return start
    }

    fun update(bytes: ByteArray, from: Int, count: Int, into: ByteArray): Int {
        used = (used + count) % BLOCK_BYTES
        return cipher.update(bytes, from, count, into)
    }

    fun finish(into: ByteArray): Int {
        val missing = BLOCK_BYTES - used
        block.fill(missing.toByte())
        return cipher.update(block, 0, missing, into)
    }

    fun encrypted(bytes: ByteArray): ByteArray {
        val padded = bytes.copyOf(sizeOf(bytes.size).toInt() - BLOCK_BYTES)
        padded.fill((padded.size - bytes.size).toByte(), bytes.size)
        return start() + cipher.update(padded)
    }

    companion object {
        const val BLOCK_BYTES = 16

        fun sizeOf(plain: Int): Long = (plain / BLOCK_BYTES + 2L) * BLOCK_BYTES

        private const val KEY_BYTES = 32
        private const val HASH_BYTES = 48
        private const val MAX_PASSWORD_BYTES = 127
        private const val EVERYTHING_ALLOWED = -1
    }
}
