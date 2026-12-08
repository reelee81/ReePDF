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
    val popupBackground = if (night) p.darkLight025 else p.darkLight100
    val dialogTitle = if (night) p.darkLight100 else p.darkLight000
    val listText = if (night) p.darkLight100 else p.darkLight000
    val check = ReeColor(
        if (night) p.darkLight100 else p.darkLight025,
        ReeColorState.DISABLED to (if (night) p.darkLight050 else p.darkLight065),
        ReeColorState.CHECKED to p.teal100
    )
    val placeSignature = ReeColor(
        if (night) p.darkLight100 else p.darkLight025,
        ReeColorState.DISABLED to (if (night) p.darkLight050 else p.darkLight065)
    )
    val chooserLine = (if (night) p.white else p.black).copy(alpha = CHOOSER_LINE_ALPHA)
    val progressText = if (night) p.darkLight100 else p.darkLight000
    val progressIndicator = p.teal100
    val progressTrack = if (night) p.darkLight025 else p.darkLight100
    val textButton = ReeColor(
        if (night) p.darkLight100 else p.darkLight000,
        ReeColorState.DISABLED to (if (night) p.darkLight050 else p.darkLight065),
        ReeColorState.PRESSED to (if (night) p.darkLight075 else p.darkLight025)
    )
    val textButtonPressed = if (night) p.darkLight050 else p.darkLight065
    val listCard = p.bitmapTvBackgroundColor
    val thumbText = p.darkLight100
    val listScroller = p.white
    val listButton = ReeColor(p.darkLight100, ReeColorState.DISABLED to (if (night) p.darkLight010 else p.darkLight065))
    val listCheck = ReeColor(
        if (night) p.darkLight050 else p.darkLight090,
        ReeColorState.DISABLED to (if (night) p.darkLight010 else p.darkLight065),
        ReeColorState.CHECKED to p.darkLight100
    )
    val thumbIcon = p.thumbDarkLight050
    val thumbIconLandscape = if (night) p.thumbDarkLight050 else p.darkLight100
    val thumbCropped = p.love50

    companion object {
        private const val CHOOSER_LINE_ALPHA = 0.12f

        val light = ViewerColors(night = false)
        val dark = ViewerColors(night = true)
    }
}
