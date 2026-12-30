package dev.dani.tricking

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Which frame of a trick's clip shows the same moment as which frame of the trick in 3D, as tools/moments.py found out. A clip often shows the
 * movement twice, as fast as it was and then slowly.
 *
 * @param clip the clip's id
 * @param frames how many the clip had then, and how many the movement
 * @param showings each leads from pair to pair of a frame of the clip and one of the movement, straight on between them. The first is the one that
 * the movement was made from. Together they have every frame of the clip.
 */
@Serializable
class Moments(val clip: String, internal val frames: List<Int>, internal val showings: List<List<List<Int>>>) {
    init {
        require(frames.size == 2 && showings.all { showing -> showing.isNotEmpty() && showing.all { it.size == 2 } }) { "not the moments of a clip" }
    }

    /** Whether they are of a clip and a movement with so many frames, where 0 is for not known yet. */
    fun fit(clip: Int, figure: Int) = showings.isNotEmpty() && clip in setOf(0, frames[0]) && figure in setOf(0, frames[1])

    /** Where the trick in 3D shows what the clip shows at [clip]. */
    fun figure(clip: Float) = showing(clip).at(clip, 0)

    /** Where the clip shows what the trick in 3D shows at [figure]: in the showing that it was in [last], unless only another one has that moment. */
    fun clip(figure: Float, last: Float?): Float {
        val seen = last?.let(::showing) ?: showings[0]
        return ((listOf(seen) + showings).find { figure > it.first()[1] - NEAR && figure < it.last()[1] + NEAR } ?: seen).at(figure, 1)
    }

    private fun showing(clip: Float) = showings.find { clip.toInt() in it.first()[0]..it.last()[0] } ?: showings[0]

    /** What one side of the pairs is when the other, [side], is at [x]. Where that stands still, it is where it came there. */
    private fun List<List<Int>>.at(x: Float, side: Int): Float {
        val on = zipWithNext().filter { (a, b) -> a[side] < b[side] }
        val (a, b) = on.find { (_, b) -> x <= b[side] } ?: on.lastOrNull() ?: return first()[1 - side].toFloat()
        return a[1 - side] + (b[1 - side] - a[1 - side]) * ((x - a[side]) / (b[side] - a[side])).coerceIn(0f, 1f)
    }

    companion object {
        private const val NEAR = 4 // frames of the movement that a showing may begin too late or end too early
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String) = json.decodeFromString<Moments>(text)
    }
}
