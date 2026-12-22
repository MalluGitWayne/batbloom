@file:OptIn(ExperimentalFoundationApi::class)

package com.malluwayne.batbloom.ui

import com.malluwayne.batbloom.focus.Rules
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.Status
import com.malluwayne.batbloom.plants.PlantArt
import com.malluwayne.batbloom.plants.PlantCatalog
import com.malluwayne.batbloom.stats.Stats
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

@Composable
fun GardenScreen(modifier: Modifier) {
    val sessions by BatbloomApp.instance.repo.sessions.collectAsState(emptyList())
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val shown = remember(sessions, filter, today) {
        sessions.filter {
            val d = Stats.dayOf(it.startedAt, zone)
            when (filter) { 1 -> d == today; 2 -> !d.isBefore(weekStart); else -> true }
        }
    }
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM, HH:mm") }
    var confirmClear by remember { mutableStateOf<Int?>(null) }
    var removeOne by remember { mutableStateOf<Long?>(null) }
    var mistake by remember { mutableStateOf<com.malluwayne.batbloom.data.SessionEntity?>(null) }
    var addPast by remember { mutableStateOf(false) }
    if (addPast) AddPastSessionDialog { addPast = false }
    val scope = rememberCoroutineScope()
    val repo = BatbloomApp.instance.repo
    confirmClear?.let { n ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text("Clear wilted plants?") },
            text = { Text("Removes $n wilted plant${if (n == 1) "" else "s"} from your garden and stats. Your blooms stay.") },
            confirmButton = { TextButton({ confirmClear = null; scope.launch { repo.clearWilted() } }) { Text("Clear") } },
            dismissButton = { TextButton({ confirmClear = null }) { Text("Cancel") } },
        )
    }
    removeOne?.let { id ->
        AlertDialog(
            onDismissRequest = { removeOne = null },
            title = { Text("Remove this wilted plant?") },
            text = { Text("It disappears from your garden and stats.") },
            confirmButton = { TextButton({ removeOne = null; scope.launch { repo.removeWilted(id) } }) { Text("Remove") } },
            dismissButton = { TextButton({ removeOne = null }) { Text("Cancel") } },
        )
    }
    mistake?.let { s ->
        // How long the session was meant to be is the most it can count for; stopwatch rows have no set length.
        val max = s.plannedMinutes.coerceIn(Rules.MIN_MINUTES, Rules.STOPWATCH_MAX_MINUTES)
        var minutes by remember(s.id) { mutableIntStateOf(max.coerceAtMost(25)) }
        AlertDialog(
            onDismissRequest = { mistake = null },
            title = { Text("This session was cut off") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Batbloom was closed or the phone restarted before it finished. If that was a mistake, count the minutes you did focus.", color = Muted, fontSize = Type.small)
                    StepRow("Minutes focused", minutes, Rules.MIN_MINUTES, max, 5) { minutes = it }
                }
            },
            confirmButton = {
                TextButton({
                    val id = s.id; val m = minutes
                    mistake = null
                    scope.launch {
                        repo.countInterrupted(id, m)
                        com.malluwayne.batbloom.widget.BloomWidget.refresh(BatbloomApp.instance)
                        com.malluwayne.batbloom.quit.DoseAlarms.checkBadges(BatbloomApp.instance)
                    }
                }) { Text("Count $minutes min") }
            },
            dismissButton = {
                Row {
                    TextButton({ val id = s.id; mistake = null; removeOne = id }) { Text("Remove") }
                    TextButton({ mistake = null }) { Text("Cancel") }
                }
            },
        )
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val blooms = shown.count { it.status == Status.DONE }
                val wilted = sessions.count { it.status == Status.FAILED }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$blooms bloomed · ${shown.size - blooms} wilted", color = Muted, modifier = Modifier.weight(1f))
                    androidx.compose.material3.TextButton({ addPast = true }) { Text("+ Add") }
                    if (wilted > 0) androidx.compose.material3.TextButton({ confirmClear = wilted }) { Text("Clear wilted") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("All", "Today", "This week").forEachIndexed { i, l -> FilterChip(filter == i, { filter = i }, { Text(l) }) }
                }
            }
        }
        if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "No plants yet.",
                color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp),
            )
        }
        items(shown, key = { it.id }) { s ->
            val ok = s.status == Status.DONE
            Column(
                Modifier.clip(RoundedCornerShape(Radius.medium)).background(Panel)
                    .combinedClickable(
                        onClick = { if (!ok && s.failReason == "interrupted") mistake = s },
                        onLongClick = { if (!ok) { if (s.failReason == "interrupted") mistake = s else removeOne = s.id } },
                    )
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(Radius.medium)).plantTile()) {
                    PlantArt(PlantCatalog.byId(s.plantId), 1f, !ok, Modifier.fillMaxSize(), animate = false)
                }
                Text("${s.plannedMinutes}m · ${s.tag}", fontSize = Type.caption, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                s.subject?.let { Text(it, fontSize = Type.caption, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Text(fmt.format(java.time.Instant.ofEpochMilli(s.startedAt).atZone(zone)), fontSize = Type.caption, color = Muted)
                if (!ok && s.failReason == "interrupted") Text("Cut off \u00B7 tap to fix", fontSize = Type.caption, color = Late)
            }
        }
    }
}

