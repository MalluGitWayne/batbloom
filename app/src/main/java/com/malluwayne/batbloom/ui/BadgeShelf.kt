package com.malluwayne.batbloom.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.data.DoseLogEntity
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.SessionEntity
import com.malluwayne.batbloom.quit.Badge
import com.malluwayne.batbloom.quit.Badges
import com.malluwayne.batbloom.quit.DoseSchedule
import com.malluwayne.batbloom.quit.FocusFacts
import com.malluwayne.batbloom.quit.Tier
import com.malluwayne.batbloom.stats.Stats
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything the achievement views need, computed once. */
private class AchievementState(
    val earnedAt: Map<String, Long>,
    val schedule: DoseSchedule,
    val quit: LocalDate?,
    val today: LocalDate,
    val facts: FocusFacts,
) {
    fun progress(b: Badge): Pair<Int, Int>? = Badges.progress(b.id, today, schedule, quit, facts)
    fun ratio(b: Badge): Float? = progress(b)?.let { (h, t) -> h.toFloat() / t }
    val earnedIds get() = earnedAt.keys.filter { id -> Badges.all.any { it.id == id } }
}

@Composable
private fun rememberAchievements(
    earnedAt: Map<String, Long>, schedule: DoseSchedule, quit: LocalDate?, sessions: List<SessionEntity>, doses: List<DoseLogEntity>,
): AchievementState {
    val zone = ZoneId.systemDefault()
    val today = rememberToday()
    val app = BatbloomApp.instance
    val mcqTotal by app.prefs.mcqTotal.collectAsState()
    val tests by app.prefs.mockTests.collectAsState()
    val breathing by app.prefs.breathing.collectAsState()
    val extra by androidx.compose.runtime.produceState(Badges.Extra(), earnedAt, mcqTotal, tests, breathing, today) {
        value = app.repo.extraFacts(app.prefs, today)
    }
    return remember(earnedAt, schedule, quit, sessions, doses, today, zone, extra) {
        val st = Stats.compute(sessions, today, zone)
        val taken = doses.filter { it.status == DoseStatus.TAKEN }.map { it.key }.toSet()
        AchievementState(
            earnedAt, schedule, quit, today,
            Badges.facts(sessions, maxOf(st.bestStreak, st.streakDays), zone, Badges.bestDoseStreak(schedule, taken, today), extra),
        )
    }
}

