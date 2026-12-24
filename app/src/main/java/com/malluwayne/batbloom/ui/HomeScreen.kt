package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.focus.FocusEngine
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.plants.PlantCatalog
import com.malluwayne.batbloom.quit.Badges
import com.malluwayne.batbloom.quit.QuitMath
import com.malluwayne.batbloom.stats.Stats
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Tab numbers (fixed; see MainActivity's Tab). */
object TabIds {
    const val HOME = 6
    const val FOCUS = 0
    const val GARDEN = 1
    const val QUIT = 2
    const val MEDS = 3
    const val SETTINGS = 4
    const val EXAM = 5
}

/** Today at a glance: focus, the next dose, smoke-free time, the exam and achievements. Each card opens its tab. */
@Composable
fun HomeScreen(modifier: Modifier) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val zone = ZoneId.systemDefault()
    val nowMs = rememberNow(30_000)
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val today = rememberToday()
    val sessions by app.repo.sessions.collectAsState(emptyList())
    val badges by app.repo.badges.collectAsState(emptyList())
    val medsOn by prefs.medsTab.collectAsState()
    val quitOn by prefs.quitTab.collectAsState()
    val examOn by prefs.examTab.collectAsState()
    val stats = remember(sessions, today, zone) { Stats.compute(sessions, today, zone) }
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }

    // Each part is a block; Settings > Home sets their order and which show.
    val rows: Map<String, @Composable () -> Unit> = buildMap {
        // The next dose
        if (medsOn) {
            val meds by remember { app.db.meds().all() }.collectAsState(emptyList())
            val since = remember(today, zone) { today.atStartOfDay(zone).toInstant().toEpochMilli() }
            val logs by remember(today) { app.db.meds().logsSince(since, today.toString()) }.collectAsState(emptyList())
            val schedule by prefs.schedule.collectAsState()
            val courseLogs by app.repo.doses.collectAsState(emptyList())
            data class Due(val name: String, val at: java.time.LocalDateTime, val done: Boolean)
            val all = remember(meds, logs, schedule, courseLogs, today, zone) {
                val logged = com.malluwayne.batbloom.meds.DoseLogs(logs)
                val cKeys = courseLogs.map { it.key }.toSet()
                MedSchedule.dosesOn(meds, today).map { Due(it.med.name, it.at, logged.of(it) != null) } +
                    schedule.slotsOn(today).map { Due("Varenicline", schedule.timeOf(it, zone).toLocalDateTime(), it.key in cKeys) }
            }.sortedBy { it.at }
            if (all.isNotEmpty()) put("meds") {
                val next = all.firstOrNull { !it.done }
                val late = next != null && now.toLocalDateTime().isAfter(next.at.plusMinutes(60))
                NavRow(
                    "Medications", if (next == null) "All logged today" else (if (late) "Missed: " else "Next: ") + "${next.name}, ${tf.format(next.at)}",
                    "${all.count { it.done }} of ${all.size}", Lucide.Pill, if (late) Late else Muted,
                ) { Nav.tab.value = TabIds.MEDS }
            }
        }
        // Smoke-free
        val quit by prefs.quitDate.collectAsState()
        val quitTime by prefs.quitTime.collectAsState()
        val smoking by prefs.smoking.collectAsState()
        quit?.takeIf { quitOn }?.let { q ->
            put("quit") {
                val p = QuitMath.progress(q.atTime(quitTime).atZone(zone), now, smoking.perDay, smoking.packSize, smoking.packPrice)
                if (p.sinceQuit.isNegative) NavRow(
                    "Smoke-free", ChronoUnit.DAYS.between(today, q).let { d -> when { d <= 0 -> "Quit day is today"; d == 1L -> "Quit day is tomorrow"; else -> "Quit day in $d days" } },
                    icon = Lucide.SmokeFree,
                ) { Nav.tab.value = TabIds.QUIT }
                else NavRow("Smoke-free", "${rupees(p.moneySaved)} saved", QuitMath.formatDuration(p.sinceQuit), Lucide.SmokeFree) { Nav.tab.value = TabIds.QUIT }
            }
        }
        // Exam
        if (examOn) put("exam") {
            val exam by prefs.examDate.collectAsState()
            val goal by prefs.dailyGoal.collectAsState()
            NavRow(
                "FMGE", "${Rules.formatMinutes(stats.fmgeTodayMinutes)} of ${Rules.formatMinutes(goal)} today",
                exam?.let { e -> ChronoUnit.DAYS.between(today, e).let { d -> if (d > 0) "$d day${if (d == 1L) "" else "s"}" else if (d == 0L) "Today" else "Done" } } ?: "Set date",
                Lucide.Book,
            ) { Nav.tab.value = TabIds.EXAM }
        }
        put("awards") {
            val earned = badges.map { it.id }.filter { id -> Badges.all.any { it.id == id } }
            val latest = badges.filter { b -> Badges.all.any { it.id == b.id } }.maxByOrNull { it.earnedAt }?.let { Badges.byId(it.id) }
            NavRow("Achievements", latest?.let { "Latest: ${it.title}" }, "${earned.size} of ${Badges.all.size}", Lucide.Award) {
                Nav.tab.value = TabIds.GARDEN; Nav.garden.value = 2
            }
        }
    }

    Page(modifier, gap = Space.m) {
        ScreenHeader(
            when (now.hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Good night" },
            DateTimeFormatter.ofPattern("EEEE, d MMMM").format(today),
        ) { IconButton({ Nav.settingsPage.value = null; Nav.tab.value = TabIds.SETTINGS }) { Icon(Lucide.Settings, "Settings") } }
        UpdateBanner { Nav.settingsPage.value = SettingsPage.Updates; Nav.tab.value = TabIds.SETTINGS }

        val order by prefs.homeOrder.collectAsState()
        val hidden by prefs.homeHidden.collectAsState()
        val shown = HomeCards.ordered(order).filter { it !in hidden && (it == "focus" || it in rows) }
        // Focus is a card of its own; everything else is one list, above or below it as ordered.
        val at = shown.indexOf("focus")
        if (at > 0) Group { shown.take(at).forEachIndexed { i, id -> if (i > 0) RowLine(); rows[id]?.invoke() } }
        if (at >= 0) FocusCard(stats)
        Group {
            shown.drop(at + 1).forEach { id -> rows[id]?.invoke(); RowLine() }
            NavRow("Garden", null, "${stats.completed} bloom${if (stats.completed == 1) "" else "s"}", Lucide.Sprout) {
                Nav.tab.value = TabIds.GARDEN; Nav.garden.value = 0
            }
        }
    }
}

