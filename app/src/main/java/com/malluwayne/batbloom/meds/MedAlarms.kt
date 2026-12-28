package com.malluwayne.batbloom.meds

import androidx.core.content.edit
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.ExactAlarms
import com.malluwayne.batbloom.MainActivity
import com.malluwayne.batbloom.R
import com.malluwayne.batbloom.Trouble
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.data.MedLogEntity
import com.malluwayne.batbloom.quit.DoseAlarms
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Logging doses: keeps the stock in step and clears the reminder once a time's doses are all logged. */
object Meds {
    private fun app(context: Context) = context.applicationContext as BatbloomApp
    private fun dao(context: Context) = app(context).db.meds()

    /**
     * Adds or updates a medication. The supply of one that exists is only written with [setStock]: [m] was read when
     * the editor opened, and doses logged since (from a reminder or the widget) have already come off it.
     */
    suspend fun save(context: Context, m: MedEntity, setStock: Boolean = false): Long {
        var old: MedEntity? = null
        val id = logLock.withLock {
            if (m.id == 0L) return@withLock dao(context).insert(m)
            old = dao(context).get(m.id)
            dao(context).update(if (setStock) m else m.copy(stock = old?.stock ?: m.stock))
            m.id
        }
        // A reminder still showing for a time that's no longer in the schedule can't log anything: take it away.
        clearOldReminders(context, old)
        MedAlarms.scheduleNext(context)
        old?.let { Trouble.guard(context, Trouble.REMINDER) { remindMoved(context, it, m) } }
        return id
    }

    /**
     * A dose whose time was just moved to one that has already passed: no alarm will come for it any more, so it's
     * reminded about now, unless it's logged. Also yesterday's, if its reminder was still going (an edit after midnight).
     */
    suspend fun remindMoved(context: Context, old: MedEntity, new: MedEntity, now: LocalDateTime = LocalDateTime.now()) {
        val today = now.toLocalDate()
        MedSchedule.movedDoses(old, new, today).map { it.second }
            .plus(MedSchedule.movedDoses(old, new, today.minusDays(1)).filter { (from, _) -> !now.isAfter(from.plusHours(MedAlarms.REMIND_FOR_HOURS)) }.map { it.second })
            .filter { !it.isAfter(now) }.distinct().sorted()
            .forEach { MedAlarms.notifyDue(context, it, followUp = false, today = today) }
    }

    private suspend fun clearOldReminders(context: Context, old: MedEntity?) {
        val today = java.time.LocalDate.now()
        MedSchedule.dosesOn(listOfNotNull(old), today.minusDays(1)).plus(MedSchedule.dosesOn(listOfNotNull(old), today)).forEach { MedAlarms.clearIfDone(context, it.at) }
    }

    /** Sets how many are left (negative: don't count them), and nothing else. */
    suspend fun setStock(context: Context, id: Long, stock: Double) = logLock.withLock { dao(context).setStock(id, stock) }

    suspend fun delete(context: Context, id: Long) {
        val old = dao(context).get(id)
        logLock.withLock {
            dao(context).logIdsFor(id).forEach { StockShort.take(context, "m$it") }
            dao(context).deleteLogsFor(id); dao(context).delete(id)
        }
        clearOldReminders(context, old)
        MedAlarms.scheduleNext(context)
    }

    suspend fun setArchived(context: Context, m: MedEntity, archived: Boolean) {
        logLock.withLock { dao(context).setArchived(m.id, archived) }
        clearOldReminders(context, m)
        MedAlarms.scheduleNext(context)
    }

    /** Changes the supply and returns how much it really changed (it stops at 0); null when it isn't counted. */
    private suspend fun adjustStock(context: Context, medId: Long, change: Double): Double? {
        if (change == 0.0) return 0.0
        val m = dao(context).get(medId) ?: return null
        if (m.stock < 0) return null
        val left = (m.stock + change).coerceAtLeast(0.0)
        dao(context).setStock(medId, left)
        if (change < 0) warnLowStock(context, m.copy(stock = left))
        return left - m.stock
    }

