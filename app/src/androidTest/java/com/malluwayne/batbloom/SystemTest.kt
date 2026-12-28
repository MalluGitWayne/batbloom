package com.malluwayne.batbloom

import android.Manifest
import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.malluwayne.batbloom.data.AutoBackup
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.focus.Dnd
import com.malluwayne.batbloom.guard.Reminders
import com.malluwayne.batbloom.meds.MedAlarms
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.Meds
import com.malluwayne.batbloom.meds.ReminderLog
import com.malluwayne.batbloom.quit.DoseAlarms
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** Batbloom and the phone around it: lost alarms, milestones, Do Not Disturb, launches from other apps. Emulator only. */
class SystemTest {
    @get:Rule val notifications: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val app get() = BatbloomApp.instance
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    @Before fun setUp() { assumeEmulator() }
    @After fun tearDown() { nm.cancelAll() }

    private fun showing(title: String) = nm.activeNotifications.any { title in (it.notification.extras.getCharSequence("android.title") ?: "") }
    private fun shows(title: String): Boolean { repeat(40) { if (showing(title)) return true; Thread.sleep(50) }; return false }

    /** Android takes a moment to remove them. */
    private fun clear() { nm.cancelAll(); repeat(60) { if (nm.activeNotifications.isEmpty()) return; Thread.sleep(50) } }

    @Test fun openingTheAppRemindsAboutADoseWhoseAlarmWasLost() = runBlocking {
        val at = LocalDateTime.now().minusMinutes(20).truncatedTo(ChronoUnit.MINUTES)
        assumeTrue("just after midnight", at.toLocalDate() == LocalDate.now())
        val was = app.prefs.reminders.value
        app.prefs.setReminders(true)
        val id = Meds.save(ctx, MedEntity(name = "Lost med", form = "Tablet", times = "${LocalTime.from(at)}*1", startDate = LocalDate.now().toString()))
        try {
            // Added after its time: opening the app says nothing.
            MedAlarms.scheduleNext(ctx)
            assertFalse(showing("Lost med"))
            // Its alarm was set, then lost.
            ReminderLog.meds(ctx).set(at.toString())
            MedAlarms.scheduleNext(ctx)
            assertTrue(shows("Lost med"))
            clear()
            MedAlarms.scheduleNext(ctx)
            assertFalse("only once", showing("Lost med"))
            // Logged meanwhile: nothing to say.
            Meds.mark(ctx, MedSchedule.dosesOn(listOf(app.db.meds().get(id)!!), LocalDate.now()).single(), DoseStatus.TAKEN)
            ReminderLog.meds(ctx).set(at.toString())
            MedAlarms.scheduleNext(ctx)
            assertFalse(showing("Lost med"))
        } finally {
            Meds.delete(ctx, id); app.prefs.setReminders(was)
        }
    }

    /** A clock change, an app update or a restart: a snoozed reminder waits its time, of a medication and of the course. */
    @Test fun aSnoozedReminderWaitsThroughAClockChangeOrUpdate() = runBlocking {
        val at = LocalDateTime.now().minusMinutes(20).truncatedTo(ChronoUnit.MINUTES)
        assumeTrue("just after midnight", at.toLocalDate() == LocalDate.now())
        val was = app.prefs.reminders.value
        val course = app.prefs.schedule.value
        app.prefs.setReminders(true)
        val id = Meds.save(ctx, MedEntity(name = "Snoozed med", form = "Tablet", times = "${LocalTime.from(at)}*1", startDate = LocalDate.now().toString()))
        val key = "${LocalDate.now()}-AM"
        try {
            app.prefs.setSchedule(com.malluwayne.batbloom.quit.DoseSchedule(LocalDate.now().minusDays(20), amTime = LocalTime.from(at), pmTime = LocalTime.from(at).plusHours(12)))
            clear()
            MedAlarms.notifyDue(ctx, at, followUp = false)
            assertTrue(shows("Snoozed med"))
            MedAlarms.snooze(ctx, at)
            MedAlarms.catchUp(ctx); Thread.sleep(400)
            val med = showing("Snoozed med") || showing("medications")
            DoseAlarms.notifyDose(ctx, DoseAlarms.slotFor(ctx, key)!!)
            assertTrue(shows("morning dose"))
            DoseAlarms.snooze(ctx, key)
            DoseAlarms.catchUp(ctx); Thread.sleep(400)
            assertEquals("back at once: medication, course", false to false, med to showing("morning dose"))
        } finally {
            Meds.delete(ctx, id); DoseAlarms.setCourseOn(ctx, false); app.prefs.setSchedule(course); app.prefs.setReminders(was)
            ReminderLog.course(ctx).clear(); DoseAlarms.remindAndSetNext(ctx)
        }
    }

