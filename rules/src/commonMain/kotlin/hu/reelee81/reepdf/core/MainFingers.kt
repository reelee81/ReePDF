package hu.reelee81.reepdf.core

enum class MainFingerAction {
    DOWN,
    POINTER_DOWN,
    MOVE,
    POINTER_UP,
    UP,
    CANCEL,
    OTHER
}

enum class MainFingerPass {
    NOTHING,
    WHOLE,
    OWNER
}

class MainFingerStep internal constructor(
    val pass: MainFingerPass,
    val action: MainFingerAction,
    val pointer: Int,
    val ends: Boolean
)

class MainFingers {
    var owner: Int = NONE
        private set

    val isDown: Boolean
        get() = owner != NONE

    fun step(action: MainFingerAction, pointer: Int, pointers: Int, blocked: () -> Boolean): MainFingerStep = when (action) {
        MainFingerAction.DOWN -> {
            val lost = owner != NONE
            owner = if (blocked()) NONE else pointer
            when {
                owner == NONE -> if (lost) LOST else DROP
                lost -> RESTART
                else -> PASS
            }
        }
        MainFingerAction.POINTER_DOWN -> DROP
        MainFingerAction.MOVE -> when {
            owner == NONE -> DROP
            pointers == 1 -> PASS
            else -> MainFingerStep(MainFingerPass.OWNER, MainFingerAction.MOVE, owner, ends = false)
        }
        MainFingerAction.POINTER_UP -> if (pointer == owner) release(MainFingerAction.UP, pointers) else DROP
        MainFingerAction.UP -> when {
            owner == NONE -> DROP
            pointer == owner -> release(MainFingerAction.UP, pointers)
            else -> {
                owner = NONE
                LOST
            }
        }
        MainFingerAction.CANCEL -> if (owner == NONE) DROP else release(MainFingerAction.CANCEL, pointers)
        MainFingerAction.OTHER -> PASS
    }

    private fun release(action: MainFingerAction, pointers: Int): MainFingerStep {
        val lifted = owner
        owner = NONE
        return if (pointers == 1) MainFingerStep(MainFingerPass.WHOLE, action, lifted, ends = true)
        else MainFingerStep(MainFingerPass.OWNER, action, lifted, ends = true)
    }

    private companion object {
        const val NONE = -1
        val DROP = MainFingerStep(MainFingerPass.NOTHING, MainFingerAction.OTHER, NONE, ends = false)
        val PASS = MainFingerStep(MainFingerPass.WHOLE, MainFingerAction.OTHER, NONE, ends = false)
        val LOST = MainFingerStep(MainFingerPass.NOTHING, MainFingerAction.OTHER, NONE, ends = true)
        val RESTART = MainFingerStep(MainFingerPass.WHOLE, MainFingerAction.OTHER, NONE, ends = true)
    }
}
