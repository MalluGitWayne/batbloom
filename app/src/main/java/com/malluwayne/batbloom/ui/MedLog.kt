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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Trouble
import com.malluwayne.batbloom.data.DoseLogEntity
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedLogEntity
import com.malluwayne.batbloom.meds.MedDose
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.Meds
import com.malluwayne.batbloom.quit.DoseAlarms
import com.malluwayne.batbloom.quit.DoseSlot
import com.malluwayne.batbloom.quit.Doses
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.launch


// Today's doses grouped by time, and the confirm-before-log sheet.

/** One scheduled dose in the log: of a medication, or of the varenicline course. */
internal sealed class DoseItem(val at: LocalDateTime) {
    class Med(val dose: MedDose, val log: MedLogEntity?) : DoseItem(dose.at)
    class Course(val slot: DoseSlot, at: LocalDateTime, val log: DoseLogEntity?) : DoseItem(at)
    val status: String? get() = when (this) { is Med -> log?.status; is Course -> log?.status }
    val takenAt: Long? get() = when (this) { is Med -> log?.actedAt; is Course -> log?.actedAt }
    val open get() = status == null
    val key: String get() = when (this) { is Med -> "m${dose.med.id}-${dose.slot}"; is Course -> "c${slot.key}" }
}

/**
 * A scheduled time with its doses. Around its time "Take" logs them in one tap; earlier or later "Log" opens the sheet,
 * where the time can be set. Tapping a dose always opens the sheet.
 */
@Composable
internal fun TimeGroup(at: LocalDateTime, group: List<DoseItem>, now: LocalDateTime, past: Boolean, onTake: (List<DoseItem>) -> Unit, onLog: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val open = group.any { it.open }
    val late = open && now.isAfter(at.plusMinutes(60))
    val onTime = !now.isBefore(at.minusMinutes(60)) && !now.isAfter(at.plusMinutes(60))
    val allTaken = group.all { it.status == DoseStatus.TAKEN }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(timeFmt.format(at), fontWeight = FontWeight.Bold, fontSize = Type.body, color = if (late) Late else MaterialTheme.colorScheme.onSurface)
            Text(
                "  " + partOfDay(at.toLocalTime()), color = Muted, fontSize = Type.small, modifier = Modifier.weight(1f),
            )
            when {
                open && onTime -> androidx.compose.material3.FilledTonalButton({ onTake(group.filter { it.open }) }) { Text(if (group.count { it.open } > 1) "Take all" else "Take") }
                open -> TextButton(onLog) { Text(if (group.count { it.open } > 1) "Log all" else "Log") }
                else -> TextButton(onLog) { Text(if (allTaken) "All taken" else "Edit", color = Muted, fontWeight = FontWeight.Normal) }
            }
        }
        group.forEach { i ->
            val (art, title, sub) = describe(i)
            val status = i.status
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = onLog).heightIn(min = 48.dp)) {
                Box(Modifier.alpha(when (status) { DoseStatus.TAKEN -> 0.55f; DoseStatus.SKIPPED -> 0.35f; else -> 1f })) { art() }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        title, fontWeight = FontWeight.SemiBold,
                        color = if (status == null) MaterialTheme.colorScheme.onSurface else Muted,
                        textDecoration = if (status == DoseStatus.SKIPPED) TextDecoration.LineThrough else null,
                    )
                    Text(
                        when (status) {
                            DoseStatus.TAKEN -> "Taken" + (i.takenAt?.let { " at " + timeFmt.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: "")
                            DoseStatus.SKIPPED -> "Skipped"
                            else -> sub
                        },
                        color = Muted,
                        fontSize = Type.small,
                    )
                }
                StatusDot(status, late || past)
            }
        }
    }
}

/** Taken: a filled tick. Skipped: a grey cross. Still to take: an empty ring, orange when it's late. */
@Composable
private fun StatusDot(status: String?, late: Boolean) {
    val ring = if (late) Late else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    Box(
        Modifier.size(28.dp).then(
            when (status) {
                DoseStatus.TAKEN -> Modifier.background(Accent, CircleShape)
                DoseStatus.SKIPPED -> Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f), CircleShape)
                else -> Modifier.border(2.dp, ring, CircleShape)
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            DoseStatus.TAKEN -> Icon(Lucide.Check, "Taken", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
            DoseStatus.SKIPPED -> Icon(Lucide.Close, "Skipped", tint = Muted, modifier = Modifier.size(16.dp))
        }
    }
}