/** Today's focus and the one main button. A running timer, stopwatch or break shows here live. */
@Composable
private fun FocusCard(stats: com.malluwayne.batbloom.stats.StatsSummary) {
    val plant by BatbloomApp.instance.prefs.selectedPlant.collectAsState()
    val live by FocusEngine.state.collectAsState()
    val growing = live as? FocusEngine.State.Running
    val on = growing != null || live is FocusEngine.State.Break
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (on) HomeLiveSession(live) else {
                    Text("Focused today", color = Muted, style = MaterialTheme.typography.bodySmall)
                    Text(Rules.formatMinutes(stats.todayMinutes), style = MaterialTheme.typography.headlineMedium)
                    if (stats.streakDays > 0) Text("${stats.streakDays}-day streak", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Box(Modifier.padding(start = 12.dp).size(88.dp).clip(RoundedCornerShape(Radius.medium)).plantTile(), contentAlignment = Alignment.BottomCenter) {
                com.malluwayne.batbloom.plants.PlantArt(
                    PlantCatalog.byId(growing?.plantId ?: (live as? FocusEngine.State.Break)?.request?.plantId ?: plant),
                    if (growing != null) liveGrowth(growing) else 1f, false, Modifier.fillMaxSize(), animate = false,
                )
            }
        }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        when {
            on -> PrimaryButton("Open session") { Nav.tab.value = TabIds.FOCUS }
            live is FocusEngine.State.Finished -> PrimaryButton("See how it went") { Nav.tab.value = TabIds.FOCUS }
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                PrimaryButton("Start focus") { com.malluwayne.batbloom.Starter.startAndShow(ctx) }
                // What it starts, and the way to change it.
                androidx.compose.material3.TextButton({ Nav.tab.value = TabIds.FOCUS }) {
                    Text(startLabel(), color = Muted, fontWeight = FontWeight.Normal, style = MaterialTheme.typography.bodySmall)
                    Icon(Lucide.Right, "Change", tint = Muted, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** What "Start" starts now, from the choices on the Focus tab. */
@Composable
internal fun startLabel(): String {
    val p = BatbloomApp.instance.prefs
    val minutes by p.minutes.collectAsState()
    val tag by p.tag.collectAsState()
    val subject by p.subject.collectAsState()
    val pomodoro by p.pomodoro.collectAsState()
    val stopwatch by p.stopwatch.collectAsState()
    val plan by p.plan.collectAsState()
    return com.malluwayne.batbloom.Starter.label(minutes, tag, subject, pomodoro, stopwatch, plan)
}

/** Home's cards, in their default order, with the names Settings shows. */
object HomeCards {
    val all = listOf("focus" to "Focus", "meds" to "Medications", "quit" to "Smoke-free", "exam" to "FMGE", "awards" to "Achievements")

    /** The saved order, keeping only known cards and adding any new ones at the end. */
    fun ordered(saved: List<String>): List<String> {
        val ids = all.map { it.first }
        return saved.filter { it in ids }.distinct() + ids.filter { it !in saved }
    }

    /** [ids] with the card at [i] moved one place up (-1) or down (+1). */
    fun move(ids: List<String>, i: Int, by: Int): List<String> {
        val j = i + by
        if (i !in ids.indices || j !in ids.indices) return ids
        return ids.toMutableList().apply { add(j, removeAt(i)) }
    }
}

/** The Focus card while a session is on: the timer counting, what it's for, and a way back to it. */
@Composable
private fun HomeLiveSession(state: FocusEngine.State) {
    val now = rememberNow() + FocusEngine.clockOffset
    when (state) {
        is FocusEngine.State.Running -> {
            val sw = state.request.stopwatch
            Text(clock(if (sw) now - state.startAt else state.endAt - now), style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"))
            Text(
                listOfNotNull(
                    if (sw) "Stopwatch" else "Timer", state.tag, state.subject,
                    state.round?.let { "round $it of ${state.request.plan?.rounds}" },
                ).joinToString(" \u00B7 "),
                color = Muted, fontSize = Type.small,
            )
            state.warningSeconds?.let {
                Text("Wilting: go back within ${it}s", color = MaterialTheme.colorScheme.error, fontSize = Type.small, fontWeight = FontWeight.SemiBold)
            }
        }
        is FocusEngine.State.Break -> {
            Text(clock(state.endAt - now), style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"))
            Text((if (state.long) "Long break" else "Short break") + " \u00B7 round ${state.nextRound} next", color = Muted, fontSize = Type.small)
        }
        else -> Unit
    }
}

/** How grown the session's plant is right now (checked every 10 seconds: it changes slowly). */
@Composable
private fun liveGrowth(s: FocusEngine.State.Running): Float {
    val now = rememberNow(10_000) + FocusEngine.clockOffset
    return if (s.request.stopwatch) Rules.stopwatchGrowth(now - s.startAt) else Rules.progress(s.startAt, s.endAt, now)
}
