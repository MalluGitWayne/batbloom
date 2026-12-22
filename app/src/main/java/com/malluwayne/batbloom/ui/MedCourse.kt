@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.quit.DoseAlarms
import com.malluwayne.batbloom.quit.DoseSchedule
import com.malluwayne.batbloom.quit.Doses
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The varenicline course: progress, tablets, dose log and the course plan (moved here from Settings and Quit). */
@Composable
fun CourseDetail(modifier: Modifier, onBack: () -> Unit) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val ctx = LocalContext.current
    val schedule by prefs.schedule.collectAsState()
    val stockLeft by prefs.tabletsLeft.collectAsState()
    val strength by prefs.tabletStrength.collectAsState()
    val doses by app.repo.doses.collectAsState(emptyList())
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val day = schedule.dayNumber(today)
    val fmt = remember { DateTimeFormatter.ofPattern("EEE d MMM yyyy") }
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }
    var stockDialog by remember { mutableStateOf(false) }
    var pickStart by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf(false) }
    var allDoses by remember { mutableStateOf(false) }
    LaunchedEffect(schedule) { DoseAlarms.scheduleNext(ctx); com.malluwayne.batbloom.widget.BloomWidget.refresh(ctx) }

    if (plan) {
        CoursePlan(schedule, modifier) { plan = false }
        return
    }
    SubPage("Varenicline", "Medications", modifier, "Quit-smoking course", art = { PillArt(VareniclineArt, 72.dp) }, onBack = onBack) {
        Group {
            SwitchRow("Track this course", null, schedule.on) { on ->
                val first = !prefs.courseStarted
                DoseAlarms.setCourseOn(ctx, on)
                if (on && first) pickStart = true
            }
        }
        Note(
            if (schedule.on) "Off stops its reminders and hides its doses. Your plan and dose log are kept."
            else "For varenicline your doctor prescribed. It starts as the usual 12-week plan; change the dates and doses to match your prescription.",
        )

        if (schedule.on) SectionCard {
            Text(
                when {
                    day < 1 -> "Starts ${fmt.format(schedule.start)}"
                    day > schedule.courseDays -> "Finished ${fmt.format(schedule.endDate)}"
                    else -> "Day $day of ${schedule.courseDays}"
                },
                style = MaterialTheme.typography.titleLarge,
            )
            if (day in 1..schedule.courseDays) Meter(day.toFloat() / schedule.courseDays, Accent)
            // Outside the course this is (0, 0): "no doses", not day 1's or the last day's doses.
            val (am, pm) = schedule.dosesOnDay(day)
            Text(
                "Today: " + listOfNotNull(
                    if (am > 0) "${Doses.formatMg(am)} at ${tf.format(schedule.amTime)}" else null,
                    if (pm > 0) "${Doses.formatMg(pm)} at ${tf.format(schedule.pmTime)}" else null,
                ).joinToString(" · ").ifBlank { "no doses" },
                color = Muted, fontSize = Type.small,
            )
            val taken = doses.count { it.status == DoseStatus.TAKEN }
            // Doses whose time has come, plus any logged early (so a dose taken early never shows more taken than due).
            val now = java.time.ZonedDateTime.now(zone)
            val logged = doses.map { it.key }.toSet()
            val due = schedule.slotsFrom(schedule.start).takeWhile { !it.date.isAfter(today) }
                .count { !schedule.timeOf(it, zone).isAfter(now) || it.key in logged }
            if (due > 0) Text("$taken of $due doses so far taken", color = Muted, fontSize = Type.small)
        }

        if (schedule.on) Group {
            val logged = schedule.slotsOn(today).filter { s -> doses.any { it.key == s.key } }.map { it.key }.toSet()
            val st = if (stockLeft >= 0) Doses.stock(schedule, stockLeft, strength, today, logged) else null
            NavRow(
                "Tablets",
                when {
                    st == null -> "Add how many you have"
                    st.runsOutOn == null -> "${Doses.formatTablets(stockLeft)} of ${Doses.formatMg(strength)} · enough for the course"
                    else -> "${Doses.formatTablets(stockLeft)} of ${Doses.formatMg(strength)} · " + (Doses.coveredText(st)?.let { "until $it" } ?: "not enough for the next dose")
                },
                subtitleColor = if (st != null && Doses.lowStock(st)) MaterialTheme.colorScheme.error else Muted,
            ) { stockDialog = true }
            RowLine()
            ValueRow("Morning", tf.format(schedule.amTime)) { pickTime = "am" }
            RowLine()
            ValueRow("Evening", tf.format(schedule.pmTime)) { pickTime = "pm" }
            RowLine()
            ValueRow("Day 1", fmt.format(schedule.start)) { pickStart = true }
            RowLine()
            NavRow("Course plan", "${schedule.courseDays} days, until ${fmt.format(schedule.endDate)}") { plan = true }
        }
        if (schedule.on) Note("Always follow your doctor's prescription.")

        if (doses.isNotEmpty()) SectionCard("Dose log") {
            doses.take(if (allDoses) 21 else 5).forEach { d ->
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Text("Day ${d.day} · ${if (d.key.endsWith("AM")) "morning" else "evening"} · ${Doses.formatMg(d.mg)}", Modifier.weight(1f), fontSize = Type.small)
                    Text(
                        if (d.status == DoseStatus.TAKEN) "Taken ${tf.format(Instant.ofEpochMilli(d.actedAt).atZone(zone))}" else "Skipped",
                        color = Muted, fontSize = Type.small,
                    )
                }
            }
            if (!allDoses && doses.size > 5) CardLink({ allDoses = true }) { Text("Show more") }
        }
    }

    if (stockDialog) {
        var count by remember { mutableStateOf(if (stockLeft >= 0) stockLeft.toString().removeSuffix(".0") else "") }
        var mg by remember { mutableDoubleStateOf(strength) }
        AlertDialog(
            onDismissRequest = { stockDialog = false },
            title = { Text("Tablet stock") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberBox("Tablets left", count) { count = it }
                    Text("Strength per tablet", color = Muted, fontSize = Type.small)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5, 1.0).forEach { v -> ChoiceChip(Doses.formatMg(v), mg == v) { mg = v } }
                    }
                }
            },
            confirmButton = {
                TextButton({
                    prefs.setTabletStrength(mg)
                    prefs.setTabletsLeft(count.toDoubleOrNull() ?: -1.0)
                    stockDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ stockDialog = false }) { Text("Cancel") } },
        )
    }
    if (pickStart) DateDialog(schedule.start, { pickStart = false }) { prefs.setSchedule(schedule.copy(start = it)) }
    pickTime?.let { which ->
        TimeDialog(if (which == "am") schedule.amTime else schedule.pmTime, { pickTime = null }) {
            prefs.setSchedule(if (which == "am") schedule.copy(amTime = it) else schedule.copy(pmTime = it))
        }
    }
}

