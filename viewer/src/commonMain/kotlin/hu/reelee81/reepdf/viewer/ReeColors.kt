package hu.reelee81.reepdf.viewer

class ReeColors private constructor(night: Boolean) {
    private val p = if (night) ReePalette.dark else ReePalette.light

    val menuBackgroundColor = ReeColor(if (night) p.darkLight025 else p.darkLight100)
    val menuTextColor = ReeColor(if (night) p.darkLight100 else p.darkLight000)
    val normalTextColor = ReeColor(if (night) p.darkLight100 else p.darkLight000)
    val pdfViewerSbBgColor = ReeColor(if (night) p.darkLight000 else p.darkLight090)
    val toolbarNavigationIconColor = ReeColor(if (night) p.darkLight100 else p.darkLight000)
    val toolbarTitleTextColor = ReeColor(if (night) p.darkLight100 else p.darkLight000)

    companion object {
        val light = ReeColors(night = false)
        val dark = ReeColors(night = true)
    }
}
