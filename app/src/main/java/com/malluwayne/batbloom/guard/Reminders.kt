package com.malluwayne.batbloom.guard

import androidx.core.content.edit
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.MainActivity
import com.malluwayne.batbloom.R
import com.malluwayne.batbloom.Trouble
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.stats.Revision
import com.malluwayne.batbloom.stats.Stats
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** The daily FMGE study reminder, health milestones, the weekly summary and the backup check. */
object Reminders {
    private const val CH_STUDY = "study"
    const val ACTION_GUARD = "batbloom.GUARD_CHECK"
    const val ACTION_FMGE = "batbloom.FMGE_REMINDER"
    const val ACTION_MILESTONE = "batbloom.MILESTONE"
    const val ACTION_BACKUP = "batbloom.AUTO_BACKUP"
    const val ACTION_WEEKLY = "batbloom.WEEKLY"
    const val ACTION_MIDNIGHT = "batbloom.MIDNIGHT"
    const val CH_WEEKLY = "weekly"
    private const val CH_MILESTONE = "milestones"
    private const val NOTIF_STUDY = 40

    private fun app(c: Context) = c.applicationContext as BatbloomApp

    /**
     * When the next weekly summary is due: the last Sunday 7 PM if that week's wasn't handled ([lastSent] is that
     * Sunday's date) and less than a day has passed, otherwise the coming Sunday 7 PM.
     */
    fun weeklyAt(now: ZonedDateTime, lastSent: String): ZonedDateTime {
        val last = now.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY))
            .toLocalDate().atTime(19, 0).atZone(now.zone).let { if (it.isAfter(now)) it.minusWeeks(1) else it }
        return if (lastSent != last.toLocalDate().toString() && now.isBefore(last.plusDays(1))) last else last.plusWeeks(1)
    }

    fun ensureChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_WEEKLY, "Weekly summary", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Sunday evening: your focus, doses and cravings against last week"
        })
        // Daily app limits were removed: its channel goes too.
        nm.deleteNotificationChannel("guard")
        nm.createNotificationChannel(NotificationChannel(CH_MILESTONE, "Health milestones", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When you reach a smoke-free health milestone"
        })
        nm.createNotificationChannel(NotificationChannel(CH_STUDY, "Study reminder", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Your daily FMGE reminder with today's subjects"
        })
    }

    private fun pi(c: Context, action: String, rc: Int) = PendingIntent.getBroadcast(
        c, rc, Intent(c, ReminderReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** At [at] on the dot when the phone allows exact alarms; an inexact one could come hours late. */
    private fun setAt(c: Context, at: ZonedDateTime, pi: PendingIntent) {
        com.malluwayne.batbloom.ExactAlarms.set(c, at.toInstant().toEpochMilli(), pi)
    }

    /**
     * Just after midnight the widgets move on to the new day (today's minutes, the calendars' today, the smoke-free
     * day count). Without this they'd show yesterday until their next periodic update, up to an hour later.
     */
    fun scheduleMidnight(c: Context) {
        val now = ZonedDateTime.now()
        setAt(c, now.toLocalDate().plusDays(1).atTime(0, 0, 30).atZone(now.zone), pi(c, ACTION_MIDNIGHT, 208))
    }

    /** Sets (or clears) both alarms from the current settings. */
    fun scheduleAll(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val prefs = app(c).prefs
        scheduleMidnight(c)
        // Daily app limits were removed: stop the 15-minute check an older version may have left running.
        am.cancel(pi(c, ACTION_GUARD, 200))
        scheduleMilestone(c)
        // Weekly backup: checked daily (cheap), writes only when a week has passed.
        // At a fixed time (next 3 AM), so setting it again on every app start doesn't keep pushing it back.
        val backup = pi(c, ACTION_BACKUP, 206)
        if (com.malluwayne.batbloom.data.AutoBackup.enabled(c)) {
            val now = java.time.ZonedDateTime.now()
            val at = now.toLocalDate().atTime(3, 0).atZone(now.zone).let { if (it.isAfter(now)) it else it.plusDays(1) }
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), AlarmManager.INTERVAL_DAY, backup)
        } else am.cancel(backup)
        // Weekly summary: Sundays at 7 PM, one alarm at a time (set again after each one). If this week's hasn't
        // gone out yet and it's still within a day of Sunday evening, it's due now rather than next week: this runs
        // on every app start, and must not push a summary that is merely late into next week.
        val weekly = pi(c, ACTION_WEEKLY, 207)
        if (prefs.weekly.value) {
            setAt(c, weeklyAt(ZonedDateTime.now(), prefs.lastWeeklySummary), weekly)
        } else am.cancel(weekly)
        // FMGE reminder: once a day at the chosen time.
        val study = pi(c, ACTION_FMGE, 201)
        if (!prefs.fmgeReminder.value || !prefs.examTab.value) { am.cancel(study); return }
        val now = ZonedDateTime.now()
        var at = now.toLocalDate().atTime(prefs.fmgeTime.value).atZone(now.zone)
        if (!at.isAfter(now)) at = at.plusDays(1)
        setAt(c, at, study)
    }

    /** An exact alarm at the next health milestone after the quit day starts. */
    fun scheduleMilestone(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = pi(c, ACTION_MILESTONE, 204)
        val start = app(c).prefs.quitStart(ZoneId.systemDefault())
        val sp = c.getSharedPreferences("milestones", Context.MODE_PRIVATE)
        if (start == null || !app(c).prefs.quitTab.value) { am.cancel(pi); sp.edit { clear() }; return }
        // The alarm set for this same quit time should have gone off by now, but didn't (the phone was off, or the app
        // was force-stopped): say it now. Milestones that had passed before one was ever waited for stay quiet.
        val startMs = start.toInstant().toEpochMilli()
        if (sp.getLong("start", -1) == startMs && sp.getLong("due", Long.MAX_VALUE) <= System.currentTimeMillis()) notifyMilestone(c)
        val since = java.time.Duration.between(start, ZonedDateTime.now())
        val next = com.malluwayne.batbloom.quit.Milestones.next(since)
        if (next == null) { am.cancel(pi); sp.edit { clear() }; return }
        val at = start.plus(next.after).toInstant().toEpochMilli()
        sp.edit { putLong("start", startMs).putLong("due", at) }
        com.malluwayne.batbloom.ExactAlarms.set(c, at, pi)
    }

    /** Tells you about the milestone just reached (the latest one, if the phone was off for a while). */
    @Synchronized fun notifyMilestone(c: Context) {
        val quit = app(c).prefs.quitDate.value ?: return
        val start = app(c).prefs.quitStart(ZoneId.systemDefault()) ?: return
        val since = java.time.Duration.between(start, ZonedDateTime.now())
        val m = com.malluwayne.batbloom.quit.Milestones.reached(since).lastOrNull() ?: return
        val sp = c.getSharedPreferences("batbloom", Context.MODE_PRIVATE)
        if (sp.getString("milestone_told", "") == "$quit-${m.short}") return
        sp.edit { putString("milestone_told", "$quit-${m.short}") }
        val open = PendingIntent.getActivity(
            c, 205, Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_QUIT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(c, CH_MILESTONE)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle("${m.title} smoke-free!")
            .setContentText(m.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("${m.text} (Approximate; everyone is different.) Keep going."))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(c, 41, n)
    }

    suspend fun notifyStudy(c: Context) {
        val a = app(c)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val sessions = a.repo.sessionsNow()

        val s = Stats.compute(sessions, today, zone)
        val goal = a.prefs.dailyGoal.value
        val exam = a.prefs.examDate.value?.let { Stats.examLine(it, today) }
        // Suggested subjects for today: not started first, then the least-studied.
        val plan = com.malluwayne.batbloom.stats.ExamPlan.suggest(Revision.subjects(sessions, today, zone))
        val mcqDone = com.malluwayne.batbloom.stats.ExamPlan.parseMcq(a.prefs.mcq.value)[today] ?: 0
        val text = buildString {
            append("Goal today: ${Rules.formatMinutes(goal)}")
            if (s.fmgeTodayMinutes > 0) append(" (${Rules.formatMinutes(s.fmgeTodayMinutes)} done)")
            exam?.let { append(" · $it") }

            append("\nQuestions: $mcqDone of ${a.prefs.mcqGoal.value}")
        }
        val first = plan.firstOrNull()
        val open = PendingIntent.getActivity(
            c, 203, Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_FMGE)
                .putExtra(MainActivity.EXTRA_SUBJECT, first).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(c, CH_STUDY)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle(if (plan.isNotEmpty()) "Today: " + plan.joinToString(", ") else "Time for FMGE")
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .addAction(0, first?.let { "Study $it" } ?: "Plan a session", open)
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(c, NOTIF_STUDY, n)
    }
}

