package com.malluwayne.batbloom.meds

import androidx.core.content.edit

import com.malluwayne.batbloom.data.MedEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** What a medication is; decides its picture and the word for one unit. */
enum class MedForm(val label: String, val unitWord: String) {
    Tablet("Tablet", "tablet"), Capsule("Capsule", "capsule"), Liquid("Liquid", "mL"), Drops("Drops", "drop"),
    Spray("Spray", "spray"), Inhaler("Inhaler", "puff"), Injection("Injection", "injection"), Cream("Cream", "application"),
    Patch("Patch", "patch"), Other("Other", "dose");

    companion object { fun of(s: String) = entries.firstOrNull { it.name == s } ?: Other }
}

enum class Frequency(val label: String) {
    Daily("Every day"), Weekdays("On specific days"), Interval("Every few days"), Taper("Changes over time"), AsNeeded("As needed");

    companion object { fun of(s: String) = entries.firstOrNull { it.name == s } ?: Daily }
}

/** A tapering step: from day [from] to day [to] (1 = start date), these times and amounts. */
data class Phase(val from: Int, val to: Int, val times: List<MedTime>)

/** A scheduled time and how many units to take then. */
data class MedTime(val time: LocalTime, val qty: Double = 1.0)

/** One scheduled dose of one medication. [slot] identifies it in the log. */
data class MedDose(val med: MedEntity, val date: LocalDate, val time: LocalTime, val qty: Double) {
    val slot: String get() = slotOf(date, time)
    val at: LocalDateTime get() = date.atTime(time)
}

// Locale.ROOT: with the phone's own locale, Marathi, Bengali or Arabic phones would write native digits, which
// LocalTime.parse can't read back.
fun slotOf(date: LocalDate, time: LocalTime): String = "${date}T${"%02d:%02d".format(java.util.Locale.ROOT, time.hour, time.minute)}"

/** Native digits (०८:००, ۰۸:۰۰) as ASCII, so times saved by older versions in another locale's digits still read. */
internal fun asciiDigits(s: String): String =
    if (s.all { it.code < 128 }) s else buildString { s.forEach { c -> append(if (c.isDigit()) ('0' + Character.digit(c, 10)) else c) } }

object MedSchedule {
    val units = listOf("mg", "mcg", "g", "mL", "%", "IU", "units")

    fun parseTimes(s: String): List<MedTime> = asciiDigits(s).split(';').mapNotNull { part ->
        val bits = part.trim().split('*')
        val t = runCatching { LocalTime.parse(bits[0].trim()) }.getOrNull() ?: return@mapNotNull null
        MedTime(t, bits.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0)
    }.sortedBy { it.time }

    fun formatTimes(l: List<MedTime>): String = l.sortedBy { it.time }.joinToString(";") {
        "%02d:%02d*%s".format(java.util.Locale.ROOT, it.time.hour, it.time.minute, fmtQty(it.qty))
    }

    fun fmtQty(q: Double): String = if (q % 1.0 == 0.0) q.toInt().toString() else q.toString().trimEnd('0').trimEnd('.')

    fun isActive(m: MedEntity, date: LocalDate): Boolean {
        if (m.archived) return false
        val start = runCatching { LocalDate.parse(m.startDate) }.getOrNull() ?: return false
        if (date.isBefore(start)) return false
        m.endDate?.let { e -> runCatching { LocalDate.parse(e) }.getOrNull()?.let { if (date.isAfter(it)) return false } }
        return true
    }

    /** Whether [m] has scheduled doses on [date] (never for as-needed medications). */
    fun occursOn(m: MedEntity, date: LocalDate): Boolean {
        if (!isActive(m, date)) return false
        return when (Frequency.of(m.frequency)) {
            Frequency.Daily -> true
            Frequency.Weekdays -> m.weekdays and (1 shl (date.dayOfWeek.value - 1)) != 0
            Frequency.Interval -> {
                val start = LocalDate.parse(m.startDate)
                ChronoUnit.DAYS.between(start, date) % m.intervalDays.coerceAtLeast(1) == 0L
            }
            Frequency.Taper -> timesOn(m, date).isNotEmpty()
            Frequency.AsNeeded -> false
        }
    }

