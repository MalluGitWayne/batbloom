@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.data.Prefs
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.Meds
import com.malluwayne.batbloom.quit.DoseAlarms
import java.time.LocalDate
import kotlinx.coroutines.launch


// Small pieces shared by the Meds screens: rows, chips, steppers and dialogs.

/** After an update from 1.46 or a restore of a backup from then: the dates it didn't have. Nothing is filled in for you. */
@Composable
fun MissingDatesAsk() {
    val app = BatbloomApp.instance
    val ctx = LocalContext.current
    val prefs = app.prefs
    val ask by prefs.askDates.collectAsState()
    if (ask.isEmpty()) return
    val today = rememberToday()
    var pick by remember { mutableStateOf<String?>(null) }
    // The dose log says which day of the course each dose was: the calendar opens on the first day that gives.
    val doses by app.repo.doses.collectAsState(emptyList())
    val first = doses.firstOrNull()?.let { d -> runCatching { LocalDate.parse(d.key.take(10)).minusDays(d.day - 1L) }.getOrNull() }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        title = { Text(if (ask.size == 1) "A date is missing" else "Two dates are missing") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Text("Your data comes from an older Batbloom that didn't save ${if (ask.size == 1) "this date" else "these dates"}. Everything else is here.")
                if (Prefs.ASK_COURSE in ask) {
                    Text("Until day 1 is set, your varenicline course is off and has no reminders.", color = Muted)
                    CardLink({ pick = Prefs.ASK_COURSE }) { Text("Set day 1 of the course") }
                }
                if (Prefs.ASK_QUIT in ask) CardLink({ pick = Prefs.ASK_QUIT }) { Text("Set your quit day") }
                Text("You can also set them later, in Meds › Varenicline and in Quit.", color = Muted)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton({ prefs.datesAsked() }) { Text("Not now") } },
    )
    pick?.let { which ->
        DateDialog(if (which == Prefs.ASK_COURSE) first ?: today else prefs.quitDate.value ?: today, { pick = null }) { date ->
            if (which == Prefs.ASK_COURSE) { prefs.setSchedule(prefs.schedule.value.copy(start = date, on = true)); DoseAlarms.scheduleNext(ctx) }
            else prefs.setQuitDate(date)
            prefs.datesAsked(setOf(which))
        }
    }
}

@Composable
internal fun RemindersPage(modifier: Modifier, onBack: () -> Unit) = SubPage("Reminders", "Medications", modifier, onBack = onBack) {
    val ctx = LocalContext.current
    val prefs = BatbloomApp.instance.prefs
    val reminders by prefs.reminders.collectAsState()
    val snooze by prefs.snoozeMinutes.collectAsState()
    val close by prefs.closeHours.collectAsState()
    val roundup by prefs.roundup.collectAsState()
    var testSent by remember { mutableStateOf(false) }
    Group {
        SwitchRow("Medication reminders", "Come back every 30 minutes, for up to 3 hours, until you log the dose", reminders) {
            prefs.setReminders(it); DoseAlarms.scheduleNext(ctx)
            BatbloomApp.instance.appScope.launch { com.malluwayne.batbloom.meds.MedAlarms.scheduleNext(ctx) }
        }
        RowLine()
        SwitchRow("Evening round-up", "At 9 PM, anything from today still not logged", roundup) {
            prefs.setRoundup(it); com.malluwayne.batbloom.meds.MedAlarms.scheduleRoundup(ctx)
        }
        RowLine()
        StepLine("Snooze", "$snooze min", snooze > 5, snooze < 60, { prefs.setSnoozeMinutes((snooze - 5).coerceAtLeast(5)) }) {
            prefs.setSnoozeMinutes((snooze + 5).coerceAtMost(60))
        }
    }
    Note("Swiping a reminder away brings it back after the snooze time.")
    if (!com.malluwayne.batbloom.ExactAlarms.allowed(ctx)) Note("Exact alarms are off, so reminders may be a few minutes late.", Late)
    SectionTitle("Varenicline")
    Group {
        StepLine("Skip a late dose when the next is within", "$close h", close > 1, close < 8, { prefs.setCloseHours(close - 1) }) { prefs.setCloseHours(close + 1) }
    }
    Group {
        ActionRow(if (testSent) "Test coming in 1 minute" else "Send a test reminder", !testSent) {
            com.malluwayne.batbloom.meds.MedAlarms.scheduleTest(ctx); testSent = true
        }
    }
    if (testSent) Note("Lock your phone and wait. If nothing arrives, check Permissions in Settings.")
}

