package com.malluwayne.batbloom.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The building blocks every screen shares.

/** A scrolling page: side margins, and no wider than [ContentWidth] on tablets. */
@Composable
fun Page(modifier: Modifier = Modifier, centred: Boolean = false, gap: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = if (centred) Alignment.Center else Alignment.TopCenter) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = Space.m),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = ContentWidth).fillMaxWidth(), Arrangement.spacedBy(gap), Alignment.CenterHorizontally, content = content,
            )
        }
    }
}

/** The one main action of a screen. */
@Composable
fun PrimaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(Radius.medium)) {
        Text(label, textAlign = TextAlign.Center)
    }
}

/** Two to four choices side by side, one of them chosen. */
@Composable
fun Segments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val box = modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.medium)).background(c.surfaceContainerHighest).padding(2.dp).selectableGroup()
    val item: @Composable (Int, String, Modifier) -> Unit = { i, l, m ->
        val on = i == selected
        Box(
            m.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                .background(if (!on) Color.Transparent else if (LocalPalette.current.isLight) c.surfaceContainer else Color(0xFF5A5A5F))
                .selectable(on, role = Role.Tab) { onSelect(i) }.padding(horizontal = Space.xs, vertical = Space.s),
            contentAlignment = Alignment.Center,
        ) {
            Text(l, style = MaterialTheme.typography.bodySmall, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, textAlign = TextAlign.Center)
        }
    }
    // With very large text the words no longer fit side by side, so they go under each other.
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) Column(box) { labels.forEachIndexed { i, l -> item(i, l, Modifier.fillMaxWidth()) } }
    else Row(box) { labels.forEachIndexed { i, l -> item(i, l, Modifier.weight(1f)) } }
}

/** Rows that belong together, on one quiet surface. Put a [RowLine] between them. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.large)).background(Panel), content = content)
}

@Composable
fun RowLine() = HorizontalDivider(Modifier.padding(start = Space.m), color = MaterialTheme.colorScheme.outlineVariant)

/** One line of a [Group]: what it is, its value, and an arrow because it opens something. */
@Composable
fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(start = Space.m, end = Space.s, top = Space.s, bottom = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        Text(value, Modifier.weight(1f), color = Muted, textAlign = TextAlign.End, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Chevron()
    }
}

/** A small choice among several; the chosen one is tinted with the accent. */
@Composable
fun ChoiceChip(label: String, chosen: Boolean, onClick: () -> Unit) = androidx.compose.material3.FilterChip(
    chosen, onClick, { Text(label, style = MaterialTheme.typography.bodySmall) },
    colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer, selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ),
)

/** One line of a [Group] that can be chosen; the chosen one has a tick. */
@Composable
fun ChoiceRow(label: String, chosen: Boolean, inset: Dp = Space.m, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = inset, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        if (chosen) Icon(Lucide.Check, null, tint = Accent, modifier = Modifier.size(20.dp))
    }
}

/** A page opened from a tab: the way back, its name, then its content. */
@Composable
fun SubPage(title: String, from: String, modifier: Modifier = Modifier, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Page(modifier, gap = Space.m) {
        Column(Modifier.fillMaxWidth()) {
            BackLink(from, onBack)
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        content()
    }
}

/** The large name of a tab, one quiet line under it, and at most a couple of actions. */
@Composable
fun ScreenHeader(title: String, subtitle: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        actions()
    }
}

/** One line of a [Group] that opens something: name, one line about it, and its main figure. */
@Composable
fun NavRow(
    title: String, subtitle: String? = null, value: String? = null, icon: ImageVector? = null, subtitleColor: Color = Muted, onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(start = Space.m, end = Space.s, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = Muted, modifier = Modifier.padding(end = Space.s).size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = subtitleColor, style = MaterialTheme.typography.bodySmall)
        }
        if (value != null) Text(value, fontWeight = FontWeight.SemiBold)
        Chevron()
    }
}

/** The name of a list, above it. */
@Composable
fun SectionTitle(text: String, color: Color = Color.Unspecified) =
    Text(text, Modifier.fillMaxWidth().padding(top = Space.s).semantics { heading() }, color = color, style = MaterialTheme.typography.titleMedium)

/** One line of a [Group] that only tells something. */
@Composable
fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = Space.m, vertical = Space.s), Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

/** Less, the value, more. */
@Composable
fun Steps(label: String, value: String, canLess: Boolean = true, canMore: Boolean = true, onLess: () -> Unit, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onLess, enabled = canLess) { Icon(Lucide.Minus, "Less, $label") }
        Text(value, Modifier.widthIn(min = 48.dp), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        IconButton(onMore, enabled = canMore) { Icon(Lucide.Plus, "More, $label") }
    }
}