    // --- Tapering: phases are stored in `times` as "1-3=08:00*1|4-7=08:00*1;20:00*1" ---

    fun parsePhases(s: String): List<Phase> = asciiDigits(s).split('|').mapNotNull { part ->
        val (range, times) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        val (a, b) = range.split('-').mapNotNull { it.trim().toIntOrNull() }.takeIf { it.size == 2 } ?: return@mapNotNull null
        Phase(minOf(a, b), maxOf(a, b), parseTimes(times))
    }.sortedBy { it.from }

    /** The first two steps (numbered from 1, in the order given) that share a day, or null when none do. */
    fun phasesOverlap(l: List<Phase>): Pair<Int, Int>? {
        for (i in l.indices) for (j in i + 1 until l.size) {
            if (l[i].from <= l[j].to && l[j].from <= l[i].to) return (i + 1) to (j + 1)
        }
        return null
    }

    fun formatPhases(l: List<Phase>): String = l.sortedBy { it.from }.joinToString("|") { "${it.from}-${it.to}=${formatTimes(it.times)}" }

    /** Last day of a course: the end date, or the last step of a tapering course; null if it never ends. */
    fun courseEnd(m: MedEntity): LocalDate? {
        val end = m.endDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val taper = if (Frequency.of(m.frequency) == Frequency.Taper)
            parsePhases(m.times).maxOfOrNull { it.to }?.let { LocalDate.parse(m.startDate).plusDays(it - 1L) } else null
        return listOfNotNull(end, taper).minOrNull()
    }

    /** The course is over: [today] is after its last day. */
    fun finished(m: MedEntity, today: LocalDate): Boolean = courseEnd(m)?.let { today.isAfter(it) } == true

    /** Day number of [date] in the course (1 = start date). */
    fun dayNumber(m: MedEntity, date: LocalDate): Int = (ChronoUnit.DAYS.between(LocalDate.parse(m.startDate), date) + 1).toInt()

    /** The times and amounts for [date]: from the matching phase for tapering medications. */
    fun timesOn(m: MedEntity, date: LocalDate): List<MedTime> =
        if (Frequency.of(m.frequency) == Frequency.Taper) {
            val d = dayNumber(m, date)
            parsePhases(m.times).firstOrNull { d in it.from..it.to }?.times ?: emptyList()
        } else parseTimes(m.times)

    fun dosesOn(meds: List<MedEntity>, date: LocalDate): List<MedDose> =
        meds.filter { occursOn(it, date) }
            .flatMap { m -> timesOn(m, date).map { MedDose(m, date, it.time, it.qty) } }
            .sortedWith(compareBy<MedDose> { it.time }.thenBy { it.med.name.lowercase() })

    /** The first scheduled dose time strictly after [now], however far off a medication starts. */
    fun nextTime(meds: List<MedEntity>, now: LocalDateTime): LocalDateTime? = meds.mapNotNull { m ->
        val start = runCatching { LocalDate.parse(m.startDate) }.getOrNull() ?: return@mapNotNull null
        val from = maxOf(now.toLocalDate(), start)
        // Far enough for one full round of the schedule: a week, the interval, or the rest of a tapering course.
        val taper = if (Frequency.of(m.frequency) == Frequency.Taper) courseEnd(m)?.let { ChronoUnit.DAYS.between(from, it) } ?: 0 else 0
        (0..maxOf(8L, m.intervalDays + 1L, taper)).firstNotNullOfOrNull { i ->
            dosesOn(listOf(m), from.plusDays(i)).firstOrNull { it.at.isAfter(now) }?.at
        }
    }.minOrNull()