    @Test fun aMilestonePassedWhileThePhoneWasOffIsAnnouncedOnce() {
        val sp = ctx.getSharedPreferences("milestones", Context.MODE_PRIVATE)
        val quit = app.prefs.quitDate.value
        val time = app.prefs.quitTime.value
        val settings = ctx.getSharedPreferences("batbloom", Context.MODE_PRIVATE)
        val told = settings.getString("milestone_told", null)
        try {
            settings.edit().remove("milestone_told").commit()
            // A quit day entered long after the fact: its old milestones stay quiet.
            app.prefs.setQuitTime(LocalTime.MIDNIGHT); app.prefs.setQuitDate(LocalDate.now().minusDays(15))
            assertFalse(showing("smoke-free!"))
            // One that was being waited for has passed.
            sp.edit().putLong("due", System.currentTimeMillis() - 60_000).commit()
            Reminders.scheduleMilestone(ctx)
            assertTrue(shows("2 weeks smoke-free!"))
            clear()
            sp.edit().putLong("due", System.currentTimeMillis() - 60_000).commit()
            Reminders.scheduleMilestone(ctx)
            assertFalse(showing("smoke-free!"))
        } finally {
            app.prefs.setQuitTime(time); app.prefs.setQuitDate(quit)
            settings.edit().putString("milestone_told", told).commit()
        }
    }

    @Test fun doNotDisturbComesBackAsItWas() {
        shell("cmd notification allow_dnd ${ctx.packageName}")
        var i = 0
        while (!Dnd.hasAccess(ctx) && i++ < 40) Thread.sleep(50)
        assumeTrue("no Do Not Disturb access here", Dnd.hasAccess(ctx) && Build.VERSION.SDK_INT >= 30)
        val before = nm.notificationPolicy
        val on = Dnd.enabled(ctx)
        try {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            Thread.sleep(300)
            val mine = Policy(
                Policy.PRIORITY_CATEGORY_CALLS or Policy.PRIORITY_CATEGORY_CONVERSATIONS, Policy.PRIORITY_SENDERS_STARRED, Policy.PRIORITY_SENDERS_CONTACTS,
                Policy.SUPPRESSED_EFFECT_PEEK or Policy.SUPPRESSED_EFFECT_STATUS_BAR, Policy.CONVERSATION_SENDERS_IMPORTANT,
            )
            nm.notificationPolicy = mine
            Thread.sleep(300)
            val set = nm.notificationPolicy
            Dnd.setEnabled(ctx, true)
            Dnd.start(ctx)
            Thread.sleep(300)
            assertTrue(Dnd.active(ctx))
            assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, nm.currentInterruptionFilter)
            Dnd.restore(ctx)
            Thread.sleep(300)
            assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, nm.currentInterruptionFilter)
            val after = nm.notificationPolicy
            assertEquals(set.suppressedVisualEffects, after.suppressedVisualEffects)
            assertEquals(set.priorityConversationSenders, after.priorityConversationSenders)
            assertEquals(set.priorityCategories, after.priorityCategories)
        } finally {
            Dnd.restore(ctx); Dnd.setEnabled(ctx, on)
            nm.notificationPolicy = before
            shell("cmd notification disallow_dnd ${ctx.packageName}")
        }
    }

    @Test fun aFailingAutomaticBackupIsToldAboutOnce() = runBlocking {
        val sp = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)
        assumeTrue("a backup folder is set here", sp.all.isEmpty())
        try {
            // A folder that's gone.
            sp.edit().putBoolean("on", true).putString("tree", "content://com.android.externalstorage.documents/tree/primary%3AGone").commit()
            assertFalse(AutoBackup.runIfDue(ctx))
            assertTrue(shows("Backup didn't work"))
            clear()
            assertFalse(AutoBackup.runIfDue(ctx)) // tried again at the next start
            Thread.sleep(300)
            assertFalse(showing("Backup didn't work"))
            assertTrue(AutoBackup.lastError(ctx) != null)
        } finally {
            sp.edit().clear().commit()
        }
    }

    @Test fun callScreensNeverFailASession() {
        val ok = com.malluwayne.batbloom.focus.Device.systemAllowed(ctx)
        assertTrue(ok.containsAll(listOf("com.android.incallui", "com.samsung.android.incallui", "com.android.server.telecom", "com.android.systemui")))
        // Nothing that's an app of its own.
        assertTrue(ok.none { it in setOf("com.android.settings", "com.android.chrome", "com.google.android.documentsui", "com.google.android.youtube") })
    }

    @Test fun onlyBatbloomsOwnLaunchersCarryTheMark() {
        fun intent(a: String) = Intent(ctx, MainActivity::class.java).setAction(a)
        assertFalse(LaunchMark.isOurs(ctx, intent(MainActivity.ACTION_FOCUS)))
        assertFalse(LaunchMark.isOurs(ctx, intent(MainActivity.ACTION_FOCUS).putExtra("batbloom.mark", "guess")))
        assertTrue(LaunchMark.isOurs(ctx, LaunchMark.add(ctx, intent(MainActivity.ACTION_FOCUS))))
    }

    private fun shell(cmd: String) {
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).let { ParcelFileDescriptor.AutoCloseInputStream(it).use { s -> s.readBytes() } }
    }
}
