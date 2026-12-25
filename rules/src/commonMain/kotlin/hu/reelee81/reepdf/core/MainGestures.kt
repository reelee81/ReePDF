package hu.reelee81.reepdf.core

enum class MainGesturePass {
    MAIN,
    OWN,
    CUT,
    DROP
}

class MainGestures {
    private var begunAt = 0
    private var isCut = false

    fun step(begins: Boolean, switches: Int, isOwn: Boolean): MainGesturePass {
        if (begins) {
            begunAt = switches
            isCut = false
        }
        if (isCut) return MainGesturePass.DROP
        isCut = switches != begunAt
        return when {
            isCut -> MainGesturePass.CUT
            isOwn -> MainGesturePass.OWN
            else -> MainGesturePass.MAIN
        }
    }
}
