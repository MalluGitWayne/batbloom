package com.malluwayne.batbloom.guard

import androidx.core.content.edit
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.MainActivity
import com.malluwayne.batbloom.R
import com.malluwayne.batbloom.focus.Device
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.stats.Revision
import com.malluwayne.batbloom.stats.Stats
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Time Guard checks (every 15 minutes) and the daily FMGE study reminder. */
object Reminders {
    private const val CH_GUARD = "guard"
    private const val CH_STUDY = "study"
    const val ACTION_GUARD = "batbloom.GUARD_CHECK"
    const val ACTION_FMGE = "batbloom.FMGE_REMINDER"
    const val ACTION_MILESTONE = "batbloom.MILESTONE"
    const val ACTION_BACKUP = "batbloom.AUTO_BACKUP"
    const val ACTION_WEEKLY = "batbloom.WEEKLY"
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
        nm.createNotificationChannel(NotificationChannel(CH_GUARD, "Time Guard", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "When an app passes its daily limit"
        })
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

    /** Sets (or clears) both alarms from the current settings. */
    fun scheduleAll(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val prefs = app(c).prefs
        // Time Guard: every 15 minutes while any app is guarded.
        val guard = pi(c, ACTION_GUARD, 200)
        if (prefs.guard.value.isEmpty()) am.cancel(guard)
        else am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60_000, AlarmManager.INTERVAL_FIFTEEN_MINUTES, guard)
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
            val at = weeklyAt(ZonedDateTime.now(), prefs.lastWeeklySummary)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), weekly)
        } else am.cancel(weekly)
        // FMGE reminder: once a day at the chosen time.
        val study = pi(c, ACTION_FMGE, 201)
        if (!prefs.fmgeReminder.value || !prefs.examTab.value) { am.cancel(study); return }
        val now = ZonedDateTime.now()
        var at = now.toLocalDate().atTime(prefs.fmgeTime.value).atZone(now.zone)
        if (!at.isAfter(now)) at = at.plusDays(1)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), study)
    }

    /** An exact alarm at the next health milestone after the quit day starts. */
    fun scheduleMilestone(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = pi(c, ACTION_MILESTONE, 204)
        val start = app(c).prefs.quitStart(ZoneId.systemDefault())
        if (start == null || !app(c).prefs.quitTab.value) { am.cancel(pi); return }
        val since = java.time.Duration.between(start, ZonedDateTime.now())
        val next = com.malluwayne.batbloom.quit.Milestones.next(since)
        if (next == null) { am.cancel(pi); return }
        val at = start.plus(next.after).toInstant().toEpochMilli()
        if (com.malluwayne.batbloom.quit.DoseAlarms.canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Tells you about the milestone just reached (the latest one, if the phone was off for a while). */
    fun notifyMilestone(c: Context) {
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

    /**
     * Minutes each guarded app has been on screen today, added up from the open/close events (Android's own
     * daily totals can lag by hours). An app that is open right now counts up to this moment.
     */
    fun usageToday(c: Context, pkgs: Collection<String>): Map<String, Int> {
        if (!Device.hasUsageAccess(c) || pkgs.isEmpty()) return emptyMap()
        val usm = c.getSystemService(UsageStatsManager::class.java)
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val events = runCatching { usm.queryEvents(start, now) }.getOrNull() ?: return emptyMap()
        val e = android.app.usage.UsageEvents.Event()
        val openSince = HashMap<String, Long>()
        val total = HashMap<String, Long>()
        @Suppress("DEPRECATION")
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            if (pkg !in pkgs) continue
            when (e.eventType) {
                android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND -> openSince.putIfAbsent(pkg, e.timeStamp)
                android.app.usage.UsageEvents.Event.MOVE_TO_BACKGROUND -> openSince.remove(pkg)?.let { total[pkg] = (total[pkg] ?: 0) + (e.timeStamp - it) }
            }
        }
        openSince.forEach { (pkg, t) -> total[pkg] = (total[pkg] ?: 0) + (now - t) }
        return pkgs.associateWith { ((total[it] ?: 0L) / 60_000).toInt() }
    }

    @Synchronized
    fun checkGuard(c: Context) {
        val prefs = app(c).prefs
        val limits = prefs.guard.value
        val day = LocalDate.now().toString()
        usageToday(c, limits.keys).forEach { (pkg, used) ->
            val limit = limits[pkg] ?: return@forEach
            val level = TimeGuard.level(used, limit)
            if (!TimeGuard.shouldRemind(level, prefs.guardReminded(day, pkg))) return@forEach
            prefs.setGuardReminded(day, pkg, level)
            val name = Device.appLabel(c, pkg)
            val open = PendingIntent.getActivity(
                c, 202, Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_FOCUS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = NotificationCompat.Builder(c, CH_GUARD)
                .setSmallIcon(R.drawable.ic_stat_bloom)
                .setContentTitle(if (level == 1) "$name: daily limit reached" else "$name: well past your limit")
                .setContentText("${Rules.formatMinutes(used)} today (limit ${Rules.formatMinutes(limit)}). Plant something instead?")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .addAction(0, "Start focusing", open)
                .build()
            com.malluwayne.batbloom.Notify.post(c, 20_000 + (pkg.hashCode() and 0xFFF), n)
        }
    }

    suspend fun notifyStudy(c: Context) {
        val a = app(c)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val sessions = a.repo.sessions.first()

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
    val sessions = app.repo.sessions.first()
    val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
    // Doses whose time has come, medications and the varenicline course together.
    var due = 0
    var taken = 0
    if (prefs.medsTab.value) {
        val meds = app.db.meds().allNow()
        val doses = week.flatMap { com.malluwayne.batbloom.meds.MedSchedule.dosesOn(meds, it) }.filter { !it.at.isAfter(now) }
        val logs = if (doses.isEmpty()) emptyList() else app.db.meds().logsForSlots(doses.map { it.slot }.distinct())
        due += doses.size
        taken += doses.count { d -> logs.any { it.medId == d.med.id && it.slot == d.slot && it.status == com.malluwayne.batbloom.data.DoseStatus.TAKEN } }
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
                    Reminders.ACTION_GUARD -> Reminders.checkGuard(context)
                    Reminders.ACTION_FMGE -> { Reminders.notifyStudy(context); Reminders.scheduleAll(context) }
                    Reminders.ACTION_BACKUP -> com.malluwayne.batbloom.data.AutoBackup.runIfDue(context)
                    Reminders.ACTION_WEEKLY -> {
                        // Marked first, so the alarm set below is next Sunday's even if posting fails.
                        val now = ZonedDateTime.now()
                        val sunday = now.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY)).toLocalDate()
                            .let { if (now.toLocalDate() == it && now.hour < 19) it.minusWeeks(1) else it }
                        app.prefs.lastWeeklySummary = sunday.toString()
                        Reminders.notifyWeekly(context)
                        Reminders.scheduleAll(context)
                    }
                    Reminders.ACTION_MILESTONE -> {
                        Reminders.notifyMilestone(context)
                        Reminders.scheduleMilestone(context)
                        com.malluwayne.batbloom.widget.BloomWidget.refresh(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