/** The length of the course, its three phases and the dose in each. */
@Composable
private fun CoursePlan(schedule: DoseSchedule, modifier: Modifier, onBack: () -> Unit) = SubPage("Course plan", "Varenicline", modifier, onBack = onBack) {
    val prefs = BatbloomApp.instance.prefs
    Group {
        val days = schedule.courseDays
        // Phases stay inside the course when it gets shorter.
        val setDays = { d: Int ->
            val p2 = schedule.phase2End.coerceAtMost(d)
            prefs.setSchedule(schedule.copy(courseDays = d, phase2End = p2, phase1End = schedule.phase1End.coerceAtMost(p2)))
        }
        StepLine("Length", "$days days", days > 7, days < 200, { setDays((days - 7).coerceAtLeast(7)) }) { setDays((days + 7).coerceAtMost(200)) }
        RowLine()
        val p1 = schedule.phase1End
        val p2 = schedule.phase2End
        StepLine("Phase 1 ends", "Day $p1", p1 > 1, p1 < p2, { prefs.setSchedule(schedule.copy(phase1End = p1 - 1)) }) { prefs.setSchedule(schedule.copy(phase1End = p1 + 1)) }
        RowLine()
        StepLine("Phase 2 ends", "Day $p2", p2 > p1, p2 < days, { prefs.setSchedule(schedule.copy(phase2End = p2 - 1)) }) { prefs.setSchedule(schedule.copy(phase2End = p2 + 1)) }
    }
    val ranges = listOf("Days 1–${schedule.phase1End}", "Days ${schedule.phase1End + 1}–${schedule.phase2End}", "Days ${schedule.phase2End + 1}–${schedule.courseDays}")
    schedule.mg.forEachIndexed { i, (am, pm) ->
        SectionCard(ranges[i]) {
            MgChoice("Morning", am) { v -> prefs.setSchedule(schedule.copy(mg = schedule.mg.toMutableList().also { it[i] = v to pm })) }
            MgChoice("Evening", pm) { v -> prefs.setSchedule(schedule.copy(mg = schedule.mg.toMutableList().also { it[i] = am to v })) }
        }
    }
    Group { ActionRow("Reset to the usual 12-week plan") { prefs.setSchedule(DoseSchedule(schedule.start, amTime = schedule.amTime, pmTime = schedule.pmTime)) } }
    Note("Always follow your doctor's prescription.")
}

@Composable
private fun MgChoice(label: String, mg: Double, onChange: (Double) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        Text(label, fontSize = Type.small, color = Muted)
        val options = listOf(0.0, 0.5, 1.0)
        Segments(options.map { if (it == 0.0) "None" else Doses.formatMg(it) }, options.indexOf(mg)) { onChange(options[it]) }
    }
}
