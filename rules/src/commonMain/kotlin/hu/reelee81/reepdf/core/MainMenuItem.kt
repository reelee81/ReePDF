package hu.reelee81.reepdf.core

enum class MainMenuItem(val theme: MainTheme? = null) {
    THEME_LIGHT(MainTheme.LIGHT),
    THEME_DARK(MainTheme.DARK),
    THEME_SYSTEM(MainTheme.SYSTEM),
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