@Composable
fun StepRow(label: String, value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Steps(label, "$value", value > min, value < max, { onChange((value - step).coerceAtLeast(min)) }) { onChange((value + step).coerceAtMost(max)) }
    }
}

@Composable
internal fun MedListRow(art: @Composable () -> Unit, title: String, subtitle: String, warn: Boolean = false, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp)) {
        art()
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = if (warn) MaterialTheme.colorScheme.error else Muted, fontSize = Type.small)
        }
        Chevron()
    }
}

/** An as-needed dose taken now: just the amount, starting from the usual one. */
@Composable
internal fun LogAsNeededSheet(m: MedEntity, onClose: () -> Unit, onLog: (Double) -> Unit) {
    var qty by remember { mutableDoubleStateOf(MedSchedule.parseTimes(m.times).firstOrNull()?.qty ?: 1.0) }
    Sheet(m.name, onClose, "Log", onDone = { onLog(qty); true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Taken now", Modifier.weight(1f))
            QtyStepper(qty, { qty = it }) { MedSchedule.qtyLabel(m, it) }
        }
    }
}

@Composable
fun QtyStepper(qty: Double, onChange: (Double) -> Unit, label: (Double) -> String) {
    Steps("amount", label(qty), canLess = qty > 0.5, onLess = { onChange((qty - 0.5).coerceAtLeast(0.5)) }) { onChange(qty + 0.5) }
}

/** One day in a week of doses: how many were due and how many were taken. */
internal data class DayDoses(val date: LocalDate, val due: Int, val taken: Int)

/** Seven dots, one per day: accent all taken, orange some, red none, faint when nothing was due or today is still open. */
@Composable
internal fun WeekDots(days: List<DayDoses>, today: LocalDate, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        days.forEach { d ->
            val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            val color = when {
                d.due == 0 -> track
                d.taken >= d.due -> Accent
                d.taken > 0 -> Late
                d.date == today -> track
                else -> MaterialTheme.colorScheme.error.copy(alpha = 0.75f)
            }
            val said = "${d.date.dayOfWeek.name.lowercase()}: " + if (d.due == 0) "nothing due" else "${d.taken} of ${d.due} taken"
            Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = said }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.padding(vertical = 4.dp).size(22.dp).background(color, RoundedCornerShape(50))
                        .then(if (d.date == today) Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), RoundedCornerShape(50)) else Modifier),
                )
                Text(
                    d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.NARROW, androidx.compose.ui.platform.LocalLocale.current.platformLocale),
                    color = if (d.date == today) MaterialTheme.colorScheme.onSurface else Muted, fontSize = Type.caption,
                    fontWeight = if (d.date == today) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

/** A month of days, Monday first, each coloured like [WeekDots]: the history of one medication at a glance. */
@Composable
internal fun MonthDots(month: java.time.YearMonth, today: LocalDate, onDay: ((LocalDate) -> Unit)? = null, day: (LocalDate) -> DayDoses) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    // The light theme's colours are deeper, so their numbers turn white to stay readable.
    val light = LocalPalette.current.isLight
    val lead = month.atDay(1).dayOfWeek.value - 1
    val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            java.time.DayOfWeek.entries.forEach {
                Text(
                    it.getDisplayName(java.time.format.TextStyle.NARROW, androidx.compose.ui.platform.LocalLocale.current.platformLocale),
                    Modifier.weight(1f), color = Muted, fontSize = Type.caption, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                (0 until 7).forEach { i ->
                    val d = week.getOrNull(i)
                    Box(Modifier.weight(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (d != null) {
                            val s = day(d)
                            val (bg, fg) = when {
                                s.due == 0 -> Color.Transparent to Muted
                                s.taken >= s.due -> Accent to if (light) Color.White else Color(0xFF12112E)
                                s.taken > 0 -> Late to if (light) Color.White else Color(0xFF2E2200)
                                d == today -> track to MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.error to if (light) Color.White else Color(0xFF2A0A08)
                            }
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(bg, CircleShape)
                                    .then(if (onDay != null && s.due > 0) Modifier.clickable { onDay(d) } else Modifier).then(
                                    if (d == today) Modifier.border(1.5.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), CircleShape) else Modifier,
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text("${d.dayOfMonth}", color = fg, fontSize = Type.caption, fontWeight = if (s.due > 0) FontWeight.SemiBold else FontWeight.Normal) }
                        }
                    }
                }
            }
        }
    }
}
