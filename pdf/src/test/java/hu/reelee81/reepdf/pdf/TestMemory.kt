package hu.reelee81.reepdf.pdf

import java.lang.reflect.Method

internal object TestMemory {
    private val threads: Any? = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
    private val allocated: Method = Class.forName("com.sun.management.ThreadMXBean").getMethod("getCurrentThreadAllocatedBytes")

    init {
        repeat(1_000) { now() }
    }

    fun allocatedBy(block: () -> Unit): Long {
        val before = now()
        block()
        return now() - before
    }

    private fun now(): Long = allocated.invoke(threads) as Long
}
