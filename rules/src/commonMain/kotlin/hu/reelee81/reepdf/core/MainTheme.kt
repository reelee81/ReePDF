package hu.reelee81.reepdf.core

enum class MainTheme(val stored: String) {
    LIGHT("light"),
    DARK("dark"),
    SYSTEM("system");

    companion object {
        fun of(stored: String?): MainTheme = entries.firstOrNull { it.stored == stored } ?: SYSTEM
    }
}
