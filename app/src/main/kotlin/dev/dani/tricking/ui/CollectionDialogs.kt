package dev.dani.tricking.ui

import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.dani.tricking.R
import dev.dani.tricking.TrickCollection

/** The first colour that no collection has, or that the fewest have. */
fun freeColor(collections: List<TrickCollection>) = collectionColorNames.indices.minBy { color -> collections.count { it.color == color } }

/** The bookmark in the bar of a trick's page. It fills with the colour of the first collection the trick is in, and a tap chooses among them. */
@Composable
fun Bookmark(trick: String, collections: List<TrickCollection>, toggle: (TrickCollection) -> Unit, make: (String, Int) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var making by rememberSaveable { mutableStateOf(false) }
    val within = collections.filter { trick in it.tricks }
    IconTap(
        if (within.isEmpty()) R.drawable.ic_bookmark else R.drawable.ic_bookmark_full, "Add to a collection",
        if (within.isEmpty()) Modifier else Modifier.semantics { stateDescription = "In " + within.joinToString(", ") { it.name } },
        within.firstOrNull()?.let { MaterialTheme.colorScheme.ofCollection(it.color) } ?: MaterialTheme.colorScheme.onSurfaceVariant,
    ) { if (collections.isEmpty()) making = true else choosing = true }
    if (making) CollectionDialog("", freeColor(collections), { making = false }) { name, color ->
        choosing = false
        make(name, color)
    } else if (choosing) Over({ choosing = false }) { Choice(trick, collections, toggle) { making = true } }
}

/** Every collection, checked if [trick] is in it. */
@Composable
fun Choice(trick: String, collections: List<TrickCollection>, toggle: (TrickCollection) -> Unit, make: () -> Unit) = Card {
    val colors = MaterialTheme.colorScheme
    for (collection in collections) {
        val within = trick in collection.tricks
        CheckRow(collection.name, within, { toggle(collection) }) {
            Icon(painterResource(if (within) R.drawable.ic_bookmark_full else R.drawable.ic_bookmark), null, tint = colors.ofCollection(collection.color))
        }
    }
    WordTap("New collection", Modifier.fillMaxWidth(), tap = make)
}

/** Makes a collection, or changes one: its [name] and [color]. One that is there already can be [delete]d. */
@Composable
fun CollectionDialog(name: String, color: Int, close: () -> Unit, delete: (() -> Unit)? = null, save: (String, Int) -> Unit) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(name, TextRange(name.length))) }
    var picked by rememberSaveable { mutableIntStateOf(color) }
    var done by remember { mutableStateOf(false) } // a double tap does it once
    fun finish(what: () -> Unit) {
        if (done) return
        done = true
        what()
        close()
    }
    Over(close, tapBeside = text.text == name) { // which would lose what was typed
        CollectionFields(text, { text = it }, picked, { picked = it }, close, delete?.let { { finish(it) } }) { finish { save(text.text, picked) } }
    }
}

@Composable
fun CollectionFields(name: TextFieldValue, rename: (TextFieldValue) -> Unit, color: Int, recolor: (Int) -> Unit, cancel: () -> Unit, delete: (() -> Unit)?, save: () -> Unit) = Card {
    val colors = MaterialTheme.colorScheme
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    BasicTextField(
        name, rename,
        Modifier.padding(start = EDGE, end = EDGE, top = 12.dp, bottom = 10.dp).fillMaxWidth().focusRequester(field).semantics { contentDescription = "Name" },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { if (name.text.isNotBlank()) save() },
        decorationBox = { text ->
            Box(Modifier.border(1.dp, colors.outline, CORNERS).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), Alignment.CenterStart) {
                if (name.text.isEmpty()) Text("Name", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                text()
            }
        },
    )
    for (four in collectionColorNames.indices.chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = EDGE).selectableGroup()) {
        for (i in four) Box(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(CORNERS).background(if (i == color) colors.primaryContainer else Color.Transparent)
                .selectable(i == color, role = Role.RadioButton) { recolor(i) }.semantics { contentDescription = collectionColorNames[i] },
            Alignment.Center,
        ) {
            Box(Modifier.size(28.dp).background(colors.ofCollection(i), CircleShape), Alignment.Center) {
                if (i == color) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = colors.background)
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.End) {
        if (delete != null) {
            WordTap("Delete", tap = delete)
            Box(Modifier.weight(1f))
        }
        WordTap("Cancel", tap = cancel)
        WordTap("Save", enabled = name.text.isNotBlank(), tap = save)
    }
}

/** Over the page, until a tap beside it or back. */
@Composable
private fun Over(close: () -> Unit, tapBeside: Boolean = true, content: @Composable () -> Unit) =
    Dialog(close, DialogProperties(dismissOnClickOutside = tapBeside, usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        @Suppress("DEPRECATION") SideEffect { window.setSoftInputMode(SOFT_INPUT_ADJUST_RESIZE) } // the keyboard takes room from it, and doesn't lie over its buttons
        content()
    }

/** What lies over the page. It scrolls where the keyboard leaves it little room. */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.padding(16.dp).widthIn(max = 420.dp).fillMaxWidth().clip(CORNERS).background(colors.surface).border(1.dp, colors.outline, CORNERS)
            .verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        content = content,
    )
}

/** A name to choose or leave, filled and checked if it is [on]. */
@Composable
fun CheckRow(name: String, on: Boolean, tap: () -> Unit, icon: @Composable () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 1.dp).fillMaxWidth().clip(CORNERS).background(if (on) colors.primaryContainer else Color.Transparent)
            .toggleable(on, role = Role.Checkbox) { tap() }.heightIn(min = 48.dp).padding(start = EDGE - 13.dp, end = EDGE - 8.dp, top = 8.dp, bottom = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        icon()
        Text(name, Modifier.weight(1f), color = if (on) colors.onPrimaryContainer else colors.onSurface, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (on) Icon(painterResource(R.drawable.ic_check), null, tint = colors.onPrimaryContainer)
    }
}
