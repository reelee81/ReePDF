package hu.reelee81.reepdf.viewer

import hu.reelee81.reepdf.core.InvalidSettingsValue
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.SettingsFileRead
import hu.reelee81.reepdf.core.SettingsProfile
import hu.reelee81.reepdf.core.SettingsValue
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

interface ChosenSettingsFile {
    suspend fun read(): SettingsFileRead

    suspend fun write(values: Map<String, SettingsValue>)

    suspend fun delete()
}

class MainScreenSettingsFile internal constructor(
    private val settings: MainScreenSettings,
    private val profiles: MainScreenProfiles,
    private val shell: MainScreenShell,
    private val screen: MainScreenState
) {
    fun save(target: ChosenSettingsFile) {
        screen.works.startWhenFree(MainWorkKind.SETTINGS_SAVE) {
            try {
                target.write(profiles.toFile())
                shell.tell(MainScreenMessage.SettingsFileSaved)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { target.delete() }
                throw e
            } catch (e: Exception) {
                shell.tell(MainScreenMessage.ProfileSaveFailed(e.message))
            }
        }
    }

    fun load(source: ChosenSettingsFile) {
        screen.works.startWhenFree(MainWorkKind.SETTINGS_LOAD) { work ->
            try {
                when (val read = source.read()) {
                    is SettingsFileRead.Values -> take(read.values, work)
                    SettingsFileRead.Foreign -> shell.tell(MainScreenMessage.SettingsFileForeign)
                    SettingsFileRead.Damaged -> shell.tell(MainScreenMessage.SettingsFileDamaged)
                    SettingsFileRead.TooLarge -> shell.tell(MainScreenMessage.SettingsFileTooLarge)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: InvalidSettingsValue) {
                shell.tell(MainScreenMessage.SettingsFileWrongValue(e.key))
            } catch (e: Exception) {
                shell.tell(MainScreenMessage.ProfileLoadFailed(e.message))
            }
        }
    }

    private suspend fun take(values: Map<String, SettingsValue>, work: MainWork) {
        work.cancellable(false)
        profiles.fromFile(values)
        val last = settings.locked { it.text(MainSettings.LAST_LOADED_PROFILE) }.orEmpty()
        SettingsProfile.of(last)?.let { screen.fields.loadProfile(it, work) }
        shell.tell(MainScreenMessage.SettingsFileLoaded)
    }
}
