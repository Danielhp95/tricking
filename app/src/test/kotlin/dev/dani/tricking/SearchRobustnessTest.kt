package dev.dani.tricking

import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every trick's name, mistyped every way we could think of: the trick must still be among the first three. */
class SearchRobustnessTest {
    private val search = shipped.trickSearch()

    /** One long word of the name changed by [how]; null if the name has no word of five letters or more. */
    private fun mistype(name: String, random: Random, how: (String) -> String): String? {
        val words = name.lowercase().replace("-", " ").split(" ").toMutableList()
        val long = words.indices.filter { words[it].length >= 5 && words[it].all(Char::isLetter) }.ifEmpty { return null }
        val i = long.random(random)
        words[i] = how(words[i])
        return words.joinToString(" ")
    }

    private fun String.at(random: Random) = random.nextInt(1, length)
    private val mistakes: Map<String, (String, Random) -> String?> = mapOf(
        "a letter dropped" to { n, r -> mistype(n, r) { w -> w.at(r).let { w.removeRange(it, it + 1) } } },
        "a letter doubled" to { n, r -> mistype(n, r) { w -> w.at(r).let { w.take(it) + w[it] + w.drop(it) } } },
        "two letters swapped" to { n, r -> mistype(n, r) { w -> r.nextInt(1, w.length - 1).let { w.take(it) + w[it + 1] + w[it] + w.drop(it + 2) } } },
        "a wrong letter" to { n, r -> mistype(n, r) { w -> w.at(r).let { w.replaceRange(it, it + 1, ('a' + r.nextInt(26)).toString()) } } },
        "no spaces" to { n, _ -> n.lowercase().filter(Char::isLetterOrDigit) },
        "words the other way round" to { n, _ -> n.lowercase().split(" ").takeIf { it.size > 1 }?.reversed()?.joinToString(" ") },
        "first word cut to its initial" to { n, _ ->
            n.lowercase().split(" ").takeIf { it.size > 1 && it[0].length > 1 }?.let { (listOf(it[0].take(1)) + it.drop(1)).joinToString(" ") }
        },
        "last word half typed" to { n, _ -> n.lowercase().split(" ").takeIf { it.size > 1 && it.last().length > 4 }?.let { it.dropLast(1).plus(it.last().take(4)).joinToString(" ") } },
        "every word cut to four letters" to { n, _ -> n.lowercase().split(" ").takeIf { w -> w.any { it.length > 4 } }?.joinToString(" ") { it.take(4) } },
    )

    @Test fun `mistyped names still find their trick`() {
        val asked = AtomicInteger()
        val found = AtomicInteger()
        val report = mistakes.entries.toList().parallelStream().map { (kind, mistake) ->
            val random = Random(7)
            val tries = shipped.tricks.flatMap { t -> List(3) { mistake(t.name, random) }.filterNotNull().distinct().map { it to t } }
            val missed = tries.filter { (query, t) -> t !in search.find(query).take(3) }
            asked.addAndGet(tries.size)
            found.addAndGet(tries.size - missed.size)
            val share = 100.0 * (tries.size - missed.size) / tries.size
            share to "%-32s %5.1f%% of %d   %s".format(kind, share, tries.size, missed.take(4).map { "${it.first} (${it.second.name})" })
        }.toList()
        println(report.joinToString("\n") { it.second })
        val share = 100.0 * found.get() / asked.get()
        println("overall %.1f%% of %d".format(share, asked.get()))
        assertTrue(report.joinToString("\n") { it.second }, share >= 97 && report.all { it.first >= 90 })
    }
}
