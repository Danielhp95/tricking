package dev.dani.tricking.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dani.tricking.R
import kotlinx.coroutines.launch

/** The space between the screen's edge and its text. */
val EDGE = 20.dp

/** The corners of everything that can be tapped or typed in. */
val CORNERS = RoundedCornerShape(8.dp)

/** One of the main screens, over the tabs. Another tab opens another, and the tab of this one goes back to its [start]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Tabs(here: String, start: suspend () -> Unit, open: (String) -> Unit, screen: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
        Box(Modifier.weight(1f)) { screen() }
        if (WindowInsets.isImeVisible) return@Column // the keyboard is where the tabs would be
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        BoxWithConstraints(Modifier.navigationBarsPadding()) {
            // All four stay on one line: a longer word gets more of it, and the largest text stops growing where they fill it.
            val density = LocalDensity.current
            val largest = 1.3f * maxWidth.value / 360
            CompositionLocalProvider(LocalDensity provides if (density.fontScale > largest) Density(density.density, largest) else density) {
                Row { for (tab in listOf("Tricks", "Graph", "Collections", "Glossary")) TabWord(tab, tab == here, Modifier.weight(6f + tab.length)) { if (tab == here) scope.launch { start() } else open(tab) } }
            }
        }
    }
}

@Composable
private fun TabWord(name: String, selected: Boolean, modifier: Modifier, tap: () -> Unit) =
    Column(modifier.selectable(selected, role = Role.Tab, onClick = tap), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp, 2.dp).background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent))
        Text(
            name, Modifier.padding(top = 14.dp, bottom = 16.dp),
            color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
        )
    }

/** A search. On a page over the main screens it has the way [back] at its start, and may open the keyboard [atOnce]. Something else may stand at its [end] while it is empty. */
@Composable
fun SearchField(query: String, hint: String, back: (() -> Unit)? = null, atOnce: Boolean = false, end: @Composable () -> Unit = {}, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var opened by rememberSaveable { mutableStateOf(!atOnce) }
    LaunchedEffect(Unit) {
        if (!opened) field.requestFocus()
        opened = true
    }
    Row(
        Modifier.padding(horizontal = EDGE - 4.dp, vertical = 8.dp).fillMaxWidth()
            .pointerInput(field) { // beside the text, such as on the magnifier
                detectTapGestures {
                    field.requestFocus()
                    keyboard?.show() // it may still have the focus, without a keyboard
                }
            }
            .background(colors.surface, CORNERS).border(1.dp, colors.outline, CORNERS).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (back != null) IconTap(R.drawable.ic_back, "Back", tap = back)
        else Icon(painterResource(R.drawable.ic_search), null, Modifier.padding(start = 14.dp, end = 10.dp), tint = colors.onSurfaceVariant)
        BasicTextField(
            query, change,
            Modifier.weight(1f).focusRequester(field).padding(vertical = 12.dp).semantics { contentDescription = hint },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onBackground),
            cursorBrush = SolidColor(colors.primary),
            // Names are not dictionary words: no corrections.
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions { focus.clearFocus() },
            decorationBox = { field ->
                Box {
                    if (query.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    field()
                }
            },
        )
        if (query.isNotEmpty()) IconTap(R.drawable.ic_close, "Clear") { change("") } else end()
    }
}

/** What was typed, as a line says it back: any name in full, and longer text with a sign that it goes on. */
fun quoted(query: String) = query.trim().let { "“${if (it.length > 60) it.take(60).trimEnd() + "…" else it}”" }

/** Touches stay here and don't go through to what lies behind. */
fun Modifier.keepsTouches() = pointerInput(Unit) {}

/** Back does [undo], once it has put the keyboard away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackUndoes(there: Boolean, undo: () -> Unit) = BackHandler(there && !WindowInsets.isImeVisible, undo)

/** Scrolling a list puts the keyboard away. */
@Composable
fun HideKeyboardOnScroll(list: LazyListState) {
    val focus = LocalFocusManager.current
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress) focus.clearFocus() }
}

@Composable
fun IconTap(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, tap: () -> Unit) =
    IconButton(tap, modifier) { Icon(painterResource(icon), label, tint = tint) }

/** A part of a page, in small capitals. A screen reader still gets the plain word. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier, link: String = "") = Text(
    linkIn(text.uppercase(), link.uppercase()), modifier.clearAndSetSemantics { heading(); this.text = AnnotatedString(text + link) },
    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
)

/** A heading that stays at the top while its rows scroll under it. */
@Composable
fun StickyHeading(text: String) = Text(
    text,
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(start = EDGE, end = EDGE, top = 12.dp, bottom = 4.dp).semantics { heading() },
    color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLarge,
)

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** Two things with a dot between them. Where the line breaks, the dot stays on the first. */
fun dotted(first: String, second: String) = "$first\u00A0· $second"

