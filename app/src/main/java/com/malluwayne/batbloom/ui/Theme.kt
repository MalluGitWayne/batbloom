package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Every design value lives in this file: colours, text sizes, spacing and corners.

/** The only text sizes. Difference comes from size and weight, not from colour. */
object Type {
    val caption = 12.sp
    val small = 14.sp
    val body = 16.sp
    val title = 20.sp
    val large = 34.sp
    val display = 56.sp
}

/** Distances: steps of 8, and 4 for fine details. */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 16.dp
    val l = 24.dp
    val xl = 32.dp
}

/** Corners: small things, buttons and groups, large cards and pictures. */
object Radius {
    val small = 8.dp
    val medium = 12.dp
    val large = 20.dp
}

/** On tablets and wide windows the content stays this wide, centred, instead of stretching. */
val ContentWidth = 560.dp

/** The colours of one theme: neutral greys, one accent for actions and what's selected, and orange for what's late. */
data class Palette(
    val accent: Color,
    /** Text on a filled accent button. */
    val onAccent: Color,
    val late: Color,
    val background: Color,
    val panel: Color,
    val muted: Color,
    val isLight: Boolean,
)

val DarkPalette = Palette(Color(0xFF9F9DFF), Color(0xFF12112E), Color(0xFFFFB340), Color(0xFF111113), Color(0xFF1E1E21), Color(0xFFA1A1A8), false)
val OledPalette = DarkPalette.copy(background = Color(0xFF000000), panel = Color(0xFF161618))
val LightPalette = Palette(Color(0xFF5856D6), Color(0xFFFFFFFF), Color(0xFFA65300), Color(0xFFF2F2F7), Color(0xFFFFFFFF), Color(0xFF636368), true)

val LocalPalette = androidx.compose.runtime.staticCompositionLocalOf { DarkPalette }

val Accent: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.accent
val Late: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.late
val Panel: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.panel
val Muted: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.muted

enum class ThemeMode(val label: String) { System("System"), Dark("Dark"), Oled("OLED black"), Light("Light") }

private fun darkScheme(p: Palette) = darkColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    primaryContainer = Color(0xFF2E2D4F),
    onPrimaryContainer = Color(0xFFE3E2FF),
    secondary = p.accent,
    onSecondary = p.onAccent,
    // Neutral: progress-bar tracks, the selected tab and chips stay quiet instead of tinted green.
    secondaryContainer = if (p.background == Color(0xFF000000)) Color(0xFF1C1C1E) else Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFF2F2F7),
    tertiary = p.late,
    onTertiary = Color(0xFF2A1E00),
    tertiaryContainer = Color(0xFF4A3A10),
    background = p.background,
    onBackground = Color(0xFFF2F2F7),
    surface = p.background,
    onSurface = Color(0xFFF2F2F7),
    surfaceVariant = if (p.background == Color(0xFF000000)) Color(0xFF1C1C1E) else Color(0xFF26262A),
    onSurfaceVariant = Color(0xFFC7C7CC),
    surfaceContainer = p.panel,
    surfaceContainerHigh = if (p.background == Color(0xFF000000)) Color(0xFF1C1C1E) else Color(0xFF26262A),
    surfaceContainerHighest = if (p.background == Color(0xFF000000)) Color(0xFF2C2C2E) else Color(0xFF323236),
    surfaceContainerLow = if (p.background == Color(0xFF000000)) Color(0xFF0A0A0B) else Color(0xFF161618),
    error = Color(0xFFFF6961),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF2C2C2E),
)

private fun lightScheme(p: Palette) = androidx.compose.material3.lightColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    primaryContainer = Color(0xFFE4E3FA),
    onPrimaryContainer = Color(0xFF2B2A7A),
    secondary = p.accent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA),
    onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = p.late,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE6B3),
    background = p.background,
    onBackground = Color(0xFF1C1C1E),
    surface = p.background,
    onSurface = Color(0xFF1C1C1E),
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = Color(0xFF48484A),
    surfaceContainer = p.panel,
    surfaceContainerHigh = Color(0xFFEFEFF4),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    surfaceContainerLow = Color(0xFFF9F9FB),
    error = Color(0xFFD70015),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFFC7C7CC),
    outlineVariant = Color(0xFFE5E5EA),
)

/** Resolves System to Dark or Light from the phone's setting. */
@Composable
fun resolvePalette(mode: ThemeMode): Palette = when (mode) {
    ThemeMode.Dark -> DarkPalette
    ThemeMode.Oled -> OledPalette
    ThemeMode.Light -> LightPalette
    ThemeMode.System -> if (androidx.compose.foundation.isSystemInDarkTheme()) DarkPalette else LightPalette
}

/** Material's own styles, brought down to the six sizes in [Type], set tight as on iOS. */
private val type = androidx.compose.material3.Typography().let { t ->
    fun androidx.compose.ui.text.TextStyle.at(
        size: androidx.compose.ui.unit.TextUnit, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Double = 0.0,
    ) = copy(fontSize = size, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp)
    val bold = FontWeight.Bold
    val semi = FontWeight.SemiBold
    t.copy(
        // The timer: digits of one width, so it doesn't wobble as it counts.
        displayLarge = t.displayLarge.at(Type.display, 64, spacing = -1.0).copy(fontFeatureSettings = "tnum"),
        displayMedium = t.displayMedium.at(Type.display, 64), displaySmall = t.displaySmall.at(Type.large, 41, bold, -0.5),
        headlineLarge = t.headlineLarge.at(Type.large, 41, bold, -0.5), headlineMedium = t.headlineMedium.at(Type.large, 41, bold, -0.5),
        headlineSmall = t.headlineSmall.at(Type.title, 26, semi),
        titleLarge = t.titleLarge.at(Type.title, 26, semi), titleMedium = t.titleMedium.at(Type.body, 22, semi), titleSmall = t.titleSmall.at(Type.small, 20, semi),
        bodyLarge = t.bodyLarge.at(Type.body, 24), bodyMedium = t.bodyMedium.at(Type.body, 24), bodySmall = t.bodySmall.at(Type.small, 20),
        labelLarge = t.labelLarge.at(Type.body, 22, semi), labelMedium = t.labelMedium.at(Type.caption, 16), labelSmall = t.labelSmall.at(Type.caption, 16),
    )
}

