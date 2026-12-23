package hu.reelee81.reepdf.core

import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoredSettingsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val disk = FakeDisk()
    private val job = Job()

    private fun settingsTest(block: suspend TestScope.() -> Unit) = runTest {
        try {
            block()
        } finally {
            job.cancel()
        }
    }

    private fun TestScope.stored(former: FormerSettings? = null) = StoredSettings(CoroutineScope(coroutineContext + job), disk, former)

    private fun rows(value: String) = mapOf("rows" to SettingsValue.Text(value))

    private fun StoredSettings.write(values: Map<String, SettingsValue>) = locked { it.write(values) }

    private fun StoredSettings.rows(): String? = locked { it.text("rows") }

    private suspend fun StoredSettings.settle() = inBackground { }

    private suspend fun failure(block: suspend () -> Unit): Throwable? = runCatching { block() }.exceptionOrNull()

    @Test
    fun aWriteIsSeenAtOnceAndReachesTheDiskInTheBackground() = settingsTest {
        val settings = stored()

        settings.write(rows("2"))

        assertEquals("2", settings.rows())
        assertNull(disk.content)
        settings.settle()
        assertEquals(rows("2"), disk.content)
    }

    @Test
    fun writesInARowReachTheDiskOnce() = settingsTest {
        val settings = stored()

        settings.write(rows("2"))
        settings.write(rows("3"))
        settings.write(mapOf("fit" to SettingsValue.Flag(true)))
        settings.settle()

        assertEquals(listOf(rows("3") + ("fit" to SettingsValue.Flag(true))), disk.written)
    }

    @Test
    fun aWriteDuringASaveIsSavedAfterIt() = settingsTest {
        val settings = stored()
        disk.duringWrite = {
            disk.duringWrite = {}
            settings.write(rows("3"))
        }

        settings.write(rows("2"))
        settings.settle()
        settings.settle()

        assertEquals(listOf(rows("2"), rows("3")), disk.written)
    }

    @Test
    fun theFileIsReadOnceAndItsValuesKeepTheirKinds() = settingsTest {
        disk.content = mapOf("rows" to SettingsValue.Text("4"), "position" to SettingsValue.Number(0), "fit" to SettingsValue.Flag(false))
        val settings = stored()

        settings.locked { store ->
            assertEquals("4", store.text("rows"))
            assertEquals(0, store.number("position"))
            assertEquals(false, store.flag("fit"))
            assertNull(store.text("position"))
            assertNull(store.number("rows"))
            assertNull(store.flag("missing"))
        }
        settings.settle()

        assertEquals(1, disk.reads)
        assertTrue(disk.written.isEmpty())
    }

    @Test
    fun writingWhatIsAlreadyThereLeavesTheDiskAlone() = settingsTest {
        disk.content = rows("4")
        val settings = stored()

        settings.write(rows("4"))
        settings.commit { rows("4") }
        settings.commit { mapOf("missing" to null) }
        settings.settle()

        assertTrue(disk.written.isEmpty())
    }

    @Test
    fun aCommitIsOnTheDiskBeforeAnyoneSeesIt() = settingsTest {
        disk.content = rows("4") + ("fit" to SettingsValue.Flag(true))
        val settings = stored()
        var seen: String? = null
        disk.duringWrite = { seen = settings.rows() }

        settings.commit { mapOf("rows" to SettingsValue.Text("5"), "fit" to null) }

        assertEquals("4", seen)
        assertEquals("5", settings.rows())
        assertNull(settings.locked { it.flag("fit") })
        assertEquals(rows("5"), disk.content)
        assertEquals(1, disk.written.size)
    }

    @Test
    fun aFailedCommitChangesNothingAndIsReported() = settingsTest {
        disk.content = rows("4")
        val settings = stored()
        disk.fails = true

        val error = failure { settings.commit { rows("5") } }

        assertEquals("disk full", error?.message)
        assertEquals("4", settings.rows())
        disk.fails = false
        settings.settle()
        assertEquals(rows("4"), disk.content)
    }

    @Test
    fun aCommitThatRefusesItsValuesChangesNothingAndTheNextOneWorks() = settingsTest {
        disk.content = rows("4")
        val settings = stored()

        val error = failure { settings.commit { throw IllegalArgumentException("wrong value") } }

        assertEquals("wrong value", error?.message)
        assertTrue(disk.written.isEmpty())
        settings.commit { rows("5") }
        assertEquals(rows("5"), disk.content)
    }

    @Test
    fun aFailedSaveIsTriedAgainByTheNextWriteEvenWithoutAChange() = settingsTest {
        val settings = stored()
        disk.fails = true
        settings.write(rows("2"))
        settings.settle()

        assertEquals("2", settings.rows())
        assertNull(disk.content)

        disk.fails = false
        settings.write(rows("2"))
        settings.settle()

        assertEquals(rows("2"), disk.content)
    }

    @Test
    fun aCommitCarriesWhatAFailedSaveLeftBehind() = settingsTest {
        val settings = stored()
        disk.fails = true
        settings.write(rows("2"))
        settings.settle()
        disk.fails = false

        settings.commit { emptyMap() }

        assertEquals(rows("2"), disk.content)
    }

    @Test
    fun aWriteBeforeAWaitingCommitGoesWithItAndIsNotSavedAgain() = settingsTest {
        val settings = stored()
        val gate = async(start = CoroutineStart.UNDISPATCHED) { settings.inBackground { settings.write(rows("3")) } }
        val commit = async(start = CoroutineStart.UNDISPATCHED) { settings.commit { mapOf("fit" to SettingsValue.Flag(true)) } }

        gate.await()
        commit.await()
        settings.settle()

        assertEquals(listOf(rows("3") + ("fit" to SettingsValue.Flag(true))), disk.written)
    }

    @Test
    fun aWriteDuringACommitSurvivesItAndReachesTheDisk() = settingsTest {
        val settings = stored()
        disk.duringWrite = {
            disk.duringWrite = {}
            settings.write(rows("3"))
        }

        settings.commit { mapOf("fit" to SettingsValue.Flag(true)) }

        assertEquals("3", settings.rows())
        assertEquals(true, settings.locked { it.flag("fit") })
        settings.settle()
        assertEquals(rows("3") + ("fit" to SettingsValue.Flag(true)), disk.content)
    }

    @Test
    fun aCommitWorksFromOneMomentOfTheSettings() = settingsTest {
        disk.content = rows("4")
        val settings = stored()

        settings.commit { reader ->
            settings.write(rows("9"))
            mapOf("copy" to SettingsValue.Text(reader.text("rows").orEmpty()))
        }
        settings.settle()

        assertEquals("4", settings.locked { it.text("copy") })
        assertEquals("9", settings.rows())
        assertEquals(rows("9") + ("copy" to SettingsValue.Text("4")), disk.content)
    }

    @Test
    fun backgroundWorkRunsAfterTheEarlierWritesAndItsFailureIsItsOwn() = settingsTest {
        val settings = stored()
        settings.write(rows("2"))

        assertEquals(rows("2"), settings.inBackground { disk.content })
        assertEquals("broken", failure { settings.inBackground { error("broken") } }?.message)
        assertEquals("2", settings.inBackground { settings.rows() })
    }

    @Test
    fun withoutAnyFileTheSettingsAreEmptyAndNothingIsWritten() = settingsTest {
        val former = FakeFormer(null)
        val settings = stored(former)

        assertNull(settings.rows())
        settings.settle()

        assertTrue(disk.written.isEmpty())
        assertEquals(0, former.deletions)
    }

    @Test
    fun theFormerSettingsAreDeletedOnlyAfterTheNewFileReadBackTheSame() = settingsTest {
        val events = mutableListOf<String>()
        disk.events = events
        val former = FakeFormer(rows("7"), events)
        val settings = stored(former)

        assertEquals("7", settings.rows())
        assertEquals(listOf("read", "former read"), events)
        settings.settle()
        settings.settle()

        assertEquals(listOf("read", "former read", "write", "read", "former delete"), events)
        assertEquals(rows("7"), disk.content)
        settings.write(rows("8"))
        settings.settle()
        assertEquals(listOf("write"), events.drop(5))
    }

    @Test
    fun aTakeOverThatCannotBeWrittenKeepsTheFormerSettingsAndIsTriedAgain() = settingsTest {
        val former = FakeFormer(rows("7"))
        val settings = stored(former)
        disk.fails = true
        assertEquals("7", settings.rows())
        settings.settle()
        settings.settle()

        assertEquals(0, former.deletions)
        assertNull(disk.content)

        disk.fails = false
        settings.write(rows("8"))
        settings.settle()
        settings.settle()

        assertEquals(1, former.deletions)
        assertEquals(rows("8"), disk.content)
    }

    @Test
    fun aNewFileThatDoesNotReadBackTheSameKeepsTheFormerSettings() = settingsTest {
        val former = FakeFormer(rows("7"))
        val settings = stored(former)
        disk.readsBack = { null }
        assertEquals("7", settings.rows())
        settings.settle()
        settings.settle()

        assertEquals(1, disk.written.size)
        assertEquals(0, former.deletions)
    }

    @Test
    fun aGoodNewFileWinsAndFinishesTheDeletionOfTheFormerSettings() = settingsTest {
        disk.content = rows("8")
        val former = FakeFormer(rows("7"))
        val settings = stored(former)

        assertEquals("8", settings.rows())
        settings.settle()

        assertEquals(1, former.deletions)
        assertEquals(0, former.reads)
        assertTrue(disk.written.isEmpty())
    }

    @Test
    fun aCommitAsTheFirstStepTakesTheFormerSettingsOverToo() = settingsTest {
        val former = FakeFormer(rows("7"))
        val settings = stored(former)

        settings.commit { mapOf("fit" to SettingsValue.Flag(true)) }
        settings.settle()
        settings.settle()

        assertEquals(rows("7") + ("fit" to SettingsValue.Flag(true)), disk.content)
        assertEquals(1, former.deletions)
    }

    @Test
    fun aStopAtAnyMomentOfTheTakeOverLosesNothing() {
        val steps = 4
        for (stop in 0..steps) {
            val disk = FakeDisk()
            val former = FakeFormer(rows("7"))
            var step = 0
            fun survives() {
                if (step++ == stop) throw Stopped()
            }
            disk.beforeWrite = ::survives
            disk.duringWrite = {}
            disk.afterWrite = ::survives
            former.beforeDelete = ::survives
            former.afterDelete = ::survives
            firstStart(disk, former)

            disk.beforeWrite = {}
            disk.afterWrite = {}
            former.beforeDelete = {}
            former.afterDelete = {}
            val again = firstStart(disk, former)

            assertEquals("stopped at $stop", "7", again)
            assertEquals("stopped at $stop", rows("7"), disk.content)
            assertNull("stopped at $stop", former.content)
        }
    }

    private fun firstStart(disk: FakeDisk, former: FakeFormer): String? {
        var shown: String? = null
        val process = Job()
        runTest {
            val settings = StoredSettings(CoroutineScope(coroutineContext + process), disk, former)
            shown = settings.rows()
            repeat(3) { settings.settle() }
            process.cancel()
        }
        return shown
    }

    @Test
    fun randomStepsKeepTheMemoryAndTheDiskInTheExpectedState() {
        for (seed in 1..400) randomSteps(Random(seed), "seed $seed")
    }

    private fun randomSteps(random: Random, name: String) = runTest {
        val disk = FakeDisk()
        var process = Job()
        var settings = StoredSettings(CoroutineScope(coroutineContext + process), disk)
        var memory = emptyMap<String, SettingsValue>()
        var onDisk = emptyMap<String, SettingsValue>()
        var asked = false
        fun someValues() = List(random.nextInt(1, 4)) { KEYS.random(random) to SettingsValue.Number(random.nextInt(3)) }.toMap()
        fun settled() {
            if (asked && !disk.fails) onDisk = memory
            asked = false
        }
        repeat(40) { step ->
            val message = "$name step $step"
            when (random.nextInt(6)) {
                0, 1 -> {
                    val chosen = someValues()
                    settings.write(chosen)
                    memory = memory + chosen
                    if (memory != onDisk) asked = true
                }
                2 -> {
                    val chosen = someValues()
                    val removed = KEYS.random(random)
                    val error = failure { settings.commit { chosen + (removed to null) } }
                    settled()
                    val next = memory + chosen - removed
                    if (!disk.fails) assertNull(message, error)
                    if (error == null) {
                        memory = next
                        onDisk = next
                        assertEquals(message, next, disk.content.orEmpty())
                    }
                }
                3 -> {
                    settings.settle()
                    settled()
                    assertEquals(message, onDisk, disk.content.orEmpty())
                }
                4 -> disk.fails = !disk.fails
                else -> {
                    process.cancel()
                    process = Job()
                    settings = StoredSettings(CoroutineScope(coroutineContext + process), disk)
                    memory = onDisk
                    asked = false
                }
            }
            for (key in KEYS) assertEquals("$message $key", (memory[key] as? SettingsValue.Number)?.number, settings.locked { it.number(key) })
        }
        process.cancel()
    }

    @Test
    fun manyThreadsAtOnceLoseNothing() {
        val file = File(temp.root, "files/settings.reepdf")
        val process = Job()
        val settings = StoredSettings(CoroutineScope(process + Dispatchers.IO), SettingsFile(file))
        val expected = HashMap<String, SettingsValue>()
        for (writer in 0 until 4) for (key in 0 until 5) expected["write$writer.$key"] = SettingsValue.Number(195 + key)
        for (committer in 0 until 4) for (key in 0 until 5) expected["commit$committer.$key"] = SettingsValue.Number(15 + key)
        runBlocking(Dispatchers.Default) {
            val writers = List(4) { writer ->
                async { for (value in 0 until 200) settings.write(mapOf("write$writer.${value % 5}" to SettingsValue.Number(value))) }
            }
            val committers = List(4) { committer ->
                async { for (value in 0 until 20) settings.commit { mapOf("commit$committer.${value % 5}" to SettingsValue.Number(value)) } }
            }
            (writers + committers).awaitAll()
            settings.settle()
            settings.settle()
        }
        process.cancel()

        assertEquals(expected, SettingsFile(file).read())
        for ((key, value) in expected) assertEquals(value, settings.locked { store -> store.number(key)?.let(SettingsValue::Number) })
        assertFalse(File(temp.root, "files/settings.reepdf.tmp").exists())
    }

    private class Stopped : RuntimeException()

    private class FakeDisk : SettingsDisk {
        var content: Map<String, SettingsValue>? = null
        var fails = false
        var reads = 0
        var readsBack: (Map<String, SettingsValue>?) -> Map<String, SettingsValue>? = { it }
        var beforeWrite: () -> Unit = {}
        var duringWrite: () -> Unit = {}
        var afterWrite: () -> Unit = {}
        var events = mutableListOf<String>()
        val written = mutableListOf<Map<String, SettingsValue>>()

        override fun read(): Map<String, SettingsValue>? {
            reads++
            events += "read"
            return readsBack(content)
        }

        override fun write(values: Map<String, SettingsValue>) {
            beforeWrite()
            duringWrite()
            if (fails) throw IOException("disk full")
            events += "write"
            content = values
            written += values
            afterWrite()
        }
    }

    private class FakeFormer(var content: Map<String, SettingsValue>?, private val events: MutableList<String> = mutableListOf()) : FormerSettings {
        var reads = 0
        var deletions = 0
        var beforeDelete: () -> Unit = {}
        var afterDelete: () -> Unit = {}

        override fun read(): Map<String, SettingsValue>? {
            reads++
            events += "former read"
            return content
        }

        override fun delete() {
            if (content == null) return
            beforeDelete()
            events += "former delete"
            deletions++
            content = null
            afterDelete()
        }
    }

    private companion object {
        val KEYS = listOf("a", "b", "c", "d")
    }
}
