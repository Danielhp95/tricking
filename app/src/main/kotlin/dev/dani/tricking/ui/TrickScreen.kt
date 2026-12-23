package dev.dani.tricking.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.Trick
import dev.dani.tricking.Tutorial

@Composable
fun TrickScreen(trick: Trick, catalogue: Catalogue, greenlights: List<String>, open: (String) -> Unit, edit: () -> Unit, back: () -> Unit) = Page(trick.name, back) {
    Quiet("${trick.category} · ${trick.group}", Modifier.padding(horizontal = EDGE, vertical = 2.dp))
    if (trick.aka.isNotEmpty()) Quiet("Also: " + trick.aka.joinToString(", "), Modifier.padding(horizontal = EDGE))

    if (trick.clip != null) Clip(trick.clip, "${trick.name} clip", Modifier.padding(top = 14.dp))
    else Quiet("Loopkicks has no working clip for this trick.", Modifier.padding(start = EDGE, end = EDGE, top = 20.dp))
    if (trick.about.isNotEmpty()) Quiet(trick.about, Modifier.padding(start = EDGE, end = EDGE, top = 14.dp))

    TrickLinks("Prerequisites", trick.needs.map { it.name to it.id }, open)
    HeadingAnd("Greenlights", "Edit", edit)
    Greenlights(greenlights, catalogue.byId[trick.base], open)
    val context = LocalContext.current
    HeadingAnd("Tutorials", "Search YouTube") {
        context.openLink("https://www.youtube.com/results?search_query=" + Uri.encode("${trick.name} tricking tutorial"))
    }
    Tutorials(trick, catalogue.taught(trick)) { context.openLink("https://www.youtube.com/watch?v=${it.id}") }
    TrickLinks("Follow-ups", catalogue.followUps(trick).map { it.name to it.id }, open)
    Credit { context.openLink("https://www.loopkickstricking.com/tricks/${trick.id}") }
}

/** A button to each of [tricks], given by name and id. Without any, the heading is not there either. */
@Composable
private fun TrickLinks(heading: String, tricks: List<Pair<String, String?>>, open: (String) -> Unit) {
    if (tricks.isEmpty()) return
    Heading(heading, Modifier.padding(start = EDGE, end = EDGE, top = 22.dp, bottom = 8.dp))
    FlowRow(Modifier.padding(horizontal = EDGE), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for ((name, id) in tricks) {
            val pill = Modifier.heightIn(min = 48.dp)
            if (id == null) Quiet(name, pill.wrapContentHeight().padding(horizontal = 4.dp)) // the site has no page for it
            else Text(
                name,
                pill.clip(CORNERS).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outline, CORNERS)
                    .clickable(role = Role.Button) { open(id) }.wrapContentHeight().padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
            )
        }
    }
}

/** A line of text with [link] in it, coloured to show that it can be tapped. */
@Composable
private fun linkIn(before: String, link: String, after: String = "") = buildAnnotatedString {
    append(before)
    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)) { append(link) }
    append(after)
}

@Composable
private fun Greenlights(lines: List<String>, base: Trick?, open: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (base != null) Text(
        linkIn("Like ", base.name, ", but:"),
        Modifier.fillMaxWidth().clickable(role = Role.Button) { open(base.id) }.heightIn(min = 48.dp).wrapContentHeight(Alignment.Top).padding(horizontal = EDGE, vertical = 6.dp),
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
    )
    lines.forEachIndexed { i, line ->
        Row(Modifier.padding(horizontal = EDGE, vertical = 6.dp)) {
            Text(
                "${i + 1}", Modifier.widthIn(min = 28.dp),
                color = colors.primary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge,
            )
            Text(line, color = colors.onBackground, style = MaterialTheme.typography.bodyLarge)
        }
    }
    if (lines.isEmpty()) Quiet("None. Tap Edit to add yours.", Modifier.padding(horizontal = EDGE, vertical = 6.dp))
}

@Composable
private fun Tutorials(trick: Trick, taught: Trick?, watch: (Tutorial) -> Unit) {
    if (taught == null) return Quiet("None found.", Modifier.padding(horizontal = EDGE, vertical = 6.dp))
    if (taught != trick) Quiet("For ${taught.name}", Modifier.padding(horizontal = EDGE, vertical = 2.dp))
    for (video in taught.tutorials) Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Watch on YouTube", role = Role.Button) { watch(video) }.heightIn(min = 48.dp).padding(horizontal = EDGE, vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                video.channel + video.language?.let { " · $it" }.orEmpty(),
                color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                video.title,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Quiet("${video.seconds / 60}:%02d".format(video.seconds % 60))
    }
}

@Composable
private fun Credit(open: () -> Unit) = Text(
    linkIn("From ", "Loopkicks’ Tricktionary"),
    Modifier.padding(top = 12.dp).fillMaxWidth().clickable(onClickLabel = "Open the site", role = Role.Button, onClick = open)
        .heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = EDGE),
    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
)

private fun Context.openLink(link: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
} catch (e: ActivityNotFoundException) {
    Toast.makeText(this, "No app on this phone opens links", Toast.LENGTH_SHORT).show()
}