/** Garden and Stats share one tab, switched at the top. */
@Composable
fun GardenTab(modifier: Modifier) {
    val sub by com.malluwayne.batbloom.Nav.garden.collectAsState()
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(listOf("Garden", "Stats", "Awards").getOrElse(sub) { "Garden" }, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            PillTabs(listOf("Garden", "Stats", "Awards"), sub) { com.malluwayne.batbloom.Nav.garden.value = it }
        }
        when (sub) {
            1 -> StatsScreen(Modifier.weight(1f))
            2 -> AchievementsScreen(Modifier.weight(1f))
            else -> GardenScreen(Modifier.weight(1f))
        }
    }
}

/**
 * Adds a session you did without the timer (you forgot to start it): how long, what on, and when it ended. It's
 * saved as a normal bloom, so it counts in your stats, streak and garden.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddPastSessionDialog(onClose: () -> Unit) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val zone = ZoneId.systemDefault()
    val tag by prefs.tag.collectAsState()
    val subject by prefs.subject.collectAsState()
    val plant by prefs.selectedPlant.collectAsState()
    var minutes by remember { mutableIntStateOf(prefs.minutes.value.coerceIn(Rules.MIN_MINUTES, Rules.STOPWATCH_MAX_MINUTES)) }
    var yesterday by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(java.time.LocalTime.now(zone).withSecond(0).withNano(0)) }
    var pickTime by remember { mutableStateOf(false) }
    var pickWhat by remember { mutableStateOf(false) }
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }
    val what = listOfNotNull(tag, subject.takeIf { tag == com.malluwayne.batbloom.data.Tags.FMGE }).joinToString(" \u00B7 ")
    val end = LocalDate.now(zone).minusDays(if (yesterday) 1 else 0).atTime(time).atZone(zone).toInstant().toEpochMilli()
    val future = end > System.currentTimeMillis()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add a session") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("For focus time you did without starting the timer.", color = Muted, fontSize = Type.small)
                StepRow("Minutes", minutes, Rules.MIN_MINUTES, Rules.STOPWATCH_MAX_MINUTES, 5) { minutes = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("What", Modifier.weight(1f), fontSize = Type.small)
                    androidx.compose.material3.TextButton({ pickWhat = true }) { Text("$what  \u203A") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ended", Modifier.weight(1f), fontSize = Type.small)
                    FilterChip(!yesterday, { yesterday = false }, { Text("Today") })
                    androidx.compose.foundation.layout.Spacer(Modifier.padding(start = 6.dp))
                    FilterChip(yesterday, { yesterday = true }, { Text("Yesterday") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("at", Modifier.weight(1f), fontSize = Type.small)
                    androidx.compose.material3.TextButton({ pickTime = true }) { Text(tf.format(time)) }
                }
                if (future) Text("That time hasn't come yet today.", color = androidx.compose.material3.MaterialTheme.colorScheme.error, fontSize = Type.caption)
            }
        },
        confirmButton = {
            TextButton({
                val m = minutes; val t = tag; val sub = subject.takeIf { tag == com.malluwayne.batbloom.data.Tags.FMGE }; val p = plant
                onClose()
                app.appScope.launch {
                    app.repo.addPastSession(end, m, t, sub, p)
                    com.malluwayne.batbloom.widget.BloomWidget.refresh(app)
                    com.malluwayne.batbloom.quit.DoseAlarms.checkBadges(app)
                }
            }, enabled = !future) { Text("Add $minutes min") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
    if (pickWhat) FocusOnDialog { pickWhat = false }
    if (pickTime) {
        val st = androidx.compose.material3.rememberTimePickerState(time.hour, time.minute, false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton({ time = java.time.LocalTime.of(st.hour, st.minute); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton({ pickTime = false }) { Text("Cancel") } },
            text = { androidx.compose.material3.TimePicker(st) },
        )
    }
}
