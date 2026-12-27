package hu.reelee81.reepdf.core

import kotlin.math.min

object PageBatch {
    const val PAGES = 100
    private const val SPARE_SHARE = 8

    fun end(first: Int, last: Int, batchSize: Int, budget: Long, cost: (page: Int, limit: Long) -> Long): Int {
        require(first <= last) { "Empty batch $first..$last" }
        val limit = min(last.toLong(), first.toLong() + batchSize.coerceAtLeast(1) - 1).toInt()
        var sum = cost(first, Long.MAX_VALUE).coerceAtLeast(0)
        var spare = budget / SPARE_SHARE
        var page = first
        while (page < limit) {
            if (sum < budget) {
                sum += cost(page + 1, Long.MAX_VALUE).coerceAtLeast(0)
            } else {
                spare -= cost(page + 1, spare).coerceAtLeast(0)
                if (spare < 0) break
            }
            page++
        }
        return page
    }
}
