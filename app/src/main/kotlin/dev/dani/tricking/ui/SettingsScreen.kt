package dev.dani.tricking.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.dani.tricking.Figure
import dev.dani.tricking.Figures
import dev.dani.tricking.Outfit

/** What can be set: what the body wears in the tricks in 3D. */
@Composable
fun SettingsScreen(figures: Figures, back: () -> Unit) = Page("Settings", "", back) {
    val standing by produceState<Figure?>(null) { value = figures.standing() }
    Heading("Outfit", Modifier.padding(start = EDGE, top = 8.dp, bottom = 10.dp))
    val figure = standing ?: return@Page
    val outfits = figure.body.outfits
    val worn = figure.body.outfit(figures.outfit)
    BoxWithConstraints(Modifier.padding(horizontal = EDGE - 4.dp).selectableGroup()) {
        val beside = (maxWidth / (100.dp * LocalDensity.current.fontScale)).toInt().coerceIn(2, outfits.size)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in outfits.chunked(beside)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (outfit in row) Dressed(figure, outfit, outfit == worn, Modifier.weight(1f)) { figures.wear(outfit) }
                repeat(beside - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The body in an [outfit], to be chosen with a tap. */
@Composable
private fun Dressed(standing: Figure, outfit: Outfit, worn: Boolean, modifier: Modifier, wear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val player = remember(standing) { FigurePlayer(playing = false, look = Look(.35f, .08f, 1.06f)).apply { figure = standing } }
    Column(
        modifier.clip(CORNERS).background(colors.surfaceVariant).border(if (worn) 2.dp else 1.dp, if (worn) colors.primary else colors.outline, CORNERS)
            .selectable(worn, role = Role.RadioButton, onClick = wear).padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FigurePlayer.Picture(player, Modifier.fillMaxWidth().aspectRatio(.66f), outfit = outfit.name)
        Text(
            outfit.name, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp),
            color = if (worn) colors.primary else colors.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
        )
    }
}