private val shapes = androidx.compose.material3.Shapes(
    extraSmall = RoundedCornerShape(Radius.small), small = RoundedCornerShape(Radius.small), medium = RoundedCornerShape(Radius.medium),
    large = RoundedCornerShape(Radius.large), extraLarge = RoundedCornerShape(Radius.large),
)

/** Inside Settings, titled cards fold up so the screen is a tidy list of sections. */
val LocalCollapsibleCards = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun BatbloomTheme(palette: Palette = DarkPalette, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = if (palette.isLight) lightScheme(palette) else darkScheme(palette), typography = type, shapes = shapes) {
            Surface(color = MaterialTheme.colorScheme.background, content = content)
        }
    }
}

// The title comes first so every call can read SectionCard("Title") { … }.
@Suppress("ModifierParameter")
@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    /** One line under the title (Settings shows what's inside a folded section here). */
    subtitle: String? = null,
    subtitleColor: Color? = null,
    /** An outline icon before the title. */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val collapsible = title != null && LocalCollapsibleCards.current
    val open = if (collapsible) OpenSections.open[title] ?: false else true
    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(Radius.large),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(Space.m), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Row(
                Modifier.fillMaxWidth().then(if (collapsible) Modifier.clickable { OpenSections.open[title!!] = !open } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) androidx.compose.material3.Icon(icon, null, tint = Muted, modifier = Modifier.padding(end = 12.dp).size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null && !(collapsible && open)) Text(subtitle, color = subtitleColor ?: Muted, fontSize = Type.small, maxLines = 1)
                }
                if (collapsible) {
                    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "chev")
                    androidx.compose.material3.Icon(
                        Lucide.Down, contentDescription = if (open) "Collapse" else "Expand",
                        tint = Muted, modifier = Modifier.rotate(turn),
                    )
                }
            }
            if (open) content()
        }
    }
}

@Composable
fun LabeledRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Muted)
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

/** Current time, refreshed every [periodMs]. */
@Composable
fun rememberNow(periodMs: Long = 1000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(periodMs - now % periodMs)
        }
    }
    return now
}

fun clock(ms: Long): String {
    val total = (ms.coerceAtLeast(0) + 999) / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun rupees(v: Double): String = "₹" + "%,.0f".format(v)

/** A small row of pill-shaped tabs. */
@Composable
fun PillTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainer).padding(3.dp),
    ) {
        labels.forEachIndexed { i, l ->
            Text(
                l, fontSize = Type.small,
                color = if (i == selected) MaterialTheme.colorScheme.onSurface else Muted,
                fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .background(if (i == selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .clickable { onSelect(i) }.padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

/** A titled part of a settings group: a thin line above, a small coloured heading. */
@Composable
fun SubSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
        Text(title, color = Accent, fontSize = Type.small, fontWeight = FontWeight.SemiBold)
        content()
    }
}

/** A status row: label, then a quiet "On" or a small fix button. */
@Composable
fun StatusRow(label: String, ok: Boolean, fixLabel: String, onFix: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        if (ok) Text("On", color = Muted)
        else androidx.compose.material3.FilledTonalButton(onFix) { Text(fixLabel, fontSize = Type.small) }
    }
}

/** Behind plant pictures: the night, in every theme, so pale petals stay visible. */
@Composable
fun Modifier.plantTile(): Modifier = this.background(com.malluwayne.batbloom.plants.NightColor)

/** Which titled Settings and Quit sections are open, kept while the app runs. */
object OpenSections {
    val open = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
}

/** The header of a summary card: a small icon and the name. */
@Composable
fun CardHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(icon, null, tint = Muted, modifier = Modifier.size(16.dp))
        Text(title, color = Muted, fontSize = Type.small, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
    }
}

/**
 * Goes up each time the screen comes back to the front: permission and battery checks re-run after you return
 * from Android's settings, instead of polling on a clock.
 */
@Composable
fun rememberResumeCount(): Long {
    var count by remember { mutableLongStateOf(0L) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) count++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return count
}

/** The small grey arrow at the end of a row that opens something. */
@Composable
fun Chevron() = androidx.compose.material3.Icon(
    Lucide.Right, null, tint = Muted, modifier = Modifier.size(22.dp),
)

/** A text link inside a card, starting flush with the card's text (a plain TextButton is indented by its padding). */
@Composable
fun CardLink(onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    androidx.compose.material3.TextButton(onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), content = content)

/** "‹ Medications": the way back at the top of a sub-screen. */
@Composable
fun BackLink(label: String, onBack: () -> Unit) =
    androidx.compose.material3.TextButton(onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 0.dp, end = 12.dp)) {
        androidx.compose.material3.Icon(Lucide.Left, null)
        Text(label)
    }
