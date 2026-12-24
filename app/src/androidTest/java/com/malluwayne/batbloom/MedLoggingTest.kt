package com.malluwayne.batbloom

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.meds.MedAlarms
import com.malluwayne.batbloom.meds.MedDose
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.meds.Meds
import com.malluwayne.batbloom.quit.DoseAlarms
import com.malluwayne.batbloom.quit.DoseSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Logging medication doses against the app's real database: stock, undo, reminders and the widget. Emulator only. */
class MedLoggingTest {
    @get:Rule val notifications: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private val app get() = BatbloomApp.instance
    private val today: LocalDate = LocalDate.now()
    private var id = 0L

    @Before fun setUp() { assumeEmulator() }

    @After fun tearDown() = runBlocking {
        if (id != 0L) Meds.delete(ctx, id)
        ctx.getSystemService(NotificationManager::class.java).cancelAll()
    }

    private suspend fun add(times: String = "00:00*1", stock: Double = 10.0, frequency: String = "Daily"): MedEntity {
        id = Meds.save(ctx, MedEntity(name = "Test med", form = "Tablet", times = times, startDate = today.toString(), stock = stock, frequency = frequency))
        return med()
    }

    private suspend fun med() = app.db.meds().get(id)!!
    private suspend fun dose(i: Int = 0): MedDose = MedSchedule.dosesOn(listOf(med()), today)[i]

    @Test fun takingSkippingAndUndoingKeepTheStockRight() = runBlocking {
        add()
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        assertEquals(9.0, med().stock, 0.0)
        Meds.mark(ctx, dose(), DoseStatus.TAKEN) // tapped twice
        assertEquals(9.0, med().stock, 0.0)
        Meds.mark(ctx, dose(), DoseStatus.SKIPPED)
        assertEquals(10.0, med().stock, 0.0)
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        Meds.undo(ctx, app.db.meds().logFor(id, dose().slot)!!.id)
        assertEquals(10.0, med().stock, 0.0)
        assertEquals(1, Meds.openAt(ctx, dose().at).size)
    }

    @Test fun undoAfterRunningOutGivesBackOnlyWhatWasThere() = runBlocking {
        add(times = "00:00*2", stock = 0.5)
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        assertEquals(0.0, med().stock, 0.0)
        Meds.undo(ctx, app.db.meds().logFor(id, dose().slot)!!.id)
        assertEquals(0.5, med().stock, 1e-6)
    }

    @Test fun aLoggedDoseIsNotRemindedAgain() = runBlocking {
        add()
        MedAlarms.notifyDue(ctx, dose().at, followUp = false)
        waitUntil { showing("Time for Test med") } // Android shows it a moment later
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        waitUntil { !showing("Time for Test med") }
        MedAlarms.notifyDue(ctx, dose().at, followUp = true)
        Thread.sleep(500) // time for a wrong one to appear
        assertTrue("no second reminder", !showing("medications") && !showing("Test med"))
    }

    @Test fun oneTapLoggingCanBeUndone() = runBlocking {
        add(times = "00:00*2")
        MedAlarms.markAll(ctx, dose().at, DoseStatus.TAKEN)
        assertEquals(8.0, med().stock, 0.0)
        waitUntil { showing("Test med logged as taken") }
        tapUndo("Test med logged as taken")
        waitUntil { runBlocking { Meds.openAt(ctx, dose().at).size == 1 && med().stock == 10.0 } }
        waitUntil { !showing("logged as taken") }

        // Changed in the app since: an old Undo leaves it alone.
        MedAlarms.markAll(ctx, dose().at, DoseStatus.SKIPPED)
        waitUntil { showing("Test med logged as skipped") }
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        tapUndo("Test med logged as skipped")
        waitUntil { !showing("logged as skipped") }
        assertEquals(8.0, med().stock, 0.0)
    }

    @Test fun oneTapLoggingOfTheCourseCanBeUndone() = runBlocking {
        val course = app.prefs.schedule.value
        val left = app.prefs.tabletsLeft.value
        val slot = DoseSlot(LocalDate.of(2020, 1, 1), true, 0.5, 1)
        try {
            app.prefs.setSchedule(course.copy(start = slot.date, on = true)); app.prefs.setTabletsLeft(20.0)
            DoseAlarms.markOnce(ctx, slot, DoseStatus.TAKEN)
            val after = app.prefs.tabletsLeft.value
            assertTrue(after < 20.0)
            DoseAlarms.markOnce(ctx, slot, DoseStatus.SKIPPED) // a leftover button: already logged, so ignored
            assertEquals(DoseStatus.TAKEN, app.repo.doseStatus(slot.key))
            waitUntil { showing("Varenicline 0.5 mg logged as taken") }
            tapUndo("Varenicline 0.5 mg logged as taken")
            waitUntil { runBlocking { app.repo.doseStatus(slot.key) == null } && app.prefs.tabletsLeft.value == 20.0 }
        } finally {
            DoseAlarms.mark(ctx, slot, null)
            app.prefs.setSchedule(course); app.prefs.setTabletsLeft(left)
        }
    }

    private fun tapUndo(title: String) = ctx.getSystemService(NotificationManager::class.java).activeNotifications
        .first { title in (it.notification.extras.getCharSequence("android.title") ?: "") }.notification.actions.single().actionIntent.send()

    // --- Bugs found and fixed in the December 2026 review ---