private fun partOfDay(t: LocalTime) = when (t.hour) {
    in 4..11 -> "Morning"
    in 12..16 -> "Afternoon"
    in 17..20 -> "Evening"
    else -> "Night"
}

internal fun describe(i: DoseItem): Triple<@Composable () -> Unit, String, String> = when (i) {
    is DoseItem.Med -> Triple(
        { PillArt(i.dose.med, 44.dp) }, i.dose.med.name,
        listOf(MedSchedule.strengthLabel(i.dose.med), MedSchedule.qtyLabel(i.dose.med, i.dose.qty)).filter { it.isNotBlank() }.joinToString(" · "),
    )
    is DoseItem.Course -> Triple({ PillArt(VareniclineArt, 44.dp) }, "Varenicline", "${Doses.formatMg(i.slot.mg)} · course day ${i.slot.day}")
}

/**
 * The Health-app style log sheet: choose Taken or Skipped for each dose at this time and when you took them,
 * then confirm with Log. Nothing is saved until you press it.
 */
@Composable
internal fun LogSheet(group: List<DoseItem>, now: ZonedDateTime, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val zone = ZoneId.systemDefault()
    val scheduled = group.first().at.atZone(zone)
    val closeHours by BatbloomApp.instance.prefs.closeHours.collectAsState()
    val schedule by BatbloomApp.instance.prefs.schedule.collectAsState()
    // A missed varenicline dose with the next one close: the user's rule is to skip it, never double up.
    val skipCourse = group.filterIsInstance<DoseItem.Course>().filter { c ->
        c.open && now.isAfter(scheduled.plusMinutes(60)) &&
            Doses.missedAdvice(now, schedule.slotsFrom(c.slot.date).map { schedule.timeOf(it, zone) }.firstOrNull { it.isAfter(scheduled) }, closeHours) == Doses.Missed.Skip
    }.map { it.key }.toSet()
    // Default: Taken for open doses (Skipped where the rule says so), their current status for logged ones.
    val choice = remember(group.map { it.key }) {
        androidx.compose.runtime.mutableStateMapOf<String, String?>().apply {
            group.forEach { put(it.key, it.status ?: if (it.key in skipCourse) DoseStatus.SKIPPED else DoseStatus.TAKEN) }
        }
    }
    val sameDay = scheduled.toLocalDate() == now.toLocalDate()
    var whenMode by remember { mutableStateOf(if (sameDay) "now" else "scheduled") }
    var custom by remember { mutableStateOf<ZonedDateTime?>(null) }
    var pickTime by remember { mutableStateOf(false) }
    var stillToCome by remember { mutableStateOf<LocalTime?>(null) } // picked, but not a time it can have been taken
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    fun at() = when (whenMode) { "scheduled" -> scheduled; "custom" -> custom ?: now; else -> now }.toInstant().toEpochMilli()
    // Already logged and unchanged: keeps its time unless a time was picked on purpose.
    val changes = group.filter { i ->
        val c = choice[i.key]
        c != i.status || (c == DoseStatus.TAKEN && whenMode != "now" && i.takenAt != at())
    }

    Sheet((if (sameDay) "" else "Yesterday, ") + timeFmt.format(scheduled), onClose, if (changes.isEmpty()) "Done" else "Log", onDone = {
        if (changes.isNotEmpty()) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
            logDoses(ctx, changes.map { it to choice[it.key] }, at())
        }
        true
    }) {
        // Missed course dose: the user's own rule about doubling up
        if (skipCourse.isNotEmpty()) Text(
            "Varenicline: the next dose is close, so skip this one. Never take two at once.", color = Late, fontSize = Type.small,
        )
        group.forEach { i ->
            val (art, title, sub) = describe(i)
            // With large text the buttons go under the name, so it isn't squeezed into a few letters a line.
            val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
            Row(verticalAlignment = Alignment.CenterVertically) {
                art()
                Column(Modifier.weight(1f).padding(start = 12.dp, end = Space.s)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    if (sub.isNotBlank()) Text(sub, color = Muted, fontSize = Type.caption)
                    if (large) Segmented(choice[i.key]) { choice[i.key] = it }
                }
                if (!large) Segmented(choice[i.key]) { choice[i.key] = it }
            }
        }
        if (group.any { it.open }) TextButton({ group.forEach { choice[it.key] = DoseStatus.SKIPPED } }) { Text("Skip all") }
        Text("Taken at", color = Muted, fontSize = Type.small, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ChoiceChip("Now", whenMode == "now") { whenMode = "now"; stillToCome = null }
            // Before its time a dose can only be taken early.
            if (!scheduled.isAfter(now)) ChoiceChip(timeFmt.format(scheduled), whenMode == "scheduled") { whenMode = "scheduled"; stillToCome = null }
            ChoiceChip(if (whenMode == "custom" && custom != null) timeFmt.format(custom!!) else "Other…", whenMode == "custom") { pickTime = true }
        }
        // Taken on another day than the dose's own: say which.
        custom?.takeIf { whenMode == "custom" && it.toLocalDate() != scheduled.toLocalDate() }?.let {
            Text("That's ${com.malluwayne.batbloom.meds.MissedDoses.stamp(it.toLocalDateTime())}.", color = Muted, fontSize = Type.small)
        }
        stillToCome?.let { Text("${timeFmt.format(it)} is still to come, so it can't be used.", color = Late, fontSize = Type.small) }
    }
    if (pickTime) TimeDialog((custom ?: now).toLocalTime(), { pickTime = false }) {
        custom = Doses.takenAt(scheduled, it, ZonedDateTime.now(zone))
        whenMode = if (custom == null) "now" else "custom"
        stillToCome = if (custom == null) it else null
    }
}

