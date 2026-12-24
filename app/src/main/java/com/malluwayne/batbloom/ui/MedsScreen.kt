@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

internal val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
internal val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM")

/** The varenicline course shown alongside the user's own medications. */
internal val VareniclineArt = MedEntity(name = "Varenicline", form = "Tablet", shape = "Oval", color1 = 0xFFFFFFFF, color2 = 0xFFFFFFFF, background = 0xFF203A43, startDate = "2000-01-01")

@Composable
fun MedsScreen(modifier: Modifier) {
    val app = BatbloomApp.instance
    val dao = app.db.meds()
    val zone = ZoneId.systemDefault()
    val nowMs = rememberNow(30_000)
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val today = rememberToday()
    val meds by remember { dao.all() }.collectAsState(emptyList())
    val since = remember(today, zone) { today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli() }
    val logs by remember(today) { dao.logsSince(since, today.minusDays(6).toString()) }.collectAsState(emptyList())
    val schedule by app.prefs.schedule.collectAsState()
    val courseLogs by app.repo.doses.collectAsState(emptyList())

    val listScroll = androidx.compose.foundation.rememberScrollState()
    var detailId by rememberSaveable { mutableStateOf<Long?>(null) }
    var courseDetail by rememberSaveable { mutableStateOf(false) }
    var history by rememberSaveable { mutableStateOf(false) }
    var reminders by rememberSaveable { mutableStateOf(false) }

    // The medication form. What's typed is kept on disk ([MedDraft]) until it's saved or discarded, so the form opens
    // again as it was after another tab, or after Android closed the app.
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MedEntity?>(null) }
    var editingStep by remember { mutableIntStateOf(0) }
    var fromDraft by remember { mutableStateOf(false) }
    val draftCtx = LocalContext.current
    fun openEditor(m: MedEntity) {
        Notice.current.value = null // it would cover the form's button
        val draft = MedDraft.load(draftCtx)?.takeIf { it.first.id == m.id }
        editing = draft?.first ?: m; editingStep = draft?.second ?: 0; fromDraft = draft != null
        editorOpen = true
    }
    val closeEditor = { MedDraft.clear(draftCtx); editing = null; editorOpen = false }
    LaunchedEffect(Unit) {
        if (!editorOpen || editing != null) return@LaunchedEffect
        val draft = MedDraft.load(draftCtx)?.first
        // Nothing was typed yet, or the medication being edited has since been deleted.
        val exists = draft != null && (draft.id == 0L || kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { dao.get(draft.id) } != null)
        if (exists) openEditor(draft) else closeEditor()
    }
    if (editorOpen) {
        editing?.let { MedEditor(it, modifier, editingStep, fromDraft, onClose = closeEditor) }
        return
    }
    if (history) {
        MedHistoryScreen(modifier) { history = false }
        return
    }
    if (reminders) {
        RemindersPage(modifier) { reminders = false }
        return
    }
    if (courseDetail) {
        CourseDetail(modifier) { courseDetail = false }
        return
    }
    detailId?.let { id ->
        val m = meds.firstOrNull { it.id == id }
        if (m != null) {
            MedDetail(m, modifier, onBack = { detailId = null }, onEdit = { openEditor(m) })
            return
        }
    }

    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var askLog by remember { mutableStateOf<MedEntity?>(null) }
    var sheet by remember { mutableStateOf<List<String>?>(null) }

    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun take(doses: List<DoseItem>) {
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
        logDoses(ctx, doses.map { it to DoseStatus.TAKEN }, System.currentTimeMillis())
    }

    val medLogs = remember(logs) { com.malluwayne.batbloom.meds.DoseLogs(logs) }
    val courseByKey = courseLogs.associateBy { it.key }
    fun itemsOn(d: LocalDate): List<DoseItem> = buildList {
        MedSchedule.dosesOn(meds, d).forEach { add(DoseItem.Med(it, medLogs.of(it))) }
        schedule.slotsOn(d).forEach { s -> add(DoseItem.Course(s, schedule.timeOf(s, zone).toLocalDateTime(), courseByKey[s.key])) }
    }.sortedBy { it.at }
    // Recomputed only when the data or the day changes, not on every clock tick.
    val items = remember(meds, logs, courseLogs, schedule, today, zone) { itemsOn(today) }
    val yesterdayOpen = remember(meds, logs, courseLogs, schedule, today, zone) { itemsOn(today.minusDays(1)).filter { it.open } }
    val allItems = (yesterdayOpen + items).associateBy { it.key }
    val week = remember(meds, logs, courseLogs, schedule, today, zone) {
        (6 downTo 0).map { today.minusDays(it.toLong()) }.map { d -> itemsOn(d).let { l -> DayDoses(d, l.size, l.count { it.status == DoseStatus.TAKEN }) } }
    }
    val asNeeded = meds.filter { Frequency.of(it.frequency) == Frequency.AsNeeded && MedSchedule.isActive(it, today) }
    val active = meds.filter { !it.archived }
    val archived = meds.filter { it.archived }
    val courseOn = schedule.on && schedule.dayNumber(today) in 1..schedule.courseDays

    // Read again whenever the form closes.
    val unfinished = remember(editorOpen, meds) { MedDraft.load(ctx)?.first?.takeIf { d -> d.id == 0L || meds.any { it.id == d.id } } }
    Page(modifier, gap = Space.m, scroll = listScroll) {
        ScreenHeader("Medications", dayFmt.format(today)) {
            androidx.compose.material3.IconButton({ openEditor(newMed(today)) }) {
                androidx.compose.material3.Icon(Lucide.Plus, "Add a medication")
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                androidx.compose.material3.IconButton({ menu = true }) {
                    androidx.compose.material3.Icon(Lucide.More, "More")
                }
                androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                    androidx.compose.material3.DropdownMenuItem({ Text("History") }, { menu = false; history = true })
                    androidx.compose.material3.DropdownMenuItem({ Text("Reminders") }, { menu = false; reminders = true })
                    androidx.compose.material3.DropdownMenuItem({ Text("Varenicline course") }, { menu = false; courseDetail = true })
                    androidx.compose.material3.DropdownMenuItem({ Text("Share medication list (PDF)") }, {
                        menu = false; MedListPdf.share(ctx, meds.filter { !it.archived }, schedule, today)
                    })
                }
            }
        }

        unfinished?.let { d ->
            Group { NavRow((if (d.id == 0L) "Continue adding " else "Continue editing ") + d.name.ifBlank { "a medication" }, "Not saved yet", subtitleColor = Late) { openEditor(d) } }
        }

        // Today's progress and the week, like the Health app's summary
        if (items.isNotEmpty() || week.any { it.due > 0 }) {
            val done = items.count { it.status == DoseStatus.TAKEN }
            val logged = items.count { !it.open }
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (items.isEmpty()) "Nothing due today" else "$done of ${items.size} taken", style = MaterialTheme.typography.titleLarge)
                        val next = items.firstOrNull { it.open && it.at.isAfter(now.toLocalDateTime()) }
                        val due = week.filter { it.date != today }.sumOf { it.due }
                        val took = week.filter { it.date != today }.sumOf { it.taken.coerceAtMost(it.due) }
                        Text(
                            when {
                                items.isNotEmpty() && logged == items.size -> "All logged for today"
                                next != null -> "Next at ${timeFmt.format(next.at)}"
                                items.isNotEmpty() -> "${items.size - logged} still to log"
                                due > 0 -> "${took * 100 / due}% taken in the last 6 days"
                                else -> ""
                            },
                            color = Muted, fontSize = Type.small,
                        )
                    }
                }
                WeekDots(week, today, Modifier.padding(top = 4.dp))
            }
        }

        if (items.isEmpty() && asNeeded.isEmpty() && active.isEmpty() && !schedule.on) {
            SectionCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    PillArt(MedForm.Capsule, "Round", Color(0xFFFF8FB1), Color(0xFFFFFFFF), Color(0xFF2E3360), 96.dp)
                    Text("Track your medications", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Add the medicines, vitamins and supplements you take. Batbloom reminds you on time and keeps a log.",
                        color = Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                    )
                    PrimaryButton("Add a medication", Modifier.padding(top = Space.m)) { openEditor(newMed(today)) }
                }
            }
        }

        if (yesterdayOpen.isNotEmpty()) {
            SectionTitle("Yesterday, not logged", Late)
            yesterdayOpen.groupBy { it.at }.forEach { (at, group) -> TimeGroup(at, group, now.toLocalDateTime(), true, ::take) { sheet = group.map { it.key } } }
        }

        if (items.isNotEmpty()) {
            SectionTitle("Today")
            items.groupBy { it.at }.forEach { (at, group) -> TimeGroup(at, group, now.toLocalDateTime(), false, ::take) { sheet = group.map { it.key } } }
        }

        // As needed: log whenever you take one
        if (asNeeded.isNotEmpty()) {
            SectionCard("As needed") {
                asNeeded.forEach { m ->
                    val todays = logs.filter { it.medId == m.id && it.slot == null && Instant.ofEpochMilli(it.actedAt).atZone(zone).toLocalDate() == today }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PillArt(m, 44.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(m.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (todays.isEmpty()) (MedSchedule.strengthLabel(m).ifBlank { "Not taken today" })
                                else "${todays.size}× today · last ${timeFmt.format(Instant.ofEpochMilli(todays.maxOf { it.actedAt }).atZone(zone))} (${sinceLabel(nowMs - todays.maxOf { it.actedAt })})",
                                color = Muted, fontSize = Type.small,
                            )
                        }
                        TextButton({ askLog = m }) { Text("Log") }
                    }
                }
            }
        }

        // Your medications (with none at all, the card above already offers to add one)
        if (active.isNotEmpty() || schedule.on || courseLogs.isNotEmpty()) SectionCard("Your medications") {
            if (schedule.on || courseLogs.isNotEmpty()) MedListRow(
                art = { PillArt(VareniclineArt, 48.dp) },
                title = "Varenicline",
                subtitle = when {
                    courseOn -> "Quit-smoking course · day ${schedule.dayNumber(today)} of ${schedule.courseDays}"
                    !schedule.on -> "Quit-smoking course · off"
                    schedule.dayNumber(today) < 1 -> "Quit-smoking course · starts ${DateTimeFormatter.ofPattern("d MMM").format(schedule.start)}"
                    else -> "Quit-smoking course · finished"
                },
                onClick = { courseDetail = true },
            )
            active.forEach { m ->
                val supply = remember(m, today, medLogs) { MedSchedule.supply(m, today, medLogs) }
                val short = supply != null && !supply.enough && (supply.days <= 7 || supply.doses == 0)
                MedListRow(
                    art = { PillArt(m, 48.dp) },
                    title = m.name + MedSchedule.strengthLabel(m).let { if (it.isBlank()) "" else " · $it" },
                    subtitle = if (MedSchedule.finished(m, today)) "Course finished \u00B7 tap to archive" else MedSchedule.summary(m) + when {
                        m.stock < 0 -> ""
                        short -> " · only ${MedSchedule.fmtQty(m.stock)} left"
                        supply != null && !supply.enough -> " · ${MedSchedule.fmtQty(m.stock)} left, until ${DateTimeFormatter.ofPattern("d MMM").format(supply.until)}"
                        else -> " · ${MedSchedule.fmtQty(m.stock)} left"
                    },
                    warn = short,
                    onClick = { detailId = m.id },
                )
            }
            if (active.isEmpty() && !schedule.on) CardLink({ openEditor(newMed(today)) }) { Text("Add a medication") }
        }
        if (archived.isNotEmpty()) SectionCard("Archived") {
            archived.forEach { m -> MedListRow({ PillArt(m, 40.dp) }, m.name, "Archived", onClick = { detailId = m.id }) }
        }
        Text(
            "Batbloom doesn't check for interactions between medicines: ask your doctor or pharmacist.",
            Modifier.fillMaxWidth(), color = Muted, style = MaterialTheme.typography.bodySmall,
        )
    }

    sheet?.let { keys ->
        val group = keys.mapNotNull { allItems[it] }
        // Its doses can all go (logged from a notification, or midnight passed): close it in an effect, never by
        // writing state while drawing.
        if (group.isEmpty()) LaunchedEffect(keys) { sheet = null } else LogSheet(group, now) { sheet = null }
    }
    askLog?.let { m ->
        LogAsNeededSheet(m, onClose = { askLog = null }) { qty ->
            app.appScope.launch {
                val id = Trouble.guard(app, Trouble.DOSE) { Meds.logAsNeeded(app, m, qty) } ?: return@launch
                Notice.show("${m.name} logged, ${MedSchedule.qtyLabel(m, qty)}") { app.appScope.launch { Trouble.guard(app, Trouble.DOSE) { Meds.undo(app, id) } } }
            }
        }
    }
}

/** "3h 10m ago", "25m ago". */
fun sinceLabel(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return when {
        m < 1 -> "just now"
        m < 60 -> "${m}m ago"
        m < 48 * 60 -> "${m / 60}h ${m % 60}m ago"
        else -> "${m / 1440} days ago"
    }
}

fun newMed(today: LocalDate) = MedEntity(name = "", form = MedForm.Tablet.name, startDate = today.toString(), times = "08:00*1")
