package com.malluwayne.batbloom.meds

import android.content.Context
import androidx.core.content.edit

/**
 * Notices a dose reminder that never came. The phone may have been off, its clock may have jumped, or (up to Android 14)
 * force-stopping the app silently dropped its alarms. So the dose the next alarm is for is written down: once its time
 * has come, that dose and every one after it up to now still have to be reminded about, until the next is set.
 */
class ReminderLog(context: Context, private val name: String) {
    private val sp = context.getSharedPreferences("reminder_log", Context.MODE_PRIVATE)

    /** The alarm is now set for dose [key]; null when there's none to come. */
    fun set(key: String?) = sp.edit { if (key == null) remove("$name.key") else putString("$name.key", key) }

    /** The dose the next alarm is (or was) for. */
    fun awaited(): String? = sp.getString("$name.key", null)

    /** Reminders put off until later (dose to when), kept so that a restart of the phone can't lose them. */
    fun later(): Map<String, Long> = synchronized(LOCK) {
        sp.getStringSet("$name.later", null).orEmpty().mapNotNull { e -> e.substringAfter('|').toLongOrNull()?.let { e.substringBefore('|') to it } }.toMap()
    }

    /** Dose [key] is reminded about again at [at]; null when that has come, or the dose is logged. */
    fun setLater(key: String, at: Long?) = synchronized(LOCK) {
        val all = later()
        if (at != null || key in all) sp.edit { putStringSet("$name.later", (if (at == null) all - key else all + (key to at)).map { "${it.key}|${it.value}" }.toSet()) }
    }

    fun clear() = set(null)

    companion object {
        private val LOCK = Any()
        fun meds(c: Context) = ReminderLog(c, "meds")
        fun course(c: Context) = ReminderLog(c, "course")
    }
}
