package com.malluwayne.batbloom.quit

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * A varenicline course as the user's doctor prescribed it. Everything is editable in the Meds tab; the defaults are
 * the usual 12-week plan. Off ([on] false) it has no doses at all. Pure code, unit tested.
 */
data class DoseSchedule(
    val start: LocalDate,
    val courseDays: Int = STANDARD_DAYS,
    /** Last day of phase 1 and of phase 2; phase 3 runs to the end of the course. */
    val phase1End: Int = 3,
    val phase2End: Int = 7,
    /** Morning and evening mg for phases 1, 2 and 3. */
    val mg: List<Pair<Double, Double>> = listOf(0.5 to 0.0, 0.5 to 0.5, 1.0 to 1.0),
    val amTime: LocalTime = LocalTime.of(8, 0),
    val pmTime: LocalTime = LocalTime.of(20, 0),
    val on: Boolean = true,
    /** The times used before they were changed, so earlier doses keep theirs. Oldest first. */
    val pastTimes: List<PastTimes> = emptyList(),
) {
    companion object { const val STANDARD_DAYS = 84 }

    /** What [amTime] and [pmTime] were for the doses before the day [until]. */
    data class PastTimes(val until: LocalDate, val am: LocalTime, val pm: LocalTime)

    /** This plan replacing [old] on [today]: when the times changed, the days before keep the old ones. */
    fun after(old: DoseSchedule, today: LocalDate): DoseSchedule = copy(
        pastTimes = if ((amTime to pmTime) == (old.amTime to old.pmTime) || old.pastTimes.lastOrNull()?.until == today) old.pastTimes
        else old.pastTimes.filter { it.until.isBefore(today) } + PastTimes(today, old.amTime, old.pmTime),
    )

    /** The time of [date]'s morning or evening dose. */
    fun timeFor(date: LocalDate, morning: Boolean): LocalTime {
        val past = pastTimes.firstOrNull { date.isBefore(it.until) } ?: return if (morning) amTime else pmTime
        return if (morning) past.am else past.pm
    }

    val endDate: LocalDate get() = start.plusDays(courseDays - 1L)

    /** Day 1 is [start]. Can be < 1 (before the course) or > [courseDays] (after it). */
    fun dayNumber(date: LocalDate): Int = (ChronoUnit.DAYS.between(start, date) + 1).toInt()

    fun dosesOnDay(day: Int): Pair<Double, Double> = when {
        !on || day < 1 || day > courseDays -> 0.0 to 0.0
        day <= phase1End -> mg[0]
        day <= phase2End -> mg[1]
        else -> mg[2]
    }

    /** The day's doses in the order they're due: "Morning" can be set to a later time than "Evening". */
    fun slotsOn(date: LocalDate): List<DoseSlot> {
        val (am, pm) = dosesOnDay(dayNumber(date))
        return listOfNotNull(
            if (am > 0) DoseSlot(date, true, am, dayNumber(date)) else null,
            if (pm > 0) DoseSlot(date, false, pm, dayNumber(date)) else null,
        ).sortedBy { timeFor(it.date, it.morning) }
    }

    fun timeOf(slot: DoseSlot, zone: ZoneId): ZonedDateTime =
        slot.date.atTime(timeFor(slot.date, slot.morning)).atZone(zone)

    /** Every dose from [from] (inclusive) to the end of the course. */
    fun slotsFrom(from: LocalDate): List<DoseSlot> {
        val first = maxOf(from, start)
        if (!on || first.isAfter(endDate)) return emptyList()
        return generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(endDate) }.flatMap { slotsOn(it) }.toList()
    }

    /**
     * How the course is going: (taken, due). Due are its doses whose time has come, and any logged early; taken ones
     * are counted among those, so doses logged before Day 1 (an earlier course) don't add up to more than there were.
     */
    fun progress(taken: Set<String>, logged: Set<String>, now: ZonedDateTime): Pair<Int, Int> {
        val due = slotsFrom(start).takeWhile { !it.date.isAfter(now.toLocalDate()) }.filter { !timeOf(it, now.zone).isAfter(now) || it.key in logged }
        return due.count { it.key in taken } to due.size
    }

    /** The first dose strictly after [now]. */
    fun nextSlot(now: ZonedDateTime): DoseSlot? =
        slotsFrom(now.toLocalDate()).firstOrNull { timeOf(it, now.zone).isAfter(now) }

    /** A missed dose is too late once the next dose is close: then the advice is to skip it, never double up. */
    fun tooLate(slot: DoseSlot, now: ZonedDateTime, closeHours: Int): Boolean {
        val due = timeOf(slot, now.zone)
        if (due.isAfter(now)) return false
        val next = slotsFrom(slot.date).map { timeOf(it, now.zone) }.firstOrNull { it.isAfter(due) }
        return Doses.tooLate(due, now, next, closeHours)
    }

    /**
     * The dose whose reminder may never have shown (the phone was off or restarting at its time): the latest dose
     * at or before [now], if it is still within [windowHours] of its time and not so late that the advice is to
     * skip it. Only ever one, so catching up can't suggest two doses at once.
     */
    fun missedSlot(now: ZonedDateTime, closeHours: Int, windowHours: Long = 3): DoseSlot? {
        val last = slotsFrom(now.toLocalDate().minusDays(1)).takeWhile { !timeOf(it, now.zone).isAfter(now) }.lastOrNull()
            ?: return null
        if (now.isAfter(timeOf(last, now.zone).plusHours(windowHours))) return null
        return if (tooLate(last, now, closeHours)) null else last
    }
}

