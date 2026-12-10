package hu.reelee81.reepdf.core

object MainListHeight {
    fun of(minimum: Int, listTop: Int, scrolled: Int, panelTop: Int): Int = maxOf(minimum, panelTop - listTop - scrolled)
}
