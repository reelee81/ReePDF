package hu.reelee81.reepdf.viewer

class ViewerColors private constructor(night: Boolean) {
    private val p = if (night) ReePalette.dark else ReePalette.light

    val scroller = if (night) p.darkLight020 else p.darkLight080
    val scrollerText = if (night) p.darkLight090 else p.darkLight010
    val scrollerIcon = if (night) p.darkLight080 else p.darkLight025
    val page = p.white
    val pageText = p.darkLight025
    val searchBox = if (night) p.darkLight020 else p.darkLight080
    val searchHint = p.darkLight050
    val searchText = if (night) p.darkLight100 else p.darkLight000
    val searchHit = p.lemon100
    val searchCurrentHit = p.teal100
    val selection = p.cropGridColor
    val selectionHandle = p.gummy150
    val cropFrame = p.cropFrameColor
    val cropShade = p.cropShadeColor
    val cropGrid = p.cropGridColor
    val activeTool = if (night) p.darkLight050 else p.darkLight065
    val activeToolIcon = if (night) p.darkLight000 else p.darkLight100
    val colorOutline = if (night) p.darkLight100 else p.darkLight000
    val signatureCheck = p.green100
    val aboutLink = if (night) p.gummy150 else p.gummy100
    val passwordHint = if (night) p.darkLight050 else p.darkLight065
    val passwordError = p.love50
    val visibilityOn = if (night) p.darkLight100 else p.darkLight025
    val visibilityOff = if (night) p.darkLight075 else p.darkLight050

    companion object {
        val light = ViewerColors(night = false)
        val dark = ViewerColors(night = true)
    }
}