/** The Sunday summary: focus, doses and cravings over the last seven days, each against the week before. */
suspend fun Reminders.notifyWeekly(c: Context) {
    val app = c.applicationContext as BatbloomApp
    val prefs = app.prefs
    val zone = java.time.ZoneId.systemDefault()
    val now = java.time.LocalDateTime.now()
    val today = now.toLocalDate()
    val sessions = app.repo.sessionsNow()
    val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
    // Doses whose time has come, medications and the varenicline course together.
    var due = 0
    var taken = 0
    if (prefs.medsTab.value) {
        val meds = app.db.meds().allNow()
        val doses = week.flatMap { com.malluwayne.batbloom.meds.MedSchedule.dosesOn(meds, it) }.filter { !it.at.isAfter(now) }
        val logs = com.malluwayne.batbloom.meds.Meds.logsOn(c, week.first(), week.last())
        due += doses.size
        taken += doses.count { logs.taken(it) }
    }
    if (prefs.medsTab.value || prefs.quitTab.value) {
        val s = prefs.schedule.value
        val slots = week.flatMap { s.slotsOn(it) }.filter { !s.timeOf(it, zone).toLocalDateTime().isAfter(now) }
        due += slots.size
        taken += slots.count { app.repo.doseStatus(it.key) == com.malluwayne.batbloom.data.DoseStatus.TAKEN }
    }
    val cravings = if (prefs.quitTab.value) com.malluwayne.batbloom.quit.Cravings.perDay(prefs.cravings.value, today, zone, 14) else List(14) { 0 }
    val w = com.malluwayne.batbloom.stats.Week(
        com.malluwayne.batbloom.stats.Weekly.focusMinutes(sessions, today.minusDays(6), today, zone),
        com.malluwayne.batbloom.stats.Weekly.focusMinutes(sessions, today.minusDays(13), today.minusDays(7), zone),
        taken, due, cravings.takeLast(7).sum(), cravings.take(7).sum(),
    )
    // Nothing happened this week or last: no summary.
    if (w.focusMinutes == 0 && w.lastFocusMinutes == 0 && w.dosesDue == 0 && w.cravings == 0 && w.lastCravings == 0) return
    val lines = com.malluwayne.batbloom.stats.Weekly.lines(w)
    val open = PendingIntent.getActivity(
        c, 208, Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_STATS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val n = NotificationCompat.Builder(c, Reminders.CH_WEEKLY)
        .setSmallIcon(R.drawable.ic_stat_bloom)
        .setContentTitle(com.malluwayne.batbloom.stats.Weekly.title(w))
        .setContentText(lines.first())
        .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    com.malluwayne.batbloom.Notify.post(c, 42, n)
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as BatbloomApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    Reminders.ACTION_FMGE -> {
                        Trouble.guard(context, Trouble.OTHER_REMINDER) { Reminders.notifyStudy(context) }
                        Trouble.guard(context, Trouble.OTHER_REMINDER) { Reminders.scheduleAll(context) }
                    }
                    Reminders.ACTION_BACKUP -> Trouble.guard(context, Trouble.BACKUP) { com.malluwayne.batbloom.data.AutoBackup.runIfDue(context) }
                    Reminders.ACTION_WEEKLY -> {
                        // Marked first, so the alarm set below is next Sunday's even if posting fails.
                        val now = ZonedDateTime.now()
                        val sunday = now.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY)).toLocalDate()
                            .let { if (now.toLocalDate() == it && now.hour < 19) it.minusWeeks(1) else it }
                        app.prefs.lastWeeklySummary = sunday.toString()
                        Trouble.guard(context, Trouble.OTHER_REMINDER) { Reminders.notifyWeekly(context) }
                        Trouble.guard(context, Trouble.OTHER_REMINDER) { Reminders.scheduleAll(context) }
                    }
                    Reminders.ACTION_MIDNIGHT -> {
                        com.malluwayne.batbloom.Today.refresh()
                        Reminders.scheduleMidnight(context)
                        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
                    }
                    Reminders.ACTION_MILESTONE -> {
                        Trouble.guard(context, Trouble.OTHER_REMINDER) { Reminders.notifyMilestone(context) }
                        Trouble.guard(context, Trouble.OTHER_REMINDER) { Reminders.scheduleMilestone(context) }
                        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