data class DoseSlot(val date: LocalDate, val morning: Boolean, val mg: Double, val day: Int) {
    /** Stable id used for the log row and the notification. */
    val key: String get() = "$date-${if (morning) "AM" else "PM"}"
    val label: String get() = if (morning) "Morning" else "Evening"
}

object Doses {
    /**
     * When a dose was taken, from a clock time the user picked: the day before, of or after the dose's own day,
     * whichever is closest to its scheduled time, up to today (an evening dose taken at 12:30 AM lands on the next
     * day). Null when that time is still to come: it can't have been taken then.
     */
    fun takenAt(scheduled: ZonedDateTime, picked: LocalTime, now: ZonedDateTime): ZonedDateTime? =
        (-1L..1L).map { scheduled.toLocalDate().plusDays(it).atTime(picked).atZone(scheduled.zone) }
            .filter { !it.toLocalDate().isAfter(now.toLocalDate()) }
            .minByOrNull { kotlin.math.abs(Duration.between(it, scheduled).toMinutes()) }
            ?.takeIf { !it.isAfter(now) }

    fun tablets(mg: Double, strength: Double): Double = if (strength <= 0) 0.0 else mg / strength

    fun formatMg(mg: Double): String = if (mg % 1.0 == 0.0) "${mg.toInt()} mg" else "$mg mg"

    fun formatTablets(t: Double): String = when {
        t % 1.0 == 0.0 -> "${t.toInt()} tablet" + if (t == 1.0) "" else "s"
        else -> "$t tablets"
    }

    enum class Missed { TakeNow, Skip }

    /** The user's rule: take a missed dose when remembered, unless the next one is close. Never double up. */
    /**
     * When to remind again about a dose due at [due]: [minutes] from [now], but never more than [windowHours] after
     * the dose time, and (with [closeHours]) not once the next dose is so close the advice is to skip. Null: stop.
     */
    fun remindAgainAt(
        due: ZonedDateTime, now: ZonedDateTime, minutes: Long,
        next: ZonedDateTime? = null, closeHours: Int? = null, windowHours: Long = 3,
    ): ZonedDateTime? {
        val at = now.plusMinutes(minutes)
        if (at.isAfter(due.plusHours(windowHours))) return null
        if (closeHours != null && tooLate(due, at, next, closeHours)) return null
        return at
    }

    /**
     * Whether a dose due at [due] is so late by [now] that the advice is to skip it. Not while it's still on time: for
     * an hour, or half-way to the next dose if that's sooner. Dose times can be set closer together than [closeHours].
     */
    fun tooLate(due: ZonedDateTime, now: ZonedDateTime, next: ZonedDateTime?, closeHours: Int): Boolean {
        if (next == null) return false
        val onTime = minOf(Duration.ofHours(1), Duration.between(due, next).dividedBy(2))
        return now >= due + onTime && missedAdvice(now, next, closeHours) == Missed.Skip
    }

    fun missedAdvice(now: ZonedDateTime, next: ZonedDateTime?, closeHours: Int): Missed =
        if (next != null && Duration.between(now, next).toMinutes() <= closeHours * 60L) Missed.Skip else Missed.TakeNow

    data class Stock(
        val coveredUntil: LocalDate?, val runsOutOn: LocalDate?, val daysLeft: Long?,
        /** Whether the last dose covered is the one called "Morning". */
        val untilMorning: Boolean = true,
    )

    /**
     * How long [tabletsLeft] lasts for the doses still to come from [today]. [runsOutOn] is the first day
     * with a dose that can't be fully covered (null if the stock lasts the whole course).
     */
    fun stock(schedule: DoseSchedule, tabletsLeft: Double, strength: Double, today: LocalDate, skipTodayKeys: Set<String> = emptySet()): Stock {
        var left = tabletsLeft
        var covered: LocalDate? = null
        var morning = true
        for (s in schedule.slotsFrom(today)) {
            if (s.key in skipTodayKeys) continue
            val need = tablets(s.mg, strength)
            if (left + 1e-9 < need) {
                return Stock(covered, s.date, ChronoUnit.DAYS.between(today, s.date), morning)
            }
            left -= need
            covered = s.date
            morning = s.morning
        }
        return Stock(covered, null, null)
    }

