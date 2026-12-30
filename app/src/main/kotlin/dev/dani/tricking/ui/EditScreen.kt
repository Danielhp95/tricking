package dev.dani.tricking.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.dani.tricking.R
import dev.dani.tricking.Trick
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private class Line(val key: Int, text: String) {
    val field = TextFieldState(text)
    val text get() = field.text.toString()
    val focus = FocusRequester()
    var height = 0
}

/** The lines being edited, and the one being dragged. */
@Stable
private class Lines(texts: List<String>, gone: IndexedValue<String>? = null) {
    private var keys = 0
    val all = mutableStateListOf<Line>()
    val texts get() = all.map { it.text }
    var dragged by mutableStateOf<Line?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    var toFocus by mutableStateOf<Line?>(null)

    /** What was removed last, and where it was. */
    var removed by mutableStateOf<IndexedValue<Line>?>(null)
        private set

    init {
        replace(texts)
        removed = gone?.let { (at, text) -> IndexedValue(at, Line(keys++, text)) }
    }

    fun replace(texts: List<String>) {
        all.clear()
        all += texts.map { Line(keys++, it) }
        removed = null
    }

    fun remove(line: Line) {
        val at = all.indexOf(line)
        if (at < 0) return // a second tap, before its row was gone
        if (line.text.isNotBlank()) removed = IndexedValue(at, line)
        if (line == dragged) drop()
        all.removeAt(at)
    }

    fun putBack() {
        val (at, line) = removed ?: return
        all.add(at.coerceAtMost(all.size), line)
        removed = null
    }

    /** Go to the line after [line], or a new one at the end. */
    fun next(line: Line?) {
        val after = line?.let { all.getOrNull(all.indexOf(it) + 1) } ?: Line(keys++, "").also(all::add)
        toFocus = after
    }

    fun move(line: Line, by: Int): Boolean {
        val from = all.indexOf(line)
        val to = from + by
        if (from < 0 || to !in all.indices) return false
        all.add(to, all.removeAt(from))
        return true
    }

    /** Whether [line] changed places. */
    fun drag(line: Line, by: Float): Boolean {
        val at = all.indexOf(line)
        if (at < 0) return false // another finger has just removed it
        dragged = line
        offset += by
        val passed = all.getOrNull(if (offset > 0) at + 1 else at - 1) ?: return false
        if (offset > passed.height / 2f && move(line, 1)) offset -= passed.height
        else if (offset < -passed.height / 2f && move(line, -1)) offset += passed.height
        else return false
        return true
    }

    fun drop() {
        dragged = null
        offset = 0f
    }
}

/** Change, add, remove and reorder a trick's greenlights. They are saved at every pause, and on leaving in any way. */
@Composable
fun EditScreen(trick: Trick, base: Trick?, now: List<String>, save: (List<String>) -> Unit, back: () -> Unit) {
    val lines = rememberSaveable(saver = listSaver(
        { listOf("${it.removed?.index}", it.removed?.value?.text.orEmpty()) + it.texts },
        { kept -> Lines(kept.drop(2), kept[0].toIntOrNull()?.let { IndexedValue(it, kept[1]) }) },
    )) { Lines(now) }
    var beforeReset by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val leave = { save(lines.texts); back() }
    BackHandler(onBack = leave)
    LifecycleStartEffect(Unit) { onStopOrDispose { if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.CREATED)) save(lines.texts) } }
    LaunchedEffect(Unit) { snapshotFlow { lines.texts }.collectLatest { delay(400); save(it) } }
    LaunchedEffect(lines.toFocus) {
        lines.toFocus?.focus?.requestFocus()
        lines.toFocus = null
    }

    Page(trick.name, if (base == null) "Greenlights" else "Greenlights on top of ${base.name}’s", leave, action = {
        val before = beforeReset
        if (lines.removed != null) WordTap("Undo") { lines.putBack() }
        else if (before != null) WordTap("Undo") {
            lines.replace(before)
            beforeReset = null
        }
        if (before == null && lines.texts != trick.greenlights) WordTap("Reset") {
            beforeReset = lines.texts
            lines.replace(trick.greenlights)
        }
    }) {
        for (line in lines.all) key(line.key) { LineRow(line, lines) }
        WordTap("Add") { lines.next(null) }
    }
}

@Composable
private fun LineRow(line: Line, lines: Lines) {
    val colors = MaterialTheme.colorScheme
    val dragged = lines.dragged == line
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier.zIndex(if (dragged) 1f else 0f).graphicsLayer { translationY = if (dragged) lines.offset else 0f }
            .background(if (dragged) colors.surfaceVariant else colors.background).onSizeChanged { line.height = it.height },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp, 48.dp).pointerInput(line) {
                    detectDragGestures(onDragEnd = lines::drop, onDragCancel = lines::drop) { change, by ->
                        change.consume()
                        if (lines.drag(line, by.y)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                }.semantics {
                    contentDescription = "Move “${line.text}”"
                    customActions = listOf(
                        CustomAccessibilityAction("Move up") { lines.move(line, -1) },
                        CustomAccessibilityAction("Move down") { lines.move(line, 1) },
                    )
                },
                Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_drag), null, tint = colors.onSurfaceVariant) }
            BasicTextField( // with a state of its own, because then the cursor stays above the keyboard
                line.field,
                Modifier.weight(1f).focusRequester(line.focus).padding(vertical = 12.dp).semantics { contentDescription = "Greenlight" },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onBackground, lineBreak = LineBreak.Simple), // words stay put while typing
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                onKeyboardAction = { lines.next(line) },
            )
            IconTap(R.drawable.ic_close, "Remove “${line.text}”", Modifier.padding(end = 6.dp)) { lines.remove(line) }
        }
    }
}
