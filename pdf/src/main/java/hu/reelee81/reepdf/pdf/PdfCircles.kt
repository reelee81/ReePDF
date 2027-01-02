package hu.reelee81.reepdf.pdf

internal object PdfCircles {
    fun of(drawn: Map<Any, Set<Any>>): List<Set<Any>> {
        val drawers = HashMap<Any, MutableList<Any>>()
        for ((part, inside) in drawn) for (next in inside) drawers.getOrPut(next, ::ArrayList) += part
        val circles = ArrayList<Set<Any>>()
        val placed = HashSet<Any>()
        for (part in inTheOrderTheyEnd(drawn).asReversed()) if (placed.add(part)) {
            val circle = hashSetOf(part)
            val leading = ArrayDeque(circle)
            while (leading.isNotEmpty()) for (drawer in drawers[leading.removeLast()].orEmpty()) if (placed.add(drawer)) {
                circle += drawer
                leading += drawer
            }
            if (circle.size > 1 || part in drawn.getValue(part)) circles += circle
        }
        return circles
    }

    private fun inTheOrderTheyEnd(drawn: Map<Any, Set<Any>>): List<Any> {
        val ended = ArrayList<Any>()
        val entered = HashSet<Any>()
        val open = ArrayDeque<Pair<Any, Iterator<Any>>>()
        fun enter(part: Any) {
            if (entered.add(part)) open += part to drawn.getValue(part).iterator()
        }
        for (first in drawn.keys) {
            enter(first)
            while (open.isNotEmpty()) {
                val (part, left) = open.last()
                if (left.hasNext()) {
                    enter(left.next())
                } else {
                    open.removeLast()
                    ended += part
                }
            }
        }
        return ended
    }
}
