package dev.dani.tricking

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A clip in assets/clips, `<id>.mp4`, and its size in pixels. */
@Serializable
data class ClipInfo(val id: String, val w: Int, val h: Int)

/** A prerequisite. [id] is null for the few moves the site names but has no page for. */
@Serializable
data class Need(val name: String, val id: String? = null)

/** A YouTube video that teaches a trick. [language] is null for English. */
@Serializable
data class Tutorial(val id: String, val title: String, val channel: String, val seconds: Int, val language: String? = null)

@Serializable
data class Trick(
    val id: String,
    val name: String,
    val category: String,
    val group: String,
    val aka: List<String> = emptyList(),
    /** What Loopkicks says about it, in a sentence or two. Empty for a few. */
    val about: String = "",
    val needs: List<Need> = emptyList(),
    /** The trick this one varies: its greenlights apply here too, and [greenlights] holds only what changes. */
    val base: String? = null,
    val greenlights: List<String> = emptyList(),
    val clip: ClipInfo? = null,
    val tutorials: List<Tutorial> = emptyList(),
    /** How many tricks lead back to this one. */
    val builtOn: Int = 0,
    /** Its place on the map. */
    val x: Float = 0f,
    val y: Float = 0f,
)

@Serializable
data class Category(val name: String, val groups: List<String>)

@Serializable
data class Term(val term: String, val text: String, val clip: ClipInfo? = null, /** The trick in the clip. */ val trick: String? = null)

@Serializable
data class Section(val name: String, val terms: List<Term>)

/** A group's name on the map. */
@Serializable
data class Region(val name: String, val x: Float, val y: Float)

/** Everything the app shows, made by tools/build_index.py. */
@Serializable
data class Catalogue(
    val categories: List<Category>,
    val tricks: List<Trick>,
    /** Short forms people type, and what they stand for: "gms" -> "grand master swipe". */
    val nicknames: Map<String, String>,
    val glossary: List<Section>,
    val regions: List<Region> = emptyList(),
) {
    val byId: Map<String, Trick> by lazy { tricks.associateBy { it.id } }

    private val after: Map<String, List<Trick>> by lazy {
        tricks.flatMap { t -> t.needs.mapNotNull { it.id }.distinct().map { it to t } }.groupBy({ it.first }, { it.second })
    }

    /** The tricks [trick] is a prerequisite of, in the site's order. */
    fun followUps(trick: Trick): List<Trick> = after[trick.id].orEmpty()

    /**
     * The tricks one step further than [ids], which need at least one of them and are not among them: first those that
     * need most of them, then in the site's order. With each, the tricks of [ids] it comes from.
     */
    fun ahead(ids: List<String>): List<Pair<Trick, List<Trick>>> {
        val from = LinkedHashMap<Trick, MutableList<Trick>>()
        for (trick in tricks) if (trick.id in ids) for (next in followUps(trick)) if (next.id !in ids) from.getOrPut(next) { mutableListOf() } += trick
        return tricks.mapNotNull { t -> from[t]?.let { t to it } }.sortedByDescending { it.second.size }
    }

    val links by lazy { Links(tricks) }

    /** A nickname that stands for a whole name ("backflip" for Back Tuck) is a name of the trick too, so it may be misspelt or half typed. */
    fun trickSearch(): Search<Trick> {
        val short = nicknames.entries.groupBy({ it.value }, { it.key })
        return Search(tricks, nicknames, { it.builtOn }) { trick ->
            val names = listOf(trick.name) + trick.aka
            names + names.flatMap { short[Search.words(it).joinToString(" ")].orEmpty() }
        }
    }

    fun termSearch() = Search(glossary.flatMap { it.terms }) { it.term.split(", ") }

    /** The nearest trick with tutorials: [trick] itself, or the one it varies, and so on down. */
    fun taught(trick: Trick): Trick? = generateSequence(trick) { byId[it.base] }.firstOrNull { it.tutorials.isNotEmpty() }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Catalogue = json.decodeFromString(text)
    }
}
