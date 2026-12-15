package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.startCoroutine
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerFieldFingerTest {
    private val field = TextFieldState(NAME)
    private val finger = ViewerFieldFinger()

    @Test
    fun aRestingFingerKeepsTheWordItsLongPressSelected() {
        touch(
            at(0f),
            then { assertSelected(WORD, after = WORD) },
            at(-SLOP),
            then { assertSelected(WORD, after = JUMPED) },
            at(SLOP),
            then { assertSelected(WORD, after = TextRange(27, 41)) },
            up()
        )
    }

    @Test
    fun aFingerThatLeftItsPlaceExtendsTheSelection() {
        touch(
            at(0f),
            then { assertSelected(WORD, after = WORD) },
            at(-SLOP - 1f),
            then { assertSelected(JUMPED, after = JUMPED) },
            at(0f),
            then { assertSelected(TextRange(16, 40), after = TextRange(16, 40)) },
            up()
        )
    }

    @Test
    fun theSelectionIsFreeOnceTheFingerIsUp() {
        touch(at(0f), then { assertSelected(WORD, after = WORD) }, up())
        assertSelected(JUMPED, after = JUMPED)
    }

    @Test
    fun everyPressMaySelectItsOwnWord() {
        assertSelected(WORD, after = WORD)
        touch(
            at(0f),
            then { assertSelected(TextRange(8, 10), after = TextRange(8, 10)) },
            at(1f),
            then { assertSelected(TextRange(8, 10), after = TextRange(5, 10)) },
            up()
        )
        touch(at(0f), then { assertSelected(WORD, after = WORD) }, up())
    }

    @Test
    fun aCursorUnderTheFingerHoldsNothing() {
        touch(
            at(0f),
            then { assertSelected(TextRange(5), after = TextRange(5)) },
            at(1f),
            then { assertSelected(TextRange(5, 10), after = TextRange(5, 10)) },
            up()
        )
    }

    @Test
    fun textTypedUnderTheFingerStays() {
        touch(
            at(0f),
            then { assertSelected(WORD, after = WORD) },
            then {
                edit {
                    replace(WORD.min, WORD.max, "x")
                    selection = TextRange(28)
                }
            },
            up()
        )
        assertEquals("[YYYY].[MM].[DD]_02_label_(x)", field.text.toString())
        assertEquals(TextRange(28), field.selection)
    }

    @Test
    fun aMouseSelectsWithoutASlop() {
        touch(at(0f), type = PointerType.Mouse)
        assertSelected(WORD, after = WORD)
        assertSelected(JUMPED, after = JUMPED)
    }

    @Test
    fun aBrokenOffGestureLetsTheSelectionGo() {
        touch(at(0f), then { assertSelected(WORD, after = WORD) }, then { throw CancellationException() })
        assertSelected(JUMPED, after = JUMPED)
    }

    private fun assertSelected(expected: TextRange, after: TextRange) {
        edit { selection = after }
        assertEquals(expected, field.selection)
    }

    private fun edit(change: TextFieldBuffer.() -> Unit) = field.edit {
        change()
        with(finger) { transformInput() }
    }

    private fun at(x: Float) = Step.Finger(x, pressed = true)

    private fun up() = Step.Finger(0f, pressed = false)

    private fun then(block: () -> Unit) = Step.Then(block)

    private fun touch(vararg steps: Step, type: PointerType = PointerType.Touch) {
        val script = Script(ArrayDeque(steps.toList()), type)
        var failure: Throwable? = null
        val gesture: suspend AwaitPointerEventScope.() -> Unit = { followRestingFinger(finger) }
        gesture.startCoroutine(script, Continuation(EmptyCoroutineContext) { failure = it.exceptionOrNull() })
        failure?.let { if (it !is CancellationException) throw it }
        script.steps.filterIsInstance<Step.Then>().forEach { it.block() }
    }

    private sealed interface Step {
        class Finger(val x: Float, val pressed: Boolean) : Step
        class Then(val block: () -> Unit) : Step
    }

    private class Script(val steps: ArrayDeque<Step>, private val type: PointerType) : AwaitPointerEventScope {
        private var last: PointerInputChange? = null

        override val density = 1f
        override val fontScale = 1f
        override val size = IntSize(600, 50)
        override val currentEvent get() = PointerEvent(listOfNotNull(last))
        override val viewConfiguration = object : ViewConfiguration {
            override val longPressTimeoutMillis = 400L
            override val doubleTapTimeoutMillis = 300L
            override val doubleTapMinTimeMillis = 40L
            override val touchSlop = SLOP
        }

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent {
            assertEquals(PointerEventPass.Initial, pass)
            while (true) {
                when (val step = steps.removeFirst()) {
                    is Step.Then -> step.block()
                    is Step.Finger -> return PointerEvent(listOf(change(step).also { last = it }))
                }
            }
        }

        private fun change(step: Step.Finger) = PointerInputChange(
            id = PointerId(1L),
            uptimeMillis = 0L,
            position = Offset(PRESS_X + step.x, 20f),
            pressed = step.pressed,
            previousUptimeMillis = 0L,
            previousPosition = last?.position ?: Offset(PRESS_X + step.x, 20f),
            previousPressed = last?.pressed == true,
            isInitiallyConsumed = false,
            type = type
        )
    }

    private companion object {
        const val NAME = "[YYYY].[MM].[DD]_02_label_(ORDER26120118)"
        val WORD = TextRange(27, 40)
        val JUMPED = TextRange(15, 40)
        const val SLOP = 16f
        const val PRESS_X = 300f
    }
}
