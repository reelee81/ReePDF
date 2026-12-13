package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.MainDialog
import hu.reelee81.reepdf.core.MainMenuItem
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainTheme

class MainScreenMenu internal constructor(
    private val settings: MainScreenSettings,
    private val shell: MainDialogShell,
    private val screen: MainScreenState
) {
    var notificationsOff by mutableStateOf(false)
        private set

    val isOpen: Boolean
        get() = screen.dialogs.isOpen(MainDialog.MENU)

    private val isRefused: Boolean
        get() = screen.refusesInput || screen.operations.progressShown

    fun notificationsTurned(on: Boolean) {
        notificationsOff = !on
    }

    fun open() {
        if (isRefused) return
        screen.fields.focused?.let(screen.fields::done)
        if (screen.operations.progressShown) return
        screen.dialogs.open(MainScreenDialog.Menu)
    }

    fun close() = screen.dialogs.close(MainDialog.MENU)

    fun keyPressed() {
        if (isRefused) return
        if (isOpen) close() else open()
    }

    fun choose(item: MainMenuItem) {
        if (!isOpen || screen.refusesInput) return
        close()
        when (item) {
            MainMenuItem.THEME_LIGHT -> chooseTheme(MainTheme.LIGHT)
            MainMenuItem.THEME_DARK -> chooseTheme(MainTheme.DARK)
            MainMenuItem.THEME_SYSTEM -> chooseTheme(MainTheme.SYSTEM)
            MainMenuItem.BATTERY_OPTIMIZATION -> screen.dialogs.open(MainScreenDialog.BatteryOptimization)
            MainMenuItem.NOTIFICATIONS -> screen.dialogs.open(MainScreenDialog.Notifications)
            MainMenuItem.SAVE_SETTINGS -> shell.chooseSettingsTarget()
            MainMenuItem.LOAD_SETTINGS -> shell.chooseSettingsFile()
            MainMenuItem.ABOUT -> screen.dialogs.open(MainScreenDialog.About)
        }
    }

    private fun chooseTheme(theme: MainTheme) {
        settings.locked { it.write(MainSettings.themeValue(theme)) }
        shell.applyTheme(theme)
    }
}
