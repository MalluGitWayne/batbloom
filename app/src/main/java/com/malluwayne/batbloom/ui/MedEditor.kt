@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.malluwayne.batbloom.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Trouble
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.meds.Frequency
import com.malluwayne.batbloom.meds.MedForm
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.MedTime
import com.malluwayne.batbloom.meds.Meds
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

// Two steps: what it is, and when you take it. Its supply, notes and look are optional, on a page of their own.
private const val MAX_NAME = 60
private const val WHAT = 0
private const val SCHEDULE = 1
private const val DETAILS = 2

/**
 * Adding or editing a medication, one question per page like the Health app. [fromDraft]: [start] is what was typed
 * earlier and not saved yet. [onClose] also forgets the draft.
 */
@Composable
fun MedEditor(start: MedEntity, modifier: Modifier, startStep: Int = 0, fromDraft: Boolean = false, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = start.id == 0L
    var step by remember { mutableIntStateOf(startStep.coerceIn(WHAT, DETAILS)) }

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
    // The form as it opened (what was saved, written the way the form writes it): to know if anything changed.
    val opened = remember { build() }

    val scheduleOk = when (freq) {
        Frequency.AsNeeded -> true
        // Steps may not share a day: only the first matching step counts, so the other's doses would quietly vanish.
        Frequency.Taper -> phases.isNotEmpty() && phases.all { it.times.isNotEmpty() } && MedSchedule.phasesOverlap(phases) == null
        else -> times.isNotEmpty() && (freq != Frequency.Weekdays || weekdays != 0)
    }
    // Set once a button was tapped with something missing: from then on it's said next to the field.
    var checked by remember { mutableStateOf(false) }
    /** Whether [upTo] and the steps before it are filled in; if not, shows the step where something is missing. */
    fun complete(upTo: Int): Boolean {
        val missing = if (name.isBlank()) WHAT else if (upTo >= SCHEDULE && !scheduleOk) SCHEDULE else return true
        checked = true; step = missing
        return false
    }

    // Saved once, however fast it's tapped.
    var saved by remember { mutableStateOf(false) }
    fun store() {
        if (saved || !complete(DETAILS)) return
        saved = true
        com.malluwayne.batbloom.Nav.wantNotifications(ctx)
        val m = build()
        val setStock = stockEdited
        val app = BatbloomApp.instance
        app.appScope.launch {
            val id = Trouble.guard(app, Trouble.MEDICATION) { Meds.save(app, m, setStock) }
            // Not saved: the Meds tab offers the form again, with everything typed.
            if (id == null) MedDraft.save(app, m, DETAILS, setStock) else Notice.show("${m.name} " + if (isNew) "added" else "saved")
        }
        onClose()
    }

    // Kept on disk as you go, so opening another tab or Android closing the app half-way through doesn't lose it.
    val draft = build()
    var typed by remember { mutableStateOf(fromDraft) }
    LaunchedEffect(draft, stockEdited) { if (draft != opened) typed = true }
    LaunchedEffect(draft, step, stockEdited, typed) { if (typed) MedDraft.save(ctx, draft, step, stockEdited) }
    var askDiscard by remember { mutableStateOf(false) }
    // Back goes one step back; from the first step it leaves, asking first if something was typed.
    val back: () -> Unit = { if (step > 0) step-- else if (typed) askDiscard = true else onClose() }
    BackHandler { back() }
    if (askDiscard) AlertDialog(
        onDismissRequest = { askDiscard = false },
        title = { Text(if (isNew) "Discard this medication?" else "Discard your changes?") },
        text = { Text("What you typed here isn't saved yet.") },
        confirmButton = { TextButton({ askDiscard = false; onClose() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askDiscard = false }) { Text("Keep editing") } },
    )

    val nameMissing = checked && name.isBlank()
    Column(modifier.fillMaxSize().padding(Space.m), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = ContentWidth).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (step == 0) TextButton(back, contentPadding = PaddingValues(end = 12.dp)) { Text("Cancel") } else BackLink("Back", back)
            }
            if (step < DETAILS) Text("Step ${step + 1} of 2", color = Muted, fontSize = Type.small)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                if (!isNew) TextButton({ store() }) { Text("Save") }
            }
        }
        Column(
            // Each step starts at its top.
            Modifier.weight(1f).widthIn(max = ContentWidth).fillMaxWidth().verticalScroll(androidx.compose.runtime.key(step) { rememberScrollState() }).padding(vertical = Space.s),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            when (step) {
                0 -> {
                    Title(if (isNew) "New medication" else "Edit medication", "The name on the box, what kind it is, and its strength if you know it.")
                    OutlinedTextField(
                        name, { name = it.take(MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") },
                        isError = nameMissing, supportingText = if (nameMissing) ({ Text("Enter the name") }) else null,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    )
                    duplicate?.let { DuplicateNote(it) }
                    Label("Type")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        MedForm.entries.forEach { f -> ChoiceChip(f.label, form == f) { form = f } }
                    }
                    Label("Strength (optional)")
                    OutlinedTextField(
                        strength, { strength = decimalInput(it).take(8) }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("For example 500") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                        MedSchedule.units.forEach { u -> ChoiceChip(u, unit == u) { unit = u } }
                    }
                }
                1 -> { ScheduleStep(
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
                    Group {
                        NavRow("Supply, notes and look", if (stock.isBlank() && notes.isBlank()) "Optional" else listOfNotNull(stock.ifBlank { null }?.let { "$it left" }, notes.trim().ifBlank { null }).joinToString(" \u00B7 ").take(60)) { if (complete(SCHEDULE)) step = DETAILS }
                    }
                }
                else -> {
                    var look by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Title("More details", "All optional.") }
                        if (!look) PillArt(form, shape, Color(c1), Color(c2), Color(bg), 72.dp)
                    }
                    OutlinedTextField(name, { name = it.take(MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name") },
                        isError = nameMissing, supportingText = if (nameMissing) ({ Text("Enter the name") }) else null)
                    duplicate?.let { DuplicateNote(it) }
                    Group {
                        InfoRow("Type", form.label)
                        if ((strength.toDoubleOrNull() ?: 0.0) > 0) { RowLine(); InfoRow("Strength", "$strength $unit") }
                        RowLine()
                        NavRow("Schedule", MedSchedule.summary(build())) { step = SCHEDULE }
                    }
                    OutlinedTextField(
                        stock, { stock = decimalInput(it).take(7); stockEdited = true }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("How many ${form.unitWord}s you have (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    OutlinedTextField(notes, { notes = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Notes (optional)") }, minLines = 2)
                    if (!look) CardLink({ look = true }) { Text("Change how it looks") }
                    if (look) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PillArt(form, shape, Color(c1), Color(c2), Color(bg), 96.dp) }
                        if (form == MedForm.Tablet) {
                            Label("Shape")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TabletShapes.forEach { s -> ChoiceChip(s, shape == s) { shape = s } } }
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
        PrimaryButton(
            if (step == WHAT) "Next" else if (isNew) "Add medication" else "Save", Modifier.widthIn(max = ContentWidth).padding(top = Space.s),
        ) { if (step != WHAT) store() else if (complete(WHAT)) step = SCHEDULE }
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
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        sub?.let { Note(it) }
    }
}

@Composable
private fun Label(s: String) = Text(s, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun Swatches(colors: List<Long>, selected: Long, onPick: (Long) -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    val line = MaterialTheme.colorScheme.outline
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        colors.forEachIndexed { i, c ->
            val on = c == selected
            Box(
                Modifier.size(48.dp).clip(CircleShape).selectable(on, role = Role.RadioButton) { onPick(c) }
                    .semantics { contentDescription = "Colour ${i + 1} of ${colors.size}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(32.dp).background(Color(c), CircleShape).border(1.dp, line, CircleShape))
                if (on) Box(Modifier.size(42.dp).border(2.dp, ring, CircleShape))
            }
        }
    }
}

/** One dose of the day inside a [Group]: when, and how much. */
@Composable
private fun DoseLines(t: MedTime, amount: String, onTime: () -> Unit, onQty: (Double) -> Unit, onRemove: (() -> Unit)?) {
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }
    ValueRow("Time", tf.format(t.time), onTime)
    RowLine()
    StepLine("Amount", amount, canLess = t.qty > 0.5, onLess = { onQty((t.qty - 0.5).coerceAtLeast(0.5)) }) { onQty(t.qty + 0.5) }
    if (onRemove != null) {
        RowLine()
        ActionRow("Remove this time", onClick = onRemove)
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
    val df = remember { DateTimeFormatter.ofPattern("EEE d MMM yyyy") }
    var editTime by remember { mutableStateOf<Int?>(null) }
    var editPhaseTime by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pickDate by remember { mutableStateOf<String?>(null) }
    val unitWord = { q: Double -> MedSchedule.qtyLabel(MedEntity(name = "", form = form.name, startDate = "2000-01-01"), q) }

    Title("Set a schedule", "When will you take this?")
    Group(Modifier.selectableGroup()) {
        Frequency.entries.forEachIndexed { i, f -> if (i > 0) RowLine(); ChoiceRow(f.label, freq == f) { setFreq(f) } }
    }
    when (freq) {
        Frequency.Weekdays -> {
            Label("Days")
            Row(Modifier.fillMaxWidth()) {
                DayOfWeek.entries.forEach { d ->
                    val bit = 1 shl (d.value - 1)
                    val on = weekdays and bit != 0
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(CircleShape).toggleable(on, role = Role.Checkbox) { setWeekdays(weekdays xor bit) }
                            .semantics { contentDescription = d.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(40.dp).background(if (on) Accent else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape))
                        Text(d.name.take(1), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (weekdays == 0) Note("Pick at least one day.", MaterialTheme.colorScheme.error)
        }
        Frequency.Interval -> Group {
            StepLine("Every", "$interval days", interval > 2, interval < 60, { setInterval((interval - 1).coerceAtLeast(2)) }) { setInterval((interval + 1).coerceAtMost(60)) }
        }
        else -> {}
    }
    if (freq == Frequency.AsNeeded) {
        val q = times.firstOrNull()?.qty ?: 1.0
        val setQ = { v: Double -> if (times.isEmpty()) { times.add(MedTime(LocalTime.of(8, 0), v)); Unit } else times[0] = times[0].copy(qty = v) }
        Group { StepLine("Usual dose", unitWord(q), canLess = q > 0.5, onLess = { setQ((q - 0.5).coerceAtLeast(0.5)) }) { setQ(q + 0.5) } }
        Note("No reminders. Log it from the Meds tab whenever you take it.")
    } else if (freq == Frequency.Taper) {
        Note("For doses that step up or down, like a starter pack or a tapering course. Day 1 is the start date.")
        MedSchedule.phasesOverlap(phases)?.let { (a, b) ->
            Text("Steps $a and $b share a day. Change their days so each day is in one step.", color = MaterialTheme.colorScheme.error, fontSize = Type.small)
        }
        phases.forEachIndexed { pi, ph ->
            fun setTimes(change: (MutableList<MedTime>) -> Unit) { phases[pi] = ph.copy(times = ph.times.toMutableList().also(change)) }
            Label("Step ${pi + 1}")
            Group {
                StepLine("From", "Day ${ph.from}", ph.from > 1, ph.from < ph.to, { phases[pi] = ph.copy(from = ph.from - 1) }) { phases[pi] = ph.copy(from = ph.from + 1) }
                RowLine()
                StepLine("To", "Day ${ph.to}", ph.to > ph.from, true, { phases[pi] = ph.copy(to = ph.to - 1) }) { phases[pi] = ph.copy(to = ph.to + 1) }
                ph.times.forEachIndexed { ti, mt ->
                    RowLine()
                    DoseLines(
                        mt, unitWord(mt.qty), { editPhaseTime = pi to ti }, { q -> setTimes { it[ti] = mt.copy(qty = q) } },
                        if (ph.times.size > 1) ({ setTimes { it.removeAt(ti) } }) else null,
                    )
                }
                RowLine()
                ActionRow("Add a time") {
                    val last = ph.times.maxOfOrNull { it.time } ?: LocalTime.of(8, 0)
                    setTimes { l -> l.add(MedTime(freeTime(last.plusHours(12).withMinute(0), ph.times.map { it.time }))) }
                }
                if (phases.size > 1) { RowLine(); ActionRow("Remove step ${pi + 1}") { phases.removeAt(pi) } }
            }
        }
        CardLink({
            // No steps yet (a saved course whose steps couldn't be read): start at day 1.
            val last = phases.lastOrNull()
            phases.add(
                if (last == null) com.malluwayne.batbloom.meds.Phase(1, 7, times.toList())
                else com.malluwayne.batbloom.meds.Phase(last.to + 1, last.to + 7, last.times),
            )
        }) { Text("Add a step") }
    } else {
        Label("Times")
        times.forEachIndexed { i, t ->
            Group {
                DoseLines(t, unitWord(t.qty), { editTime = i }, { times[i] = t.copy(qty = it) }, if (times.size > 1) ({ times.removeAt(i) }) else null)
            }
        }
        CardLink({
            val last = times.maxOfOrNull { it.time } ?: LocalTime.of(8, 0)
            times.add(MedTime(freeTime(last.plusHours(4).withMinute(0), times.map { it.time })))
        }) { Text("Add a time") }
    }
    Label("Duration")
    Group {
        ValueRow("Starts", df.format(startDate)) { pickDate = "start" }
        RowLine()
        SwitchRow("End date", null, endDate != null) { on -> setEnd(if (on) startDate.plusDays(13) else null) }
        if (endDate != null) { RowLine(); ValueRow("Ends", df.format(endDate)) { pickDate = "end" } }
    }

    editTime?.let { i ->
        TimeDialog(times.getOrNull(i)?.time ?: LocalTime.of(8, 0), { editTime = null }) { if (i < times.size) times[i] = times[i].copy(time = it) }
    }
    editPhaseTime?.let { (pi, ti) ->
        val ph = phases.getOrNull(pi)
        TimeDialog(ph?.times?.getOrNull(ti)?.time ?: LocalTime.of(8, 0), { editPhaseTime = null }) { t ->
            if (ph != null && ti < ph.times.size) phases[pi] = ph.copy(times = ph.times.toMutableList().also { it[ti] = it[ti].copy(time = t) }.sortedBy { it.time })
        }
    }
    pickDate?.let { which ->
        DateDialog(if (which == "start") startDate else endDate ?: startDate, { pickDate = null }) { d ->
            if (which == "start") { setStart(d); if (endDate != null && endDate.isBefore(d)) setEnd(d) } else setEnd(if (d.isBefore(startDate)) startDate else d)
        }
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
 * through, or you open another tab, the Meds tab offers it again. Saving or discarding clears it.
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

    /** On disk at once: a restore clears it too, right before the app restarts. */
    fun clear(c: android.content.Context) = sp(c).edit(commit = true) { clear() }
}