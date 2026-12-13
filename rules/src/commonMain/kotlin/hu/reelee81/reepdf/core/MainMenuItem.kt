package hu.reelee81.reepdf.core

enum class MainMenuItem {
    THEME_LIGHT,
    THEME_DARK,
    THEME_SYSTEM,
    BATTERY_OPTIMIZATION,
    NOTIFICATIONS,
    SAVE_SETTINGS,
    LOAD_SETTINGS,
    ABOUT;

    companion object {
        val GROUPS: List<List<MainMenuItem>> = listOf(
            listOf(THEME_LIGHT, THEME_DARK, THEME_SYSTEM),
            listOf(BATTERY_OPTIMIZATION, NOTIFICATIONS),
            listOf(SAVE_SETTINGS, LOAD_SETTINGS),
            listOf(ABOUT)
        )
    }
}
