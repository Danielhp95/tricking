package dev.dani.tricking.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.R
import dev.dani.tricking.Search
import dev.dani.tricking.Trick
import dev.dani.tricking.TrickCollection
import kotlinx.serialization.Serializable

/** A collection that was just deleted, and its place among the others. */
@Serializable
data class Deleted(val collection: TrickCollection, val at: Int)

/** All collections. One that was just [deleted] can be brought back from where it was, until the list is left. */
@Composable
fun CollectionsScreen(
    collections: List<TrickCollection>, catalogue: Catalogue, list: LazyListState, deleted: Deleted?,
    open: (TrickCollection) -> Unit, make: (String, Int) -> Unit, undo: (Deleted) -> Unit, forget: () -> Unit,
) {
    var making by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose(forget) }
    val rows: List<TrickCollection?> = if (deleted == null) collections else collections.toMutableList<TrickCollection?>().apply { add(deleted.at.coerceIn(0, size), null) }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = 8.dp, bottom = 24.dp)) {
        if (rows.isEmpty()) item { Quiet("No collections yet.", Modifier.padding(horizontal = EDGE, vertical = 12.dp)) }
        items(rows, { it?.id ?: "deleted" }) { collection ->
            if (collection != null) CollectionRow(collection, counted(collection.known(catalogue).size)) { open(collection) }
            else if (deleted != null) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    "Deleted ${deleted.collection.name}", Modifier.weight(1f).padding(start = EDGE), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                WordTap("Undo") { undo(deleted) }
            }
        }
        item { WordTap("New collection") { making = true } }
    }
    if (making) CollectionDialog("", freeColor(collections), { making = false }, save = make)
}

@Composable
private fun CollectionRow(collection: TrickCollection, about: String, open: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 56.dp).padding(start = EDGE - 5.dp, end = EDGE, top = 8.dp, bottom = 8.dp), // the bookmark is narrower than its icon
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_bookmark_full), null, tint = MaterialTheme.colorScheme.ofCollection(collection.color))
    Text(
        collection.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    Quiet(about)
}

/** One collection: its tricks, and if wanted the tricks one step further. */
@Composable
fun CollectionScreen(
    collection: TrickCollection, catalogue: Catalogue, open: (Trick) -> Unit, add: () -> Unit, showAhead: (Boolean) -> Unit,
    inGraph: () -> Unit, change: (String, Int) -> Unit, delete: () -> Unit, back: () -> Unit,
) {
    var changing by rememberSaveable { mutableStateOf(false) }
    val tricks = remember(collection.tricks) { collection.known(catalogue) }
    val ahead = remember(collection.tricks) { catalogue.ahead(collection.tricks) }
    Page(collection.name, counted(tricks.size), back, action = {
        if (tricks.isNotEmpty()) IconTap(R.drawable.ic_graph, "See in graph", tap = inGraph)
        IconTap(R.drawable.ic_edit, "Edit", Modifier.padding(end = 6.dp)) { changing = true }
    }) {
        if (tricks.isEmpty()) Quiet("No tricks yet.", Modifier.padding(horizontal = EDGE, vertical = 8.dp))
        for (trick in tricks) TrickRow(trick, open)
        WordTap("+ Add trick", tap = add)
        if (ahead.isNotEmpty()) Row(
            Modifier.fillMaxWidth().toggleable(collection.showsAhead, role = Role.Switch, onValueChange = showAhead).heightIn(min = 48.dp).padding(horizontal = EDGE),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            val colors = MaterialTheme.colorScheme
            Text("Show follow-ups", Modifier.weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            Switch(
                collection.showsAhead, null, Modifier.scale(.8f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = colors.primary, checkedTrackColor = colors.primaryContainer, checkedBorderColor = colors.primary,
                    uncheckedThumbColor = colors.onSurfaceVariant, uncheckedTrackColor = colors.background, uncheckedBorderColor = colors.outline,
                ),
            )
        }
        if (collection.showsAhead) for ((trick, from) in ahead) Ahead(trick, from) { open(trick) }
    }
    if (changing) CollectionDialog(collection.name, collection.color, { changing = false }, delete, change)
}

/** A trick one step further, and on the right those it follows. In large text they are under it. */
@Composable
private fun Ahead(trick: Trick, from: List<Trick>, open: () -> Unit) {
    val row = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).heightIn(min = 48.dp).padding(horizontal = EDGE, vertical = 7.dp)
    val follows = "from " + from.joinToString(", ") { it.name }
    @Composable fun Name(modifier: Modifier = Modifier) = Text(trick.name, modifier, color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge)
    if (LocalDensity.current.fontScale > 1.3f) Column(row) {
        Name()
        Quiet(follows)
    } else Row(row, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Name(Modifier.weight(1f))
        Text(
            follows, Modifier.widthIn(max = 170.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** All tricks, or those a search finds, to put into a collection or take out. */
@Composable
fun AddScreen(collection: TrickCollection, catalogue: Catalogue, search: Search<Trick>, toggle: (Trick) -> Unit, back: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val searching = query.any(Char::isLetterOrDigit)
    val found = remember(query) { if (searching) search.find(query) else catalogue.tricks }
    HideKeyboardOnScroll(list)
    Column(Modifier.fillMaxSize()) {
        SearchField(query, "Find a trick", back, atOnce = true) {
            query = it
            list.requestScrollToItem(0)
        }
        if (found.isEmpty()) Quiet("No match for ${quoted(query)}", Modifier.padding(EDGE))
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
            items(found, { it.id }) { trick -> CheckRow(trick.name, trick.id in collection.tricks, { toggle(trick) }) }
        }
    }
}

/** Its tricks that this version of the app has. */
private fun TrickCollection.known(catalogue: Catalogue) = tricks.mapNotNull { catalogue.byId[it] }

private fun counted(tricks: Int) = when (tricks) { 0 -> "No tricks"; 1 -> "1 trick"; else -> "$tricks tricks" }