/** A word to tap, such as Edit, with room around it for a finger. */
@Composable
fun WordTap(text: String, modifier: Modifier = Modifier, height: Dp = 48.dp, align: TextAlign = TextAlign.Start, enabled: Boolean = true, tap: () -> Unit) = Box(
    modifier.heightIn(min = height).clickable(enabled, role = Role.Button, onClick = tap).padding(horizontal = EDGE),
    Alignment.CenterStart,
) { Text(text, color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, textAlign = align, style = MaterialTheme.typography.labelLarge) }

/** A line of text with [link] in it, coloured to show that it can be tapped. */
@Composable
fun linkIn(before: String, link: String, after: String = "") = buildAnnotatedString {
    append(before)
    withStyle(SpanStyle(color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Medium)) { append(link) }
    append(after)
}

/** A quiet line that says where something is from, and leads there. Holding it does [copy], if there is something to copy. */
@Composable
fun LinkLine(before: String, link: String, does: String, modifier: Modifier = Modifier, copy: (() -> Unit)? = null, open: () -> Unit) = Text(
    linkIn(before, link),
    modifier.fillMaxWidth().combinedClickable(onClickLabel = does, role = Role.Button, onLongClickLabel = "Copy the link", onLongClick = copy, onClick = open).heightIn(min = 36.dp).wrapContentHeight().padding(horizontal = EDGE),
    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
)

/** The heading of a part of a page, with what can be done about it at the other end of the line. */
@Composable
fun HeadingAnd(text: String, action: String, tap: () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Heading(text, Modifier.padding(start = EDGE))
        WordTap(action, height = 36.dp, align = TextAlign.End, tap = tap) // a finger may still miss it by a little
    }

/** Where the system's bars and the camera are, also while the bars are hidden. */
@OptIn(ExperimentalLayoutApi::class)
val BARS: WindowInsets @Composable get() = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)

private val LocalOver = staticCompositionLocalOf { mutableStateOf<(@Composable () -> Unit)?>(null) }

/** Whether something covers the page. */
val covered @Composable get() = LocalOver.current.value != null

/** Covers the page it is on with [content], for as long as it is called. */
@Composable
fun OverPage(content: @Composable () -> Unit) {
    var over by LocalOver.current
    DisposableEffect(content) {
        over = content
        onDispose { over = null }
    }
}

/** The largest size, up to [most], at which some words fit their room with every one of them whole. */
data class WholeWords(private val most: Int) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString) =
        (most downTo 9).map { it.sp }.find { size ->
            val lines = performLayout(constraints, text, size)
            !lines.hasVisualOverflow && !lines.isLineEllipsized(lines.lineCount - 1) && (1 until lines.lineCount).all { text[lines.getLineStart(it) - 1].isWhitespace() }
        } ?: 9.sp
}

/** A page over the main screens. Its [title] stays in the bar, with what the page is [about] under it, and its text runs on under the gesture bar. */
@Composable
fun Page(title: String, about: String, back: () -> Unit, action: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val over = remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
    Layout({
        CompositionLocalProvider(LocalOver provides over) { UncoveredPage(title, about, back, action, content) }
        over.value?.invoke()
    }) { all, constraints ->
        // Under a cover the page is not laid out, so it comes back scrolled as it was, however the phone was turned.
        val top = all.last().measure(constraints)
        layout(top.width, top.height) { top.place(0, 0) }
    }
}

@Composable
private fun UncoveredPage(title: String, about: String, back: () -> Unit, action: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    val scrolled by remember { derivedStateOf { scroll.value > 0 } }
    val line by animateFloatAsState(if (scrolled) 1f else 0f, tween(140))
    Column(Modifier.fillMaxSize().windowInsetsPadding(BARS.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(R.drawable.ic_back, "Back", tap = back)
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text(
                    title, Modifier.heightIn(max = 56.dp).semantics { heading() },
                    color = colors.onBackground, autoSize = WholeWords(21), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineMedium,
                )
                if (about.isNotEmpty()) Text(about, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            action()
        }
        HorizontalDivider(Modifier.graphicsLayer { alpha = line }, color = colors.outlineVariant)
        Column(Modifier.weight(1f).verticalScroll(scroll).windowInsetsPadding(BARS.only(WindowInsetsSides.Bottom)).padding(bottom = 16.dp)) { content() }
    }
}
