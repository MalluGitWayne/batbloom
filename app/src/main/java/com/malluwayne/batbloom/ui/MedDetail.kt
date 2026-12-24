@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Trouble
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.meds.Frequency
import com.malluwayne.batbloom.meds.MedForm
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.Meds
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch


// One medication: schedule, supply, last 7 days, history, archive and delete.

@Composable
internal fun MedDetail(m: MedEntity, modifier: Modifier, onBack: () -> Unit, onEdit: () -> Unit) {
    val app = BatbloomApp.instance
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val history by remember(m.id) { app.db.meds().history(m.id, 500) }.collectAsState(emptyList())
    var stockDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a")

    fun archive(on: Boolean) {
        app.appScope.launch { Trouble.guard(app, Trouble.MEDICATION) { Meds.setArchived(app, m, on) } }
        Notice.show("${m.name} " + if (on) "archived" else "is back in your list") { app.appScope.launch { Trouble.guard(app, Trouble.MEDICATION) { Meds.setArchived(app, m, !on) } } }
        onBack()
    }
    var remove by remember { mutableStateOf<com.malluwayne.batbloom.data.MedLogEntity?>(null) }
    remove?.let { l ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Remove this entry?") },
            text = { Text("${fmt.format(Instant.ofEpochMilli(l.actedAt).atZone(zone))}, ${MedSchedule.qtyLabel(m, l.quantity)}." + if (m.stock >= 0) " It goes back into your supply." else "") },
            confirmButton = { TextButton({ remove = null; app.appScope.launch { Trouble.guard(app, Trouble.DOSE) { Meds.undo(app, l.id) } } }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ remove = null }) { Text("Cancel") } },
        )
    }
    var allHistory by remember { mutableStateOf(false) }
    SubPage(
        m.name, "Medications", modifier, listOf(MedForm.of(m.form).label, MedSchedule.strengthLabel(m)).filter { it.isNotBlank() }.joinToString(" · "),
        art = { PillArt(m, 72.dp) },
        actions = {
            TextButton(onEdit) { Text("Edit") }
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton({ menu = true }) { Icon(Lucide.More, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (m.archived) "Unarchive" else "Archive") }, {
                        menu = false; archive(!m.archived)
                    })
                    DropdownMenuItem({ Text("Delete", color = MaterialTheme.colorScheme.error) }, { menu = false; confirmDelete = true })
                }
            }
        },
        onBack = onBack,
    ) {
        if (!m.archived && MedSchedule.finished(m, today)) SectionCard("Course finished") {
            Note("The last dose was on ${DateTimeFormatter.ofPattern("d MMM").format(MedSchedule.courseEnd(m))}. Archive it to keep the history and clear it from your list.")
            PrimaryButton("Archive") { archive(true) }
        }
        SectionCard("Schedule") {
            val day = DateTimeFormatter.ofPattern("d MMM yyyy")
            Text(MedSchedule.summary(m))
            Column {
                parseQtyLine(m)?.let { Note(it) }
                Note("From " + day.format(LocalDate.parse(m.startDate)) + (m.endDate?.let { " until " + day.format(LocalDate.parse(it)) } ?: ""))
            }
            m.notes?.takeIf { it.isNotBlank() }?.let { Text(it) }
        }
        Group {
            val supply = remember(m, today, history) { MedSchedule.supply(m, today, com.malluwayne.batbloom.meds.DoseLogs(history)) }
            val short = supply != null && !supply.enough && (supply.days <= 7 || supply.doses == 0)
            NavRow(
                "Supply", if (m.stock < 0) "Not tracked. Add how many you have." else MedSchedule.supplyText(m, supply),
                subtitleColor = if (short) MaterialTheme.colorScheme.error else Muted,
            ) { stockDialog = true }
            history.firstOrNull { it.status == DoseStatus.TAKEN }?.let { last ->
                RowLine()
                NavRow(
                    "Last taken", sinceLabel(System.currentTimeMillis() - last.actedAt) + " · " + fmt.format(Instant.ofEpochMilli(last.actedAt).atZone(zone)),
                    onClick = null,
                )
            }
        }
        if (Frequency.of(m.frequency) != Frequency.AsNeeded) {
            var month by remember { mutableStateOf(java.time.YearMonth.from(today)) }
            // That month's own logs, so older months aren't shown as missed once the recent history is long.
            val monthLogs by remember(m.id, month) {
                app.db.meds().logsInRange(m.id, month.atDay(1).toString(), month.plusMonths(1).atDay(1).toString())
            }.collectAsState(emptyList())
            val doseLogs = remember(monthLogs) { com.malluwayne.batbloom.meds.DoseLogs(monthLogs) }
            val first = java.time.YearMonth.from(LocalDate.parse(m.startDate))
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(DateTimeFormatter.ofPattern("MMMM yyyy").format(month), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    IconButton({ month = month.minusMonths(1) }, enabled = month > first) { Icon(Lucide.Left, "Previous month") }
                    IconButton({ month = month.plusMonths(1) }, enabled = month < java.time.YearMonth.from(today)) { Icon(Lucide.Right, "Next month") }
                }
                var dayShown by remember { mutableStateOf<LocalDate?>(null) }
                MonthDots(month, today, onDay = { dayShown = it }) { d ->
                    val doses = if (d.isAfter(today)) emptyList() else MedSchedule.dosesOn(listOf(m), d)
                    DayDoses(d, doses.size, doses.count { doseLogs.taken(it) })
                }
                dayShown?.let { d -> DayDosesDialog(m, d, monthLogs) { dayShown = null } }
                val days = (1..month.lengthOfMonth()).map { month.atDay(it) }.filter { !it.isAfter(today) }
                    .map { d -> MedSchedule.dosesOn(listOf(m), d).let { l -> l.size to l.count { doseLogs.taken(it) } } }
                val due = days.sumOf { it.first }
                if (due > 0) Text("${days.sumOf { it.second } * 100 / due}% of doses taken this month", color = Muted, fontSize = Type.small)
            }
        }
        SectionCard("History") {
            if (history.isEmpty()) Text("Nothing logged yet", color = Muted)
            history.take(if (allHistory) 30 else 5).forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmt.format(Instant.ofEpochMilli(l.actedAt).atZone(zone)), modifier = Modifier.weight(1f), fontSize = Type.small)
                    Text(if (l.status == DoseStatus.TAKEN) "Taken · ${MedSchedule.qtyLabel(m, l.quantity)}" else "Skipped", color = Muted, fontSize = Type.small)
                    // Today's and yesterday's scheduled doses are corrected on the Meds page; these have no other place.
                    if (l.slot == null) IconButton({ remove = l }) { Icon(Lucide.Close, "Remove this entry", tint = Muted, modifier = Modifier.size(18.dp)) }
                }
            }
            if (!allHistory && history.size > 5) CardLink({ allHistory = true }) { Text("Show more") }
        }
    }
    if (stockDialog) {
        var text by remember { mutableStateOf(if (m.stock >= 0) MedSchedule.fmtQty(m.stock) else "") }
        AlertDialog(
            onDismissRequest = { stockDialog = false },
            title = { Text("How many do you have?") },
            text = {
                // Digits and one decimal point (a decimal comma counts as a point), as in the other amount fields: no minus.
                OutlinedTextField(text, { text = decimalInput(it).take(7) }, label = { Text("${MedForm.of(m.form).unitWord}s left (empty = don't track)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            },
            confirmButton = {
                TextButton({
                    // Empty means "don't track". Something that isn't a number (a lone ".") keeps the dialog open.
                    val v = text.toDoubleOrNull()
                    if (text.isNotBlank() && v == null) return@TextButton
                    BatbloomApp.instance.run { appScope.launch { Trouble.guard(this@run, Trouble.MEDICATION) { Meds.setStock(this@run, m.id, v ?: -1.0) } } }
                    stockDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ stockDialog = false }) { Text("Cancel") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete ${m.name}?") },
        text = { Text("This removes the medication and its whole log. Archive it instead to keep the history.") },
        confirmButton = { TextButton({ BatbloomApp.instance.run { appScope.launch { Trouble.guard(this@run, Trouble.MEDICATION) { Meds.delete(this@run, m.id) } } }; confirmDelete = false; onBack() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

internal fun parseQtyLine(m: MedEntity): String? {
    if (Frequency.of(m.frequency) == Frequency.AsNeeded) return null
    if (Frequency.of(m.frequency) == Frequency.Taper) return MedSchedule.parsePhases(m.times).joinToString("\n") { p ->
        "Days ${p.from}\u2013${p.to}: " + p.times.joinToString(", ") { "${timeFmt.format(it.time)} ${MedSchedule.qtyLabel(m, it.qty)}" }
    }
    return MedSchedule.parseTimes(m.times).joinToString(" · ") { "${timeFmt.format(it.time)}: ${MedSchedule.qtyLabel(m, it.qty)}" }
}

/** One calendar day of one medication: each scheduled dose, taken (when), skipped, or not logged. */
@Composable
private fun DayDosesDialog(m: MedEntity, day: LocalDate, logs: List<com.malluwayne.batbloom.data.MedLogEntity>, onClose: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val schedule by BatbloomApp.instance.prefs.schedule.collectAsState()
    val logged = com.malluwayne.batbloom.meds.MedHistory.entries(listOf(m), logs, emptyList(), schedule, zone).filter { it.day == day }
    val doseLogs = com.malluwayne.batbloom.meds.DoseLogs(logs)
    val open = MedSchedule.dosesOn(listOf(m), day).filter { doseLogs.of(it) == null }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(DateTimeFormatter.ofPattern("EEEE, d MMMM").format(day)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                logged.forEach { HistoryRow(it, m, showArt = false) }
                open.forEach { d ->
                    Text(
                        "${DateTimeFormatter.ofPattern("h:mm a").format(d.at)} · ${MedSchedule.qtyLabel(m, d.qty)} · not logged",
                        color = if (d.at.isBefore(java.time.LocalDateTime.now())) MaterialTheme.colorScheme.error else Muted, fontSize = Type.small,
                    )
                }
                if (logged.isEmpty() && open.isEmpty()) Text("Nothing scheduled this day.", color = Muted)
            }
        },
        confirmButton = { TextButton(onClose) { Text("Done") } },
    )
}
