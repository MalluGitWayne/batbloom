package com.malluwayne.batbloom.meds

import android.content.Context
import androidx.core.content.edit

/**
 * Notices a dose reminder that never came. Up to Android 14, force-stopping the app (some phones do it when it's
 * swiped away) silently drops its alarms, and opening it again only sets the next one. So the dose each alarm is for
 * is written down, and one found overdue when the next is set, without having gone off, counts as missed.
 */
class ReminderLog(context: Context, private val name: String) {
    private val sp = context.getSharedPreferences("reminder_log", Context.MODE_PRIVATE)

    /** The alarm is now set for dose [key] at [at]; null when there's none to come. */
    fun set(key: String?, at: Long, now: Long = System.currentTimeMillis()) = synchronized(LOCK) {
        val old = sp.getString("$name.key", null)
        val lost = old != null && old != key && sp.getLong("$name.at", 0) <= now && old != sp.getString("$name.came", null)
        sp.edit {
            if (lost) putString("$name.missed", old)
            if (key == null) remove("$name.key").remove("$name.at") else putString("$name.key", key).putLong("$name.at", at)
        }
    }

    /** The alarm for dose [key] went off. */
    fun came(key: String) = synchronized(LOCK) {
        sp.edit { putString("$name.came", key); if (sp.getString("$name.missed", null) == key) remove("$name.missed") }
    }

    /** The dose whose reminder never came, once. */
    fun takeMissed(): String? = synchronized(LOCK) {
        sp.getString("$name.missed", null)?.also { sp.edit { remove("$name.missed") } }
    }

    fun clear() = synchronized(LOCK) { sp.edit { remove("$name.key").remove("$name.at").remove("$name.missed") } }

    companion object {
        private val LOCK = Any()
        fun meds(c: Context) = ReminderLog(c, "meds")
        fun course(c: Context) = ReminderLog(c, "course")
    }
}