    /** Takes [qty] off for log [logId], noting any part the supply couldn't cover so undo won't give it back. */
    private suspend fun takeOff(context: Context, medId: Long, logId: Long, qty: Double) {
        // No note when the supply isn't counted: there's nothing to give back later, and notes would pile up.
        val applied = adjustStock(context, medId, -qty) ?: return
        StockShort.put(context, "m$logId", qty + applied)
    }

    /** Gives back what log [logId] really took off. */
    private suspend fun giveBack(context: Context, medId: Long, logId: Long, qty: Double) {
        adjustStock(context, medId, (qty - StockShort.take(context, "m$logId")).coerceAtLeast(0.0))
    }

    /** Once a day per medication, when it's nearly out ([MedSchedule.Supply.low]). */
    private suspend fun warnLowStock(context: Context, m: MedEntity) {
        val today = java.time.LocalDate.now()
        val supply = MedSchedule.supply(m, today, logsOn(context, today)) ?: return
        if (!supply.low) return
        val sp = context.getSharedPreferences("med_alerts", Context.MODE_PRIVATE)
        if (sp.getString("low_${m.id}", "") == today.toString()) return
        sp.edit { putString("low_${m.id}", today.toString()) }
        val openApp = PendingIntent.getActivity(
            context, 33, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_MEDS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, MedAlarms.CH_MEDS)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle("Running low on ${m.name}")
            .setContentText("${MedSchedule.supplyText(m, supply)}. Time to refill.")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(context, 4000 + (m.id % 1000).toInt(), n) // 4000-4999: low stock
    }

    /** One log change at a time, for medications and varenicline alike. */
    val logLock = kotlinx.coroutines.sync.Mutex()

    /** Logs a scheduled dose as Taken or Skipped (replacing what was logged before). Returns the log entry's id. */
    suspend fun mark(context: Context, dose: MedDose, status: String, at: Long = System.currentTimeMillis()) = logLock.withLock { markLocked(context, dose, status, at) }

    private suspend fun markLocked(context: Context, dose: MedDose, status: String, at: Long): Long {
        // Also a log from before the time was edited: it moves to the dose's new time instead of being logged twice.
        val before = logsOn(context, dose.date).of(dose)
        val logId = dao(context).log(MedLogEntity(before?.id ?: 0, dose.med.id, dose.slot, status, dose.qty, at))
        val wasTaken = before?.status == DoseStatus.TAKEN
        val isTaken = status == DoseStatus.TAKEN
        if (isTaken && !wasTaken) takeOff(context, dose.med.id, logId, dose.qty)
        else if (wasTaken && !isTaken) giveBack(context, dose.med.id, before.id, before.quantity)
        // The amount was edited after it was logged, and it's now logged again with the new amount.
        else if (isTaken && before!!.quantity != dose.qty) {
            giveBack(context, dose.med.id, before.id, before.quantity)
            takeOff(context, dose.med.id, logId, dose.qty)
        }
        MedAlarms.clearIfDone(context, dose.at)
        changed(context)
        return logId
    }

    /** After any log change: the widget shows the next dose, and achievements are checked (also from notifications). */
    private suspend fun changed(context: Context) {
        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
        DoseAlarms.checkBadges(context)
    }

    /** Removes a log entry (scheduled or as-needed), giving back the stock if it was taken. */
    suspend fun undo(context: Context, logId: Long, loggedAt: Long? = null) = logLock.withLock { undoLocked(context, logId, loggedAt) }

    /** With [loggedAt], only if the entry is still the one logged then (not changed since). */
    private suspend fun undoLocked(context: Context, logId: Long, loggedAt: Long?) {
        val l = dao(context).logById(logId) ?: return
        if (loggedAt != null && l.actedAt != loggedAt) return
        dao(context).deleteLog(logId)
        if (l.status == DoseStatus.TAKEN) giveBack(context, l.medId, l.id, l.quantity)
        changed(context)
    }

    /** Logs a dose taken when needed. Returns the log entry's id. */
    suspend fun logAsNeeded(context: Context, m: MedEntity, qty: Double, at: Long = System.currentTimeMillis()): Long = logLock.withLock {
        val logId = dao(context).log(MedLogEntity(0, m.id, null, DoseStatus.TAKEN, qty, at))
        takeOff(context, m.id, logId, qty)
        changed(context)
        logId
    }

