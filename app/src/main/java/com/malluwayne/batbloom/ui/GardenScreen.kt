package com.malluwayne.batbloom.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Trouble
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.data.Status
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.plants.PlantArt
import com.malluwayne.batbloom.plants.PlantCatalog
import com.malluwayne.batbloom.stats.Stats
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.launch

@Composable
fun GardenScreen(modifier: Modifier, header: @Composable () -> Unit) {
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
    val fmt = remember { DateTimeFormatter.ofPattern("d MMM, h:mm a") }
    var confirmClear by remember { mutableStateOf<Int?>(null) }
    var removeOne by remember { mutableStateOf<Long?>(null) }
    var mistake by remember { mutableStateOf<com.malluwayne.batbloom.data.SessionEntity?>(null) }
    var addPast by remember { mutableStateOf(false) }
    if (addPast) AddPastSessionSheet { addPast = false }
    val scope = rememberCoroutineScope()
    val repo = BatbloomApp.instance.repo
    confirmClear?.let { n ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            title = { Text("Clear wilted plants?") },
            text = { Text("Removes $n wilted plant${if (n == 1) "" else "s"} from your garden and stats. Your blooms stay.") },
            confirmButton = { TextButton({ confirmClear = null; scope.launch { Trouble.guard(BatbloomApp.instance, Trouble.SESSION) { repo.clearWilted() } } }) { Text("Clear") } },
            dismissButton = { TextButton({ confirmClear = null }) { Text("Cancel") } },
        )
    }
    removeOne?.let { id ->
        AlertDialog(
            onDismissRequest = { removeOne = null },
            title = { Text("Remove this wilted plant?") },
            text = { Text("It disappears from your garden and stats.") },
            confirmButton = { TextButton({ removeOne = null; scope.launch { Trouble.guard(BatbloomApp.instance, Trouble.SESSION) { repo.removeWilted(id) } } }) { Text("Remove") } },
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
                        Trouble.guard(BatbloomApp.instance, Trouble.SESSION) { repo.countInterrupted(id, m) }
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
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (bigText()) 150.dp else 104.dp),
            modifier = Modifier.widthIn(max = ContentWidth + Space.xl).fillMaxSize(),
            contentPadding = PaddingValues(Space.m),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { header() }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    val blooms = shown.count { it.status == Status.DONE }
                    val wilted = sessions.count { it.status == Status.FAILED }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$blooms bloomed · ${shown.size - blooms} wilted", color = Muted, modifier = Modifier.weight(1f))
                        Box {
                            var menu by remember { mutableStateOf(false) }
                            IconButton({ menu = true }) { Icon(Lucide.More, "More") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Add a session") }, { menu = false; addPast = true })
                                if (wilted > 0) DropdownMenuItem({ Text("Clear wilted plants") }, { menu = false; confirmClear = wilted })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        listOf("All", "Today", "This week").forEachIndexed { i, l -> ChoiceChip(l, filter == i) { filter = i } }
                    }
                }
            }
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Empty(
                    when (filter) { 1 -> "No plants today."; 2 -> "No plants this week."; else -> "No plants yet. Finish a focus session to grow your first." },
                    "Grow a plant",
                ) { Nav.tab.value = TabIds.FOCUS }
            }
            items(shown, key = { it.id }) { s ->
                val ok = s.status == Status.DONE
                val cutOff = !ok && s.failReason == "interrupted"
                Column(
                    // A wilted plant can be tapped: to count a session that was cut off, or to remove it.
                    Modifier.clip(RoundedCornerShape(Radius.medium))
                        .then(if (ok) Modifier else Modifier.clickable { if (cutOff) mistake = s else removeOne = s.id }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(Radius.medium)).plantTile()) {
                        PlantArt(PlantCatalog.byId(s.plantId), 1f, !ok, Modifier.fillMaxSize().padding(Space.xs), animate = false)
                    }
                    Text(
                        "${s.plannedMinutes}m · ${s.subject ?: s.tag}", Modifier.padding(top = Space.xs),
                        fontSize = Type.caption, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(fmt.format(java.time.Instant.ofEpochMilli(s.startedAt).atZone(zone)), fontSize = Type.caption, color = Muted, textAlign = TextAlign.Center)
                    if (cutOff) Text("Cut off, tap to fix", fontSize = Type.caption, color = Late, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** The garden, its numbers and the awards: three views of one page. */
@Composable
fun GardenTab(modifier: Modifier) {
    val sub by Nav.garden.collectAsState()
    val header: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(Space.m)) {
            SubHeader("Garden", "Home") { Nav.tab.value = TabIds.HOME }
            Segments(listOf("Plants", "Stats", "Awards"), sub) { Nav.garden.value = it }
        }
    }
    when (sub) {
        1 -> StatsScreen(modifier, header)
        2 -> AchievementsScreen(modifier, header)
        else -> GardenScreen(modifier, header)
    }
}

/**
 * Adds a session you did without the timer (you forgot to start it): how long, what on, and when it ended. It's
 * saved as a normal bloom, so it counts in your stats, streak and garden.
 */
@Composable
fun AddPastSessionSheet(onClose: () -> Unit) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val zone = ZoneId.systemDefault()
    // Starts as what you're focusing on now, but is its own choice: it must not change what the next session is for.
    var tag by rememberSaveable { mutableStateOf(prefs.tag.value) }
    var subject by rememberSaveable { mutableStateOf(prefs.subject.value) }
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

    Sheet("Add a session", onClose, "Add $minutes min", onDone = {
        // Checked again now: the time may have been fine when it was picked.
        if (!future) {
            val m = minutes; val t = tag; val sub = subject.takeIf { tag == com.malluwayne.batbloom.data.Tags.FMGE }; val p = plant
            app.appScope.launch {
                Trouble.guard(app, Trouble.SESSION) { app.repo.addPastSession(end, m, t, sub, p) } ?: return@launch
                Notice.show("$m min added to your garden")
                com.malluwayne.batbloom.widget.BloomWidget.refresh(app)
                com.malluwayne.batbloom.quit.DoseAlarms.checkBadges(app)
            }
        }
        !future
    }) {
        Note("For focus time you did without starting the timer.")
        StepRow("Minutes", minutes, Rules.MIN_MINUTES, Rules.STOPWATCH_MAX_MINUTES, 5) { minutes = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Focus on", Modifier.weight(1f))
            TextButton({ pickWhat = true }) { Text(what) }
        }
        Segments(listOf("Today", "Yesterday"), if (yesterday) 1 else 0) { yesterday = it == 1 }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Ended at", Modifier.weight(1f))
            TextButton({ pickTime = true }) { Text(tf.format(time)) }
        }
        if (future) Text("That time hasn't come yet today.", color = MaterialTheme.colorScheme.error, fontSize = Type.small)
    }
    if (pickWhat) FocusOnSheet(tag, subject, { tag = it }, { subject = it }) { pickWhat = false }
    if (pickTime) TimeDialog(time, { pickTime = false }) { time = it }
}
