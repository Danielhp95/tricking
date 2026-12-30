package dev.dani.tricking.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// Caracole's colours. The background is also in res/values/colors.xml, which Android shows before the first frame.
private val light = lightColorScheme(
    primary = Color(0xFFB4441E), onPrimary = Color.White,
    primaryContainer = Color(0xFFF4E5DF), onPrimaryContainer = Color(0xFFB4441E), // whatever is picked or switched on
    secondary = Color(0xFFD33000), // a link in a line of text, more vivid than the buttons because grey words stand beside it
    tertiary = Color(0xFF7A4219), // the names over a list
    background = Color(0xFFF6F5F1), onBackground = Color(0xFF1D1C1A),
    surface = Color.White, onSurface = Color(0xFF1D1C1A),
    surfaceVariant = Color(0xFFF1EFEA), onSurfaceVariant = Color(0xFF645F57),
    outline = Color(0xFFCDC7BB), outlineVariant = Color(0xFFE3DFD6),
)
private val dark = darkColorScheme(
    primary = Color(0xFFF0895C), onPrimary = Color(0xFF1B0E07),
    primaryContainer = Color(0xFF3A2A23), onPrimaryContainer = Color(0xFFF0895C),
    secondary = Color(0xFFFF6A12),
    tertiary = Color(0xFFE3B48A),
    background = Color(0xFF131312), onBackground = Color(0xFFEDEBE7),
    surface = Color(0xFF1C1B1A), onSurface = Color(0xFFEDEBE7),
    surfaceVariant = Color(0xFF282725), onSurfaceVariant = Color(0xFFAAA59C),
    outline = Color(0xFF4B4844), outlineVariant = Color(0xFF34322F),
)

// Titles and cues break into even lines, so that no word is left alone on the last one.
private val type = Typography(
    headlineMedium = TextStyle(fontSize = 21.sp, lineHeight = 1.2.em, fontWeight = FontWeight.SemiBold, lineBreak = LineBreak.Heading),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, lineBreak = LineBreak.Heading),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, lineBreak = LineBreak.Heading),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, lineBreak = LineBreak.Heading),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = .07.em),
)

/** What a collection can be coloured with, by name: on a light page and on a dark one. */
private val collectionColors = listOf(
    Triple("Red", 0xFFC2303A, 0xFFF4727A), Triple("Amber", 0xFF946200, 0xFFF2BC4E), Triple("Lime", 0xFF5C7500, 0xFFB9D64C), Triple("Green", 0xFF1B7F45, 0xFF59CC82),
    Triple("Teal", 0xFF00776E, 0xFF43D0C4), Triple("Blue", 0xFF1D66C1, 0xFF62B0FF), Triple("Violet", 0xFF6B45C6, 0xFFB89CFF), Triple("Pink", 0xFFB5307E, 0xFFF78CC4),
)
val collectionColorNames = collectionColors.map { it.first }

/** The colour with this place in the list, on this page. One that is not there any more falls back to another. */
fun ColorScheme.ofCollection(color: Int): Color = collectionColors[color.mod(collectionColors.size)].let { (_, light, dark) -> Color(if (background.luminance() < .5f) dark else light) }

/** What a trick needs, on the graph: far from the orange of what it leads to. */
val ColorScheme.needed: Color get() = Color(if (background.luminance() < .5f) 0xFF5EB1F7 else 0xFF1E68B8)

/** The colours of a trick in 3D: skin, light cloth, dark cloth, orange, black, teal, sand, fur, gold, iron, crimson, a glow, hide, and last the line around it. tools/body.py counts them in this order. */
val ColorScheme.dyes: List<Color> get() = if (background.luminance() < .5f) night else day
private val day = listOf(0xFFC48F6A, 0xFFF3EEE4, 0xFF4A443D, 0xFFCB4E22, 0xFF2E2B28, 0xFF0B7C84, 0xFFC9B79C, 0xFF513B2D, 0xFFCB9734, 0xFF454A54, 0xFF96241E, 0xFFFFB820, 0xFFB5805F, 0xFF1D1C1A).map(::Color)
private val night = listOf(0xFFCB9871, 0xFFEAE4D8, 0xFF6C645B, 0xFFE8703F, 0xFF3A3733, 0xFF1B959D, 0xFFCDBC9F, 0xFF77573F, 0xFFDDAA48, 0xFF5F6572, 0xFFB93830, 0xFFFFC53A, 0xFFC08C6B, 0xFF0B0A0A).map(::Color)

@Composable
fun TrickingTheme(content: @Composable () -> Unit) =
    MaterialTheme(if (isSystemInDarkTheme()) dark else light, typography = type, content = content)

/** For what lies over a clip on the full screen. */
@Composable
fun WhiteOnBlack(content: @Composable () -> Unit) =
    MaterialTheme(dark.copy(onSurfaceVariant = Color.White, outline = Color(0x80FFFFFF)), typography = type, content = content)