    /** Scheduled dose times at or before [now] and less than [hours] ago (yesterday's late doses included). */
    fun missedTimes(meds: List<MedEntity>, now: LocalDateTime, hours: Long): List<LocalDateTime> =
        listOf(now.toLocalDate().minusDays(1), now.toLocalDate())
            .flatMap { d -> dosesOn(meds, d).map { it.at } }
            .filter { !it.isAfter(now) && !now.isAfter(it.plusHours(hours)) }
            .distinct().sorted()

    /** The doses of [date] whose time was changed by editing [old] into [new]: (time before, time now). An added or removed one isn't moved. */
    fun movedDoses(old: MedEntity, new: MedEntity, date: LocalDate): List<Pair<LocalDateTime, LocalDateTime>> {
        val before = dosesOn(listOf(old), date).map { it.at }
        val after = dosesOn(listOf(new), date).map { it.at }
        return (before - after.toSet()).sorted().zip((after - before.toSet()).sorted())
    }

    /** Every scheduled time from [first] up to [now], both included. */
    fun timesBetween(meds: List<MedEntity>, first: LocalDateTime, now: LocalDateTime): List<LocalDateTime> =
        generateSequence(first.toLocalDate()) { it.plusDays(1) }.takeWhile { !it.isAfter(now.toLocalDate()) }
            .flatMap { d -> dosesOn(meds, d).map { it.at } }
            .filter { !it.isBefore(first) && !it.isAfter(now) }
            .distinct().sorted().toList()

    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

    fun summary(m: MedEntity): String {
        val times = parseTimes(m.times).joinToString(", ") { timeFmt.format(it.time) }
        return when (Frequency.of(m.frequency)) {
            Frequency.Daily -> "Every day · $times"
            Frequency.Weekdays -> weekdayLabel(m.weekdays) + " · $times"
            Frequency.Interval -> "Every ${m.intervalDays} days · $times"
            Frequency.Taper -> parsePhases(m.times).let { p -> "Changes over time · ${p.size} step${if (p.size == 1) "" else "s"}, ${p.maxOfOrNull { it.to } ?: 0} days" }
            Frequency.AsNeeded -> "As needed"
        }
    }

    fun weekdayLabel(mask: Int): String = when (mask and 0b1111111) {
        0b1111111 -> "Every day"
        0b0011111 -> "Weekdays"
        0b1100000 -> "Weekends"
        else -> DayOfWeek.entries.filter { mask and (1 shl (it.value - 1)) != 0 }
            .joinToString(", ") { it.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() } }
    }

    /** "500 mg", or "" when no strength is set. */
    fun strengthLabel(m: MedEntity): String = if (m.strength > 0) "${fmtQty(m.strength)} ${m.unit}" else ""

    /** "1 tablet", "2 tablets", "5 mL". */
    fun qtyLabel(m: MedEntity, qty: Double): String {
        val f = MedForm.of(m.form)
        val n = fmtQty(qty)
        return if (f.unitWord == "mL") "$n mL" else "$n ${f.unitWord}" + if (qty == 1.0) "" else "s"
    }

    /**
     * How far the supply goes. [until]: the last day before a dose it can't cover (the last dose's day when it's
     * [enough] for the whole course). [days]: how many days that is, today included while a dose of it is still to come.
     */
    data class Supply(val until: LocalDate, val days: Int, val doses: Int, val enough: Boolean) {
        /** About 3 days or less, or at most one more dose (a weekly one would otherwise only warn at none left). */
        val low: Boolean get() = !enough && (days <= 3 || doses <= 1)
    }

    /**
     * Follows the coming doses from [from] until the stock can't cover one. Doses in [logs] on that day have already
     * come off it. Null when it isn't counted, nothing is scheduled, or it lasts for years.
     */
    fun supply(m: MedEntity, from: LocalDate, logs: DoseLogs? = null): Supply? {
        if (m.stock < 0 || Frequency.of(m.frequency) == Frequency.AsNeeded) return null
        val end = courseEnd(m)
        var day = maxOf(from, runCatching { LocalDate.parse(m.startDate) }.getOrNull() ?: return null)
        val today = dosesOn(listOf(m), from)
        val first = if (today.isNotEmpty() && logs != null && today.all { logs.of(it) != null }) from.plusDays(1) else from
        fun days(until: LocalDate) = (ChronoUnit.DAYS.between(first, until) + 1).toInt().coerceAtLeast(0)
        var left = m.stock
        var doses = 0
        var last: LocalDate? = null
        repeat(3 * 366) {
            if (end != null && day.isAfter(end)) return last?.let { Supply(it, days(it), doses, enough = true) }
            for (d in dosesOn(listOf(m), day)) {
                if (day == from && logs?.of(d) != null) continue
                if (left + 1e-9 < d.qty) return day.minusDays(1).let { Supply(maxOf(it, from), days(it), doses, enough = false) }
                left -= d.qty; doses++; last = day
            }
            day = day.plusDays(1)
        }
        return null
    }

    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM")

    /** "12 left · lasts until Fri 4 Dec". */
    fun supplyText(m: MedEntity, s: Supply?): String = "${fmtQty(m.stock)} left" + when {
        s == null -> ""
        s.enough -> " · enough for the whole course"
        s.doses == 0 -> " · not enough for the next dose"
        else -> " · lasts until ${dayFmt.format(s.until)}"
    }
}