/** Logs doses due at one time as [at] (now, if that's still to come), says so, and offers to put them back as they were. */
internal fun logDoses(ctx: android.content.Context, changes: List<Pair<DoseItem, String?>>, at: Long) {
    @Suppress("NAME_SHADOWING") val at = minOf(at, System.currentTimeMillis())
    val app = BatbloomApp.instance
    app.appScope.launch { Trouble.guard(app, Trouble.DOSE) {
        val new = mutableListOf<Long>() // log entries that didn't exist before
        changes.forEach { (i, status) ->
            when (i) {
                is DoseItem.Med -> if (status == null) i.log?.let { Meds.undo(ctx, it.id) } else Meds.mark(ctx, i.dose, status, at).let { if (i.log == null) new += it }
                is DoseItem.Course -> DoseAlarms.mark(ctx, i.slot, status, at)
            }
        }
        fun word(s: String?) = when (s) { DoseStatus.TAKEN -> "taken"; DoseStatus.SKIPPED -> "skipped"; else -> "not logged" }
        val counts = changes.groupBy { word(it.second) }.mapValues { it.value.size }
        val said = when {
            changes.size == 1 -> "${describe(changes[0].first).second} ${word(changes[0].second)}"
            counts.size == 1 -> "${changes.size} doses ${counts.keys.first()}"
            else -> counts.entries.joinToString(", ") { (w, n) -> "$n $w" } // "2 taken, 1 skipped"
        }
        Notice.show(said) {
            app.appScope.launch { Trouble.guard(app, Trouble.DOSE) {
                // Also brings the reminder back if the dose is still worth taking.
                if (new.isNotEmpty()) com.malluwayne.batbloom.meds.MedAlarms.undoAll(ctx, changes[0].first.at, new.toLongArray(), at)
                changes.forEach { (i, _) ->
                    when (i) {
                        is DoseItem.Med -> i.log?.let { Meds.mark(ctx, i.dose, it.status, it.actedAt) }
                        is DoseItem.Course -> if (i.log == null) DoseAlarms.undoMark(ctx, i.slot, at) else DoseAlarms.mark(ctx, i.slot, i.log.status, i.log.actedAt)
                    }
                }
            } }
        }
    } }
}

/** Taken / Skipped toggle; tapping the selected one clears it (not logged). */
@Composable
internal fun Segmented(value: String?, onChange: (String?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ChoiceChip("Skipped", value == DoseStatus.SKIPPED) { onChange(if (value == DoseStatus.SKIPPED) null else DoseStatus.SKIPPED) }
        ChoiceChip("Taken", value == DoseStatus.TAKEN) { onChange(if (value == DoseStatus.TAKEN) null else DoseStatus.TAKEN) }
    }
}
