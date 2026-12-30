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
    nicknames: Map<String, String> = emptyMap(),
    private val weight: (T) -> Int = { 0 },
    namesOf: (T) -> List<String>,
) {
    /** One name of a thing, as places in the vocabulary. */
    private class Name(val thing: Int, val words: IntArray, val cost: Float)

    /** A word of some name, and its one-word nicknames: "double" -> dub, dbl. */
    private class Word(val text: String, val nicknames: Array<String>) {
        val digits = text[0].isDigit()
        val chars = text.toCharArray()

        /** A bit for each letter in it and its nicknames. All bits in a word of one or two: there a letter too many ("corks") is fine though no typo is [allowed]. */
        val letters = if (text.length < 3) -1 else (text + nicknames.joinToString("")).fold(0) { bits, c -> bits or (1 shl c.code) } // shl takes it modulo 32
    }

    /** What is searched. [lengths] is how many words each thing's own name has. */
    private class Index(val vocabulary: List<Word>, val names: List<Name>, val lengths: IntArray)

    /** Nicknames and what they stand for, as words, by the nickname's first word; the longest first. */
    private val longForms by lazy {
        nicknames.map { (short, long) -> short.split(' ') to long.split(' ') }.sortedByDescending { it.first.size }.groupBy { it.first[0] }
    }

    /** Made when something is first typed. */
    private val index by lazy {
        val places = LinkedHashMap<String, Int>()
        val lengths = IntArray(things.size)
        val names = mutableListOf<Name>()
        for ((i, thing) in things.withIndex()) for ((n, name) in namesOf(thing).withIndex()) {
            val plain = words(name)
            if (n == 0) lengths[i] = plain.size
            for (version in setOf(plain, spellOut(plain)))
                names += Name(i, IntArray(version.size) { places.getOrPut(version[it]) { places.size } }, if (n == 0) 0f else OTHER_NAME)
        }
        val shortFor = nicknames.entries.filter { ' ' !in it.key && ' ' !in it.value }.groupBy({ it.value }, { it.key })
        Index(places.keys.map { Word(it, shortFor[it].orEmpty().toTypedArray()) }, names, lengths)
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
                    .thenBy { index.lengths[it] }
                    .thenByDescending { weight(things[it]) }
                    .thenBy { it },
            )
            .map(things::get)
    }

    private fun spellOut(words: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < words.size) {
            val found = longForms[words[i]]?.firstOrNull { (short) -> short.indices.all { short[it] == words.getOrNull(i + it) } }
            if (found == null) out += words[i++]
            else {
                out += found.second
                i += found.first.size
            }
        }
        return out
    }

    /** What was typed: its letters in one run, where its words start, which word each letter is in, and how much it counts. */
    private class Typed(words: List<String>) {
        val letters = words.joinToString("")
        val size = letters.length
        val starts = words.runningFold(0) { at, w -> at + w.length }.toIntArray()
        val wordOf = words.flatMapIndexed { i, w -> w.map { i } }.toIntArray()
        val digit = BooleanArray(size) { letters[it].isDigit() }
        val bits = IntArray(size) { 1 shl letters[it].code } // as in Word.letters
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
        val vocabulary = index.vocabulary
        val longest = vocabulary.maxOfOrNull { it.text.length } ?: 0
        val edits = Array(longest + 3) { i -> IntArray(longest + 1) { j -> i + j } } // right as it is where i or j is 0
        val pieces = Array(vocabulary.size) { pieces(typed, vocabulary[it], edits) }
        // the most each word can bring: what its best piece is worth, and what those letters would cost unexplained
        val most = FloatArray(pieces.size) { w -> pieces[w].fold(0f) { best, p -> max(best, p.worth + UNEXPLAINED * typed.weight(p.start, p.end)) } }
        val now = FloatArray(typed.size + 1)
        val next = FloatArray(typed.size + 1)
        for (name in index.names) {
            if (name.words.sumOf { most[it].toDouble() } < (WORST + UNEXPLAINED - .01) * typed.total) continue // cannot reach WORST; .01 is for rounding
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

    /** Every piece of the query that [word] can explain. [edits] is room for [countEdits]. */
    private fun pieces(typed: Typed, word: Word, edits: Array<IntArray>): List<Piece> {
        val out = mutableListOf<Piece>()
        for (start in 0 until typed.size) {
            val reach = reach(typed, start, word)
            if (reach == 0) continue
            val rest = typed.letters.substring(start, start + reach)
            if (reach > 2) countEdits(rest.toCharArray(), word.chars, edits) // one or two letters must be right
            for (n in 1..reach) {
                val fit = fit(rest, n, word, edits[n])
                val weight = typed.weight(start, start + n)
                if (fit <= 0 || weight < 1 && fit < 1) continue // "kick" is no reason to pick a sidekick
                val joins = typed.wordOf[start + n - 1] - typed.wordOf[start]
                val seams = joins + if (typed.starts[typed.wordOf[start]] == start) 0 else 1
                out += Piece(start, start + n, weight * fit - SEAM * seams)
            }
        }
        return out
    }

    /** How many letters from [start] on [word] may explain: each that it has not got at all is a typo, and only so many are [allowed]. */
    private fun reach(typed: Typed, start: Int, word: Word): Int {
        val most = min(typed.size - start, word.text.length + 2)
        var reach = 0
        var strange = 0
        for (n in 1..most) {
            if (typed.digit[start + n - 1] != word.digits) break
            if (word.letters and typed.bits[start + n - 1] == 0) strange++
            if (strange > allowed(most)) break
            if (strange <= allowed(n)) reach = n
        }
        return reach
    }

    /** How well the first [n] letters of [typed] stand for [word], from 0 to 1. [edits]`[m]` is how many typos lead from them to the word's first m letters. */
    private fun fit(typed: String, n: Int, word: Word, edits: IntArray): Float {
        val length = word.text.length
        val begins = word.text.regionMatches(0, typed, 0, n)
        if (begins && n == length) return 1f
        if (word.digits) return if (begins) .9f else 0f // "cheat 9"
        if (word.nicknames.any { it.length == n && typed.startsWith(it) }) return .97f
        if (begins) return if (n == 1) .7f else .86f + .12f * n / length
        if (n == length + 1 && typed.startsWith(word.text)) return if (typed[n - 1] == 's') .95f else .85f // "corks"
        var best = 0f
        if (min(n, length) >= 3) {
            val whole = max(n, length)
            if (edits[length] <= allowed(whole)) best = .92f - .9f * edits[length] / whole
            if (n in 4..length + 1) { // the word is still being typed
                val start = minOf(edits[n - 1], edits[min(n, length)], edits[min(n + 1, length)])
                if (start <= allowed(n)) best = max(best, .8f - .9f * start / n)
            }
            if (typed[0] != word.text[0]) best -= .05f
            if (typed.take(n) in word.text) best = max(best, .6f + .25f * n / length) // "swipe" in sideswipe
        }
        if (n >= 2 && typed[0] == word.text[0] && typed.isScatteredIn(word.text, n)) best = max(best, .5f + .3f * n / length) // "bfly"
        return best
    }

    private fun allowed(length: Int) = min(length / 4, 3)

    private fun String.isScatteredIn(word: String, n: Int): Boolean {
        var i = 0
        for (c in word) if (i < n && this[i] == c) i++
        return i == n
    }

    /** Fills [d] with the typos between each start of [a] and each start of [b]: a letter dropped, added, changed, or two swapped. */
    private fun countEdits(a: CharArray, b: CharArray, d: Array<IntArray>) {
        for (i in 1..a.size) for (j in 1..b.size) {
            val same = a[i - 1] == b[j - 1]
            var least = min(min(d[i - 1][j], d[i][j - 1]) + 1, d[i - 1][j - 1] + if (same) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) least = min(least, d[i - 2][j - 2] + 1)
            d[i][j] = least
        }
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
            val plain =
                if (text.toCharArray().all { it.code < 128 }) text
                else Normalizer.normalize(text, Normalizer.Form.NFKD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
            val low = plain.lowercase(Locale.ROOT).replace("'", "").replace("’", "").toCharArray() // quicker to walk through than a string
            val out = mutableListOf<String>()
            var from = 0
            while (from < low.size) {
                val kind = kind(low[from])
                var to = from + 1
                while (to < low.size && kind(low[to]) == kind) to++
                if (kind > 0) out += low.concatToString(from, to)
                from = to
            }
            return out
        }

        /** 1 for a letter, 2 for a digit, 0 for anything between words. */
        private fun kind(c: Char) = if (c in 'a'..'z') 1 else if (c in '0'..'9') 2 else 0

        private val NUMBERS = Regex("([0-9])s\\b", RegexOption.IGNORE_CASE) // "540s"
    }
}
