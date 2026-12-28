package com.malluwayne.batbloom.quit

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
import com.malluwayne.batbloom.meds.MissedDoses
import com.malluwayne.batbloom.meds.ReminderLog
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Dose reminders: one exact alarm for the next dose at a time. When it fires we post the reminder (unless the
 * dose is already logged) and schedule the following one. Reboots and clock changes reschedule it.
 */
object DoseAlarms {
    const val CH_DOSES = "doses"
    private const val CH_QUIT = "quit"
    const val ACTION_DUE = "batbloom.DOSE_DUE"
    const val ACTION_TAKEN = "batbloom.DOSE_TAKEN"
    const val ACTION_SKIP = "batbloom.DOSE_SKIP"
    const val ACTION_SNOOZE = "batbloom.DOSE_SNOOZE"
    const val ACTION_DISMISSED = "batbloom.DOSE_DISMISSED"
    const val ACTION_UNDO = "batbloom.DOSE_UNDO"
    const val EXTRA_KEY = "key"
    const val EXTRA_TIME = "time"
    private const val RC_NEXT = 100
    private const val NOTIF_STOCK = 20
    private const val NOTIF_BADGE = 100

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_DOSES, "Dose reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders to take your tablets"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_QUIT, "Quit progress", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Low tablet stock and badges"
            },
        )
    }

    private fun app(context: Context) = context.applicationContext as BatbloomApp

    fun slotFor(context: Context, key: String): DoseSlot? {
        val schedule = app(context).prefs.schedule.value
        val date = runCatching { LocalDate.parse(key.substring(0, 10)) }.getOrNull() ?: return null
        val morning = key.endsWith("AM")
        return schedule.slotsOn(date).firstOrNull { it.morning == morning }
    }

    private fun receiverIntent(context: Context, action: String, key: String?, rc: Int) = PendingIntent.getBroadcast(
        context, rc,
        Intent(context, DoseReceiver::class.java).setAction(action).apply { key?.let { putExtra(EXTRA_KEY, it) } },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** (Re)schedules the alarm for the next dose; cancels it when reminders are off or the course is over. */
    fun scheduleNext(context: Context) { app(context).appScope.launch { remindAndSetNext(context) } }

    /**
     * Reminds about every dose that came due since the last look, then sets the alarm for the next one: right after an
     * alarm, but also when the app opens, the phone starts or its clock changes (as for the medications).
     */
    suspend fun remindAndSetNext(context: Context, now: ZonedDateTime = ZonedDateTime.now()) = MissedDoses.lock.withLock {
        Trouble.guard(context, Trouble.REMINDER) { remindOverdue(context, now) }
        Trouble.guard(context, Trouble.REMINDER) { restoreLater(context, now) }
        Trouble.guard(context, Trouble.REMINDER) { setNext(context, now) }
        Unit
    }

    /** The latest dose, if it's still worth taking, gets its reminder; the others are listed in one note. */
    private suspend fun remindOverdue(context: Context, now: ZonedDateTime) {
        val a = app(context)
        val s = a.prefs.schedule.value
        val first = ReminderLog.course(context).awaited()?.let { slotFor(context, it) } ?: return
        if (!a.prefs.reminders.value || s.timeOf(first, now.zone).isAfter(now)) return
        val from = maxOf(first.date, now.toLocalDate().minusDays(MissedDoses.LOOK_BACK_DAYS))
        val due = s.slotsFrom(from).dropWhile { from == first.date && it.key != first.key }.takeWhile { !s.timeOf(it, now.zone).isAfter(now) }
            .filter { a.repo.doseStatus(it.key) == null }
        val now1 = s.missedSlot(now, a.prefs.closeHours.value)
        MissedDoses.tell(context, due.filter { it.key != now1?.key }.map { missed(it, s, now.zone) }, earlier = from != first.date)
        due.firstOrNull { it.key == now1?.key && !isShowing(context, notifId(it.key)) }?.let { notifyDose(context, it) }
    }

    private fun missed(slot: DoseSlot, s: DoseSchedule, zone: ZoneId) =
        MissedDoses.Dose(s.timeOf(slot, zone).toLocalDateTime(), "Varenicline ${Doses.formatMg(slot.mg)}")

    /**
     * An alarm for dose [slot] went off again: a follow-up or a snooze. However late it is by now, the reminder comes back
     * with its date; close to the next dose it says so ([notifyDose]).
     */
    suspend fun remindLater(context: Context, slot: DoseSlot, now: ZonedDateTime = ZonedDateTime.now()) {
        if (app(context).repo.doseStatus(slot.key) == null) notifyDose(context, slot, now) else ReminderLog.course(context).setLater(slot.key, null)
    }

    /** Sets put-off reminders again: a restart of the phone or a forced stop takes their alarms away. */
    private suspend fun restoreLater(context: Context, now: ZonedDateTime) {
        val log = ReminderLog.course(context)
        log.later().forEach { (key, at) ->
            val slot = slotFor(context, key)
            val back = slot?.let {
                ReminderLog.comesBack(at, app(context).prefs.schedule.value.timeOf(it, now.zone).toInstant().toEpochMilli(), now.toInstant().toEpochMilli(), app(context).prefs.snoozeMinutes.value)
            }
            when {
                slot == null || !app(context).prefs.reminders.value || app(context).repo.doseStatus(key) != null -> log.setLater(key, null)
                // The clock went back to before the dose: the alarm for the next dose reminds about it.
                back == null -> { log.setLater(key, null); ExactAlarms.cancel(context, againPi(context, key)) }
                // Well past: its alarm was lost. (Only just past, it's being delivered right now.)
                back < now.toInstant().toEpochMilli() - 60_000 -> notifyDose(context, slot, now)
                else -> { log.setLater(key, back); ExactAlarms.set(context, back, againPi(context, key)) }
            }
        }
    }

    private fun setNext(context: Context, now: ZonedDateTime) {
        val prefs = app(context).prefs
        val next = prefs.schedule.value.nextSlot(now)
        if (!prefs.reminders.value || next == null) {
            ExactAlarms.cancel(context, receiverIntent(context, ACTION_DUE, null, RC_NEXT))
            ReminderLog.course(context).clear()
            return
        }
        ReminderLog.course(context).set(next.key)
        ExactAlarms.set(context, prefs.schedule.value.timeOf(next, now.zone).toInstant().toEpochMilli(), receiverIntent(context, ACTION_DUE, next.key, RC_NEXT))
    }

    /** Switches the varenicline course on or off. Off, its reminders go too, also one that's showing. */
    fun setCourseOn(context: Context, on: Boolean) {
        val prefs = app(context).prefs
        val today = LocalDate.now()
        if (!on) listOf(today.minusDays(1), today).flatMap { prefs.schedule.value.slotsOn(it) }.forEach {
            cancelDoseNotification(context, it.key)
            ExactAlarms.cancel(context, againPi(context, it.key))
            ReminderLog.course(context).setLater(it.key, null)
        }
        prefs.setCourseOn(on)
        if (on) com.malluwayne.batbloom.Nav.wantNotifications(context)
    }

    /** Marks [key] taken when tapped (used by the widget's dose button). */
    fun takenIntent(context: Context, key: String): PendingIntent = receiverIntent(context, ACTION_TAKEN, key, 400 + (key.hashCode() and 0xFF))

    /**
     * Today's first dose not yet logged: you can take it early or late, but not once the next dose is close (a
     * missed morning dose isn't offered in the evening, so the widget never suggests doubling up).
     */
    suspend fun dueNow(context: Context): DoseSlot? {
        val a = app(context)
        val now = ZonedDateTime.now()
        val s = a.prefs.schedule.value
        return s.slotsOn(now.toLocalDate())
            .firstOrNull { !s.tooLate(it, now, a.prefs.closeHours.value) && a.repo.doseStatus(it.key) == null }
    }

    /**
     * After a reboot or clock change: reminds about what passed meanwhile, and shows again the latest reminder that a
     * restart took away, if the dose is still worth taking and not logged, still showing or put off until later.
     */
    suspend fun catchUp(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        remindAndSetNext(context, now)
        val a = app(context)
        if (!a.prefs.reminders.value) return
        val slot = a.prefs.schedule.value.missedSlot(now, a.prefs.closeHours.value) ?: return
        if (slot.key in ReminderLog.course(context).later()) return
        if (a.repo.doseStatus(slot.key) != null || isShowing(context, notifId(slot.key))) return
        notifyDose(context, slot, now)
    }

    fun isShowing(context: Context, id: Int): Boolean =
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == id }

    fun notifyDose(context: Context, slot: DoseSlot, now: ZonedDateTime = ZonedDateTime.now()) {
        ReminderLog.course(context).setLater(slot.key, null) // it's here
        val prefs = app(context).prefs
        // A follow-up or snooze set before reminders were switched off still arrives: ignore it.
        if (!prefs.reminders.value) return
        val s = prefs.schedule.value
        val strength = prefs.tabletStrength.value
        val tablets = Doses.tablets(slot.mg, strength)
        val open = PendingIntent.getActivity(
            context, 30, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_QUIT)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val rc = slot.key.hashCode()
        val due = s.timeOf(slot, now.zone).toLocalDateTime()
        // Put off until close to the next dose, or past it: both reminders stay, and this one warns against taking both.
        val next = s.slotsFrom(slot.date).map { s.timeOf(it, now.zone).toLocalDateTime() }.firstOrNull { it.isAfter(due) }
        val late = if (next != null && s.tooLate(slot, now, prefs.closeHours.value)) "Due ${MissedDoses.stamp(due)}. Your next dose is ${MissedDoses.stamp(next)}: this late, the advice is to skip this one. Never take both together." else null
        val n = NotificationCompat.Builder(context, CH_DOSES)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle("Varenicline ${Doses.formatMg(slot.mg)}: ${slot.label.lowercase()} dose" + MissedDoses.dayNote(slot.date, now.toLocalDate()))
            .setSubText(MissedDoses.stamp(due))
            .addExtras(android.os.Bundle().apply { putLong(MissedDoses.EXTRA_DUE, s.timeOf(slot, ZoneId.systemDefault()).toInstant().toEpochMilli()) })
            .setContentText(late ?: "Day ${slot.day} of ${s.courseDays} · ${Doses.formatTablets(tablets)} of ${Doses.formatMg(strength)}")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    late ?: "Day ${slot.day} of ${s.courseDays}: ${Doses.formatTablets(tablets)} of ${Doses.formatMg(strength)}. " +
                        "Take it after food with a full glass of water.",
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(false)
            .addAction(0, "Taken", receiverIntent(context, ACTION_TAKEN, slot.key, rc + 1))
            .addAction(0, "Skip", receiverIntent(context, ACTION_SKIP, slot.key, rc + 2))
            .addAction(0, "Snooze ${prefs.snoozeMinutes.value} min", receiverIntent(context, ACTION_SNOOZE, slot.key, rc + 3))
            .setDeleteIntent(receiverIntent(context, ACTION_DISMISSED, slot.key, rc + 4))
            .build()
        com.malluwayne.batbloom.Notify.post(context, notifId(slot.key), n)
        remindAgain(context, slot, 30, now)
    }

    /** The one pending "remind me again" alarm for a dose: a follow-up, a snooze or after a swipe. */
    private fun againPi(context: Context, key: String) = receiverIntent(context, ACTION_DUE, key, key.hashCode() + 5)

    /**
     * Reminds again about [slot] in [minutes] while it's still worth taking: within 3 hours of its time and not so
     * late that the next dose is close (then the advice is to skip it, never double up).
     */
    private fun remindAgain(context: Context, slot: DoseSlot, minutes: Long, now: ZonedDateTime) {
        val prefs = app(context).prefs
        val s = prefs.schedule.value
        val due = s.timeOf(slot, now.zone)
        val next = s.slotsFrom(slot.date).map { s.timeOf(it, now.zone) }.firstOrNull { it.isAfter(due) }
        val at = Doses.remindAgainAt(due, now, minutes, next, prefs.closeHours.value) ?: return
        ExactAlarms.set(context, at.toInstant().toEpochMilli(), againPi(context, slot.key))
    }

    /** Swiped away: not a "no", just "later", up to 3 hours after the dose time. */
    fun swiped(context: Context, slot: DoseSlot, now: ZonedDateTime = ZonedDateTime.now()) {
        val due = app(context).prefs.schedule.value.timeOf(slot, now.zone)
        if (Doses.remindAgainAt(due, now, app(context).prefs.snoozeMinutes.value.toLong()) != null) putOff(context, slot, now)
    }

    /** The reminder comes back in the snooze time, however close the next dose is, unless this one is logged first. */
    fun putOff(context: Context, slot: DoseSlot, now: ZonedDateTime = ZonedDateTime.now()) {
        val at = now.plusMinutes(app(context).prefs.snoozeMinutes.value.toLong()).toInstant().toEpochMilli()
        ReminderLog.course(context).setLater(slot.key, at)
        ExactAlarms.set(context, at, againPi(context, slot.key))
    }

    private fun notifId(key: String) = 100_000 + (key.hashCode() and 0xFFFF)

    fun cancelDoseNotification(context: Context, key: String) = NotificationManagerCompat.from(context).cancel(notifId(key))

    fun snooze(context: Context, key: String, now: ZonedDateTime = ZonedDateTime.now()) {
        slotFor(context, key)?.let { putOff(context, it, now) } // first set, then taken away
        cancelDoseNotification(context, key)
    }

    /** Logs a dose (from the notification or the app), updates the stock and warns if it is running low. */
    suspend fun mark(context: Context, slot: DoseSlot, status: String?, at: Long = System.currentTimeMillis()) =
        com.malluwayne.batbloom.meds.Meds.logLock.withLock { markLocked(context, slot, status, at) }

    /** Logs a dose in one tap (a reminder or a widget), unless it's logged already, and offers to undo it. */
    suspend fun markOnce(context: Context, slot: DoseSlot, status: String) {
        val now = System.currentTimeMillis()
        val done = com.malluwayne.batbloom.meds.Meds.logLock.withLock {
            if (app(context).repo.doseStatus(slot.key) != null) false else { markLocked(context, slot, status, now); true }
        }
        cancelDoseNotification(context, slot.key)
        if (!done) return
        val undo = Intent(context, DoseReceiver::class.java).setAction(ACTION_UNDO).putExtra(EXTRA_KEY, slot.key).putExtra(EXTRA_TIME, now)
        com.malluwayne.batbloom.meds.LoggedNote.show(context, "Varenicline ${Doses.formatMg(slot.mg)}", status, undo)
    }

    /** Takes back what one tap logged at [loggedAt]; the reminder returns if the dose is still worth taking. */
    suspend fun undoMark(context: Context, slot: DoseSlot, loggedAt: Long) {
        val a = app(context)
        com.malluwayne.batbloom.meds.Meds.logLock.withLock {
            if (a.repo.doseLoggedAt(slot.key) == loggedAt) markLocked(context, slot, null, loggedAt)
        }
        com.malluwayne.batbloom.meds.LoggedNote.cancel(context)
        val due = a.prefs.schedule.value.missedSlot(ZonedDateTime.now(), a.prefs.closeHours.value)
        if (due?.key == slot.key && a.repo.doseStatus(slot.key) == null) notifyDose(context, slot)
    }

    private suspend fun markLocked(context: Context, slot: DoseSlot, status: String?, at: Long) {
        val a = app(context)
        val strength = a.prefs.tabletStrength.value
        val change = a.repo.markDose(slot, status, strength, at)
        val left = a.prefs.tabletsLeft.value
        if (left >= 0 && change != 0.0) {
            // Giving back returns only what was really taken off (the count stops at 0).
            val want = if (change > 0) (change - com.malluwayne.batbloom.meds.StockShort.take(context, "c${slot.key}")).coerceAtLeast(0.0) else change
            val now = (left + want).coerceAtLeast(0.0)
            a.prefs.setTabletsLeft(now)
            if (change < 0) com.malluwayne.batbloom.meds.StockShort.put(context, "c${slot.key}", -change - (left - now))
        }
        if (status != null) {
            cancelDoseNotification(context, slot.key)
            ExactAlarms.cancel(context, againPi(context, slot.key))
            ReminderLog.course(context).setLater(slot.key, null)
        }
        checkStock(context)
        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
        checkBadges(context)
    }

    suspend fun checkStock(context: Context) {
        val a = app(context)
        val left = a.prefs.tabletsLeft.value
        if (left < 0) return
        val today = LocalDate.now()
        val s = a.prefs.schedule.value
        val logged = s.slotsOn(today).filter { a.repo.doseStatus(it.key) != null }.map { it.key }.toSet()
        val stock = Doses.stock(s, left, a.prefs.tabletStrength.value, today, logged)
        if (!Doses.lowStock(stock) || a.prefs.lastStockWarning == today.toString()) return
        a.prefs.lastStockWarning = today.toString()
        val n = NotificationCompat.Builder(context, CH_QUIT)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle("Tablets running low")
            .setContentText(
                "${Doses.formatTablets(left)} left: " +
                    (Doses.coveredText(stock)?.let { "enough until $it" } ?: "not enough for your next dose") + ". Time for a refill.",
            )
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(context, NOTIF_STOCK, n)
    }

    private val badgeLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var badgeCheckWaiting = false

    /**
     * Awards any newly earned achievements. Reading every session and dose is the app's heaviest query, so calls that
     * arrive while one is already waiting are dropped: the waiting one runs after them and sees the same data.
     */
    suspend fun checkBadges(context: Context) {
        if (badgeCheckWaiting) return
        badgeCheckWaiting = true
        badgeLock.withLock {
            badgeCheckWaiting = false
            // An award missed now is given at the next check; the dose or session just saved must not fail over it.
            Trouble.guard(context, null) { awardNow(context) }
        }
    }

    private suspend fun awardNow(context: Context) {
        val a = app(context)
        val today = LocalDate.now(ZoneId.systemDefault())
        val new = a.repo.awardBadges(today, a.prefs.schedule.value, a.prefs.quitDate.value, a.repo.extraFacts(a.prefs, today))
        val openAwards = PendingIntent.getActivity(
            context, 31, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_AWARDS)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        new.forEachIndexed { i, id ->
            val b = Badges.byId(id)
            val n = NotificationCompat.Builder(context, CH_QUIT)
                .setSmallIcon(R.drawable.ic_stat_bloom)
                .setContentTitle(b.title)
                .setSubText("Achievement unlocked")
                .setContentText(b.text)
                .setContentIntent(openAwards)
                .setAutoCancel(true)
                .build()
            com.malluwayne.batbloom.Notify.post(context, NOTIF_BADGE + i, n)
        }
    }
}

class DoseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as BatbloomApp
        val key = intent.getStringExtra(DoseAlarms.EXTRA_KEY)
        val pending = goAsync()
        app.appScope.launch {
            try {
                val slot = key?.let { DoseAlarms.slotFor(context, it) }
                when (intent.action) {
                    DoseAlarms.ACTION_DUE -> {
                        // The dose the next alarm was set for is reminded about below, with any other that came due by now.
                        if (key != ReminderLog.course(context).awaited()) Trouble.guard(context, Trouble.REMINDER) { slot?.let { DoseAlarms.remindLater(context, it) } }
                        DoseAlarms.remindAndSetNext(context)
                        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
                        DoseAlarms.checkStock(context)
                        DoseAlarms.checkBadges(context)
                    }
                    DoseAlarms.ACTION_TAKEN -> slot?.let { Trouble.guard(context, Trouble.DOSE) { DoseAlarms.markOnce(context, it, DoseStatus.TAKEN) } }
                    DoseAlarms.ACTION_SKIP -> slot?.let { Trouble.guard(context, Trouble.DOSE) { DoseAlarms.markOnce(context, it, DoseStatus.SKIPPED) } }
                    DoseAlarms.ACTION_UNDO -> slot?.let { Trouble.guard(context, Trouble.DOSE) { DoseAlarms.undoMark(context, it, intent.getLongExtra(DoseAlarms.EXTRA_TIME, 0)) } }
                    DoseAlarms.ACTION_SNOOZE -> key?.let { Trouble.guard(context, Trouble.REMINDER) { DoseAlarms.snooze(context, it) } }
                    // Swiped away: not a "no", just "later".
                    DoseAlarms.ACTION_DISMISSED -> slot?.let { Trouble.guard(context, Trouble.REMINDER) { if (app.repo.doseStatus(it.key) == null) DoseAlarms.swiped(context, it) } }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms are cleared by a reboot, an app update or a clock change: set the next one again. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Only the system broadcasts this receiver listens for.
        if (intent.action !in setOf(
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            )
        ) return
        DoseAlarms.ensureChannels(context)
        com.malluwayne.batbloom.meds.MedAlarms.ensureChannel(context)
        val pending = goAsync()
        (context.applicationContext as BatbloomApp).appScope.launch {
            try {
                Trouble.guard(context, Trouble.REMINDER) { com.malluwayne.batbloom.meds.MissedDoses.clearFuture(context) }
                // A dose that came due while the phone was off never had its alarm fire: remind about it now.
                Trouble.guard(context, Trouble.REMINDER) { DoseAlarms.catchUp(context) }
                Trouble.guard(context, Trouble.REMINDER) { com.malluwayne.batbloom.meds.MedAlarms.catchUp(context) }
            } finally { pending.finish() }
        }
        Trouble.guard(context, Trouble.OTHER_REMINDER) { com.malluwayne.batbloom.guard.Reminders.scheduleAll(context) }
        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
    }
}
