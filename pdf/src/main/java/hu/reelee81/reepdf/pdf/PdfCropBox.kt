package hu.reelee81.reepdf.pdf

import hu.reelee81.reepdf.core.NupBox
import hu.reelee81.reepdf.core.PdfCropRect

fun PdfCropRect.applyTo(box: NupBox): NupBox = NupBox(
    box.x + box.width * left,
    box.y + box.height * bottom,
    box.width * (right - left),
    box.height * (top - bottom)
)
