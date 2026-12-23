package dev.dani.tricking.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.R
import dev.dani.tricking.Search
import dev.dani.tricking.Trick
import kotlinx.coroutines.launch

/** The graph of all tricks, with a search over it and what is picked under it. [back] is there when it was opened from a trick's page. */
@Composable
fun GraphScreen(state: GraphState, catalogue: Catalogue, search: Search<Trick>, open: (Trick) -> Unit, back: (() -> Unit)? = null) {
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
    BackUndoes(query.isNotEmpty() || state.measuring || back == null && state.chosen != null) { if (query.isNotEmpty()) query = "" else state.undo() }
    LaunchedEffect(state.picks) { if (state.picks > 0) state.showPicked() }

    Box(Modifier.fillMaxSize()) {
        TrickGraph(state, Modifier.fillMaxSize(), ::pick)
        Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
            val closer by remember { derivedStateOf { state.closer } }
            if (closer) Box(Modifier.padding(end = EDGE - 4.dp).clip(CORNERS).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline, CORNERS)) {
                WordTap("Whole graph") { scope.launch { state.showAll() } }
            }
            Box(Modifier.onSizeChanged {
                // On a wide screen the card stands beside the graph, not under it.
                state.coveredRight = if (state.data.wide) it.width.toFloat() else 0f
                state.coveredBottom = if (state.data.wide) 0f else it.height.toFloat()
            }) { Picked(state, catalogue, open) }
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
    if (tricks.isEmpty()) Quiet("No match for “${query.trim().take(40)}”", Modifier.padding(EDGE))
    else LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) { items(tricks, { it.id }) { TrickRow(it, it.category, pick) } }
}

/** The picked trick and what can be done with it, or the way from it to another. */
@Composable
private fun Picked(state: GraphState, catalogue: Catalogue, open: (Trick) -> Unit) {
    val trick = state.picked ?: return
    val colors = MaterialTheme.colorScheme
    val to = catalogue.byId[state.to]
    val way = remember(state.chosen, state.to) { state.way }
    Column(
        Modifier.padding(horizontal = EDGE - 4.dp, vertical = 12.dp).widthIn(max = 420.dp).fillMaxWidth()
            .keepsTouches().clip(CORNERS).background(colors.surface).border(1.dp, colors.outline, CORNERS),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val title = when {
                !state.measuring -> trick.name
                to == null -> "From ${trick.name}"
                way == null -> "No way to ${to.name}"
                else -> counted(way.size - 1, "step") + " to ${to.name}"
            }
            Text(title, Modifier.weight(1f).padding(start = EDGE), color = colors.onBackground, style = MaterialTheme.typography.titleMedium)
            IconTap(R.drawable.ic_close, "Close") { state.undo() }
        }
        val text = Modifier.padding(start = EDGE, end = EDGE, bottom = 14.dp)
        when {
            !state.measuring -> {
                val next = catalogue.followUps(trick).size
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.tertiary)) { append(counted(trick.needs.size, "prerequisite")) }
                        append(" · ")
                        withStyle(SpanStyle(color = colors.primary)) { append(counted(next, "follow-up")) }
                    },
                    Modifier.padding(horizontal = EDGE), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                )
                Row {
                    WordTap("Open") { open(trick) }
                    WordTap("Way to another trick") { state.measure() }
                }
            }
            to == null -> Quiet("Tap another trick, or find it by name.", text)
            way == null -> Quiet("No links lead there from ${trick.name}.", text)
            else -> Quiet(steps(catalogue, way), text)
        }
    }
}

private fun counted(n: Int, of: String) = when (n) { 0 -> "No ${of}s"; 1 -> "1 $of"; else -> "$n ${of}s" }

/** "Kick → Twist ← Roll": each arrow points from a trick to one that needs it. No name breaks over two lines. */
private fun steps(catalogue: Catalogue, way: List<String>): String {
    fun name(id: String) = catalogue.byId.getValue(id).name.replace(' ', '\u00A0').replace('-', '\u2011')
    return way.zipWithNext().fold(name(way[0])) { text, (a, b) -> text + (if (catalogue.links.needs(b, a)) " →\u00A0" else " ←\u00A0") + name(b) }
}