    /** The logs of every scheduled dose from [from] to [to], both included. */
    suspend fun logsOn(context: Context, from: java.time.LocalDate, to: java.time.LocalDate = from): DoseLogs =
        DoseLogs(dao(context).slotLogs(from.toString(), to.plusDays(1).toString()))

    /** Scheduled doses at [at] that are not logged yet. */
    suspend fun openAt(context: Context, at: LocalDateTime): List<MedDose> {
        val doses = MedSchedule.dosesOn(dao(context).allNow(), at.toLocalDate()).filter { it.at == at }
        if (doses.isEmpty()) return emptyList()
        val logs = logsOn(context, at.toLocalDate())
        return doses.filter { logs.of(it) == null }
    }
}

/**
 * Medication reminders: one exact alarm for the next scheduled time across all medications. It posts one
 * notification for everything due then (Taken / Skip / Snooze). Until it's logged it comes back every 30 minutes,
 * and swiping it away counts as "later": it returns after the snooze time. Both stop 3 hours after the dose time.
 */
object MedAlarms {
    const val CH_MEDS = "meds"
    const val ACTION_DUE = "batbloom.MED_DUE"
    const val ACTION_TAKEN = "batbloom.MED_TAKEN"
    const val ACTION_SKIP = "batbloom.MED_SKIP"
    const val ACTION_SNOOZE = "batbloom.MED_SNOOZE"
    const val ACTION_DISMISSED = "batbloom.MED_DISMISSED"
    const val ACTION_TEST = "batbloom.MED_TEST"
    const val ACTION_ROUNDUP = "batbloom.MED_ROUNDUP"
    private const val ROUNDUP_HOUR = 21
    const val ACTION_UNDO = "batbloom.MED_UNDO"
    const val EXTRA_LOGS = "logs"
    const val EXTRA_TIME = "time"
    const val EXTRA_AT = "at"
    const val EXTRA_FOLLOW_UP = "followUp"
    private const val RC_NEXT = 500
    private const val FOLLOW_UP_MIN = 30L
    const val REMIND_FOR_HOURS = 3L

    fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CH_MEDS, "Medication reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders for the medications you added"
            },
        )
    }

    private fun app(context: Context) = context.applicationContext as BatbloomApp

    private fun pi(context: Context, action: String, at: String?, rc: Int, followUp: Boolean = false) = PendingIntent.getBroadcast(
        context, rc,
        Intent(context, MedReceiver::class.java).setAction(action).apply {
            at?.let { putExtra(EXTRA_AT, it) }
            putExtra(EXTRA_FOLLOW_UP, followUp)
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Medication reminders are on, and so is the Meds tab. */
    private fun on(context: Context) = app(context).prefs.let { it.reminders.value && it.medsTab.value }

    private fun millis(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun notifId(at: LocalDateTime) = 30_000 + (at.toString().hashCode() and 0xFFFF)
    /** The one pending "remind me again" alarm for the doses at [at]: a follow-up, a snooze or after a swipe. */
    private fun againPi(context: Context, at: LocalDateTime) = pi(context, ACTION_DUE, at.toString(), notifId(at) + 5, followUp = true)

    /** Reminds again about [at] in [minutes], unless that's more than 3 hours after the dose time. */
    private fun remindAgain(context: Context, at: LocalDateTime, minutes: Long) {
        val time = againAt(at, LocalDateTime.now(), minutes) ?: return
        ExactAlarms.set(context, time, againPi(context, at))
    }

    private fun againAt(at: LocalDateTime, now: LocalDateTime, minutes: Long): Long? = ZoneId.systemDefault().let { zone ->
        com.malluwayne.batbloom.quit.Doses.remindAgainAt(at.atZone(zone), now.atZone(zone), minutes, windowHours = REMIND_FOR_HOURS)?.toInstant()?.toEpochMilli()
    }

    /** The reminder comes back at [time]. Written down, so a restart, an app update or a clock change can't lose or hurry it. */
    private fun putOff(context: Context, at: LocalDateTime, time: Long) {
        ReminderLog.meds(context).setLater(at.toString(), time)
        ExactAlarms.set(context, time, againPi(context, at))
    }

    private fun stopReminding(context: Context, at: LocalDateTime) {
        ReminderLog.meds(context).setLater(at.toString(), null)
        NotificationManagerCompat.from(context).cancel(notifId(at))
        ExactAlarms.cancel(context, againPi(context, at))
    }

    /**
     * Reminds about every dose that came due since the last look, then sets the alarm for the next one: right after an
     * alarm, but also when the app opens, the phone starts or its clock changes, so a lost alarm or a jump of the clock
     * catches up at once. If something fails you're told; whatever was being saved goes on.
     */
    suspend fun scheduleNext(context: Context, now: LocalDateTime = LocalDateTime.now()) = MissedDoses.lock.withLock {
        // Whatever happens to the doses that are due, the next must still be set.
        Trouble.guard(context, Trouble.REMINDER) { remindOverdue(context, now) }
        Trouble.guard(context, Trouble.REMINDER) { restoreLater(context, now) }
        // From the same [now]: a dose that came due meanwhile is set with a time just past, and comes at once.
        Trouble.guard(context, Trouble.REMINDER) { setNext(context, now) }
        Unit
    }

    /** Doses up to 3 hours late get their reminder; older ones are listed in one note (see [MissedDoses]). */
    private suspend fun remindOverdue(context: Context, now: LocalDateTime) {
        val first = ReminderLog.meds(context).awaited()?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return
        if (first.isAfter(now) || !on(context)) return
        val from = maxOf(first, now.minusDays(MissedDoses.LOOK_BACK_DAYS))
        val (old, recent) = MedSchedule.timesBetween(app(context).db.meds().allNow(), from, now).partition { now.isAfter(it.plusHours(REMIND_FOR_HOURS)) }
        MissedDoses.tell(context, old.flatMap { at -> Meds.openAt(context, at).map { MissedDoses.Dose(at, it.med.name) } }, earlier = from != first)
        recent.filter { !DoseAlarms.isShowing(context, notifId(it)) }.forEach { notifyDue(context, it, followUp = false) }
    }

    /** Sets put-off reminders again: a restart of the phone, an app update or a forced stop takes their alarms away. */
    private suspend fun restoreLater(context: Context, now: LocalDateTime) {
        val log = ReminderLog.meds(context)
        log.later().forEach { (key, until) ->
            val at = runCatching { LocalDateTime.parse(key) }.getOrNull()
            val back = at?.let { ReminderLog.comesBack(until, millis(it), millis(now), app(context).prefs.snoozeMinutes.value) }
            when {
                at == null || !on(context) || Meds.openAt(context, at).isEmpty() -> log.setLater(key, null)
                // The clock went back to before the dose: the alarm for the next dose reminds about it.
                back == null -> { log.setLater(key, null); ExactAlarms.cancel(context, againPi(context, at)) }
                // Well past: its alarm was lost. (Only just past, it's being delivered right now.)
                back < millis(now) - 60_000 -> notifyDue(context, at, followUp = true, today = now.toLocalDate())
                else -> putOff(context, at, back)
            }
        }
    }

    private suspend fun setNext(context: Context, now: LocalDateTime) {
        scheduleRoundup(context)
        val next = MedSchedule.nextTime(app(context).db.meds().allNow(), now)
        if (next == null || !on(context)) {
            ExactAlarms.cancel(context, pi(context, ACTION_DUE, null, RC_NEXT))
            ReminderLog.meds(context).clear()
            return
        }
        ReminderLog.meds(context).set(next.toString())
        ExactAlarms.set(context, millis(next), pi(context, ACTION_DUE, next.toString(), RC_NEXT))
    }

    /**
     * After a reboot or clock change: reminds about what passed meanwhile ([scheduleNext]), and shows again the reminders
     * of the last 3 hours that a restart took away, unless they're logged, still showing or put off until later.
     */
    suspend fun catchUp(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        scheduleNext(context, now)
        if (!on(context)) return
        val meds = app(context).db.meds().allNow()
        val times = MedSchedule.missedTimes(meds, now, REMIND_FOR_HOURS)
        val later = ReminderLog.meds(context).later()
        times.filter { it.toString() !in later && !DoseAlarms.isShowing(context, notifId(it)) }.forEach { notifyDue(context, it, followUp = false) }
    }

    suspend fun notifyDue(context: Context, at: LocalDateTime, followUp: Boolean, today: java.time.LocalDate = java.time.LocalDate.now()) {
        ReminderLog.meds(context).setLater(at.toString(), null) // it's here
        // A follow-up or snooze set before reminders (or the Meds tab) were switched off still arrives: ignore it.
        if (!on(context)) return
        val open = Meds.openAt(context, at)
        if (open.isEmpty()) return
        val time = DateTimeFormatter.ofPattern("h:mm a").format(at)
        // A dose of another day says so: "Time for Metformin · yesterday".
        val day = MissedDoses.dayNote(at.toLocalDate(), today)
        val names = open.joinToString(", ") { it.med.name }
        val lines = open.joinToString("\n") { d ->
            // The very last dose of a course says so.
            val last = MedSchedule.courseEnd(d.med) == d.date && MedSchedule.timesOn(d.med, d.date).maxOfOrNull { it.time } == d.time
            listOf(d.med.name, MedSchedule.strengthLabel(d.med), MedSchedule.qtyLabel(d.med, d.qty)).filter { it.isNotBlank() }.joinToString(" · ") +
                if (last) " · last dose of the course" else ""
        }
        val openApp = PendingIntent.getActivity(
            context, 32, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_MEDS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val key = at.toString()
        val rc = notifId(at)
        val n = NotificationCompat.Builder(context, CH_MEDS)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle(if (followUp) "Reminder: $time medications$day" else if (open.size == 1) "Time for ${open[0].med.name}$day" else "Time for your $time medications$day")
            .setSubText(MissedDoses.stamp(at))
            .addExtras(android.os.Bundle().apply { putLong(MissedDoses.EXTRA_DUE, millis(at)) })
            .setContentText(if (open.size == 1) lines else names)
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp)
            .addAction(0, if (open.size == 1) "Taken" else "All taken", pi(context, ACTION_TAKEN, key, rc + 1))
            .addAction(0, "Skip", pi(context, ACTION_SKIP, key, rc + 2))
            .addAction(0, "Snooze ${app(context).prefs.snoozeMinutes.value} min", pi(context, ACTION_SNOOZE, key, rc + 3))
            .setDeleteIntent(pi(context, ACTION_DISMISSED, key, rc + 4))
            .build()
        com.malluwayne.batbloom.Notify.post(context, rc, n)
        remindAgain(context, at, FOLLOW_UP_MIN)
    }

    /** Takes the notification away once nothing at [at] is left to log. */
    suspend fun clearIfDone(context: Context, at: LocalDateTime) {
        if (Meds.openAt(context, at).isEmpty()) stopReminding(context, at)
    }

    /** Logs everything open at [at] in one tap (a reminder or a widget), and offers to undo it. */
    suspend fun markAll(context: Context, at: LocalDateTime, status: String) {
        val now = System.currentTimeMillis()
        val open = Meds.openAt(context, at)
        val ids = open.map { Meds.mark(context, it, status, now) }
        stopReminding(context, at)
        if (ids.isEmpty()) return
        val undo = Intent(context, MedReceiver::class.java).setAction(ACTION_UNDO)
            .putExtra(EXTRA_AT, at.toString()).putExtra(EXTRA_LOGS, ids.toLongArray()).putExtra(EXTRA_TIME, now)
        LoggedNote.show(context, open.joinToString(", ") { it.med.name }, status, undo)
    }

    /** Takes back what one tap logged at [loggedAt]; the reminder returns if the dose is still worth taking. */
    suspend fun undoAll(context: Context, at: LocalDateTime, logIds: LongArray, loggedAt: Long) {
        logIds.forEach { Meds.undo(context, it, loggedAt) }
        LoggedNote.cancel(context)
        val now = LocalDateTime.now()
        if (!at.isAfter(now) && !now.isAfter(at.plusHours(REMIND_FOR_HOURS))) notifyDue(context, at, followUp = false)
    }

    /** How long before its time a widget offers a dose's "Took" button. */
    private const val WIDGET_EARLY_MIN = 60L

    /** The next dose for a widget: its button label, the tap that logs it, its name and its time. */
    data class WidgetDose(val label: String, val intent: PendingIntent, val name: String, val at: LocalDateTime) {
        /**
         * Whether to show the button yet. Without this, tapping it for the morning dose would leave the evening one's
         * button in the same place, and a second tap would log a dose nobody took.
         */
        fun ready(now: LocalDateTime = LocalDateTime.now()): Boolean = !now.isBefore(at.minusMinutes(WIDGET_EARLY_MIN))
    }

    /**
     * Today's earliest unlogged dose for the widgets, varenicline or any medication, however far off (its button only
     * shows once it's [WidgetDose.ready]). For medications one tap logs everything open at that time.
     */
    suspend fun widgetDose(context: Context): WidgetDose? {
        val a = app(context)
        val zone = ZoneId.systemDefault()
        fun courseDose(s: com.malluwayne.batbloom.quit.DoseSlot): WidgetDose {
            val mg = com.malluwayne.batbloom.quit.Doses.formatMg(s.mg)
            return WidgetDose("Took ${s.label.lowercase()} $mg", DoseAlarms.takenIntent(context, s.key), "Varenicline $mg", a.prefs.schedule.value.timeOf(s, zone).toLocalDateTime())
        }
        if (!a.prefs.medsTab.value) return DoseAlarms.dueNow(context)?.let { courseDose(it) }
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val course = DoseAlarms.dueNow(context)?.let { s -> a.prefs.schedule.value.timeOf(s, zone).toLocalDateTime() to s }
        val meds = a.db.meds().allNow()
        val medTime = MedSchedule.dosesOn(meds, today).map { it.at }.distinct().firstOrNull { Meds.openAt(context, it).isNotEmpty() }
        return when {
            medTime != null && (course == null || !medTime.isAfter(course.first)) -> {
                val open = Meds.openAt(context, medTime)
                // The name matters more than the time on a small widget.
                val name = open.first().med.name + if (open.size > 1) " +${open.size - 1}" else ""
                WidgetDose("Took $name", pi(context, ACTION_TAKEN, medTime.toString(), 600 + (medTime.toString().hashCode() and 0xFF)), name, medTime)
            }
            course != null -> courseDose(course.second)
            else -> null
        }
    }

    /** Today's scheduled doses, medications and the varenicline course together: (taken, due). */
    suspend fun todayCounts(context: Context): Pair<Int, Int> {
        val a = app(context)
        val today = java.time.LocalDate.now()
        val doses = MedSchedule.dosesOn(a.db.meds().allNow(), today)
        val logs = Meds.logsOn(context, today)
        val takenMeds = doses.count { logs.taken(it) }
        val course = a.prefs.schedule.value.slotsOn(today)
        val takenCourse = course.count { a.repo.doseStatus(it.key) == DoseStatus.TAKEN }
        return (takenMeds + takenCourse) to (doses.size + course.size)
    }

    /** The evening round-up at 9 PM: one nudge for anything earlier today that's still not logged. */
    fun scheduleRoundup(context: Context) {
        val roundup = pi(context, ACTION_ROUNDUP, null, 504)
        if (!on(context) || !app(context).prefs.roundup.value) {
            ExactAlarms.cancel(context, roundup); return
        }
        val now = LocalDateTime.now()
        val today9 = now.toLocalDate().atTime(ROUNDUP_HOUR, 0)
        ExactAlarms.set(context, millis(if (today9.isAfter(now)) today9 else today9.plusDays(1)), roundup)
    }

    /** Names of today's doses, medications and varenicline, whose time has passed without a log. */
    suspend fun unloggedToday(context: Context, now: LocalDateTime = LocalDateTime.now()): List<String> {
        val a = app(context)
        val today = now.toLocalDate()
        val doses = MedSchedule.dosesOn(a.db.meds().allNow(), today).filter { !it.at.isAfter(now) }
        val logs = Meds.logsOn(context, today)
        val s = a.prefs.schedule.value
        val zone = ZoneId.systemDefault()
        val course = s.slotsOn(today).filter { !s.timeOf(it, zone).toLocalDateTime().isAfter(now) && a.repo.doseStatus(it.key) == null }
        return (doses.filter { logs.of(it) == null }.map { it.med.name } + course.map { "Varenicline" }).distinct()
    }

    suspend fun postRoundup(context: Context) {
        if (!on(context) || !app(context).prefs.roundup.value) return
        val names = unloggedToday(context)
        if (names.isEmpty()) return
        val openApp = PendingIntent.getActivity(
            context, 34, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_MEDS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CH_MEDS)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle("Not logged today")
            .setSubText(DateTimeFormatter.ofPattern("EEE d MMM").format(java.time.LocalDate.now()))
            .addExtras(android.os.Bundle().apply { putLong(MissedDoses.EXTRA_DUE, System.currentTimeMillis()) })
            .setContentText(names.joinToString(", ") + ". Tap to log or skip them.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(context, 3998, n) // round-up
    }

    /** A test reminder a minute from now, through the same alarm path as real doses: proves the phone lets it through. */
    fun scheduleTest(context: Context) {
        ExactAlarms.set(context, System.currentTimeMillis() + 60_000, pi(context, ACTION_TEST, null, 503))
    }

    fun postTest(context: Context) {
        val n = NotificationCompat.Builder(context, CH_MEDS)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle("Test reminder")
            .setContentText("Reminders are getting through. Real dose reminders look like this.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(context, 3999, n)
    }

    fun snooze(context: Context, at: LocalDateTime, now: LocalDateTime = LocalDateTime.now()) {
        putOff(context, at, millis(now.plusMinutes(app(context).prefs.snoozeMinutes.value.toLong()))) // first set, then taken away
        NotificationManagerCompat.from(context).cancel(notifId(at))
    }

    /** Swiped away: not a "no", just "later", up to 3 hours after the dose time. */
    fun swiped(context: Context, at: LocalDateTime, now: LocalDateTime = LocalDateTime.now()) {
        againAt(at, now, app(context).prefs.snoozeMinutes.value.toLong())?.let { putOff(context, at, it) }
    }
}

class MedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as BatbloomApp
        val at = intent.getStringExtra(MedAlarms.EXTRA_AT)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        val pending = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    MedAlarms.ACTION_DUE -> {
                        if (intent.getBooleanExtra(MedAlarms.EXTRA_FOLLOW_UP, false)) at?.let { Trouble.guard(context, Trouble.REMINDER) { MedAlarms.notifyDue(context, it, followUp = true) } }
                        // Reminds about this dose and any other that came due by now, and sets the next.
                        MedAlarms.scheduleNext(context)
                        // The widgets' "next dose" moves on with the clock.
                        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
                    }
                    MedAlarms.ACTION_TAKEN -> at?.let { Trouble.guard(context, Trouble.DOSE) { MedAlarms.markAll(context, it, DoseStatus.TAKEN) } }
                    MedAlarms.ACTION_SKIP -> at?.let { Trouble.guard(context, Trouble.DOSE) { MedAlarms.markAll(context, it, DoseStatus.SKIPPED) } }
                    MedAlarms.ACTION_UNDO -> at?.let {
                        Trouble.guard(context, Trouble.DOSE) {
                            MedAlarms.undoAll(context, it, intent.getLongArrayExtra(MedAlarms.EXTRA_LOGS) ?: LongArray(0), intent.getLongExtra(MedAlarms.EXTRA_TIME, 0))
                        }
                    }
                    MedAlarms.ACTION_SNOOZE -> at?.let { Trouble.guard(context, Trouble.REMINDER) { MedAlarms.snooze(context, it) } }
                    MedAlarms.ACTION_TEST -> MedAlarms.postTest(context)
                    MedAlarms.ACTION_ROUNDUP -> { Trouble.guard(context, Trouble.REMINDER) { MedAlarms.postRoundup(context) }; MedAlarms.scheduleNext(context) }
                    // Swiped away: not a "no", just "later".
                    MedAlarms.ACTION_DISMISSED -> at?.let { Trouble.guard(context, Trouble.REMINDER) { if (Meds.openAt(context, it).isNotEmpty()) MedAlarms.swiped(context, it) } }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
