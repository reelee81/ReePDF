package hu.reelee81.reepdf.pdf

import org.junit.Assert.assertEquals

internal object TestThreads {
    fun <T> noneLeftBy(block: () -> T): T {
        val group = ThreadGroup("watched")
        var result = Result.failure<T>(IllegalStateException("not run"))
        Thread(group) { result = runCatching(block) }.run {
            isDaemon = true
            start()
            join()
        }
        val threads = arrayOfNulls<Thread>(100)
        group.enumerate(threads)
        assertEquals("threads left", emptyList<String>(), threads.filterNotNull().onEach { it.join(1_000) }.filter { it.isAlive }.map { it.name })
        return result.getOrThrow()
    }
}
