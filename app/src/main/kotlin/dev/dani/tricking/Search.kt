package dev.dani.tricking

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds things by rough names: nicknames, typos, initials, words joined, split or swapped.
 *
 * Each word of a name can explain a piece of what was typed; [fit] says how well. A thing scores the share of the typed
 * letters its name explains, less a little for each word of the name that explains nothing. So "b twist" finds
 * Butterfly Twist, then Butterfly Twist Hyper.
 *
 * @param nicknames short forms people type, and what they stand for
 * @param namesOf everything a thing is called, its own name first
 * @param weight between equals, the heavier comes first
 */
class Search<T>(
    private val things: List<T>,
    private val nicknames: Map<String, String> = emptyMap(),
    private val weight: (T) -> Int = { 0 },
    namesOf: (T) -> List<String>,
) {
    /** One name of a thing, as places in [vocabulary]. */
    private class Name(val thing: Int, val words: IntArray, val cost: Float)

    private val vocabulary: List<String>
    private val names: List<Name>

    /** How many words a thing's own name has. */
    private val lengths = IntArray(things.size)

    /** One-word nicknames by the word they stand for: "double" -> dub, dbl. */
    private val shortFor: Map<String, Set<String>> = nicknames.entries
        .filter { ' ' !in it.key && ' ' !in it.value }
        .groupBy({ it.value }, { it.key }).mapValues { it.value.toSet() }
    private val longestNickname = nicknames.keys.maxOfOrNull { it.split(' ').size } ?: 0

    init {
        val places = LinkedHashMap<String, Int>()
        names = things.flatMapIndexed { i, thing ->
            namesOf(thing).flatMapIndexed { n, name ->
                if (n == 0) lengths[i] = words(name).size
                setOf(words(name), spellOut(words(name))).map { version ->
                    Name(i, version.map { places.getOrPut(it) { places.size } }.toIntArray(), if (n == 0) 0f else OTHER_NAME)
                }
            }
        }
        vocabulary = places.keys.toList()
    }

    /** The [wanted] things that fit [query], best first. With nothing typed: all of them, in their own order. */
    fun find(query: String, wanted: (T) -> Boolean = { true }): List<T> {
        if (query.none(Char::isLetterOrDigit)) return things.filter(wanted)
        val typed = words(query.take(LONGEST_QUERY).replace(NUMBERS, "$1"))
        if (typed.isEmpty()) return emptyList()
        val scores = FloatArray(things.size)
        score(Typed(typed), 0f, scores)
        val spelled = spellOut(typed)
        if (spelled != typed) score(Typed(spelled), SPELLED_OUT, scores)
        val cut = max(WORST, scores.max() - SPREAD)
        return things.indices.filter { scores[it] >= cut && wanted(things[it]) }
            .sortedWith(
                compareByDescending<Int> { (scores[it] * 1000).roundToInt() }
                    .thenBy { lengths[it] }
                    .thenByDescending { weight(things[it]) }
                    .thenBy { it },
            )
            .map(things::get)
    }

    private fun spellOut(words: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val n = (min(longestNickname, words.size - i) downTo 1).firstOrNull {
                words.subList(i, i + it).joinToString(" ") in nicknames
            }
            if (n == null) out += words[i++]
            else {
                out += nicknames.getValue(words.subList(i, i + n).joinToString(" ")).split(' ')
                i += n
            }
        }
        return out
    }

    /** What was typed: its letters in one run, where its words start, and how much each letter counts. */
    private class Typed(words: List<String>) {
        val letters = words.joinToString("")
        val size = letters.length
        val starts = words.runningFold(0) { at, w -> at + w.length }.toIntArray()
        val startsWord = BooleanArray(size + 1).also { s -> starts.forEach { s[it] = true } }
        private val sum = FloatArray(size + 1).also { s ->
            val onlyFiller = words.all { it in FILLER }
            var i = 0
            for (w in words) repeat(w.length) { s[i + 1] = s[i] + (if (w in FILLER && !onlyFiller) .01f else 1f); i++ }
        }
        val total = sum[size]
        fun weight(from: Int, to: Int) = sum[to] - sum[from]
    }

    /** The letters [start] until [end] of the query, explained by some word, and what that is worth. */
    private class Piece(val start: Int, val end: Int, val worth: Float)

    private fun score(typed: Typed, cost: Float, scores: FloatArray) {
        val pieces = Array(vocabulary.size) { pieces(typed, vocabulary[it]) }
        val now = FloatArray(typed.size + 1)
        val next = FloatArray(typed.size + 1)
        for (name in names) {
            var best = inOrder(typed, name, pieces, now, next)
            if (typed.starts.size > 2 && best < .97f) best = max(best, anyOrder(typed, name, pieces))
            val score = best - name.cost - cost
            if (score > scores[name.thing]) scores[name.thing] = score
        }
    }

    /** The best reading of the query left to right, its pieces falling to the name's words in order. */
    private fun inOrder(typed: Typed, name: Name, pieces: Array<List<Piece>>, now: FloatArray, next: FloatArray): Float {
        val unused = UNUSED_WORD * typed.total
        now[0] = 0f
        for (i in 1..typed.size) now[i] = now[i - 1] - UNEXPLAINED * typed.weight(i - 1, i)
        for (word in name.words) {
            next[0] = now[0] - 1.25f * unused // a name that starts with what was typed goes first
            for (i in 1..typed.size) next[i] = now[i] - unused
            for (p in pieces[word]) next[p.end] = max(next[p.end], now[p.start] + p.worth)
            for (i in 1..typed.size) next[i] = max(next[i], next[i - 1] - UNEXPLAINED * typed.weight(i - 1, i))
            next.copyInto(now)
        }
        return now[typed.size] / typed.total
    }

    /** The best reading with whole typed words falling to the name's words in any order. */
    private fun anyOrder(typed: Typed, name: Name, pieces: Array<List<Piece>>): Float {
        val count = min(name.words.size, 8)
        val none = Float.NEGATIVE_INFINITY
        var now = FloatArray(1 shl count) { none }
        now[0] = 0f
        for (w in 0 until typed.starts.size - 1) {
            val from = typed.starts[w]
            val to = typed.starts[w + 1]
            val next = FloatArray(now.size) { if (now[it] == none) none else now[it] - UNEXPLAINED * typed.weight(from, to) }
            for (j in 0 until count) {
                val worth = pieces[name.words[j]].firstOrNull { it.start == from && it.end == to }?.worth ?: continue
                for (used in now.indices) {
                    if (now[used] == none || used and (1 shl j) != 0) continue
                    val with = used or (1 shl j)
                    next[with] = max(next[with], now[used] + worth)
                }
            }
            now = next
        }
        val best = now.indices.maxOf { used -> now[used] / typed.total - UNUSED_WORD * (name.words.size - Integer.bitCount(used)) }
        return best - OUT_OF_ORDER
    }

    /** Every piece of the query that [word] can explain. */
    private fun pieces(typed: Typed, word: String): List<Piece> {
        val out = mutableListOf<Piece>()
        val digits = word[0].isDigit()
        for (start in 0 until typed.size) {
            if (typed.letters[start].isDigit() != digits) continue
            var end = start
            while (end < typed.size && end - start < word.length + 2 && typed.letters[end].isDigit() == digits) end++
            val rest = typed.letters.substring(start, end)
            val edits = if (digits) null else edits(rest, word)
            for (n in 1..rest.length) {
                val fit = if (digits) fitNumber(rest.take(n), word) else fit(rest.take(n), word, edits!![n])
                val weight = typed.weight(start, start + n)
                if (fit <= 0 || weight < 1 && fit < 1) continue // "kick" is no reason to pick a sidekick
                val joins = (start + 1 until start + n).count { typed.startsWord[it] }
                val seams = joins + if (typed.startsWord[start]) 0 else 1
                out += Piece(start, start + n, weight * fit - SEAM * seams)
            }
        }
        return out
    }

    private fun fitNumber(typed: String, word: String) = when {
        typed == word -> 1f
        word.startsWith(typed) -> .9f // "cheat 9"
        else -> 0f
    }

    /** How well [typed] stands for [word], from 0 to 1. [edits]`[n]` is how many typos lead from it to the word's first n letters. */
    private fun fit(typed: String, word: String, edits: IntArray): Float {
        val n = typed.length
        val length = word.length
        if (typed == word) return 1f
        if (typed in shortFor[word].orEmpty()) return .97f
        if (word.startsWith(typed)) return if (n == 1) .7f else .86f + .12f * n / length
        if (n == length + 1 && typed.startsWith(word)) return if (typed.last() == 's') .95f else .85f // "corks"
        var best = 0f
        if (min(n, length) >= 3) {
            val whole = max(n, length)
            if (edits[length] <= allowed(whole)) best = .92f - .9f * edits[length] / whole
            if (n in 4..length + 1) { // the word is still being typed
                val start = (n - 1..min(n + 1, length)).minOf { edits[it] }
                if (start <= allowed(n)) best = max(best, .8f - .9f * start / n)
            }
            if (typed[0] != word[0]) best -= .05f
            if (word.contains(typed)) best = max(best, .6f + .25f * n / length) // "swipe" in sideswipe
        }
        if (n >= 2 && typed[0] == word[0] && typed.isScatteredIn(word)) best = max(best, .5f + .3f * n / length) // "bfly"
        return best
    }

    private fun allowed(length: Int) = if (length < 4) 0 else (length / 4).coerceAtMost(3)

    private fun String.isScatteredIn(word: String): Boolean {
        var i = 0
        for (c in word) if (i < length && this[i] == c) i++
        return i == length
    }

    /** Typos between each start of [a] and each start of [b]: a letter dropped, added, changed, or two swapped. */
    private fun edits(a: String, b: String): Array<IntArray> {
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            val same = a[i - 1] == b[j - 1]
            var least = min(min(d[i - 1][j], d[i][j - 1]) + 1, d[i - 1][j - 1] + if (same) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) least = min(least, d[i - 2][j - 2] + 1)
            d[i][j] = least
        }
        return d
    }

    companion object {
        private const val LONGEST_QUERY = 60
        private const val WORST = .45f // below this a name does not fit at all
        private const val SPREAD = .25f // how far behind the best a name may be and still show
        private const val UNEXPLAINED = .6f // per typed letter that no word explains
        private const val UNUSED_WORD = .04f // per word of the name that explains nothing
        private const val SEAM = .25f // per word joined to the next or split, in letters
        private const val OUT_OF_ORDER = .03f
        private const val OTHER_NAME = .02f
        private const val SPELLED_OUT = .01f // for reading a nickname into the query

        /** Words people add that say little: "540 kick". */
        private val FILLER = setOf("kick", "kicks", "flip", "flips", "trick", "tricks", "the", "a", "an")

        /** "B-Twist 540Gyro" -> b, twist, 540, gyro. The same as words() in tools/names.py. */
        fun words(text: String): List<String> {
            val plain = Normalizer.normalize(text, Normalizer.Form.NFKD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            return WORD.findAll(plain.lowercase(Locale.ROOT).replace("'", "").replace("’", "")).map { it.value }.toList()
        }

        private val WORD = Regex("[a-z]+|[0-9]+")
        private val NUMBERS = Regex("([0-9])s\\b", RegexOption.IGNORE_CASE) // "540s"
    }
}
