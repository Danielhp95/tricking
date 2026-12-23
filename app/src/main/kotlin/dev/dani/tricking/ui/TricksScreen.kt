package dev.dani.tricking.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.Category
import dev.dani.tricking.Search
import dev.dani.tricking.Trick

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TricksScreen(catalogue: Catalogue, search: Search<Trick>, list: LazyListState, open: (Trick) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val found = remember(query, category) { search.find(query) { category == null || it.category == category } }
    val searching = query.any(Char::isLetterOrDigit)
    fun show(text: String, of: String?) {
        query = text
        category = of
        list.requestScrollToItem(0)
    }
    HideKeyboardOnScroll(list)
    BackUndoes(query.isNotEmpty() || category != null) { show("", category.takeIf { query.isNotEmpty() }) }

    Column(Modifier.fillMaxSize()) {
        SearchField(query, "Search tricks") { show(it, category) }
        // On its side, the keyboard leaves room for only one of them: the categories or the results.
        if (!WindowInsets.isImeVisible || LocalWindowInfo.current.containerDpSize.height > 480.dp) Categories(catalogue.categories, category) { show(query, it) }
        if (found.isEmpty()) {
            NoMatch(query, category, elsewhere = category != null && search.find(query).isNotEmpty()) { show(query, null) }
        } else LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 24.dp)) {
            if (searching) items(found, { it.id }) { TrickRow(it, it.category.takeIf { category == null }, open) }
            else for ((group, tricks) in found.groupBy { it.category to it.group }) {
                stickyHeader(group.toString()) { StickyHeading(if (category == null) dotted(group.first, group.second) else group.second) }
                items(tricks, { it.id }) { TrickRow(it, null, open) }
            }
        }
    }
}

/** "Inside" for Inside Tricks: all five fit on one line. */
private fun short(category: String) = category.substringBefore(' ')

@Composable
private fun Categories(all: List<Category>, chosen: String?, choose: (String?) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = EDGE - 10.dp)) {
        for ((name) in all) {
            val selected = name == chosen
            Text(
                short(name),
                Modifier.selectable(selected, remember { MutableInteractionSource() }, null, role = Role.Tab) { choose(name.takeUnless { selected }) }
                    .heightIn(min = 48.dp).wrapContentHeight().clip(CORNERS).background(if (selected) colors.primaryContainer else Color.Transparent)
                    .padding(horizontal = 10.dp, vertical = 7.dp).semantics { contentDescription = name },
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun TrickRow(trick: Trick, category: String?, open: (Trick) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable { open(trick) }.heightIn(min = 48.dp).padding(horizontal = EDGE, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(trick.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge)
    if (category != null) Quiet(short(category), Modifier.padding(start = 12.dp))
}

@Composable
private fun NoMatch(query: String, category: String?, elsewhere: Boolean, everywhere: () -> Unit) = Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
    Quiet("No match for ${quoted(query)}" + (category?.let { " in $it" } ?: ""), Modifier.padding(horizontal = EDGE))
    if (elsewhere) WordTap("Search all categories", tap = everywhere)
}
