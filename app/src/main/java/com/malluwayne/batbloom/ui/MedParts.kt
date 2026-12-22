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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.Meds
import com.malluwayne.batbloom.quit.DoseAlarms
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter


// Small pieces shared by the Meds screens: rows, chips, steppers and dialogs.

@Composable
internal fun ReminderSettingsDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = BatbloomApp.instance.prefs
    val reminders by prefs.reminders.collectAsState()
    val snooze by prefs.snoozeMinutes.collectAsState()
    val close by prefs.closeHours.collectAsState()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Reminders") },
        confirmButton = { TextButton(onClose) { Text("Done") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Medication reminders", Modifier.weight(1f))
                    androidx.compose.material3.Switch(reminders, {
                        prefs.setReminders(it); DoseAlarms.scheduleNext(ctx)
                        BatbloomApp.instance.appScope.launch { com.malluwayne.batbloom.meds.MedAlarms.scheduleNext(ctx) }
                    })
                }
                Text("Until you log a dose it comes back every 30 minutes, for up to 3 hours. Swiping it away brings it back after the snooze time.", color = Muted, fontSize = Type.caption)
                val roundup by prefs.roundup.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Evening round-up")
                        Text("At 9 PM, anything from today still not logged", color = Muted, fontSize = Type.caption)
                    }
                    androidx.compose.material3.Switch(roundup, { prefs.setRoundup(it); com.malluwayne.batbloom.meds.MedAlarms.scheduleRoundup(ctx) })
                }
                if (!com.malluwayne.batbloom.ExactAlarms.allowed(ctx)) Text("Exact alarms are off, so reminders may be a few minutes late.", color = Muted, fontSize = Type.caption)
                StepRow("Snooze (minutes)", snooze, 5, 60, 5) { prefs.setSnoozeMinutes(it) }
                StepRow("Varenicline: skip a missed dose if the next is within (hours)", close, 1, 8, 1) { prefs.setCloseHours(it) }
                var testSent by remember { mutableStateOf(false) }
                TextButton({ com.malluwayne.batbloom.meds.MedAlarms.scheduleTest(ctx); testSent = true }, enabled = !testSent) {
                    Text(if (testSent) "Test coming in 1 minute" else "Send a test reminder")
                }
                if (testSent) Text("Lock your phone and wait. If nothing arrives, check Settings › Permissions › Battery.", color = Muted, fontSize = Type.caption)
            }
        },
    )
}

@Composable
fun StepRow(label: String, value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = Type.small)
        TextButton({ onChange((value - step).coerceAtLeast(min)) }) { Text("−", fontSize = Type.title) }
        Text("$value", fontWeight = FontWeight.SemiBold)
        TextButton({ onChange((value + step).coerceAtMost(max)) }) { Text("+", fontSize = Type.title) }
    }
}

@Composable
internal fun Chip(label: String, primary: Boolean, onClick: () -> Unit) {
    // Chosen chips take the tab's colour (cyan on Meds).
    val teal = Accent
    Text(
        label,
        color = if (primary) MaterialTheme.colorScheme.onPrimary else Muted,
        fontWeight = FontWeight.SemiBold, fontSize = Type.small,
        modifier = Modifier
            .background(if (primary) teal else Color.Transparent, RoundedCornerShape(50))
            .border(1.dp, if (primary) teal else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
    )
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

@Composable
internal fun LogAsNeededDialog(m: MedEntity, onDismiss: () -> Unit, onLog: (Double) -> Unit) {
    var qty by remember { mutableDoubleStateOf(MedSchedule.parseTimes(m.times).firstOrNull()?.qty ?: 1.0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Log ${m.name}") },
        text = {
            Column {
                Text("Taken now", color = Muted)
                QtyStepper(qty, { qty = it }) { MedSchedule.qtyLabel(m, it) }
            }
        },
        confirmButton = { TextButton({ onLog(qty) }) { Text("Log") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun QtyStepper(qty: Double, onChange: (Double) -> Unit, label: (Double) -> String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        TextButton({ onChange((qty - 0.5).coerceAtLeast(0.5)) }) { Text("−", fontSize = Type.title) }
        Text(label(qty), fontWeight = FontWeight.SemiBold, modifier = Modifier.width(110.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton({ onChange(qty + 0.5) }) { Text("+", fontSize = Type.title) }
    }
}

/** One day in a week of doses: how many were due and how many were taken. */
internal data class DayDoses(val date: LocalDate, val due: Int, val taken: Int)

/** Seven dots, one per day: teal all taken, gold some, red none, faint when nothing was due or today is still open. */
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
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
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
    // Light theme's teal and gold are deeper, so their numbers turn white to stay readable.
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
                                s.taken >= s.due -> Accent to if (light) Color.White else Color(0xFF0B2A26)
                                s.taken > 0 -> Late to if (light) Color.White else Color(0xFF2E2200)
                                d == today -> track to MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.error.copy(alpha = 0.75f) to Color.White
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
