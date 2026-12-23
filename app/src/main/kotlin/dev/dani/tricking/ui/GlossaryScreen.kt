package dev.dani.tricking.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.R
import dev.dani.tricking.Search
import dev.dani.tricking.Term
import dev.dani.tricking.Trick

@Composable
fun GlossaryScreen(catalogue: Catalogue, search: Search<Term>, list: LazyListState, open: (Trick) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var watched by rememberSaveable { mutableStateOf<String?>(null) }
    val searching = query.any(Char::isLetterOrDigit)
    val found = remember(query) { if (searching) search.find(query) else emptyList() }
    fun show(text: String) {
        query = text
        list.requestScrollToItem(0)
    }
    HideKeyboardOnScroll(list)
    BackUndoes(query.isNotEmpty()) { show("") }
    val row = @Composable { term: Term ->
        TermRow(term, catalogue.byId[term.trick], watched == term.term, open) { watched = term.term.takeUnless { watched == it } }
    }

    Column(Modifier.fillMaxSize()) {
        SearchField(query, "Search terms", change = ::show)
        if (searching && found.isEmpty()) Quiet("No match for ${quoted(query)}", Modifier.padding(EDGE))
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
            if (searching) items(found, { it.term }) { row(it) }
            else for (section in catalogue.glossary) {
                stickyHeader(section.name) { StickyHeading(section.name) }
                items(section.terms, { "${section.name} ${it.term}" }) { row(it) }
            }
        }
    }
}

@Composable
private fun TermRow(term: Term, trick: Trick?, watched: Boolean, open: (Trick) -> Unit, tap: () -> Unit) {
    val clip = remember { BringIntoViewRequester() }
    var shown by remember { mutableStateOf(watched) } // a clip that is open when its row scrolls into sight moves nothing
    LaunchedEffect(watched) {
        if (watched && !shown) clip.bringIntoView()
        shown = watched
    }
    Column(Modifier.fillMaxWidth().then(if (term.clip != null) Modifier.clickable(onClickLabel = if (watched) "Hide clip" else "Show clip", onClick = tap) else Modifier)) {
        Row(Modifier.padding(horizontal = EDGE, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(term.term, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium)
                Quiet(term.text)
            }
            if (term.clip != null) Icon(
                painterResource(if (watched) R.drawable.ic_close else R.drawable.ic_play), null,
                Modifier.padding(start = 12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (watched && term.clip != null) Column(Modifier.bringIntoViewRequester(clip)) {
            // On its side, no taller than the room between the heading over the list and the clip's link.
            val tallest = (LocalWindowInfo.current.containerDpSize.height - 260.dp).coerceAtLeast(90.dp)
            Clip(term.clip, "${term.term} clip", Modifier.padding(horizontal = EDGE).widthIn(max = tallest * term.clip.w / term.clip.h).clip(CORNERS))
            if (trick != null) LinkLine("From ", trick.name, "Open the trick", Modifier.heightIn(min = 48.dp)) { open(trick) }
        }
    }
}
