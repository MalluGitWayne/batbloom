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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.launch

// The building blocks every screen shares.

/** A scrolling page: side margins, and no wider than [ContentWidth] on tablets. */
@Composable
fun Page(modifier: Modifier = Modifier, centred: Boolean = false, gap: Dp = 0.dp, scroll: androidx.compose.foundation.ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = if (centred) Alignment.Center else Alignment.TopCenter) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = Space.m, vertical = Space.m),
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

/** Whether the phone's text size is so large that things side by side should go under each other. */
@Composable
fun bigText(): Boolean = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f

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
    if (bigText()) Column(box) { labels.forEachIndexed { i, l -> item(i, l, Modifier.fillMaxWidth()) } }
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

/** A page opened from a tab: the way back, its name, then its content. [art] is a picture beside the name. */
@Composable
fun SubPage(
    title: String, from: String, modifier: Modifier = Modifier, subtitle: String? = null, art: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Page(modifier, gap = Space.m) {
        SubHeader(title, from, subtitle, art, actions, onBack)
        content()
    }
}

/** The top of a [SubPage], also for pages that scroll in their own way (long lists, the garden). */
@Composable
fun SubHeader(
    title: String, from: String, subtitle: String? = null, art: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}, onBack: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BackLink(from, onBack) }
            actions()
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            art?.invoke()
        }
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

/** One line of a [Group] that opens something (or, without [onClick], just says it): name, one line about it, and its main figure. */
@Composable
fun NavRow(
    title: String, subtitle: String? = null, value: String? = null, icon: ImageVector? = null, subtitleColor: Color = Muted, onClick: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(start = Space.m, end = if (onClick != null) Space.s else Space.m, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, tint = Muted, modifier = Modifier.padding(end = Space.s).size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = subtitleColor, style = MaterialTheme.typography.bodySmall)
        }
        if (value != null) Text(value, fontWeight = FontWeight.SemiBold)
        if (onClick != null) Chevron()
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

/** One line of a [Group] with a switch; the whole line can be tapped. */
@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = Space.m, vertical = Space.s),
        horizontalArrangement = Arrangement.spacedBy(Space.m), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, null)
    }
}

/** One line of a [Group] that does something here, instead of opening a page. */
@Composable
fun ActionRow(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = Space.m, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(label, color = if (enabled) Accent else Muted, fontWeight = FontWeight.SemiBold) }
}

/** One line of a [Group] with a number to turn up or down. */
@Composable
fun StepLine(label: String, value: String, canLess: Boolean = true, canMore: Boolean = true, onLess: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = Space.m, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Steps(label, value, canLess, canMore, onLess, onMore)
    }
}

/** A page with nothing on it yet: why, and the button that changes that. */
@Composable
fun Empty(text: String, action: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = Space.l), Arrangement.spacedBy(Space.m), Alignment.CenterHorizontally) {
        Text(text, color = Muted, textAlign = TextAlign.Center)
        PrimaryButton(action, onClick = onClick)
    }
}

/** A quiet explanation under a [Group] or a heading. */
@Composable
fun Note(text: String, color: Color = Muted) = Text(text, Modifier.fillMaxWidth(), color = color, style = MaterialTheme.typography.bodySmall)

/**
 * A short task or choice, from the bottom of the screen where the thumb is: its name, its content, and one button.
 * [onDone] says whether the sheet may close (false: something still has to be put right). [content] gets a way to close
 * it, for choices that need no button ([done] = null). [leave] is the way out at the top; null when everything is saved
 * as it's changed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onClose: () -> Unit, done: String? = "Done", leave: String? = "Cancel", onDone: () -> Boolean = { true }, content: @Composable ColumnScope.(() -> Unit) -> Unit) {
    // Opens fully: no half-open step.
    val state = androidx.compose.material3.rememberBottomSheetState(
        androidx.compose.material3.SheetValue.Hidden, setOf(androidx.compose.material3.SheetValue.Hidden, androidx.compose.material3.SheetValue.Expanded),
    )
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var closing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val close: () -> Unit = { if (!closing) { closing = true; scope.launch { state.hide() }.invokeOnCompletion { onClose() } } }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, sheetState = state) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.m).padding(bottom = Space.m), Arrangement.spacedBy(Space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (leave != null) TextButton(close) { Text(leave) }
            }
            // Scrolls when it's long; the button stays in reach.
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) { content(close) }
            // Once, however fast it's tapped.
            if (done != null) PrimaryButton(done) { if (!closing && onDone()) close() }
        }
    }
}

/** Asks for a time of day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(start: LocalTime, onClose: () -> Unit, onPick: (LocalTime) -> Unit) {
    val st = rememberTimePickerState(start.hour, start.minute, false)
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton({ onPick(LocalTime.of(st.hour, st.minute)); onClose() }) { Text("OK") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
        text = { TimePicker(st) },
    )
}

/** Asks for a day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(start: LocalDate, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val st = rememberDatePickerState(start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton({
                st.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onClose()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    ) { DatePicker(st) }
}
