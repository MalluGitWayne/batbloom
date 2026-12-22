@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.core.content.edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.meds.Frequency
import com.malluwayne.batbloom.meds.MedForm
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.MedTime
import com.malluwayne.batbloom.meds.Meds
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

// Three steps: what it is, when you take it, then a review (where its look, supply and notes are optional extras).
private val steps = listOf("What", "Schedule", "Review")

/** Adding or editing a medication, one question per page like the Health app. */
@Composable
fun MedEditor(start: MedEntity, modifier: Modifier, startStep: Int = 0, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = start.id == 0L
    var step by remember { mutableIntStateOf(startStep.coerceIn(0, steps.size - 1)) }

    var name by remember { mutableStateOf(start.name) }
    var form by remember { mutableStateOf(MedForm.of(start.form)) }
    var strength by remember { mutableStateOf(if (start.strength > 0) MedSchedule.fmtQty(start.strength) else "") }
    var unit by remember { mutableStateOf(start.unit) }
    var freq by remember { mutableStateOf(Frequency.of(start.frequency)) }
    var weekdays by remember { mutableIntStateOf(start.weekdays) }
    var interval by remember { mutableIntStateOf(start.intervalDays.coerceAtLeast(2)) }
    val startPhases = if (Frequency.of(start.frequency) == Frequency.Taper) MedSchedule.parsePhases(start.times) else emptyList()
    val times = remember {
        mutableStateListOf<MedTime>().apply {
            addAll((startPhases.firstOrNull()?.times ?: MedSchedule.parseTimes(start.times)).ifEmpty { listOf(MedTime(LocalTime.of(8, 0))) })
        }
    }
    val phases = remember { mutableStateListOf<com.malluwayne.batbloom.meds.Phase>().apply { addAll(startPhases) } }
    val others by remember { BatbloomApp.instance.db.meds().all() }.collectAsState(emptyList())
    val duplicate = others.firstOrNull { it.id != start.id && !it.archived && it.name.trim().equals(name.trim(), ignoreCase = true) }
    var startDate by remember { mutableStateOf(LocalDate.parse(start.startDate)) }
    var endDate by remember { mutableStateOf(start.endDate?.let { LocalDate.parse(it) }) }
    var shape by remember { mutableStateOf(start.shape) }
    var c1 by remember { mutableLongStateOf(start.color1) }
    var c2 by remember { mutableLongStateOf(start.color2) }
    var bg by remember { mutableLongStateOf(start.background) }
    var notes by remember { mutableStateOf(start.notes ?: "") }
    var stock by remember { mutableStateOf(if (start.stock >= 0) MedSchedule.fmtQty(start.stock) else "") }

    // Whether the supply was typed over here (a draft reopened later remembers that it was).
    var stockEdited by remember { mutableStateOf(MedDraft.stockEdited(ctx, start.id)) }

    fun build() = start.copy(
        name = name.trim(), form = form.name, strength = strength.toDoubleOrNull() ?: 0.0, unit = unit,
        shape = shape, color1 = c1, color2 = c2, background = bg, notes = notes.trim().ifBlank { null },
        frequency = freq.name, weekdays = weekdays, intervalDays = interval,
        // Two doses at the same minute would share one log slot: they're merged into one dose of both amounts.
        times = if (freq == Frequency.Taper) MedSchedule.formatPhases(phases.map { it.copy(times = mergeTimes(it.times)) }) else MedSchedule.formatTimes(mergeTimes(times)),
        startDate = startDate.toString(), endDate = endDate?.toString(), stock = stock.trim().toDoubleOrNull() ?: -1.0,
    )

    fun store() {
        com.malluwayne.batbloom.Nav.wantNotifications(ctx)
        val m = build()
        val setStock = stockEdited
        BatbloomApp.instance.appScope.launch { Meds.save(ctx, m, setStock) }
        onClose()
    }

    // Kept on disk as you go, so Android closing the app (or recreating the screen) half-way through doesn't lose it.
    val draft = build()
    LaunchedEffect(draft, step, stockEdited) { MedDraft.save(ctx, draft, step, stockEdited) }
    // Leaving for another tab drops it, as before; the screen merely being recreated keeps it.
    DisposableEffect(Unit) { onDispose { if (com.malluwayne.batbloom.Nav.tab.value != com.malluwayne.batbloom.Nav.MEDS) MedDraft.clear(ctx) } }

    val scheduleOk = when (freq) {
        Frequency.AsNeeded -> true
        // Steps may not share a day: only the first matching step counts, so the other's doses would quietly vanish.
        Frequency.Taper -> phases.isNotEmpty() && phases.all { it.times.isNotEmpty() } && MedSchedule.phasesOverlap(phases) == null
        else -> times.isNotEmpty() && (freq != Frequency.Weekdays || weekdays != 0)
    }
    val canNext = when (step) {
        0 -> name.isNotBlank()
        1 -> scheduleOk
        else -> true
    }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step == 0) TextButton(onClose) { Text("Cancel") } else BackLink("Back") { step-- }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                steps.indices.forEach { i ->
                    Box(Modifier.size(if (i == step) 9.dp else 6.dp).background(if (i <= step) Accent else MaterialTheme.colorScheme.outlineVariant, CircleShape))
                }
            }
            Spacer(Modifier.weight(1f))
            if (!isNew) TextButton({ store() }, enabled = name.isNotBlank() && scheduleOk) { Text("Save") }
            else Spacer(Modifier.size(64.dp, 1.dp))
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                PillArt(form, shape, Color(c1), Color(c2), Color(bg), 84.dp)
            }
            when (step) {
                0 -> {
                    Title(if (isNew) "New medication" else "Edit medication", "The name on the box, what kind it is, and its strength if you know it.")
                    OutlinedTextField(
                        name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                    duplicate?.let { DuplicateNote(it) }
                    Label("Type")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MedForm.entries.forEach { f -> Choice(f.label, form == f) { form = f } }
                    }
                    Label("Strength (optional)")
                    OutlinedTextField(
                        strength, { strength = decimalInput(it) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("For example 500") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MedSchedule.units.forEach { u -> Choice(u, unit == u) { unit = u } }
                    }
                }
                1 -> ScheduleStep(
                    freq, { f ->
                        freq = f
                        // Picking "Changes over time" starts with two steps from the current times (here, not while drawing).
                        if (f == Frequency.Taper && phases.isEmpty()) {
                            phases.add(com.malluwayne.batbloom.meds.Phase(1, 7, times.toList()))
                            phases.add(com.malluwayne.batbloom.meds.Phase(8, 14, times.toList()))
                        }
                    }, weekdays, { weekdays = it }, interval, { interval = it }, times, phases,
                    startDate, { startDate = it }, endDate, { endDate = it }, form,
                )
                else -> {
                    Title("Review details", null)
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Display name") })
                    duplicate?.let { DuplicateNote(it) }
                    SectionCard {
                        LabeledRow("Type", form.label)
                        if ((strength.toDoubleOrNull() ?: 0.0) > 0) LabeledRow("Strength", "$strength $unit")
                        Text(MedSchedule.summary(build()), color = Muted, fontSize = Type.small)
                    }
                    OutlinedTextField(
                        stock, { stock = decimalInput(it); stockEdited = true }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("How many ${form.unitWord}s you have (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes (optional)") }, minLines = 2)
                    var look by remember { mutableStateOf(false) }
                    CardLink({ look = !look }) { Text(if (look) "Hide the look" else "Change how it looks") }
                    if (look) {
                        if (form == MedForm.Tablet) {
                            Label("Shape")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TabletShapes.forEach { s -> Choice(s, shape == s) { shape = s } } }
                        }
                        Label(if (form == MedForm.Capsule) "Left side" else "Colour")
                        Swatches(PillColors, c1) { c1 = it }
                        if (form != MedForm.Tablet) {
                            Label(if (form == MedForm.Capsule) "Right side" else "Cap and details")
                            Swatches(PillColors, c2) { c2 = it }
                        }
                        Label("Background")
                        Swatches(PillBackgrounds, bg) { bg = it }
                    }
                }
            }
        }
        Button(
            {
                if (step < steps.lastIndex) step++
                else store()
            },
            Modifier.fillMaxWidth().padding(vertical = 8.dp), enabled = canNext,
        ) { Text(if (step < steps.lastIndex) "Next" else if (isNew) "Add medication" else "Save") }
    }
}

