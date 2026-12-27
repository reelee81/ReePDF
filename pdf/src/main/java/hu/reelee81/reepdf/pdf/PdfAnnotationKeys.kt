package hu.reelee81.reepdf.pdf

internal object PdfAnnotationKeys {
    val appearance = listOf(
        "Type", "Subtype", "Rect", "Contents", "F", "BS", "Border", "BE", "C", "IC", "CA", "ca",
        "QuadPoints", "InkList", "L", "LE", "LL", "LLE", "LLO", "Cap", "CP", "CO", "IT", "Vertices",
        "Path", "RD", "DA", "DS", "Q", "RC", "Name", "Open", "State", "StateModel", "Rotate"
    )
    val drawn = appearance + listOf("AP", "AS", "OC", "MK")
    val field = listOf("FT", "Ff", "V", "DA", "Q", "MaxLen", "Opt", "TI")
}