    @Test fun savingAnOpenEditorKeepsADoseLoggedMeanwhile() = runBlocking {
        val opened = add() // what the editor read when it opened
        Meds.mark(ctx, dose(), DoseStatus.TAKEN) // from the notification
        Meds.save(ctx, opened.copy(notes = "after food"))
        assertEquals(9.0, med().stock, 0.0)
        assertEquals("after food", med().notes)
        // Archiving from a screen read earlier doesn't touch the supply either; typing a new one does.
        Meds.setArchived(ctx, opened, true)
        assertEquals(9.0, med().stock, 0.0)
        assertTrue(med().archived)
        Meds.save(ctx, opened.copy(stock = 30.0), setStock = true)
        assertEquals(30.0, med().stock, 0.0)
    }

    @Test fun loggingAgainAfterTheAmountChangedCorrectsTheStock() = runBlocking {
        add()
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        Meds.save(ctx, med().copy(times = "00:00*2"))
        assertEquals(9.0, med().stock, 0.0) // editing alone changes nothing
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        assertEquals(8.0, med().stock, 0.0)
        Meds.undo(ctx, app.db.meds().logFor(id, dose().slot)!!.id)
        assertEquals(10.0, med().stock, 0.0)
    }

    @Test fun changingTheTimeKeepsTodaysDoseLogged() = runBlocking {
        val before = MedAlarms.todayCounts(ctx) // whatever else is on this phone
        add(times = "00:00*1")
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        Meds.save(ctx, med().copy(times = "00:05*1")) // moved by five minutes
        assertEquals("today's dose is asked for again", emptyList<MedDose>(), Meds.openAt(ctx, today.atTime(0, 5)))
        assertEquals(1 to 1, MedAlarms.todayCounts(ctx).let { (t, d) -> t - before.first to d - before.second })
        // Logged again at its new time: still one log, and one tablet used.
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        assertEquals(1, app.db.meds().slotLogs(today.toString(), today.plusDays(1).toString()).count { it.medId == id })
        assertEquals(9.0, med().stock, 0.0)
        Meds.undo(ctx, app.db.meds().logFor(id, dose().slot)!!.id)
        assertEquals(1, Meds.openAt(ctx, today.atTime(0, 5)).size)
    }

    @Test fun asNeededDosesLoggedTogetherAllComeOffTheStock() = runBlocking {
        val m = add(stock = 100.0, frequency = "AsNeeded")
        val jobs = List(20) { app.appScope.launch(Dispatchers.IO) { Meds.logAsNeeded(ctx, m, 1.0) } }
        jobs.forEach { it.join() }
        assertEquals(80.0, med().stock, 0.0)
    }

    @Test fun widgetDoesNotOfferADoseHoursEarly() = runBlocking {
        val later = LocalTime.now().plusHours(3).withSecond(0).withNano(0)
        assumeTrue("too late in the day", LocalTime.now().hour in 1..19)
        val course = app.prefs.schedule.value
        try {
            app.prefs.setSchedule(course.copy(start = LocalDate.of(2020, 1, 1))) // over, so only the test medication is due
            add(times = "00:00*1;$later*1")
            MedAlarms.markAll(ctx, today.atStartOfDay(), DoseStatus.TAKEN) // first tap
            val next = MedAlarms.widgetDose(ctx)
            assertTrue("the next dose is still shown", next != null)
            assertTrue("button now logs ${next!!.name} due ${next.at}", !next.ready())
            assertTrue("no button an hour before", next.ready(next.at.minusMinutes(60)))
        } finally {
            app.prefs.setSchedule(course)
        }
    }

    /** A dose that can't be saved: the app goes on, you're told, and the reminder stays for another try. */
    @Test fun aDoseThatCannotBeSavedIsToldAbout() = runBlocking {
        add()
        MedAlarms.notifyDue(ctx, dose().at, followUp = false)
        waitUntil { showing("Time for Test med") }
        val sql = app.db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER no_logs BEFORE INSERT ON med_log BEGIN SELECT RAISE(ABORT, 'disk full'); END")
        try {
            ctx.getSystemService(NotificationManager::class.java).activeNotifications
                .first { "Time for Test med" in "${it.notification.extras.getCharSequence("android.title")}" }.notification.actions.first { it.title == "Taken" }.actionIntent.send()
            waitUntil { showing("Something didn't work") }
            assertTrue("the reminder went away", showing("Time for Test med"))
            assertEquals("a dose marked as taken", 1, Meds.openAt(ctx, dose().at).size)
            assertEquals(10.0, med().stock, 0.0)
        } finally {
            sql.execSQL("DROP TRIGGER no_logs")
        }
        // Background work nobody guards: logged, and the next piece of work still runs.
        app.appScope.launch { error("test") }.join()
        var ran = false
        app.appScope.launch { ran = true }.join()
        assertTrue(ran)
    }

    @Test fun noReminderAfterRemindersAreTurnedOff() = runBlocking {
        add()
        val was = app.prefs.reminders.value
        try {
            app.prefs.setReminders(false)
            // A follow-up alarm set before the switch was turned off.
            MedAlarms.notifyDue(ctx, dose().at, followUp = true)
            assertTrue("reminder shown with reminders off", !showing("medications"))
            DoseAlarms.notifyDose(ctx, DoseSlot(today, false, 1.0, 1))
            assertTrue("course reminder shown with reminders off", !showing("Varenicline"))
        } finally {
            app.prefs.setReminders(was)
        }
    }

    private fun showing(title: String) = ctx.getSystemService(NotificationManager::class.java).activeNotifications
        .any { title in (it.notification.extras.getCharSequence("android.title") ?: "") }

    private fun waitUntil(check: () -> Boolean) {
        val end = System.currentTimeMillis() + 5000
        while (!check()) { if (System.currentTimeMillis() > end) throw AssertionError("timed out"); Thread.sleep(50) }
    }
}