@Composable
private fun DuplicateNote(m: MedEntity) {
    Text(
        "You already have ${m.name}" + MedSchedule.strengthLabel(m).let { if (it.isBlank()) "" else " ($it)" } + ". Adding it again can mean taking a double dose; edit the existing one instead if it's the same medicine.",
        color = MaterialTheme.colorScheme.error, fontSize = Type.small,
    )
}

@Composable
private fun Title(title: String, sub: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        sub?.let { Text(it, color = Muted, fontSize = Type.small) }
    }
}

@Composable
private fun Label(s: String) = Text(s, color = Muted, fontSize = Type.small, fontWeight = FontWeight.SemiBold)

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    val lav = Accent
    Text(
        label, fontSize = Type.small, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .background(if (selected) lav else MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(50))
            .border(1.dp, if (selected) lav else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

@Composable
private fun Swatches(colors: List<Long>, selected: Long, onPick: (Long) -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { c ->
            Box(
                Modifier.size(36.dp)
                    .border(if (c == selected) 3.dp else 1.dp, if (c == selected) ring else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .padding(if (c == selected) 5.dp else 1.dp)
                    .background(Color(c), CircleShape)
                    .clickable { onPick(c) },
            )
        }
    }
}

@Composable
private fun ScheduleStep(
    freq: Frequency, setFreq: (Frequency) -> Unit,
    weekdays: Int, setWeekdays: (Int) -> Unit,
    interval: Int, setInterval: (Int) -> Unit,
    times: MutableList<MedTime>,
    phases: MutableList<com.malluwayne.batbloom.meds.Phase>,
    startDate: LocalDate, setStart: (LocalDate) -> Unit,
    endDate: LocalDate?, setEnd: (LocalDate?) -> Unit,
    form: MedForm,
) {
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }
    val df = remember { DateTimeFormatter.ofPattern("EEE d MMM yyyy") }
    var editTime by remember { mutableStateOf<Int?>(null) }
    var editPhaseTime by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pickDate by remember { mutableStateOf<String?>(null) }
    val unitWord = { q: Double -> MedSchedule.qtyLabel(MedEntity(name = "", form = form.name, startDate = "2000-01-01"), q) }

    Title("Set a schedule", "When will you take this?")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Frequency.entries.forEach { f -> Choice(f.label, freq == f) { setFreq(f) } }
    }
    when (freq) {
        Frequency.Weekdays -> {
            Label("Days")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayOfWeek.entries.forEach { d ->
                    val bit = 1 shl (d.value - 1)
                    val on = weekdays and bit != 0
                    val lav = Accent
                    Box(
                        Modifier.size(40.dp).background(if (on) lav else MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                            .clickable { setWeekdays(weekdays xor bit) },
                        contentAlignment = Alignment.Center,
                    ) { Text(d.name.take(1), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        Frequency.Interval -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Every", Modifier.padding(end = 8.dp))
            TextButton({ setInterval((interval - 1).coerceAtLeast(2)) }) { Text("−", fontSize = Type.title) }
            Text("$interval days", fontWeight = FontWeight.SemiBold)
            TextButton({ setInterval((interval + 1).coerceAtMost(60)) }) { Text("+", fontSize = Type.title) }
        }
        else -> {}
    }
    if (freq == Frequency.AsNeeded) {
        Label("Usual dose")
        val q = times.firstOrNull()?.qty ?: 1.0
        QtyStepper(q, { v -> if (times.isEmpty()) times.add(MedTime(LocalTime.of(8, 0), v)) else times[0] = times[0].copy(qty = v) }, unitWord)
        Text("No reminders. Log it from the Meds tab whenever you take it.", color = Muted, fontSize = Type.small)
    } else if (freq == Frequency.Taper) {
        Text("For doses that step up or down, like a starter pack or a tapering course. Day 1 is the start date.", color = Muted, fontSize = Type.small)
        MedSchedule.phasesOverlap(phases)?.let { (a, b) ->
            Text("Steps $a and $b share a day. Change their days so each day is in one step.", color = MaterialTheme.colorScheme.error, fontSize = Type.small)
        }
        phases.forEachIndexed { pi, ph ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Step ${pi + 1}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (phases.size > 1) TextButton({ phases.removeAt(pi) }) { Text("Remove", color = Muted, fontSize = Type.small) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Days", Modifier.weight(1f))
                    TextButton({ phases[pi] = ph.copy(from = (ph.from - 1).coerceAtLeast(1)) }) { Text("\u2212") }
                    Text("${ph.from}", fontWeight = FontWeight.SemiBold)
                    TextButton({ phases[pi] = ph.copy(from = (ph.from + 1).coerceAtMost(ph.to)) }) { Text("+") }
                    Text("to")
                    TextButton({ phases[pi] = ph.copy(to = (ph.to - 1).coerceAtLeast(ph.from)) }) { Text("\u2212") }
                    Text("${ph.to}", fontWeight = FontWeight.SemiBold)
                    TextButton({ phases[pi] = ph.copy(to = ph.to + 1) }) { Text("+") }
                }
                ph.times.forEachIndexed { ti, mt ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            tf.format(mt.time), fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(Radius.small)).clickable { editPhaseTime = pi to ti }.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton({ phases[pi] = ph.copy(times = ph.times.toMutableList().also { it[ti] = mt.copy(qty = (mt.qty - 0.5).coerceAtLeast(0.5)) }) }) { Text("\u2212") }
                        Text(unitWord(mt.qty), fontSize = Type.small)
                        TextButton({ phases[pi] = ph.copy(times = ph.times.toMutableList().also { it[ti] = mt.copy(qty = mt.qty + 0.5) }) }) { Text("+") }
                        if (ph.times.size > 1) TextButton({ phases[pi] = ph.copy(times = ph.times.toMutableList().also { it.removeAt(ti) }) }) { Text("\u2715", color = Muted) }
                    }
                }
                CardLink({
                    val last = ph.times.maxOfOrNull { it.time } ?: LocalTime.of(8, 0)
                    phases[pi] = ph.copy(times = ph.times + MedTime(freeTime(last.plusHours(12).withMinute(0), ph.times.map { it.time })))
                }) { Text("+ Add a time") }
            }
        }
        CardLink({
            // No steps yet (a saved course whose steps couldn't be read): start at day 1.
            val last = phases.lastOrNull()
            phases.add(
                if (last == null) com.malluwayne.batbloom.meds.Phase(1, 7, times.toList())
                else com.malluwayne.batbloom.meds.Phase(last.to + 1, last.to + 7, last.times),
            )
        }) { Text("+ Add a step") }
    } else {
        Label("Times")
        times.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    tf.format(t.time), fontWeight = FontWeight.SemiBold, fontSize = Type.body,
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(Radius.small)).clickable { editTime = i }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Spacer(Modifier.weight(1f))
                TextButton({ times[i] = t.copy(qty = (t.qty - 0.5).coerceAtLeast(0.5)) }) { Text("−") }
                Text(unitWord(t.qty), fontSize = Type.small)
                TextButton({ times[i] = t.copy(qty = t.qty + 0.5) }) { Text("+") }
                if (times.size > 1) TextButton({ times.removeAt(i) }) { Text("✕", color = Muted) }
            }
        }
        CardLink({
            val last = times.maxOfOrNull { it.time } ?: LocalTime.of(8, 0)
            times.add(MedTime(freeTime(last.plusHours(4).withMinute(0), times.map { it.time })))
        }) { Text("+ Add a time") }
    }
    Label("Duration")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Starts", Modifier.weight(1f))
        TextButton({ pickDate = "start" }) { Text(df.format(startDate)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("End date", Modifier.weight(1f))
        if (endDate != null) TextButton({ pickDate = "end" }) { Text(df.format(endDate)) }
        Switch(endDate != null, { on -> setEnd(if (on) startDate.plusDays(13) else null) })
    }

    editTime?.let { i ->
        val t = times.getOrNull(i)?.time ?: LocalTime.of(8, 0)
        val st = rememberTimePickerState(t.hour, t.minute, false)
        AlertDialog(
            onDismissRequest = { editTime = null },
            confirmButton = { TextButton({ if (i < times.size) times[i] = times[i].copy(time = LocalTime.of(st.hour, st.minute)); editTime = null }) { Text("OK") } },
            dismissButton = { TextButton({ editTime = null }) { Text("Cancel") } },
            text = { TimePicker(st) },
        )
    }
    editPhaseTime?.let { (pi, ti) ->
        val ph = phases.getOrNull(pi)
        val t = ph?.times?.getOrNull(ti)?.time ?: LocalTime.of(8, 0)
        val st = rememberTimePickerState(t.hour, t.minute, false)
        AlertDialog(
            onDismissRequest = { editPhaseTime = null },
            confirmButton = {
                TextButton({
                    if (ph != null && ti < ph.times.size) phases[pi] = ph.copy(times = ph.times.toMutableList().also { it[ti] = it[ti].copy(time = LocalTime.of(st.hour, st.minute)) }.sortedBy { it.time })
                    editPhaseTime = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ editPhaseTime = null }) { Text("Cancel") } },
            text = { TimePicker(st) },
        )
    }
    pickDate?.let { which ->
        val initial = if (which == "start") startDate else endDate ?: startDate
        val st = rememberDatePickerState(initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = null },
            confirmButton = {
                TextButton({
                    st.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        if (which == "start") { setStart(d); if (endDate != null && endDate.isBefore(d)) setEnd(d) } else setEnd(if (d.isBefore(startDate)) startDate else d)
                    }
                    pickDate = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickDate = null }) { Text("Cancel") } },
        ) { DatePicker(st) }
    }
}

