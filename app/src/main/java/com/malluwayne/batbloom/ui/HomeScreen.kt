package com.malluwayne.batbloom.ui

import com.malluwayne.batbloom.focus.FocusEngine
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.plants.PlantCatalog
import com.malluwayne.batbloom.quit.Badges
import com.malluwayne.batbloom.quit.Doses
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
    val today = now.toLocalDate()
    val sessions by app.repo.sessions.collectAsState(emptyList())
    val badges by app.repo.badges.collectAsState(emptyList())
    val plant by prefs.selectedPlant.collectAsState()
    val medsOn by prefs.medsTab.collectAsState()
    val quitOn by prefs.quitTab.collectAsState()
    val examOn by prefs.examTab.collectAsState()
    val stats = remember(sessions, today) { Stats.compute(sessions, today, zone) }
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppLogo(36)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when (now.hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Good night" },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                )
                Text(DateTimeFormatter.ofPattern("EEEE, d MMMM").format(today), color = Muted, fontSize = 13.sp)
            }
            androidx.compose.material3.IconButton({ Nav.tab.value = TabIds.SETTINGS }) {
                androidx.compose.material3.Icon(Icons.Filled.Settings, "Settings", tint = Muted)
            }
        }
        UpdateBanner { Nav.tab.value = TabIds.SETTINGS }

        // Each card is a block; Settings > Home sets their order and which show.
        val cards: Map<String, @Composable () -> Unit> = mapOf(
            "focus" to {
            // Focus + garden: a card like the others, in Focus purple. The plant keeps a small night tile so its glow shows.
            val live by FocusEngine.state.collectAsState()
            SectionCard(modifier = Modifier.clickable { Nav.tab.value = TabIds.FOCUS }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        CardHeader("Focus", Icons.Filled.PlayArrow, TabAccent.Focus)
                        // A running timer, stopwatch or break shows here live; otherwise today's total.
                        if (live is FocusEngine.State.Running || live is FocusEngine.State.Break) HomeLiveSession(live) else {
                        Text(Rules.formatMinutes(stats.todayMinutes), fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
                        Text(
                            listOfNotNull(
                                if (stats.streakDays > 0) "${stats.streakDays}-day streak" else null,
                                "${stats.completed} bloom${if (stats.completed == 1) "" else "s"}",
                            ).joinToString(" \u00B7 "),
                            color = Muted, fontSize = 13.sp,
                        )
                        // Wraps with large text, rather than squeezing the second button.
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 10.dp),
                        ) {
                            val focus = TabAccent.Focus.color()
                            Button(
                                { Nav.tab.value = TabIds.FOCUS },
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = focus, contentColor = Color.White),
                            ) { Text("Start focus") }
                            androidx.compose.material3.OutlinedButton({ Nav.tab.value = TabIds.GARDEN; Nav.garden.value = 0 }) {
                                Text("Garden", color = focus)
                            }
                        }
                        }
                    }
                    Box(
                        Modifier.padding(start = 12.dp).width(84.dp).height(108.dp).clip(RoundedCornerShape(18.dp)).plantTile(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        val growing = live as? FocusEngine.State.Running
                        com.malluwayne.batbloom.plants.PlantArt(
                            PlantCatalog.byId(growing?.plantId ?: (live as? FocusEngine.State.Break)?.request?.plantId ?: plant),
                            if (growing != null) liveGrowth(growing) else 1f, false, Modifier.width(76.dp).height(100.dp), animate = false,
                        )
                    }
                }
            }

            },
            "meds" to {
            // Next dose
            if (medsOn) {
                val meds by remember { app.db.meds().all() }.collectAsState(emptyList())
                val since = remember(today) { today.atStartOfDay(zone).toInstant().toEpochMilli() }
                val logs by remember(today) { app.db.meds().logsSince(since, today.toString()) }.collectAsState(emptyList())
                val schedule by prefs.schedule.collectAsState()
                val courseLogs by app.repo.doses.collectAsState(emptyList())
                data class Due(val name: String, val detail: String, val at: java.time.LocalDateTime, val done: Boolean)
                val all = remember(meds, logs, schedule, courseLogs, today) {
                    val logged = com.malluwayne.batbloom.meds.DoseLogs(logs)
                    val cKeys = courseLogs.map { it.key }.toSet()
                    MedSchedule.dosesOn(meds, today).map { Due(it.med.name, MedSchedule.qtyLabel(it.med, it.qty), it.at, logged.of(it) != null) } +
                        schedule.slotsOn(today).map { Due("Varenicline", Doses.formatMg(it.mg), schedule.timeOf(it, zone).toLocalDateTime(), it.key in cKeys) }
                }.sortedBy { it.at }
                if (all.isNotEmpty()) {
                    val open = all.filter { !it.done }
                    val next = open.firstOrNull()
                    SectionCard(modifier = Modifier.clickable { Nav.tab.value = TabIds.MEDS }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                CardHeader("Medications", PillIcon, TabAccent.Meds)
                                if (next == null) Text("All ${all.size} doses logged today ✓", fontWeight = FontWeight.SemiBold, color = Teal)
                                else {
                                    val late = now.toLocalDateTime().isAfter(next.at.plusMinutes(60))
                                    Text((if (late) "Missed: " else "Next: ") + "${next.name} · ${next.detail}", fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${tf.format(next.at)} · ${all.count { it.done }} of ${all.size} logged today",
                                        color = if (late) Gold else Muted, fontSize = 13.sp,
                                    )
                                }
                            }
                            Chevron()
                        }
                        Meter(all.count { it.done }.toFloat() / all.size, TabAccent.Meds.color())
                    }
                }
            }

            },
            "quit" to {
            // Smoke-free
            if (quitOn) {
                val quit by prefs.quitDate.collectAsState()
                val quitTime by prefs.quitTime.collectAsState()
                val smoking by prefs.smoking.collectAsState()
                quit?.let { q ->
                    val start = q.atTime(quitTime).atZone(zone)
                    val p = QuitMath.progress(start, now, smoking.perDay, smoking.packSize, smoking.packPrice)
                    SectionCard(modifier = Modifier.clickable { Nav.tab.value = TabIds.QUIT }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                CardHeader("Smoke-free", Icons.Filled.Favorite, TabAccent.Quit)
                                if (p.sinceQuit.isNegative) Text(ChronoUnit.DAYS.between(today, q).let { d -> when { d <= 0 -> "Quit day is today"; d == 1L -> "Quit day is tomorrow"; else -> "Quit day in $d days" } }, fontWeight = FontWeight.SemiBold)
                                else {
                                    Text(QuitMath.formatDuration(p.sinceQuit), fontWeight = FontWeight.Bold, fontSize = 22.sp, color = TabAccent.Quit.color())
                                    Text("${rupees(p.moneySaved)} saved · ${p.notSmoked} not smoked", color = Muted, fontSize = 13.sp)
                                }
                            }
                            Chevron()
                        }
                    }
                }
            }

            },
            "exam" to {
            // Exam
            if (examOn) {
                val exam by prefs.examDate.collectAsState()
                val goal by prefs.dailyGoal.collectAsState()

                SectionCard(modifier = Modifier.clickable { Nav.tab.value = TabIds.EXAM }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            CardHeader("FMGE", BookIcon, TabAccent.Exam)
                            Text(
                                exam?.let { e -> ChronoUnit.DAYS.between(today, e).let { d -> if (d > 0) "$d day${if (d == 1L) "" else "s"} to go" else if (d == 0L) "Exam day!" else "Exam done" } } ?: "Set your exam date",
                                fontWeight = FontWeight.Bold, fontSize = 20.sp,
                            )
                            Text(
                                "${Rules.formatMinutes(stats.fmgeTodayMinutes)} of ${Rules.formatMinutes(goal)} today",
                                color = Muted, fontSize = 13.sp,
                            )
                        }
                        Chevron()
                    }
                    if (goal > 0) Meter((stats.fmgeTodayMinutes.toFloat() / goal).coerceAtMost(1f), TabAccent.Exam.color())
                }
            }

            },
            "awards" to {
            // Achievements
            val earned = badges.map { it.id }.filter { id -> Badges.all.any { it.id == id } }
            val latest = badges.filter { b -> Badges.all.any { it.id == b.id } }.maxByOrNull { it.earnedAt }?.let { Badges.byId(it.id) }
            SectionCard(modifier = Modifier.clickable { Nav.tab.value = TabIds.GARDEN; Nav.garden.value = 2 }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    latest?.let { Emblem(it, true, 56.dp) }
                    Column(Modifier.weight(1f).padding(start = if (latest != null) 12.dp else 0.dp)) {
                        CardHeader("Achievements", Icons.Filled.Star, TabAccent.Awards)
                        Text("${Badges.points(earned)} pts · ${earned.size} of ${Badges.all.size}", fontWeight = FontWeight.Bold)
                        latest?.let { Text("Latest: ${it.title}", color = Muted, fontSize = 13.sp) }
                    }
                    Chevron()
                }
            }
            },
        )
        val order by prefs.homeOrder.collectAsState()
        val hidden by prefs.homeHidden.collectAsState()
        HomeCards.ordered(order).filter { it !in hidden }.forEach { id -> androidx.compose.runtime.key(id) { cards[id]?.invoke() } }
        Spacer(Modifier.height(8.dp))
    }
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
    val focus = TabAccent.Focus.color()
    when (state) {
        is FocusEngine.State.Running -> {
            val sw = state.request.stopwatch
            Text(clock(if (sw) now - state.startAt else state.endAt - now), fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Text(
                listOfNotNull(
                    if (sw) "Stopwatch" else "Timer", state.tag, state.subject,
                    state.round?.let { "round $it of ${state.request.plan?.rounds}" },
                ).joinToString(" \u00B7 "),
                color = Muted, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            state.warningSeconds?.let {
                Text("Wilting: go back within ${it}s", color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        is FocusEngine.State.Break -> {
            Text(clock(state.endAt - now), fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            Text((if (state.long) "Long break" else "Short break") + " \u00B7 round ${state.nextRound} next", color = Muted, fontSize = 13.sp)
        }
        else -> Unit
    }
    Button(
        { Nav.tab.value = TabIds.FOCUS }, Modifier.padding(top = 10.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = focus, contentColor = Color.White),
    ) { Text("Open session") }
}

/** How grown the session's plant is right now (checked every 10 seconds: it changes slowly). */
@Composable
private fun liveGrowth(s: FocusEngine.State.Running): Float {
    val now = rememberNow(10_000) + FocusEngine.clockOffset
    return if (s.request.stopwatch) Rules.stopwatchGrowth(now - s.startAt) else Rules.progress(s.startAt, s.endAt, now)
}
