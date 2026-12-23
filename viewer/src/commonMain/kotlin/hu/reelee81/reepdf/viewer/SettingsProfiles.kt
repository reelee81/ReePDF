package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.AppSettings
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsValue

class SettingsProfiles(private val settings: () -> AppSettings, private val shell: MainScreenShell) : MainScreenProfiles {
    override suspend fun loadEditor() = settings().commit(EditorSettings::toEditor)

    override suspend fun read(profile: SettingsProfile): MainValues = settings().inBackground {
        localizeTemplates()
        val templates = shell.templates
        settings().locked { MainSettings.readProfile(it, profile, templates) }
    }

    override suspend fun save(values: Map<String, SettingsValue>) = settings().commit { values + EditorSettings.toProfile(it) }

    override suspend fun toFile(): Map<String, SettingsValue> = settings().inBackground {
        MainSettings.toFile(it, shell.templates) + EditorSettings.toFile(it)
    }

    override suspend fun fromFile(values: Map<String, SettingsValue>) = settings().commit {
        MainSettings.fromFile(values) + EditorSettings.fromFile(values, it)
    }

    fun localizeTemplates() {
        val languages = shell.languages
        val templates = shell.templates
        settings().locked { store ->
            val changes = MainSettings.localizedTemplates(store, languages, templates)
            if (changes.isNotEmpty()) store.write(changes)
        }
    }
}