/** Doses at the same minute become one dose of their combined amount, in time order. */
internal fun mergeTimes(times: List<MedTime>): List<MedTime> =
    times.groupBy { it.time.withSecond(0).withNano(0) }.map { (t, l) -> MedTime(t, l.sumOf { it.qty }) }.sortedBy { it.time }

/** [want], or the next whole hour after it that isn't [used] yet. */
internal fun freeTime(want: LocalTime, used: List<LocalTime>): LocalTime =
    generateSequence(want) { it.plusHours(1) }.take(24).firstOrNull { it !in used } ?: want

/** Digits and one decimal point; a decimal comma counts as a point. */
internal fun decimalInput(s: String): String {
    val t = s.replace(',', '.').filter { it.isDigit() || it == '.' }
    val i = t.indexOf('.')
    return if (i < 0) t else t.substring(0, i + 1) + t.substring(i + 1).replace(".", "")
}
/**
 * The medication being added or edited, kept on disk while the editor is open. If Android closes the app half-way
 * through (or the screen is recreated), the Meds tab opens it again where you were. Cancel, Back, Save and leaving
 * for another tab clear it.
 */
internal object MedDraft {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("med_draft", android.content.Context.MODE_PRIVATE)

    fun save(c: android.content.Context, m: MedEntity, step: Int, stockEdited: Boolean = false) =
        sp(c).edit {
            putString("med", com.malluwayne.batbloom.data.Backup.medToJson(m).toString()).putInt("step", step)
                .putLong("id", m.id).putBoolean("stock_edited", stockEdited)
        }

    /** Whether the open draft of medication [id] has a supply typed into it. */
    fun stockEdited(c: android.content.Context, id: Long): Boolean = sp(c).getLong("id", -1L) == id && sp(c).getBoolean("stock_edited", false)

    /** The draft left open and its step, or null (also when it can't be read). */
    fun load(c: android.content.Context): Pair<MedEntity, Int>? {
        val json = sp(c).getString("med", null) ?: return null
        return runCatching { com.malluwayne.batbloom.data.Backup.medFromJson(org.json.JSONObject(json)) to sp(c).getInt("step", 0) }.getOrNull()
    }

    fun clear(c: android.content.Context) = sp(c).edit { clear() }
}