    /**
     * "Wed 2 Dec", or "the morning of Wed 2 Dec" when that day's second dose is no longer covered; null when not
     * even today's next dose is.
     */
    fun coveredText(stock: Stock): String? = stock.coveredUntil?.let {
        val day = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM").format(it)
        if (it == stock.runsOutOn) "the ${if (stock.untilMorning) "morning" else "evening"} of $day" else day
    }

    /** Warn about 4 days before tablets run out. */
    fun lowStock(stock: Stock, warnDays: Int = 4): Boolean = stock.daysLeft != null && stock.daysLeft <= warnDays
}

data class Milestone(val after: Duration, val title: String, val text: String, val short: String)

/** Commonly cited public-health milestones after the last cigarette. Approximate; everyone is different. */
object Milestones {
    val all = listOf(
        Milestone(Duration.ofMinutes(20), "20 minutes", "Heart rate and blood pressure begin to come down.", "20m"),
        Milestone(Duration.ofHours(12), "12 hours", "Carbon monoxide in your blood drops toward normal.", "12h"),
        Milestone(Duration.ofHours(24), "24 hours", "Most of the nicotine has left your bloodstream.", "1d"),
        Milestone(Duration.ofHours(48), "48 hours", "Taste and smell often start to improve.", "2d"),
        Milestone(Duration.ofHours(72), "72 hours", "Breathing may feel easier as airways relax.", "3d"),
        Milestone(Duration.ofDays(14), "2 weeks", "Circulation starts to improve (over about 2\u201312 weeks).", "2w"),
        Milestone(Duration.ofDays(30), "1 month", "Coughing and shortness of breath begin to ease for many people.", "1mo"),
        Milestone(Duration.ofDays(90), "3 months", "Lung function keeps improving.", "3mo"),
        Milestone(Duration.ofDays(365), "1 year", "Extra risk of heart disease is roughly half that of a smoker.", "1y"),
    )

    fun progress(m: Milestone, sinceQuit: Duration): Float =
        if (sinceQuit.isNegative) 0f else (sinceQuit.seconds.toDouble() / m.after.seconds).coerceIn(0.0, 1.0).toFloat()

    fun reached(sinceQuit: Duration): List<Milestone> = all.filter { !sinceQuit.isNegative && sinceQuit >= it.after }

    /** The next milestone to reach, or null when all are reached. */
    fun next(sinceQuit: Duration): Milestone? = all.firstOrNull { sinceQuit.isNegative || sinceQuit < it.after }

    /** How far along the way from the previous milestone (or the quit moment) to [next] you are, 0..1. */
    fun stepProgress(sinceQuit: Duration): Float {
        if (sinceQuit.isNegative) return 0f
        val n = next(sinceQuit) ?: return 1f
        val prev = all.lastOrNull { it.after <= sinceQuit }?.after ?: Duration.ZERO
        val span = (n.after - prev).seconds.toDouble()
        return ((sinceQuit - prev).seconds / span).coerceIn(0.0, 1.0).toFloat()
    }

    /** "6h 12m", "3d 4h", "45m", "under a minute". */
    fun formatLeft(d: Duration): String = when {
        d.toMinutes() < 1 -> "under a minute"
        d.toDays() >= 1 -> "${d.toDays()}d ${d.toHours() % 24}h"
        d.toHours() >= 1 -> "${d.toHours()}h ${d.toMinutes() % 60}m"
        else -> "${d.toMinutes()}m"
    }

    /** One line for status bars: "Next milestone in 6h 12m", or null before the quit day / after all. */
    fun nextLine(sinceQuit: Duration): String? {
        if (sinceQuit.isNegative) return null
        val n = next(sinceQuit) ?: return null
        return "${n.short} milestone in ${formatLeft(n.after - sinceQuit)}"
    }
}

data class QuitProgress(val sinceQuit: Duration, val notSmoked: Int, val moneySaved: Double, val lifeRegained: Duration)

object QuitMath {
    /** A rough, commonly quoted estimate of life lost per cigarette. */
    const val MINUTES_PER_CIGARETTE = 20L

    fun progress(quitAt: ZonedDateTime, now: ZonedDateTime, perDay: Int, packSize: Int, packPrice: Double): QuitProgress {
        val since = Duration.between(quitAt, now)
        if (since.isNegative) return QuitProgress(since, 0, 0.0, Duration.ZERO)
        val cigs = ((since.seconds / 86_400.0) * perDay).toInt()
        val notSmoked = cigs.coerceAtLeast(0)
        val money = if (packSize > 0) notSmoked.toDouble() / packSize * packPrice else 0.0
        return QuitProgress(since, notSmoked, money, Duration.ofMinutes(notSmoked * MINUTES_PER_CIGARETTE))
    }

    fun formatDuration(d: Duration): String {
        if (d.isNegative) return "0m"
        val days = d.toDays()
        val h = d.toHours() % 24
        val m = d.toMinutes() % 60
        return when {
            days > 0 -> "${days}d ${h}h"
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m"
        }
    }
}
