package hu.reelee81.reepdf.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse

internal class SharedFilesWalk(private val phone: SharedFilesPhone, private val random: Random, private val name: String) {
    private enum class Place { OPEN, NEXT, FORMER }

    private class Share(val files: SharedFiles, var place: Place)

    private val waiting = mutableListOf<Share>()
    private val reading = mutableListOf<SharedFiles>()
    private val screens = mutableListOf<SharedFilesPhone.Screen>()
    private val story = mutableListOf<String>()
    private var owner: SharedFilesPhone.Screen? = null
    private var known = false
    private var number = 0

    private val open: SharedFilesPhone.Screen?
        get() = owner?.takeIf { !it.isClosing }

    fun walk(steps: Int) {
        repeat(steps) {
            when (random.nextInt(10)) {
                0, 1 -> receive()
                2 -> openFresh()
                3 -> openRestored()
                4 -> close()
                5 -> end()
                6, 7 -> take()
                8 -> settle()
                else -> if (random.nextInt(3) == 0) kill() else done()
            }
            check()
        }
        finish()
    }

    private fun receive() {
        val address = "doc:${number++}"
        val files = SharedFiles(listOf(address, "pool:${random.nextInt(3)}"), address.takeIf { random.nextBoolean() })
        story += "receive ${files.addresses}"
        phone.instances.receive(files)
        waiting += Share(files, if (open != null) Place.OPEN else Place.NEXT)
    }

    private fun openFresh() {
        val screen = newScreen("fresh")
        val yields = open != null || (phone.suspended > 0 && phone.keepsEarlier)
        expect("opens", !yields, screen.opens())
        if (yields) {
            screen.isClosing = true
            return
        }
        waiting.removeAll { it.place != Place.NEXT }
        known = true
        begun(screen)
    }

    private fun openRestored() {
        if (phone.suspended == 0) return
        val screen = newScreen("restored")
        phone.suspended--
        val yields = open != null
        expect("comes back", !yields, screen.opens(restored = true))
        if (yields) {
            screen.isClosing = true
            return
        }
        if (owner != null) dropOpen()
        begun(screen)
    }

    private fun begun(screen: SharedFilesPhone.Screen) {
        owner = screen
        for (share in waiting) share.place = Place.OPEN
    }

    private fun close() {
        val screen = open ?: return
        story += "close $screen"
        screen.isClosing = true
    }

    private fun end() {
        val screen = screens.randomOrNull(random) ?: return
        story += "end $screen"
        screens -= screen
        expect("was the owner", screen === owner, screen.ends())
        if (screen !== owner) return
        if (screen.isClosing) dropOpen() else phone.suspended++
        owner = null
    }

    private fun dropOpen() {
        waiting.removeAll { it.place == Place.OPEN }
        known = true
    }

    private fun take() {
        val screen = (if (random.nextInt(4) == 0) screens.randomOrNull(random) else open) ?: return
        story += "take by $screen"
        val first = if (known && screen === open) waiting.firstOrNull { it.place == Place.OPEN } else null
        expect("takes", first?.files, screen.takes())
        if (first == null) return
        waiting -= first
        reading += first.files
    }

    private fun done() {
        val files = reading.randomOrNull(random) ?: return
        story += "done ${files.addresses}"
        reading -= files
        phone.waiting.done(files)
    }

    private fun settle() {
        story += "settle"
        phone.settle()
        known = true
        expect("readable files", needed(), phone.readable)
        expect("on the disk", waiting.map { it.files }, phone.stored())
    }

    private fun kill() {
        while (reading.isNotEmpty()) done()
        settle()
        story += "kill"
        if (open != null) phone.suspended++
        phone.kill()
        owner = null
        screens.clear()
        known = false
        for (share in waiting) share.place = Place.FORMER
    }

    private fun check() {
        expect("count", if (known) waiting.size else 0, phone.waiting.count.value)
        expect("still readable", emptySet<String>(), needed() - phone.readable)
    }

    private fun finish() {
        settle()
        while (open == null) if (phone.suspended > 0) openRestored() else openFresh()
        while (waiting.any { it.place == Place.OPEN }) take()
        while (reading.isNotEmpty()) done()
        close()
        while (screens.isNotEmpty()) end()
        settle()
        assertFalse("$name: the file is left behind", phone.file.exists())
    }

    private fun newScreen(kind: String): SharedFilesPhone.Screen {
        val screen = phone.Screen("$kind${number++}")
        story += "open $screen"
        screens += screen
        return screen
    }

    private fun needed(): Set<String> = (waiting.map { it.files } + reading).flatMapTo(HashSet()) { it.addresses }

    private fun expect(what: String, expected: Any?, actual: Any?) {
        if (expected != actual) assertEquals("$name, $what after ${story.joinToString()}", expected, actual)
    }
}
