package hu.reelee81.reepdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileTargetTest {
    private enum class Window(val seen: FileTarget.Window) {
        MAIN(FileTarget.Window.MAIN),
        VIEWER(FileTarget.Window.OWN),
        FOREIGN(FileTarget.Window.FOREIGN),
        ENTRY(FileTarget.Window.ENTRY)
    }

    private val foreign = (0..3).map { count -> List(count) { Window.FOREIGN } }
    private val stacks = foreign.map { listOf(Window.MAIN) + it } + foreign.map { listOf(Window.MAIN, Window.VIEWER) + it }
    private val orphaned = foreign.filter { it.isNotEmpty() }
    private val entryAlone = FileTarget.Left(1, FileTarget.Window.OWN, FileTarget.Window.OWN)

    private fun left(stack: List<Window>) = FileTarget.Left(stack.size, stack.first().seen, stack.last().seen)

    private fun started(stack: List<Window>, running: Boolean): List<Window> = startedAmong(listOf(stack), running).single()

    private fun startedAmong(cards: List<List<Window>>, running: Boolean): List<List<Window>> {
        val tasks = cards.map(::left) + if (cards.any { Window.ENTRY in it }) emptyList() else listOf(entryAlone)
        val target = FileTarget.of(Window.VIEWER.takeIf { viewer -> running && cards.any { viewer in it } }, running, tasks)
        val chosen = FileTarget.taskOf(target, tasks) ?: 0
        val stack = cards[chosen]
        val shown = when (target) {
            is FileTarget.Open -> stack.take(stack.lastIndexOf(target.screen) + 1)
            FileTarget.Main -> stack.take(stack.lastIndexOf(Window.MAIN) + 1)
            FileTarget.AsLeft -> stack
            FileTarget.Cleared -> listOf(Window.MAIN)
            FileTarget.Entry -> return startedAmong(cards.map { it - Window.ENTRY }, running)
        }
        return (listOf(shown) + cards.filterIndexed { index, _ -> index != chosen }).map { it - Window.ENTRY }
    }

    @Test
    fun aSharedFileBringsTheOwnScreenOnTopForwardAndClosesWhatIsAboveIt() {
        for (stack in stacks) assertEquals("$stack", stack.filter { it != Window.FOREIGN }, started(stack, running = true))
    }

    @Test
    fun afterTheAppWasStoppedTheViewerIsNeverClosedWithTheWindowsAboveIt() {
        for (stack in stacks) {
            val left = started(stack, running = false)
            assertEquals("$stack", Window.VIEWER in stack, Window.VIEWER in left)
            assertTrue("$stack", left == stack || left == listOf(Window.MAIN))
        }
        assertEquals(listOf(Window.MAIN), started(listOf(Window.MAIN, Window.FOREIGN), running = false))
    }

    @Test
    fun aFileOpenedFromAWindowInTheTaskOfTheAppClosesTheSameWindowsAsOneFromElsewhere() {
        for (running in listOf(true, false)) {
            for (stack in stacks) assertEquals("$stack, running: $running", started(stack, running), started(stack + Window.ENTRY, running))
        }
        val inTheTask = listOf(left(listOf(Window.MAIN, Window.FOREIGN, Window.ENTRY)))
        assertEquals(FileTarget.Entry, FileTarget.of(null, mainOpen = false, inTheTask))
    }

    @Test
    fun aWindowLeftAloneInTheTaskOfTheAppIsClosedAndTheAppStartsAfresh() {
        for (stack in orphaned) {
            assertEquals("$stack", listOf(Window.MAIN), started(stack, running = false))
            assertEquals("$stack", listOf(Window.MAIN), started(stack + Window.ENTRY, running = false))
            for (tasks in listOf(listOf(entryAlone, left(stack)), listOf(left(stack + Window.ENTRY)), listOf(left(stack + Window.MAIN)))) {
                assertEquals("$stack", FileTarget.Cleared, FileTarget.back(mainOpen = false, tasks))
            }
        }
    }

    @Test
    fun withoutAFileNothingIsClosedWhileAMainScreenIsLeft() {
        for (stack in stacks) {
            for (tasks in listOf(listOf(stack), listOf(stack, orphaned.first()), listOf(orphaned.last(), stack))) {
                assertEquals("$tasks", FileTarget.AsLeft, FileTarget.back(mainOpen = false, tasks.map(::left)))
            }
        }
    }

    @Test
    fun besideAWindowLeftAloneTheAppComesForwardAndTheWindowStaysOnItsOwnCard() {
        for (running in listOf(true, false)) {
            for (stack in stacks) {
                for (alone in orphaned) {
                    val expected = listOf(started(stack, running), alone)
                    for (cards in listOf(listOf(alone, stack), listOf(stack, alone), listOf(alone + Window.ENTRY, stack), listOf(stack + Window.ENTRY, alone))) {
                        assertEquals("$cards, running: $running", expected, startedAmong(cards, running))
                    }
                }
            }
        }
    }

    @Test
    fun theTaskOfTheAppIsNamedOnlyBesideAWindowLeftAlone() {
        for (alone in orphaned.map(::left)) {
            for (main in stacks.map(::left)) {
                assertEquals(1, FileTarget.ownTask(listOf(alone, main)))
                assertEquals(0, FileTarget.ownTask(listOf(main, entryAlone, alone)))
                assertNull(FileTarget.ownTask(listOf(entryAlone, main)))
                assertNull(FileTarget.taskOf(FileTarget.Entry, listOf(alone, main)))
            }
            assertNull(FileTarget.ownTask(listOf(alone, entryAlone)))
        }
        assertNull(FileTarget.ownTask(emptyList()))
    }

    @Test
    fun theFirstStartOfTheAppClosesNothing() {
        for (tasks in listOf(emptyList(), listOf(entryAlone))) {
            assertEquals(FileTarget.AsLeft, FileTarget.of(null, mainOpen = false, tasks))
            assertEquals(FileTarget.AsLeft, FileTarget.back(mainOpen = false, tasks))
        }
    }

    @Test
    fun aScreenInTheMemoryDecidesWhateverTasksAreLeft() {
        for (tasks in listOf(emptyList(), listOf(entryAlone)) + orphaned.map { listOf(left(it)) } + stacks.map { listOf(left(it)) }) {
            assertEquals(FileTarget.Main, FileTarget.of(null, mainOpen = true, tasks))
            assertEquals(FileTarget.AsLeft, FileTarget.back(mainOpen = true, tasks))
            for (mainOpen in listOf(true, false)) assertEquals(FileTarget.Open("viewer"), FileTarget.of("viewer", mainOpen, tasks))
        }
    }
}
