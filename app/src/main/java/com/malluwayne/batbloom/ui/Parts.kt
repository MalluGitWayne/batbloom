package com.malluwayne.batbloom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The building blocks every screen shares.

/** A scrolling page: side margins, and no wider than [ContentWidth] on tablets. */
@Composable
fun Page(modifier: Modifier = Modifier, centred: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = if (centred) Alignment.Center else Alignment.TopCenter) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.m, vertical = Space.m),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = ContentWidth).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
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
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.medium)).background(Panel), content = content)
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
fun ChoiceRow(label: String, chosen: Boolean, inset: androidx.compose.ui.unit.Dp = Space.m, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(chosen, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = inset, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        if (chosen) Icon(Lucide.Check, null, tint = Accent, modifier = Modifier.size(20.dp))
    }
}
