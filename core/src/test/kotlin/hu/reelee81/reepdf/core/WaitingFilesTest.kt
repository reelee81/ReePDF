package hu.reelee81.reepdf.core

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WaitingFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val file by lazy { File(temp.root, "files/waiting_files.bin") }
    private val phone by lazy { SharedFilesPhone(file) }

    private fun share(name: String, vararg more: String) = SharedFiles(listOf("doc:$name", *more), "doc:$name")

    private fun SharedFilesPhone.receive(vararg shares: SharedFiles) = shares.forEach(instances::receive)

    private fun SharedFilesPhone.Screen.takesAll(): List<SharedFiles> = generateSequence { takes() }.take(10).toList()

    private fun opened(name: String, restored: Boolean = false) = phone.Screen(name).also { assertTrue(it.opens(restored)) }

    private fun onDisk(): List<SharedFiles>? = if (file.exists()) WaitingFilesFormat.decode(file.readBytes()) else null

    @Test
    fun sharesWaitInTheOrderTheyArrivedAndEachIsTakenOnce() {
        val screen = opened("screen")
        phone.receive(share("one", "doc:two"), share("three"), share("one"))

        assertEquals(3, phone.waiting.count.value)
        assertEquals(share("one", "doc:two"), screen.takes())
        assertEquals(2, phone.waiting.count.value)
        phone.receive(share("four"))

        assertEquals(listOf(share("three"), share("one"), share("four")), screen.takesAll())
        assertEquals(0, phone.waiting.count.value)
    }

    @Test
    fun aShareThatStartsTheAppWaitsForTheScreenItOpens() {
        phone.receive(share("one"))

        val screen = opened("screen")

        assertEquals(1, phone.waiting.count.value)
        assertEquals(share("one"), screen.takes())
    }

    @Test
    fun whatArrivesWhileTheScreenIsClosingIsKeptForTheNextOne() {
        for (endsFirst in listOf(true, false)) {
            val closing = opened("closing")
            phone.receive(share("old"))
            closing.isClosing = true
            phone.receive(share("new"))

            assertNull(closing.takes())
            if (endsFirst) closing.ends()
            val next = opened("next")
            assertNull(closing.takes())
            if (!endsFirst) closing.ends()

            assertEquals("ends first: $endsFirst", listOf(share("new")), next.takesAll())
            next.isClosing = true
            next.ends()
        }
    }

    @Test
    fun aClosingScreenTakesItsSharesWithItWhoeverComesNext() {
        val closing = opened("closing")
        phone.receive(share("old"))
        closing.isClosing = true

        val next = opened("next", restored = true)
        phone.settle()

        assertNull(next.takes())
        assertEquals(0, phone.waiting.count.value)
    }

    @Test
    fun closingEmptiesTheListAndTheDisk() {
        val screen = opened("screen")
        phone.receive(share("one"), share("two"))
        phone.settle()
        assertEquals(listOf(share("one"), share("two")), onDisk())

        screen.isClosing = true
        screen.ends()
        phone.settle()

        assertEquals(0, phone.waiting.count.value)
        assertFalse(file.exists())
        assertTrue(phone.readable.isEmpty())
    }

    @Test
    fun aScreenTheSystemBringsBackFindsItsSharesBeforeTheNewOnes() {
        opened("screen")
        phone.receive(share("one"), share("two"))
        phone.settle()

        phone.kill()
        phone.receive(share("three"))
        assertEquals(0, phone.waiting.count.value)
        val back = opened("back", restored = true)
        phone.receive(share("four"))

        assertNull(back.takes())
        assertEquals(0, phone.waiting.count.value)
        phone.settle()

        assertEquals(4, phone.waiting.count.value)
        assertEquals(listOf(share("one"), share("two"), share("three"), share("four")), back.takesAll())
        phone.settle()
        assertFalse(file.exists())
    }

    @Test
    fun aFreshStartDropsWhatTheFormerProcessLeftAndKeepsTheNew() {
        for (readFirst in listOf(true, false)) {
            opened("screen")
            phone.receive(share("old", "doc:shared"))
            phone.settle()

            phone.kill()
            phone.receive(share("new", "doc:shared"))
            if (readFirst) phone.settle()
            val fresh = opened("fresh")

            assertEquals(1, phone.waiting.count.value)
            phone.settle()
            assertEquals(1, phone.waiting.count.value)
            assertEquals(listOf(share("new", "doc:shared")), onDisk())
            assertEquals(setOf("doc:new", "doc:shared"), phone.readable)
            assertEquals("read first: $readFirst", listOf(share("new", "doc:shared")), fresh.takesAll())
            fresh.isClosing = true
            fresh.ends()
            phone.waiting.done(share("new", "doc:shared"))
            phone.settle()
        }
    }

    @Test
    fun aFreshStartWithNothingNewRemovesTheFile() {
        opened("screen")
        phone.receive(share("old"))
        phone.settle()

        phone.kill()
        opened("fresh")
        phone.settle()

        assertFalse(file.exists())
        assertTrue(phone.readable.isEmpty())
    }

    @Test
    fun aDamagedFileIsLeftOutAndRemoved() {
        opened("screen")
        phone.receive(share("old"))
        phone.settle()
        file.writeBytes(file.readBytes().also { it[9] = 7 })

        phone.kill()
        val back = opened("back", restored = true)
        phone.settle()

        assertNull(back.takes())
        assertFalse(file.exists())
        phone.receive(share("new"))
        assertEquals(share("new"), back.takes())
    }

    @Test
    fun aFileThatCannotBeReadDoesNotHoldUpTheNewOnes() {
        File(file, "in the way").mkdirs()

        val back = opened("back", restored = true)
        phone.receive(share("new"))
        phone.settle()

        assertEquals(share("new"), back.takes())
    }

    @Test
    fun whenNothingEverWaitedNothingIsWritten() {
        val screen = opened("screen")
        phone.receive(share("one"))
        screen.takes()
        phone.settle()

        assertFalse(file.parentFile!!.exists())
    }

    @Test
    fun aFailedWriteIsTriedAgainByTheNextScreen() {
        val screen = opened("screen")
        temp.root.resolve("files").writeText("not a folder")
        phone.receive(share("one"))
        phone.settle()

        temp.root.resolve("files").delete()
        screen.ends()
        opened("back", restored = true)
        phone.settle()

        assertEquals(listOf(share("one")), onDisk())
    }

    @Test
    fun anUnchangedListIsNotWrittenAgain() {
        opened("screen")
        phone.receive(share("one"))
        phone.settle()
        assertTrue(file.setLastModified(LONG_AGO))

        phone.kill()
        opened("back", restored = true)
        phone.settle()

        assertEquals(LONG_AGO, file.lastModified())
    }

    @Test
    fun aFileStaysReadableAsLongAsAnyoneNeedsIt() {
        val screen = opened("screen")
        phone.receive(share("one", "doc:both"), share("two", "doc:both"), share("one"))

        val one = checkNotNull(screen.takes())
        phone.waiting.done(one)
        assertEquals(setOf("doc:one", "doc:both", "doc:two"), phone.readable)

        val two = checkNotNull(screen.takes())
        phone.waiting.done(two)
        assertEquals(setOf("doc:one"), phone.readable)
    }

    @Test
    fun aFileBeingReadStaysReadableWhenAnOlderShareOfItIsDropped() {
        opened("screen")
        phone.receive(share("same"))
        phone.settle()

        phone.kill()
        phone.receive(share("same"))
        val reading = opened("fresh").takes()
        phone.settle()
        assertEquals(setOf("doc:same"), phone.readable)

        phone.waiting.done(checkNotNull(reading))
        assertTrue(phone.readable.isEmpty())
    }

    @Test(timeout = 20_000)
    fun theListCannotChangeWhileItsCountIsBeingTold() {
        opened("screen")
        phone.receive(share("old"))
        phone.settle()
        phone.kill()
        val dropped = CountDownLatch(1)
        var changed = true
        val listener = CoroutineScope(Dispatchers.Unconfined).launch {
            phone.waiting.count.first { it > 0 }
            thread {
                phone.Screen("fresh").opens()
                dropped.countDown()
            }
            changed = dropped.await(200, TimeUnit.MILLISECONDS)
        }

        phone.settle()
        dropped.await()

        assertTrue(listener.isCompleted)
        assertFalse(changed)
        assertEquals(0, phone.waiting.count.value)
    }

    @Test(timeout = 20_000)
    fun nothingIsLostWhileTheDiskWorksOnAnotherThread() {
        val access = object : SharedFileAccess {
            val readable: MutableSet<String> = ConcurrentHashMap.newKeySet()

            override fun keep(address: String) {
                readable += address
            }

            override fun giveBack(address: String) {
                readable -= address
            }
        }
        repeat(20) {
            val former = List(3) { share("former $it") }
            WorkFiles.write(file, WaitingFilesFormat.encode(former))
            val job = Job()
            val waiting = WaitingFiles(CoroutineScope(Dispatchers.IO + job), file, access)
            val new = List(200) { share("$it") }
            val taken = mutableListOf<SharedFiles>()

            fun takeOne() {
                val files = waiting.take() ?: return
                taken += files
                waiting.done(files)
            }

            waiting.begin(fresh = false)
            for ((number, files) in new.withIndex()) {
                waiting.add(files, forOpen = true)
                if (number % 3 == 0) takeOne()
            }
            while (taken.size < former.size + new.size) takeOne()
            while (file.exists()) Thread.sleep(1)
            job.cancel()

            assertEquals(former + new, taken)
            assertEquals(0, waiting.count.value)
            assertTrue(access.readable.isEmpty())
        }
    }

    @Test
    fun everySequenceOfScreensSharesAndKillsFollowsTheRules() {
        for (keepsEarlier in listOf(true, false)) {
            for (seed in 1..SEEDS) {
                val folder = temp.newFolder()
                SharedFilesWalk(SharedFilesPhone(File(folder, "waiting_files.bin"), keepsEarlier), Random(seed), "seed $seed, $keepsEarlier").walk(STEPS)
            }
        }
    }

    private companion object {
        const val SEEDS = 400
        const val STEPS = 60
        const val LONG_AGO = 1_000_000_000_000L
    }
}
