package hu.reelee81.reepdf

internal sealed interface FileTarget<out S> {
    data class Open<S>(val screen: S) : FileTarget<S>

    data object Main : FileTarget<Nothing>

    data object AsLeft : FileTarget<Nothing>

    data object Cleared : FileTarget<Nothing>

    data object Entry : FileTarget<Nothing>

    enum class Window { MAIN, OWN, FOREIGN, ENTRY }

    class Left(val windows: Int, val base: Window, val top: Window)

    companion object {
        fun <S : Any> of(screen: S?, mainOpen: Boolean, tasks: List<Left>): FileTarget<S> = when {
            screen != null -> Open(screen)
            mainOpen -> Main
            else -> afterStop(tasks)
        }

        fun back(mainOpen: Boolean, tasks: List<Left>): FileTarget<Nothing> = if (mainOpen) AsLeft else backTo(tasks)

        fun ownTask(tasks: List<Left>): Int? =
            tasks.indexOfFirst { it.base == Window.MAIN }.takeIf { main -> main >= 0 && tasks.any { it.base == Window.FOREIGN } }

        fun taskOf(target: FileTarget<*>, tasks: List<Left>): Int? = if (target == Entry) null else ownTask(tasks)

        private fun afterStop(tasks: List<Left>): FileTarget<Nothing> {
            val main = tasks.singleOrNull { it.base == Window.MAIN } ?: return backTo(tasks)
            return when (main.top) {
                Window.ENTRY -> Entry
                Window.FOREIGN -> if (main.windows == 2) Main else AsLeft
                Window.MAIN, Window.OWN -> AsLeft
            }
        }

        private fun backTo(tasks: List<Left>): FileTarget<Nothing> {
            val bases = tasks.map { it.base }
            return if (Window.FOREIGN in bases && Window.MAIN !in bases) Cleared else AsLeft
        }
    }
}
