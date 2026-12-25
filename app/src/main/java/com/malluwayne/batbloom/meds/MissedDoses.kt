package com.malluwayne.batbloom.meds

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.malluwayne.batbloom.MainActivity
import com.malluwayne.batbloom.R
import kotlinx.coroutines.sync.Mutex
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Doses whose reminder never came and that are too late to remind about one by one: the phone was off for a day, or
 * its clock jumped. One note says which doses of which days, so nothing is dropped silently and nothing piles up.
 * It only tells: a dose is never logged here.
 */
object MissedDoses {
    private const val NOTIF = 3997
    private const val EXTRA_LINES = "batbloom.missed"
    /** On every dose reminder: the time its dose was due, in milliseconds. */
    const val EXTRA_DUE = "batbloom.due"
    /** Further back than this the note only says "and before". */
    const val LOOK_BACK_DAYS = 60L

    /** One look for overdue doses at a time, so two alarms arriving together can't remind twice. */
    val lock = Mutex()

    private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM")
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

    /** "" for a dose of today, else " · yesterday" or " · Wed 23 Dec": added to a reminder's title. */
    fun dayNote(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
        today -> ""
        today.minusDays(1) -> " · yesterday"
        else -> " · ${dayFmt.format(date)}"
    }

    /** "Wed 23 Dec, 8:00 AM": always on a reminder, so one left overnight still says which dose it is. */
    fun stamp(at: LocalDateTime): String = "${dayFmt.format(at)}, ${timeFmt.format(at)}"

    data class Dose(val at: LocalDateTime, val name: String)

    fun title(doses: List<Dose>) = if (doses.size == 1) "A dose passed without a reminder" else "${doses.size} doses passed without a reminder"

    /** One line per medication: its doses with date and time, or how many and between which days when there are many. */
    fun lines(doses: List<Dose>, earlier: Boolean = false): List<String> = doses.sortedBy { it.at }.groupBy { it.name }.map { (name, all) ->
        val first = dayFmt.format(all.first().at)
        val last = dayFmt.format(all.last().at)
        name + ": " + when {
            all.size <= 3 -> all.joinToString("; ") { stamp(it.at) }
            first == last -> "${all.size} doses, $first"
            else -> "${all.size} doses, $first to $last"
        }
    } + listOfNotNull(if (earlier) "And doses before that." else null)

    private fun encode(d: Dose) = "${d.at}|${d.name}"
    private fun decode(s: String) = runCatching { Dose(LocalDateTime.parse(s.substringBefore('|')), s.substringAfter('|')) }.getOrNull()

    /** Shows the note, or adds to the one that's still showing. */
    fun tell(context: Context, missed: List<Dose>, earlier: Boolean = false) {
        if (missed.isEmpty()) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val showing = nm.activeNotifications.firstOrNull { it.id == NOTIF }?.notification?.extras
        val doses = (showing?.getStringArray(EXTRA_LINES).orEmpty().mapNotNull { decode(it) } + missed).distinct().sortedBy { it.at }
        val text = lines(doses, earlier)
        val open = PendingIntent.getActivity(
            context, 35, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_MEDS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        MedAlarms.ensureChannel(context)
        val n = NotificationCompat.Builder(context, MedAlarms.CH_MEDS)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle(title(doses))
            .setContentText(text.joinToString(" "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                text.joinToString("\n") + "\nThe phone was off or its clock changed. Nothing was logged for you: log what you took, and don't take extra to catch up.",
            ))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addExtras(android.os.Bundle().apply { putStringArray(EXTRA_LINES, doses.takeLast(500).map { encode(it) }.toTypedArray()); putLong(EXTRA_DUE, millis(doses.last().at)) })
            .build()
        com.malluwayne.batbloom.Notify.post(context, NOTIF, n)
    }

    fun millis(at: LocalDateTime): Long = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** The clock went back: reminders and notes about doses that are now still to come go away (they'll be reminded in time). */
    fun clearFuture(context: Context, now: Long = System.currentTimeMillis()) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.notification.extras.getLong(EXTRA_DUE, 0) > now }.forEach { nm.cancel(it.tag, it.id) }
    }
}