/**
 * Which logged slot counts for a dose. Normally the dose's own; but logs keep the time they were made for, so after a
 * medication's times are edited the older ones match no time any more. Those stand in for the nearest dose of the same
 * day that has no log of its own: moving 8:00 to 8:30 leaves today's dose, and every past day's, logged.
 */
class LoggedSlots(slots: Collection<Pair<Long, String>>) {
    private val byDay = slots.groupBy({ it.first to asciiDigits(it.second).take(10) }, { it.second })

    /** The logged slot that counts for [dose], or null when it isn't logged. */
    fun of(dose: MedDose): String? {
        val day = byDay[dose.med.id to dose.date.toString()] ?: return null
        if (dose.slot in day) return dose.slot
        val times = MedSchedule.timesOn(dose.med, dose.date).associate { slotOf(dose.date, it.time) to it.time }
        val free = times.filterKeys { it !in day }.toMutableMap()
        for (old in day.filter { it !in times }.sorted()) {
            val at = runCatching { LocalDateTime.parse(asciiDigits(old)).toLocalTime() }.getOrNull() ?: continue
            val nearest = free.minByOrNull { kotlin.math.abs(ChronoUnit.MINUTES.between(it.value, at)) }?.key ?: return null
            if (nearest == dose.slot) return old
            free.remove(nearest)
        }
        return null
    }
}

/** The log entry of each dose, found through [LoggedSlots]. */
class DoseLogs(logs: List<com.malluwayne.batbloom.data.MedLogEntity>) {
    private val byKey = logs.filter { it.slot != null }.associateBy { it.medId to it.slot!! }
    private val slots = LoggedSlots(byKey.keys)
    fun of(dose: MedDose): com.malluwayne.batbloom.data.MedLogEntity? = slots.of(dose)?.let { byKey[dose.med.id to it] }
    fun taken(dose: MedDose): Boolean = of(dose)?.status == com.malluwayne.batbloom.data.DoseStatus.TAKEN
}

/**
 * Tablets a logged dose couldn't take off because the supply had run out, by log. Undoing that dose gives back only
 * what was really taken, so the count doesn't grow. Tiny, so it lives in its own preferences file.
 */
object StockShort {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("stock_short", android.content.Context.MODE_PRIVATE)

    fun put(c: android.content.Context, key: String, short: Double) {
        sp(c).edit { if (short > 1e-9) putFloat(key, short.toFloat()) else remove(key) }
    }

    /**
     * Forgets every note: after a restore the log ids belong to the backup, not to these notes. On disk at once, as
     * the app restarts right after it.
     */
    fun clear(c: android.content.Context) = sp(c).edit(commit = true) { clear() }

    fun take(c: android.content.Context, key: String): Double {
        val v = sp(c).getFloat(key, 0f).toDouble()
        if (v > 0) sp(c).edit { remove(key) }
        return v
    }
}
