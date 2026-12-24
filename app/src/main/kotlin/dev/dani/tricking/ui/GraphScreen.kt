package dev.dani.tricking.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.R
import dev.dani.tricking.Search
import dev.dani.tricking.Trick
import dev.dani.tricking.TrickCollection
import kotlinx.coroutines.launch

/** The graph of all tricks, with a search over it and what is picked under it. [back] is there when it was opened from a trick's page. */
@Composable
fun GraphScreen(state: GraphState, catalogue: Catalogue, search: Search<Trick>, collections: List<TrickCollection>, open: (Trick) -> Unit, back: (() -> Unit)? = null) {
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.any(Char::isLetterOrDigit)
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    fun pick(id: String?) {
        focus.clearFocus()
        query = ""
        state.pick(id)
    }
    val here = rememberSaveable { back != null && state.marked.isNotEmpty() && state.chosen == null } // opened from a collection's page
    var choosing by rememberSaveable { mutableStateOf(here) }
    val marks = remember(state.marked, state.ahead, state.data, collections) { state.marks(collections) }
    var shown by rememberSaveable { mutableStateOf(!here) }
    LaunchedEffect(Unit) {
        if (shown) return@LaunchedEffect
        shown = true // also if a touch stops it on its way
        marks?.let { state.show(it.inside.keys) }
    }
    BackUndoes(query.isNotEmpty() || state.measuring || (back == null || here) && state.chosen != null || back == null && choosing && collections.isNotEmpty()) {
        if (query.isNotEmpty()) query = "" else if (state.chosen != null) state.undo() else choosing = false
    }
    LaunchedEffect(state.picks) { if (state.picks > 0) state.showPicked().also { state.settle() } }

    Box(Modifier.fillMaxSize()) {
        TrickGraph(state, Modifier.fillMaxSize(), marks, open, ::pick)
        Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
            val closer by remember { derivedStateOf { state.closer } }
            val zoomOut: () -> Unit = { scope.launch { state.showAll() } }
            if (state.chosen == null) Row(Modifier.padding(horizontal = EDGE - 4.dp), Arrangement.spacedBy(8.dp)) {
                val button = Modifier.clip(CORNERS).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline, CORNERS)
                if (closer) Box(button) { WordTap("Zoom out", tap = zoomOut) }
                if (collections.isNotEmpty()) Box(button) {
                    IconTap(if (marks != null) R.drawable.ic_bookmark_full else R.drawable.ic_bookmark, "Highlight collections") { choosing = !choosing }
                }
            }
            Box(Modifier.onSizeChanged {
                // On a wide screen the card stands beside the graph, not under it.
                state.coveredRight = if (state.data.wide) it.width.toFloat() else 0f
                state.coveredBottom = if (state.data.wide) 0f else it.height.toFloat()
            }) {
                if (state.chosen != null) Picked(state, catalogue, zoomOut)
                else if (choosing && collections.isNotEmpty()) Highlights(state, collections) { scope.launch { state.marks(collections)?.let { state.reveal(it.inside.keys + it.ahead.keys) } } }
                else Spacer(Modifier.height(12.dp))
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.onSizeChanged { state.coveredTop = it.height.toFloat() }) { SearchField(query, if (state.measuring) "Way to which trick?" else "Find a trick", back) { query = it; list.requestScrollToItem(0) } }
            if (searching) Found(remember(query) { search.find(query) }, query, list) { pick(it.id) }
        }
    }
}

@Composable
private fun Found(tricks: List<Trick>, query: String, list: LazyListState, pick: (Trick) -> Unit) = Box(Modifier.fillMaxSize().keepsTouches().background(MaterialTheme.colorScheme.background)) {
    HideKeyboardOnScroll(list)
    if (tricks.isEmpty()) Quiet("No match for ${quoted(query)}", Modifier.padding(EDGE))
    else LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) { items(tricks, { it.id }) { TrickRow(it, pick) } }
}

/** What lies over the bottom of the graph. */
@Composable
private fun Card(state: GraphState, content: @Composable () -> Unit) = Box(
    Modifier.fillMaxWidth(if (state.data.wide) .5f else 1f).padding(horizontal = EDGE - 4.dp, vertical = 12.dp).widthIn(max = 440.dp).fillMaxWidth()
        .keepsTouches().clip(CORNERS).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline, CORNERS),
) { content() }

/** How the picked trick is linked and where to go from it, or the way from it to another. */
@Composable
private fun Picked(state: GraphState, catalogue: Catalogue, zoomOut: () -> Unit) {
    val trick = state.picked ?: return
    val colors = MaterialTheme.colorScheme
    val to = catalogue.byId[state.to]
    val way = remember(state.chosen, state.to) { state.way }
    Card(state) {
        if (!state.measuring) FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            val strong = SpanStyle(fontWeight = FontWeight.Medium)
            Text(
                buildAnnotatedString {
                    withStyle(strong.copy(color = colors.needed)) { append(counted(trick.needs.size, "prerequisite")) }
                    append(" · ")
                    withStyle(strong.copy(color = colors.primary)) { append(counted(catalogue.followUps(trick).size, "follow-up")) }
                },
                Modifier.padding(start = EDGE, end = EDGE, top = 8.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
            )
            Row {
                WordTap("Way to another trick", height = 40.dp) { state.measure() }
                WordTap("Zoom out", height = 40.dp, tap = zoomOut)
            }
        } else Text(
            when {
                to == null -> linkIn("Way from ", trick.name, ": tap another trick, or find it by name.")
                way == null -> AnnotatedString("No links lead from ${trick.name} to ${to.name}.")
                else -> buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.onBackground, fontWeight = FontWeight.Medium)) { append(counted(way.size - 1, "step") + ": ") }
                    append(steps(catalogue, way))
                }
            },
            Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(horizontal = EDGE, vertical = 12.dp),
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Which collections stand out on the graph, and whether what follows on them does. */
@Composable
private fun Highlights(state: GraphState, collections: List<TrickCollection>, reveal: () -> Unit) = Card(state) {
    val colors = MaterialTheme.colorScheme
    @Composable fun Choice(text: String, on: Boolean, icon: (@Composable () -> Unit)? = null, tap: () -> Unit) = Row(
        Modifier.clip(CORNERS).background(if (on) colors.primaryContainer else Color.Transparent).toggleable(on, role = Role.Checkbox) { tap() }.heightIn(min = 40.dp).padding(horizontal = 10.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        icon?.invoke()
        Text(text, color = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()).padding(8.dp), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
        for (collection in collections) {
            val on = collection.id in state.marked
            Choice(collection.name, on, { Icon(painterResource(if (on) R.drawable.ic_bookmark_full else R.drawable.ic_bookmark), null, Modifier.size(18.dp), colors.ofCollection(collection.color)) }) { state.mark(collection.id) }
        }
        if (collections.any { it.id in state.marked }) Choice("+ Follow-ups", state.ahead) {
            state.ahead = !state.ahead
            if (state.ahead) reveal()
        }
    }
}

private fun counted(n: Int, of: String) = when (n) { 0 -> "No ${of}s"; 1 -> "1 $of"; else -> "$n ${of}s" }

/** "Kick → Twist ← Roll": each arrow points from a trick to one that needs it. No name breaks over two lines. */
private fun steps(catalogue: Catalogue, way: List<String>): String {
    fun name(id: String) = catalogue.byId.getValue(id).name.replace(' ', '\u00A0').replace('-', '\u2011')
    return way.zipWithNext().fold(name(way[0])) { text, (a, b) -> text + (if (catalogue.links.needs(b, a)) " →\u00A0" else " ←\u00A0") + name(b) }
}
