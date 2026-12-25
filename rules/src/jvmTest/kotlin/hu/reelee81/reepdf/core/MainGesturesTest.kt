package hu.reelee81.reepdf.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MainGesturesTest {
    private val gestures = MainGestures()
    private var switches = 0
    private var isOwn = false

    @Test
    fun aGestureBelongsToTheScreenItBeganOn() {
        assertGesture(MainGesturePass.MAIN, MainGesturePass.MAIN, MainGesturePass.MAIN)
        switch(toOwn = true)
        assertGesture(MainGesturePass.OWN, MainGesturePass.OWN)
        switch(toOwn = false)
        assertGesture(MainGesturePass.MAIN)
    }

    @Test
    fun aScreenThatOpensUnderAFingerCutsTheGestureOnceAndGetsNothingOfIt() {
        assertGesture(MainGesturePass.MAIN)
        switch(toOwn = true)
        assertGoesOn(MainGesturePass.CUT, MainGesturePass.DROP, MainGesturePass.DROP)
        assertGesture(MainGesturePass.OWN, MainGesturePass.OWN)
    }

    @Test
    fun aScreenThatClosesUnderAFingerLeavesNothingToTheMainOne() {
        switch(toOwn = true)
        assertGesture(MainGesturePass.OWN)
        switch(toOwn = false)
        assertGoesOn(MainGesturePass.CUT, MainGesturePass.DROP)
        assertGesture(MainGesturePass.MAIN)
    }

    @Test
    fun aCutGestureStaysOutEvenIfItsScreenComesBack() {
        assertGesture(MainGesturePass.MAIN)
        switch(toOwn = true)
        assertGoesOn(MainGesturePass.CUT)
        switch(toOwn = false)
        assertGoesOn(MainGesturePass.DROP)
        assertGesture(MainGesturePass.MAIN)
    }

    @Test
    fun anotherOwnScreenIsNotTheOneTheGestureBeganOn() {
        switch(toOwn = true)
        assertGesture(MainGesturePass.OWN)
        switch(toOwn = false)
        switch(toOwn = true)
        assertGoesOn(MainGesturePass.CUT, MainGesturePass.DROP)
    }

    @Test
    fun aScreenThatOpenedAndClosedBetweenTwoEventsCutsTheGestureToo() {
        assertGesture(MainGesturePass.MAIN)
        switch(toOwn = true)
        switch(toOwn = false)
        assertGoesOn(MainGesturePass.CUT, MainGesturePass.DROP)
        assertGesture(MainGesturePass.MAIN)
    }

    private fun switch(toOwn: Boolean) {
        switches++
        isOwn = toOwn
    }

    private fun assertGesture(first: MainGesturePass, vararg next: MainGesturePass) {
        assertPass(first, gestures.step(begins = true, switches, isOwn))
        assertGoesOn(*next)
    }

    private fun assertGoesOn(vararg expected: MainGesturePass) = expected.forEach { assertPass(it, gestures.step(begins = false, switches, isOwn)) }

    private fun assertPass(expected: MainGesturePass, actual: MainGesturePass) = assertEquals(expected, actual)
}
