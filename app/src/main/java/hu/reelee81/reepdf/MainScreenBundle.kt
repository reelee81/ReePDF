package hu.reelee81.reepdf

import android.os.Bundle
import hu.reelee81.reepdf.core.MainSavedReader
import hu.reelee81.reepdf.core.MainSavedValue
import hu.reelee81.reepdf.core.MainScreenSaved

internal fun Bundle.putMainScreen(saved: MainScreenSaved) {
    for (entry in saved.entries()) {
        when (val value = entry.value) {
            is MainSavedValue.Flag -> putBoolean(entry.key, value.value)
            is MainSavedValue.Whole -> putInt(entry.key, value.value)
            is MainSavedValue.Fraction -> putFloat(entry.key, value.value)
            is MainSavedValue.Text -> putString(entry.key, value.value)
            is MainSavedValue.Bytes -> putByteArray(entry.key, value.value)
            is MainSavedValue.Wholes -> putIntArray(entry.key, value.value)
            is MainSavedValue.Fractions -> putFloatArray(entry.key, value.value)
        }
    }
}

internal fun Bundle.mainScreen(): MainScreenSaved = MainScreenSaved.read(object : MainSavedReader {
    override fun has(key: String): Boolean = containsKey(key)

    override fun flag(key: String): Boolean = getBoolean(key)

    override fun whole(key: String, default: Int): Int = getInt(key, default)

    override fun fraction(key: String): Float = getFloat(key)

    override fun text(key: String): String? = getString(key)

    override fun bytes(key: String): ByteArray? = getByteArray(key)

    override fun wholes(key: String): IntArray? = getIntArray(key)

    override fun fractions(key: String): FloatArray? = getFloatArray(key)
})
