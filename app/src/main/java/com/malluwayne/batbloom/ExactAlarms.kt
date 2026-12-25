package com.malluwayne.batbloom

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build

/** The one place alarms are set: on the dot when the phone allows it, else roughly then (it can come late). */
object ExactAlarms {
    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Wakes the phone at [at]: wall-clock milliseconds, or uptime for a [type] that counts from the last restart. */
    fun set(context: Context, at: Long, pi: PendingIntent, type: Int = AlarmManager.RTC_WAKEUP) {
        val am = context.getSystemService(AlarmManager::class.java)
        try {
            if (allowed(context)) am.setExactAndAllowWhileIdle(type, at, pi) else am.setAndAllowWhileIdle(type, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(type, at, pi) // the permission was taken away in between
        }
    }

    fun cancel(context: Context, pi: PendingIntent) = context.getSystemService(AlarmManager::class.java).cancel(pi)
}
