package com.malluwayne.batbloom.ui

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The app's own colours for one theme (accents tuned so they read on that background). */
data class Palette(
    val lavender: Color,
    val teal: Color,
    val gold: Color,
    val night: Color,
    val panel: Color,
    val muted: Color,
    val isLight: Boolean,
)

// Neutral greys like iOS's grouped lists: a plain background, cards one step lighter (or white), no borders.
// [lavender] is the accent: each tab swaps in its own colour (see TabAccent). Teal means done, gold means late.
val DarkPalette = Palette(Color(0xFF7D7AFF), Color(0xFF30D158), Color(0xFFFFB340), Color(0xFF111113), Color(0xFF1E1E21), Color(0xFF98989F), false)
val OledPalette = DarkPalette.copy(night = Color(0xFF000000), panel = Color(0xFF161618), muted = Color(0xFF8E8E93))
val LightPalette = Palette(Color(0xFF5856D6), Color(0xFF1F8A3A), Color(0xFFC46A00), Color(0xFFF2F2F7), Color(0xFFFFFFFF), Color(0xFF6E6E73), true)

/**
 * Each part of the app has its own colour, the way Apple's apps do: buttons, switches, charts and headers on that
 * tab take it. Dark themes get the brighter shade, Light the deeper one so text stays readable on white.
 */
enum class TabAccent(val dark: Color, val light: Color) {
    Home(Color(0xFF7D7AFF), Color(0xFF5856D6)),      // indigo
    Focus(Color(0xFFBF5AF2), Color(0xFF9A3BC4)),     // purple
    Exam(Color(0xFF0A84FF), Color(0xFF0066D6)),      // blue
    Quit(Color(0xFF30D158), Color(0xFF1F8A3A)),      // green
    Meds(Color(0xFF64D2FF), Color(0xFF0A7FB0)),      // cyan
    Awards(Color(0xFFFF9F0A), Color(0xFFC25700)),    // orange
    Settings(Color(0xFF8E8E93), Color(0xFF6E6E73)),  // grey
    ;
    @Composable @androidx.compose.runtime.ReadOnlyComposable
    fun color(): Color = if (LocalPalette.current.isLight) light else dark
}

/** Runs [content] in a tab's colour: the accent, primary buttons, switches and selection all follow it. */
@Composable
fun TabTheme(accent: TabAccent, content: @Composable () -> Unit) {
    val base = LocalPalette.current
    val a = if (base.isLight) accent.light else accent.dark
    // Settings stays grey, but its switches and buttons keep iOS's blue so they still look tappable.
    val action = if (accent == TabAccent.Settings) TabAccent.Exam.let { if (base.isLight) it.light else it.dark } else a
    val onAction = if (action.luminance() > 0.45f) Color(0xFF0B0B0F) else Color.White
    val scheme = MaterialTheme.colorScheme
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides base.copy(lavender = action)) {
        MaterialTheme(
            colorScheme = scheme.copy(
                primary = action, onPrimary = onAction,
                primaryContainer = action.copy(alpha = if (base.isLight) 0.14f else 0.22f).compositeOver(scheme.surfaceContainer),
                onPrimaryContainer = action,
            ),
            typography = MaterialTheme.typography, content = content,
        )
    }
}

val LocalPalette = androidx.compose.runtime.staticCompositionLocalOf { DarkPalette }

val Lavender: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.lavender
val Teal: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.teal
val Gold: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.gold
val Night: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.night
val Panel: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.panel
val Muted: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalPalette.current.muted

enum class ThemeMode(val label: String) { System("System"), Dark("Dark"), Oled("OLED black"), Light("Light") }

private fun darkScheme(p: Palette) = darkColorScheme(
    primary = p.lavender,
    onPrimary = Color(0xFF0B0B0F),
    primaryContainer = Color(0xFF3A2C6B),
    onPrimaryContainer = Color(0xFFE9E0FF),
    secondary = p.teal,
    onSecondary = Color(0xFF00332C),
    // Neutral: progress-bar tracks, the selected tab and chips stay quiet instead of tinted green.
    secondaryContainer = if (p.night == Color(0xFF000000)) Color(0xFF1C1C1E) else Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFF2F2F7),
    tertiary = p.gold,
    onTertiary = Color(0xFF2A1E00),
    tertiaryContainer = Color(0xFF4A3A10),
    background = p.night,
    onBackground = Color(0xFFF2F2F7),
    surface = p.night,
    onSurface = Color(0xFFF2F2F7),
    surfaceVariant = if (p.night == Color(0xFF000000)) Color(0xFF1C1C1E) else Color(0xFF26262A),
    onSurfaceVariant = Color(0xFFC7C7CC),
    surfaceContainer = p.panel,
    surfaceContainerHigh = if (p.night == Color(0xFF000000)) Color(0xFF1C1C1E) else Color(0xFF26262A),
    surfaceContainerHighest = if (p.night == Color(0xFF000000)) Color(0xFF2C2C2E) else Color(0xFF323236),
    surfaceContainerLow = if (p.night == Color(0xFF000000)) Color(0xFF0A0A0B) else Color(0xFF161618),
    error = Color(0xFFFF6961),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF48484A),
    outlineVariant = Color(0xFF2C2C2E),
)

