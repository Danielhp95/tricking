package dev.dani.tricking

/** How tricks hang together. A link runs from a trick to each one that needs it. */
class Links(tricks: List<Trick>) {
    private val up = tricks.associate { t -> t.id to t.needs.mapNotNull { it.id }.distinct() }
    private val down = up.flatMap { (id, needs) -> needs.map { it to id } }.groupBy({ it.first }, { it.second })

    fun needs(id: String, other: String) = other in up[id].orEmpty()

    /** Every trick [id] builds on, with how many links back it is. */
    fun before(id: String) = reach(id, up)

    /** Every trick that builds on [id], with how many links on it is. */
    fun after(id: String) = reach(id, down)

    /** How many links away every trick is from [ids], in whichever direction they run. */
    fun steps(ids: Collection<String>): Map<String, Int> {
        val steps = ids.associateWithTo(LinkedHashMap()) { 0 }
        val todo = ArrayDeque(ids)
        while (todo.isNotEmpty()) {
            val here = todo.removeFirst()
            for (next in up[here].orEmpty() + down[here].orEmpty()) if (steps.putIfAbsent(next, steps.getValue(here) + 1) == null) todo += next
        }
        return steps
    }

    private fun reach(id: String, links: Map<String, List<String>>): Map<String, Int> {
        val steps = linkedMapOf(id to 0)
        val todo = ArrayDeque(listOf(id))
        while (todo.isNotEmpty()) {
            val here = todo.removeFirst()
            for (next in links[here].orEmpty()) if (steps.putIfAbsent(next, steps.getValue(here) + 1) == null) todo += next
        }
        return steps - id
    }

    /** The shortest way from one trick to another along links in either direction, both ends included. Of several, the one that turns least. */
    fun way(from: String, to: String): List<String>? {
        class Step(val id: String, val down: Boolean?, val turns: Int, val before: Step?)
        val seen = mutableSetOf(from)
        var front = listOf(Step(from, null, 0, null))
        while (front.isNotEmpty()) {
            front.filter { it.id == to }.minByOrNull { it.turns }?.let { last ->
                return generateSequence(last) { it.before }.map { it.id }.toList().asReversed()
            }
            val next = LinkedHashMap<Pair<String, Boolean>, Step>()
            for (step in front) for (isDown in listOf(true, false)) for (id in (if (isDown) down else up)[step.id].orEmpty()) {
                if (id in seen) continue
                val turns = step.turns + if (step.down == null || step.down == isDown) 0 else 1
                if (turns < (next[id to isDown]?.turns ?: Int.MAX_VALUE)) next[id to isDown] = Step(id, isDown, turns, step)
            }
            seen += next.keys.map { it.first }
            front = next.values.toList()
        }
        return null
    }
}