/** The awards: the score, what's close, and every achievement by group. */
@Composable
fun AchievementsScreen(modifier: Modifier, header: @Composable () -> Unit) {
    val app = BatbloomApp.instance
    val badges by app.repo.badges.collectAsState(emptyList())
    val sessions by app.repo.sessions.collectAsState(emptyList())
    val schedule by app.prefs.schedule.collectAsState()
    val quit by app.prefs.quitDate.collectAsState()
    val doses by app.repo.doses.collectAsState(emptyList())
    val s = rememberAchievements(badges.associate { it.id to it.earnedAt }, schedule, quit, sessions, doses)
    var open by remember { mutableStateOf<Badge?>(null) }
    val earned = s.earnedIds.toSet()

    // Fewer columns with very large text, so words stay whole.
    val big = bigText()
    val columns = if (big) 2 else 3
    Page(modifier, gap = Space.m) {
        header()
        SectionCard {
            Column {
                Text("Score", color = Muted, fontSize = Type.small)
                Text("${Badges.points(earned)} points", style = MaterialTheme.typography.headlineMedium)
                Text("${earned.size} of ${Badges.all.size} unlocked", color = Muted, fontSize = Type.small)
            }
            Meter(Badges.points(earned).toFloat() / Badges.maxPoints, Accent)
            Tier.entries.chunked(if (big) 2 else 4).forEach { row -> Row(Modifier.fillMaxWidth()) {
                row.forEach { t ->
                    val have = Badges.all.count { it.tier == t && it.id in earned }
                    val total = Badges.all.count { it.tier == t }
                    Column(Modifier.weight(1f)) {
                        Text("$have of $total", fontWeight = FontWeight.SemiBold)
                        Text(t.label, color = Muted, fontSize = Type.caption)
                    }
                }
            } }
        }

        // Almost there
        val close = Badges.all.filter { it.id !in earned && !it.secret }
            .mapNotNull { b -> s.ratio(b)?.takeIf { it > 0f }?.let { b to it } }
            .sortedByDescending { it.second }.take(3)
        if (close.isNotEmpty()) {
            SectionTitle("Almost there")
            Group {
                close.forEachIndexed { i, (b, r) ->
                    if (i > 0) RowLine()
                    Row(
                        Modifier.fillMaxWidth().clickable { open = b }.padding(horizontal = Space.m, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Emblem(b, false, 48.dp, r)
                        Column(Modifier.weight(1f)) {
                            Text(b.title)
                            val (h, t) = s.progress(b)!!
                            Text(progressLabel(b, h, t), color = Muted, fontSize = Type.small)
                        }
                    }
                }
            }
        }

        Badges.groups.forEach { g ->
            val list = Badges.all.filter { it.group == g }
            Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
                Text(g, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                Text("${list.count { it.id in earned }} of ${list.size}", color = Muted, fontSize = Type.small)
            }
            list.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    row.forEach { b -> AchievementTile(b, b.id in earned, s, Modifier.weight(1f)) { open = b } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    open?.let { b -> AchievementDialog(b, s) { open = null } }
}

private fun progressLabel(b: Badge, have: Int, target: Int): String = when {
    Badges.target(b.id) == null -> "Day $have of $target"
    b.id.startsWith("hours") || b.id.startsWith("fmge") -> "$have of $target hours"
    b.id == "marathon" -> "Longest: $have of $target min"
    b.id.startsWith("streak") -> "Best streak: $have of $target days"
    b.id.startsWith("dose") -> "Best run: $have of $target days with every tablet"
    b.id.startsWith("meds") -> "Best run: $have of $target days with every medication"
    b.id.startsWith("mcq") -> "$have of $target questions"
    b.id.startsWith("mock") -> "Best: $have% of $target%"
    b.id.startsWith("breathe") -> "$have of $target cravings"
    b.id == "hat_trick" -> "Best day: $have of $target sessions"
    b.id == "all_subjects" -> "$have of $target subjects"
    else -> "$have of $target"
}

@Composable
private fun AchievementTile(b: Badge, earned: Boolean, s: AchievementState, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(Radius.medium)).clickable(onClick = onClick).padding(vertical = Space.xs), horizontalAlignment = Alignment.CenterHorizontally) {
        val hidden = b.secret && !earned
        Emblem(b, earned, 80.dp, if (earned) null else s.ratio(b))
        Text(
            if (hidden) "Secret" else b.title, fontSize = Type.small, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            color = if (earned) MaterialTheme.colorScheme.onSurface else Muted, modifier = Modifier.padding(top = Space.xs),
        )
        Text(
            when {
                earned -> b.tier.label
                hidden -> "Locked"
                else -> s.progress(b)?.let { (h, t) -> "$h of $t" } ?: "Locked"
            },
            fontSize = Type.caption, color = Muted, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AchievementDialog(b: Badge, s: AchievementState, onDismiss: () -> Unit) {
    val earned = s.earnedAt[b.id]
    val zone = ZoneId.systemDefault()
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy")
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val hidden = b.secret && earned == null
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
        dismissButton = if (earned != null) ({ TextButton({ AchievementShare.share(ctx, b, earned) }) { Text("Share") } }) else null,
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Emblem(b, earned != null, 128.dp, if (earned == null) s.ratio(b) else null)
                Text(if (hidden) "Secret achievement" else b.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.s))
                Text("${b.tier.label}, ${b.tier.points} points", color = Muted, fontSize = Type.small)
                Text(if (hidden) "Keep using Batbloom to find out what unlocks it." else b.text, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Space.s))
                val due = Badges.dueDate(b.id, s.schedule, s.quit)
                val line = when {
                    earned != null -> "Unlocked " + fmt.format(Instant.ofEpochMilli(earned).atZone(zone))
                    due != null -> "Unlocks " + fmt.format(due)
                    else -> null
                }
                line?.let { Text(it, color = Muted, fontSize = Type.small, modifier = Modifier.padding(top = Space.m)) }
                if (earned == null && !hidden) s.progress(b)?.let { (h, t) ->
                    Text(progressLabel(b, h, t), color = Muted, fontSize = Type.small, modifier = Modifier.padding(top = Space.m))
                    Meter(h.toFloat() / t, Accent, Modifier.padding(top = Space.s))
                }
            }
        },
    )
}

/**
 * Shows a small banner for the achievements earned since the last time.
 * The first time it runs, everything already earned counts as seen.
 */
@Composable
fun AchievementCelebrations() {
    val app = BatbloomApp.instance
    val badges by app.repo.badges.collectAsState(null)
    val seen by app.prefs.seenBadges.collectAsState()
    val list = badges ?: return
    LaunchedEffect(list, seen) { if (seen == null) app.prefs.markBadgesSeen(list.map { it.id }) }
    val s = seen ?: return
    val fresh = list.filter { it.id !in s && Badges.all.any { b -> b.id == it.id } }.sortedBy { it.earnedAt }
    if (fresh.isEmpty()) return
    // One banner for everything new (several can arrive together, after a restore for instance), then they're seen.
    androidx.compose.runtime.key(fresh.map { it.id }) {
        AchievementBanner(fresh.map { Badges.byId(it.id) }) { app.prefs.markBadgesSeen(fresh.map { it.id }) }
    }
}

/** A small card that slides in at the top, stays a few seconds and leaves. Tapping it opens Awards. */
@Composable
private fun AchievementBanner(badges: List<Badge>, onDone: () -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
        shown.animateTo(1f, tween(280))
        kotlinx.coroutines.delay(4000)
        shown.animateTo(0f, tween(220))
        onDone()
    }
    val b = badges.last()
    androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp).alpha(shown.value)
                .graphicsLayer { translationY = -(1f - shown.value) * 40f }
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(Radius.large))
                .clickable { com.malluwayne.batbloom.Nav.tab.value = 1; com.malluwayne.batbloom.Nav.garden.value = 2; onDone() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Emblem(b, true, 40.dp)
            Column(Modifier.padding(start = 12.dp, end = 6.dp)) {
                Text(if (badges.size == 1) "Achievement" else "${badges.size} achievements", color = Muted, fontSize = Type.small)
                Text(b.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
