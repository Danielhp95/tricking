package dev.dani.tricking.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Catalogue
import dev.dani.tricking.R
import dev.dani.tricking.Trick
import dev.dani.tricking.Tutorial
import kotlin.math.roundToInt

@Composable
fun TrickScreen(trick: Trick, catalogue: Catalogue, greenlights: List<String>, open: (String) -> Unit, inGraph: () -> Unit, edit: () -> Unit, back: () -> Unit, bookmark: @Composable () -> Unit = {}) = Page(
    trick.name, dotted(trick.category, trick.group), back, action = {
        bookmark()
        IconTap(R.drawable.ic_graph, "See in graph", Modifier.padding(end = 6.dp), tap = inGraph)
    },
) {
    val context = LocalContext.current
    val text = Modifier.padding(horizontal = EDGE)
    if (trick.clip != null) ClipWithRow(trick.clip, "${trick.name} clip")
    else Quiet("Loopkicks has no working clip for this trick.", text.padding(vertical = 8.dp))
    if (trick.about.isNotEmpty()) Quiet(trick.about, text)
    if (trick.aka.isNotEmpty()) Quiet("Also: " + trick.aka.joinToString(", "), text.padding(top = 3.dp))
    LinksTo("Needs", trick.needs.map { it.name to it.id }, open)
    HeadingAnd("Greenlights", "Edit", edit)
    Greenlights(greenlights, catalogue.byId[trick.base], open)
    catalogue.taught(trick)?.let { taught -> Tutorials(taught, taught != trick, open) { context.openLink("https://www.youtube.com/watch?v=${it.id}") } }
    LinksTo("Leads to", catalogue.followUps(trick).map { it.name to it.id }, open)
    val site = "https://www.loopkickstricking.com/tricks/${trick.id}"
    LinkLine("From ", "Loopkicks", "Open the site", Modifier.padding(top = 8.dp), { context.copy(site) }) { context.openLink(site) }
}

/** After a [word], links to [tricks], given by name and id. Without any, the word is not there either. */
@Composable
private fun LinksTo(word: String, tricks: List<Pair<String, String?>>, open: (String) -> Unit) {
    if (tricks.isEmpty()) return
    val around = 7.dp // to the sides of each, for the finger's mark
    val low = Modifier.heightIn(min = 34.dp).wrapContentHeight().padding(horizontal = around)
    FlowRow(Modifier.padding(start = EDGE - around, end = EDGE - around, top = 8.dp)) {
        Quiet(word, low)
        for ((name, id) in tricks) {
            if (id == null) Quiet(name, low) // the site has no page for it
            else Text(
                name, Modifier.clip(CORNERS).clickable(role = Role.Button) { open(id) }.then(low),
                color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun Greenlights(lines: List<String>, base: Trick?, open: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (base != null) Text(
        linkIn("Like ", base.name, ", but:"),
        Modifier.fillMaxWidth().clickable(role = Role.Button) { open(base.id) }.heightIn(min = 34.dp).wrapContentHeight().padding(horizontal = EDGE, vertical = 3.dp),
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
    )
    lines.forEachIndexed { i, line ->
        Row(Modifier.padding(horizontal = EDGE, vertical = 3.dp)) {
            Text("${i + 1}", Modifier.widthIn(min = 22.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            Text(line, color = colors.onBackground, style = MaterialTheme.typography.bodyLarge)
        }
    }
    if (lines.isEmpty()) Quiet("None. Tap Edit to add yours.", Modifier.padding(horizontal = EDGE, vertical = 6.dp))
}

@Composable
private fun Tutorials(taught: Trick, borrowed: Boolean, open: (String) -> Unit, watch: (Tutorial) -> Unit) {
    val line = Modifier.fillMaxWidth().padding(top = 10.dp)
    val low = Modifier.heightIn(min = 36.dp).wrapContentHeight().padding(horizontal = EDGE)
    if (borrowed) Heading("Tutorials for ", line.clickable(onClickLabel = "Open the trick", role = Role.Button) { open(taught.id) }.then(low), link = taught.name)
    else Heading("Tutorials", line.then(low))
    val lines = LocalDensity.current.fontScale.roundToInt().coerceAtLeast(1) // large text takes two for what others read on one
    for (video in taught.tutorials) Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Watch on YouTube", role = Role.Button) { watch(video) }.heightIn(min = 48.dp).padding(horizontal = EDGE, vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                video.language?.let { dotted(video.channel, it) } ?: video.channel,
                color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge, maxLines = lines, overflow = TextOverflow.Ellipsis,
            )
            Text(
                video.title,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = lines, overflow = TextOverflow.Ellipsis,
            )
        }
        Quiet("${video.seconds / 60}:%02d".format(video.seconds % 60))
    }
}

private fun Context.copy(link: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", link))
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show() // later ones show it themselves
}

private fun Context.openLink(link: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
} catch (e: ActivityNotFoundException) {
    Toast.makeText(this, "No app on this phone opens links", Toast.LENGTH_SHORT).show()
}
