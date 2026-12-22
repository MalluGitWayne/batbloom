package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.quit.Craving
import com.malluwayne.batbloom.quit.Cravings
import com.malluwayne.batbloom.quit.Milestones
import com.malluwayne.batbloom.quit.QuitMath
import com.malluwayne.batbloom.quit.QuitProgress
import com.malluwayne.batbloom.stats.SmokingProfile
import com.malluwayne.batbloom.stats.Treat
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

// The Quit tab's main card, and the pages that open from it.

/** "6d 14h 22m", "14h 03m", "22m". */
private fun longDuration(d: Duration): String {
    val days = d.toDays()
    val h = d.toHours() % 24
    val m = d.toMinutes() % 60
    return when {
        days > 0 -> "${days}d ${h}h ${"%02d".format(m)}m"
        h > 0 -> "${h}h ${"%02d".format(m)}m"
        else -> "${m}m"
    }
}

/** The live smoke-free clock, the way to the next milestone, and help in the moment. */
@Composable
internal fun SmokeFreeCard(start: ZonedDateTime, sinceQuit: Duration, onQuitNow: () -> Unit, onBreathe: () -> Unit, onSlip: () -> Unit) {
    var confirmQuit by rememberSaveable { mutableStateOf(false) }
    val started = !sinceQuit.isNegative
    SectionCard {
        Column {
            Text(if (started) "Smoke-free for" else "Quit day in", color = Muted, style = MaterialTheme.typography.bodySmall)
            Text(longDuration(if (started) sinceQuit else sinceQuit.negated()), style = MaterialTheme.typography.headlineMedium)
        }
        val next = Milestones.next(sinceQuit)
        if (started) Column(Modifier.padding(vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
            if (next == null) Text("Every health milestone reached") else {
                Row {
                    Text("Next: ${next.title}", Modifier.weight(1f))
                    Text("in ${Milestones.formatLeft(next.after - sinceQuit)}", color = Muted)
                }
                Meter(Milestones.stepProgress(sinceQuit), Accent)
                Text(next.text, color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        PrimaryButton("Craving? Breathe", onClick = onBreathe)
        if (!started) TextButton({ confirmQuit = true }, Modifier.fillMaxWidth()) { Text("Quit now instead") }
        TextButton(onSlip, Modifier.fillMaxWidth()) { Text("I slipped") }
    }
    if (confirmQuit) AlertDialog(
        onDismissRequest = { confirmQuit = false },
        title = { Text("Quit now?") },
        text = { Text("Your quit time becomes right now. Milestones, savings and badges count from this moment.") },
        confirmButton = { TextButton({ confirmQuit = false; onQuitNow() }) { Text("Quit now") } },
        dismissButton = { TextButton({ confirmQuit = false }) { Text("Cancel") } },
    )
}

/** Every health milestone, with the date it was or will be reached. */
@Composable
internal fun MilestonesPage(modifier: Modifier, start: ZonedDateTime, sinceQuit: Duration, onBack: () -> Unit) =
    SubPage("Health milestones", "Quit", modifier, onBack = onBack) {
        val reached = Milestones.reached(sinceQuit)
        val next = Milestones.next(sinceQuit)
        Text("${reached.size} of ${Milestones.all.size} reached", Modifier.fillMaxWidth(), color = Muted)
        Group {
            Milestones.all.forEachIndexed { i, m ->
                if (i > 0) RowLine()
                val at = start.plus(m.after)
                Row(Modifier.fillMaxWidth().padding(Space.m), Arrangement.spacedBy(Space.m)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(m.title, fontWeight = FontWeight.SemiBold)
                        Text(m.text, color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        if (m in reached) Icon(Lucide.Check, "Reached", tint = Accent, modifier = Modifier.size(24.dp))
                        // The next one also says the time, so you can look forward to the exact moment.
                        Text(
                            at.format(DateTimeFormatter.ofPattern(if (m == next) "d MMM\nh:mm a" else if (at.year == ZonedDateTime.now().year) "d MMM" else "d MMM yyyy")),
                            color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        )
                    }
                }
            }
        }
    }

/** What quitting has given back: money, cigarettes and time, and the treat being saved for. */
@Composable
internal fun SavingsPage(modifier: Modifier, p: QuitProgress, smoking: SmokingProfile, treat: Treat, onBack: () -> Unit) =
    SubPage("Savings", "Quit", modifier, onBack = onBack) {
        val perDay = if (smoking.packSize > 0) smoking.perDay.toDouble() / smoking.packSize * smoking.packPrice else 0.0
        if (!p.sinceQuit.isNegative) Group {
            InfoRow("Saved so far", rupees(p.moneySaved)); RowLine()
            InfoRow("Saved every year", rupees(perDay * 365)); RowLine()
            InfoRow("Cigarettes not smoked", "${p.notSmoked}"); RowLine()
            InfoRow("Life regained", QuitMath.formatDuration(p.lifeRegained))
        }
        if (treat.name.isNotBlank() && treat.price > 0) SectionCard {
            val frac = (p.moneySaved / treat.price).coerceIn(0.0, 1.0).toFloat()
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Text("Saving for ${treat.name}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${(frac * 100).roundToInt()}%", fontWeight = FontWeight.SemiBold)
            }
            Meter(frac, Accent)
            Text("${rupees(p.moneySaved.coerceAtMost(treat.price))} of ${rupees(treat.price)}", color = Muted, style = MaterialTheme.typography.bodySmall)
            if (frac >= 1f) Text("You've saved enough. Treat yourself.")
            else if (perDay > 0) Text("About ${((treat.price - p.moneySaved) / perDay).roundToInt().coerceAtLeast(1)} more smoke-free days", color = Muted, style = MaterialTheme.typography.bodySmall)
        }
    }

/** How often cravings come, and what sets them off. */
@Composable
internal fun CravingsPage(modifier: Modifier, cravings: List<Craving>, today: LocalDate, zone: ZoneId, onBack: () -> Unit) =
    SubPage("Cravings", "Quit", modifier, onBack = onBack) {
        val days = Cravings.perDay(cravings, today, zone)
        val dates = (13 downTo 0).map { today.minusDays(it.toLong()) }
        val week = days.takeLast(7).sum()
        val before = days.take(7).sum()
        SectionCard {
            Text("$week this week", style = MaterialTheme.typography.titleMedium)
            if (before > 0 && week != before) Text(if (week < before) "Fewer than last week" else "More than last week", color = Muted, style = MaterialTheme.typography.bodySmall)
            BarChart(
                days.map { it.toFloat() }, dates.map { it.dayOfWeek.name.take(1) },
                dates.map { DateTimeFormatter.ofPattern("EEE d MMM").format(it) }, Accent,
                format = { n -> "${n.toInt()} craving${if (n.toInt() == 1) "" else "s"}" }, height = 96.dp,
            )
            Cravings.topTrigger(cravings)?.let { Text("Most often: ${it.lowercase()}", color = Muted, style = MaterialTheme.typography.bodySmall) }
        }
    }
