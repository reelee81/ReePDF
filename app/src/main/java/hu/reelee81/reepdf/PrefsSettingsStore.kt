package hu.reelee81.reepdf

import android.content.SharedPreferences
import androidx.core.content.edit
import hu.reelee81.reepdf.core.EditorTransfer
import hu.reelee81.reepdf.core.SettingsStore

class PrefsSettingsStore(private val prefs: SharedPreferences) : SettingsStore {
    override fun text(key: String): String? = prefs.getString(key, null)

    override fun number(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null

    override fun flag(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null

    override fun write(values: Map<String, EditorTransfer.Value>) {
        prefs.edit { putValues(values) }
    }
}

fun SharedPreferences.Editor.putValues(values: Map<String, EditorTransfer.Value>): SharedPreferences.Editor {
    for ((key, value) in values) {
        when (value) {
            is EditorTransfer.Value.Text -> putString(key, value.text)
            is EditorTransfer.Value.Number -> putInt(key, value.number)
            is EditorTransfer.Value.Flag -> putBoolean(key, value.flag)
        }
    }
    return this
}