private fun lightScheme(p: Palette) = androidx.compose.material3.lightColorScheme(
    primary = p.lavender,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6DEFF),
    onPrimaryContainer = Color(0xFF21005D),
    secondary = p.teal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5EA),
    onSecondaryContainer = Color(0xFF1C1C1E),
    tertiary = p.gold,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE6B3),
    background = p.night,
    onBackground = Color(0xFF1C1C1E),
    surface = p.night,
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

private val type = androidx.compose.material3.Typography().let { t ->
    // Android's default styles space letters out; every style is set tight here, as on iOS.
    fun androidx.compose.ui.text.TextStyle.tight() = copy(letterSpacing = 0.sp)
    t.copy(
        displayLarge = t.displayLarge.tight(), displayMedium = t.displayMedium.tight(), displaySmall = t.displaySmall.tight(),
        headlineLarge = t.headlineLarge.tight(),
        headlineMedium = t.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.tight(),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = t.titleSmall.tight(),
        bodyLarge = t.bodyLarge.tight(),
        bodyMedium = t.bodyMedium.copy(lineHeight = 20.sp, letterSpacing = 0.sp),
        bodySmall = t.bodySmall.tight(),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelMedium = t.labelMedium.tight(), labelSmall = t.labelSmall.tight(),
    )
}

/** Inside Settings, titled cards fold up so the screen is a tidy list of sections. */
val LocalCollapsibleCards = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun BatbloomTheme(palette: Palette = DarkPalette, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = if (palette.isLight) lightScheme(palette) else darkScheme(palette), typography = type) {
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
    /** A small white symbol on a coloured rounded square before the title, like iOS Settings rows. */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val collapsible = title != null && LocalCollapsibleCards.current
    val open = if (collapsible) OpenSections.open[title] ?: false else true
    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Row(
                Modifier.fillMaxWidth().then(if (collapsible) Modifier.clickable { OpenSections.open[title!!] = !open } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    androidx.compose.foundation.layout.Box(
                        Modifier.padding(end = 12.dp).size(30.dp).clip(RoundedCornerShape(8.dp)).background(iconColor ?: Lavender),
                        contentAlignment = Alignment.Center,
                    ) { androidx.compose.material3.Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null && !(collapsible && open)) Text(subtitle, color = subtitleColor ?: Muted, fontSize = 13.sp, maxLines = 1)
                }
                if (collapsible) {
                    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "chev")
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown, contentDescription = if (open) "Collapse" else "Expand",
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
                l, fontSize = 13.sp,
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
        Text(title, color = Lavender, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

/** A status row: label, then "On" in teal or a small fix button. */
@Composable
fun StatusRow(label: String, ok: Boolean, fixLabel: String, onFix: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        if (ok) Text("On", color = Teal, fontWeight = FontWeight.SemiBold)
        else androidx.compose.material3.FilledTonalButton(onFix) { Text(fixLabel, fontSize = 13.sp) }
    }
}

/** Behind small plant pictures: a dark night tile in every theme, so the glow and pale petals stay visible. */
@Composable
fun Modifier.plantTile(): Modifier = this.background(
    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF141A38), Color(0xFF221B3D))),
)

/** Which titled Settings and Quit sections are open, kept while the app runs. */
object OpenSections {
    val open = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
}

/** The header of a summary card: a small symbol and the name, both in that area's colour (Health-app style). */
@Composable
fun CardHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: TabAccent) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(icon, null, tint = accent.color(), modifier = Modifier.size(15.dp))
        Text(title, color = accent.color(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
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
    Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Muted, modifier = Modifier.size(22.dp),
)

/** A text link inside a card, starting flush with the card's text (a plain TextButton is indented by its padding). */
@Composable
fun CardLink(onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    androidx.compose.material3.TextButton(onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), content = content)

/** "‹ Medications": the way back at the top of a sub-screen. */
@Composable
fun BackLink(label: String, onBack: () -> Unit) =
    androidx.compose.material3.TextButton(onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 0.dp, end = 12.dp)) {
        androidx.compose.material3.Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null)
        Text(label)
    }
