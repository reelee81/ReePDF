package hu.reelee81.reepdf.core

import kotlin.math.floor

object MainListColumns {
    const val MIN_COLUMNS = 2
    private const val PHONE_COLUMN_DP = 520f
    private const val COLUMN_SIDE_DP = 16f
    private const val LIST_SIDE_DP = 14f
    const val PITCH_DP = (PHONE_COLUMN_DP - 2 * COLUMN_SIDE_DP - 2 * LIST_SIDE_DP) / MIN_COLUMNS

    fun count(innerWidthDp: Float): Int = maxOf(MIN_COLUMNS, floor(innerWidthDp / PITCH_DP).toInt())

    fun widths(total: Int, columns: Int): List<Int> {
        val size = total / columns
        val remainder = total % columns
        var extra = 0
        return List(columns) {
            extra += remainder
            if (extra > 0 && columns - extra < remainder) {
                extra -= columns
                size + 1
            } else {
                size
            }
        }
    }
}
