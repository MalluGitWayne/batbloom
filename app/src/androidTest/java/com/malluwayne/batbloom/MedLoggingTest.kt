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

    private fun note() = ctx.getSystemService(NotificationManager::class.java).activeNotifications
        .firstOrNull { "without a reminder" in "${it.notification.extras.getCharSequence("android.title")}" }?.notification?.extras
    private fun clearAll() { val nm = ctx.getSystemService(NotificationManager::class.java); nm.cancelAll(); waitUntil { nm.activeNotifications.isEmpty() } }

    /** The clock jumped ten days, or the phone was off as long: one note with the dates, and nothing logged. */
    @Test fun aJumpOfTheClockGivesOneNoteNotAPile() = runBlocking {
        add(times = "00:00*1;08:00*1", stock = 50.0)
        val log = com.malluwayne.batbloom.meds.ReminderLog.meds(ctx)
        val now = today.plusDays(10).atTime(9, 0)
        clearAll()
        log.set(today.plusDays(1).atStartOfDay().toString()) // the alarm that was set before the jump
        MedAlarms.scheduleNext(ctx, now)
        waitUntil { note() != null && showing("Time for Test med") }
        // Doses at 0:00 and 8:00 on nine whole days, and today's 0:00; today's 8:00 is still worth a reminder of its own.
        assertEquals("19 doses passed without a reminder", note()!!.getString("android.title"))
        val f = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")
        val text = "${note()!!.getCharSequence("android.bigText")}"
        assertTrue(text, "Test med: 19 doses, ${f.format(today.plusDays(1))} to ${f.format(now)}" in text)
        assertEquals("one note and one reminder", 2, ctx.getSystemService(NotificationManager::class.java).activeNotifications.size)
        assertTrue("the reminder says which day", showing("Time for Test med · ${f.format(now)}"))
        assertEquals("nothing is logged", emptyList<Any>(), app.db.meds().slotLogs(today.toString(), today.plusDays(20).toString()).filter { it.medId == id })
        assertEquals(50.0, med().stock, 0.0)
        assertEquals("the next alarm is ahead", today.plusDays(11).atStartOfDay().toString(), log.awaited())
        // Looked at again: nothing new.
        clearAll()
        MedAlarms.scheduleNext(ctx, now.plusMinutes(1)); Thread.sleep(400)
        assertTrue(note() == null && !showing("Test med"))
        // The clock is put right: what's shown about the days to come goes, and the next real dose is waited for.
        MedAlarms.notifyDue(ctx, now.toLocalDate().atTime(8, 0), followUp = false)
        waitUntil { showing("Test med") }
        com.malluwayne.batbloom.meds.MissedDoses.clearFuture(ctx)
        waitUntil { !showing("Test med") }
        MedAlarms.scheduleNext(ctx)
        assertTrue(LocalDateTime.parse(log.awaited()) <= LocalDateTime.now().plusDays(1))
    }

    /** An alarm that comes late (the phone was dozing) must not skip the dose that came due just after it. */
    @Test fun aDoseDueWhileAnAlarmRanLateIsStillReminded() = runBlocking {
        add(times = "08:00*1;08:01*1")
        val log = com.malluwayne.batbloom.meds.ReminderLog.meds(ctx)
        val day = today.plusDays(1)
        clearAll()
        log.set(day.atTime(8, 0).toString())
        MedAlarms.scheduleNext(ctx, day.atTime(8, 1, 30))
        waitUntil { ctx.getSystemService(NotificationManager::class.java).activeNotifications.size == 2 }
        assertTrue(note() == null)
        assertEquals(day.plusDays(1).atTime(8, 0).toString(), log.awaited())
        // One missed last night, another now: the note adds up instead of replacing what it said.
        clearAll()
        log.set(day.atTime(8, 0).toString()); MedAlarms.scheduleNext(ctx, day.atTime(20, 0))
        waitUntil { note()?.getString("android.title") == "2 doses passed without a reminder" }
        log.set(day.plusDays(1).atTime(8, 0).toString()); MedAlarms.scheduleNext(ctx, day.plusDays(1).atTime(20, 0))
        waitUntil { note()?.getString("android.title") == "4 doses passed without a reminder" }
    }

    /** The course too: only the latest dose, if it's still worth taking, asks to be taken. */
    @Test fun aJumpOfTheClockDuringTheCourseGivesOneNote() = runBlocking {
        val course = app.prefs.schedule.value
        val log = com.malluwayne.batbloom.meds.ReminderLog.course(ctx)
        val zone = java.time.ZoneId.systemDefault()
        val s = com.malluwayne.batbloom.quit.DoseSchedule(LocalDate.now(), mg = List(3) { 1.0 to 1.0 })
        try {
            app.prefs.setSchedule(s)
            clearAll()
            log.set("${today.plusDays(1)}-AM")
            DoseAlarms.remindAndSetNext(ctx, today.plusDays(5).atTime(9, 0).atZone(zone))
            waitUntil { note() != null && showing("morning dose") }
            assertEquals("8 doses passed without a reminder", note()!!.getString("android.title")) // four whole days
            assertTrue(showing("Varenicline 1 mg: morning dose" + com.malluwayne.batbloom.meds.MissedDoses.dayNote(today.plusDays(5))))
            assertEquals("${today.plusDays(5)}-PM", log.awaited())
            // Too close to the next dose: it's only noted, never "take it now".
            clearAll()
            log.set("${today.plusDays(2)}-AM")
            DoseAlarms.remindAndSetNext(ctx, today.plusDays(2).atTime(19, 0).atZone(zone))
            waitUntil { note()?.getString("android.title") == "A dose passed without a reminder" }
            assertTrue(!showing("morning dose"))
            assertEquals(null, app.repo.doseStatus("${today.plusDays(2)}-AM"))
        } finally {
            app.prefs.setSchedule(course); log.clear(); DoseAlarms.remindAndSetNext(ctx)
        }
    }

    /** Logging a dose, or undoing it, leaves the note about missed doses where it is; and a new note leaves the Undo. */
    @Test fun loggingADoseKeepsTheNoteAboutMissedOnes() = runBlocking {
        val missed = com.malluwayne.batbloom.meds.MissedDoses
        fun dose(daysAgo: Long) = com.malluwayne.batbloom.meds.MissedDoses.Dose(today.minusDays(daysAgo).atTime(8, 0), "Other med")
        add()
        clearAll()
        missed.tell(ctx, listOf(dose(1)))
        waitUntil { note() != null }
        MedAlarms.markAll(ctx, dose().at, DoseStatus.TAKEN)
        waitUntil { showing("Test med logged as taken") }
        assertTrue("the note about the missed dose is gone", note() != null)
        Thread.sleep(2000) // Android drops updates of a notification while an app posts more than 5 a second, as these tests do
        missed.tell(ctx, listOf(dose(2)))
        waitUntil { note()?.getString("android.title") == "2 doses passed without a reminder" }
        assertTrue("Undo is gone", showing("Test med logged as taken"))
        tapUndo("Test med logged as taken")
        waitUntil { !showing("logged as taken") }
        assertEquals("2 doses passed without a reminder", note()?.getString("android.title"))
    }

    /** Course doses three hours apart: each gets its reminder at its time, not a note that it was missed. */
    @Test fun courseDosesCloseTogetherAreBothReminded() = runBlocking {
        val course = app.prefs.schedule.value
        val log = com.malluwayne.batbloom.meds.ReminderLog.course(ctx)
        val zone = java.time.ZoneId.systemDefault()
        val day = today.plusDays(3)
        try {
            app.prefs.setSchedule(com.malluwayne.batbloom.quit.DoseSchedule(today, mg = List(3) { 1.0 to 1.0 }, amTime = LocalTime.of(8, 0), pmTime = LocalTime.of(11, 0)))
            clearAll()
            log.set("$day-AM")
            DoseAlarms.remindAndSetNext(ctx, day.atTime(8, 0, 1).atZone(zone))
            waitUntil { showing("morning dose") }
            assertTrue(note() == null)
            assertEquals("$day-PM", log.awaited())
            DoseAlarms.remindAndSetNext(ctx, day.atTime(11, 0, 1).atZone(zone))
            waitUntil { showing("evening dose") }
            assertEquals("nothing is logged", null to null, app.repo.doseStatus("$day-AM") to app.repo.doseStatus("$day-PM"))
        } finally {
            app.prefs.setSchedule(course); log.clear(); DoseAlarms.remindAndSetNext(ctx)
        }
    }

    /** 8 PM moved to 6 PM at 7 PM: no alarm comes for 6 PM any more, so the reminder shows right away. */
    @Test fun movingADoseToATimeAlreadyPastRemindsAtOnce() = runBlocking {
        val log = com.malluwayne.batbloom.meds.ReminderLog.meds(ctx)
        val f = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")
        fun stamps() = ctx.getSystemService(NotificationManager::class.java).activeNotifications.map { it.notification.extras }
            .filter { "Test med" in "${it.getString("android.title")}" }.map { "${it.getCharSequence("android.subText")}" }
        // As the app does it on the real clock: one minute to midnight moved to midnight, already past whatever the time is.
        val before = add(times = "23:59*1")
        clearAll()
        Meds.save(ctx, before.copy(times = "00:00*1"))
        waitUntil { showing("Time for Test med") }
        assertTrue("${stamps()}", stamps().single().startsWith(f.format(today)))
        assertEquals("nothing is logged", 1, Meds.openAt(ctx, today.atStartOfDay()).size); assertEquals(10.0, med().stock, 0.0)
        // Logged already: moving it says nothing.
        Meds.mark(ctx, dose(), DoseStatus.TAKEN)
        waitUntil { !showing("Test med") }
        Meds.save(ctx, med().copy(times = "00:01*1")); Thread.sleep(400)
        assertTrue("asked again for a dose already taken", !showing("Time for Test med"))
        // At a time picked for the test: hours late still counts, a time to come doesn't.
        suspend fun move(from: String, to: String, now: LocalDateTime) {
            val old = med().copy(times = "$from*1"); val new = old.copy(times = "$to*1")
            app.db.meds().update(new); clearAll(); Meds.remindMoved(ctx, old, new, now)
        }
        val day = today.plusDays(4)
        move("20:00", "09:00", day.atTime(19, 0)); waitUntil { stamps().size == 1 }
        assertTrue(stamps().single().startsWith(f.format(day)))
        move("20:00", "19:30", day.atTime(19, 0)); Thread.sleep(400); assertTrue(stamps().isEmpty())
        // Just after midnight: last night's dose, still being reminded about, moved to 11:30 PM. It says "yesterday".
        move("23:50", "23:30", day.plusDays(1).atTime(0, 10)); waitUntil { stamps().size == 1 }
        assertTrue(stamps().single().startsWith(f.format(day)) && showing("Time for Test med · yesterday"))
        // After the clock jumped ten days, and what it skipped was told: today's dose, with today's date, and only that one.
        val later = day.plusDays(10)
        app.db.meds().update(med().copy(times = "20:00*1")); clearAll()
        log.set(day.atTime(20, 0).toString()); MedAlarms.scheduleNext(ctx, later.atTime(19, 0))
        waitUntil { note() != null }
        assertEquals("10 doses passed without a reminder", note()!!.getString("android.title"))
        move("20:00", "18:00", later.atTime(19, 0)); waitUntil { stamps().size == 1 }
        assertTrue(stamps().single().startsWith(f.format(later)))
        assertEquals("only the one taken by hand", 1, app.db.meds().slotLogs(today.toString(), later.plusDays(1).toString()).count { it.medId == id })
    }

    /** Snoozed close to the next dose: both reminders stay, each with its date, also over midnight and after a clock jump. */
    @Test fun snoozingNearTheNextDoseLosesNeitherReminder() = runBlocking {
        val course = app.prefs.schedule.value
        val log = com.malluwayne.batbloom.meds.ReminderLog.course(ctx)
        val zone = java.time.ZoneId.systemDefault()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        fun shown(part: String, day: LocalDate) = nm.activeNotifications.map { it.notification.extras }.firstOrNull {
            "$part dose" in "${it.getString("android.title")}" && it.getCharSequence("android.subText").toString().startsWith(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM").format(day))
        }
        suspend fun check(first: DoseSlot, second: DoseSlot, at: LocalDateTime) {
            val now = at.atZone(zone)
            clearAll(); log.set(first.key)
            DoseAlarms.notifyDose(ctx, first, now)
            val part = first.label.lowercase()
            waitUntil { shown(part, first.date) != null }
            DoseAlarms.snooze(ctx, first.key, now)
            waitUntil { shown(part, first.date) == null }
            val again = log.later()[first.key]
            assertEquals("it's set to come back", now.plusMinutes(app.prefs.snoozeMinutes.value.toLong()).toInstant().toEpochMilli(), again)
            // The next dose comes due meanwhile, then the snoozed one returns.
            log.set(second.key)
            DoseAlarms.remindAndSetNext(ctx, app.prefs.schedule.value.timeOf(second, zone).plusSeconds(1))
            waitUntil { shown(second.label.lowercase(), second.date) != null }
            DoseAlarms.remindLater(ctx, first, app.prefs.schedule.value.timeOf(second, zone).plusMinutes(5))
            waitUntil { shown(part, first.date) != null && shown(second.label.lowercase(), second.date) != null }
            assertTrue("it warns", "Never take both together" in "${shown(part, first.date)!!.getCharSequence("android.bigText")}")
            assertEquals("nothing is logged", null to null, app.repo.doseStatus(first.key) to app.repo.doseStatus(second.key))
        }
        val far = today.plusDays(3)
        try {
            app.prefs.setSchedule(com.malluwayne.batbloom.quit.DoseSchedule(today, mg = List(3) { 1.0 to 1.0 }))
            fun slots(d: LocalDate) = app.prefs.schedule.value.slotsOn(d)
            check(slots(far)[0], slots(far)[1], far.atTime(19, 55)) // the morning dose, five minutes before the evening one
            // Over midnight: 11:50 PM, with the next dose at 0:10.
            app.prefs.setSchedule(app.prefs.schedule.value.copy(amTime = LocalTime.of(0, 10), pmTime = LocalTime.of(22, 0)))
            check(slots(far)[1], slots(far.plusDays(1))[0], far.atTime(23, 50))
            // The clock jumps ten days while one is snoozed, or the phone was off: it isn't forgotten.
            clearAll(); val s = slots(far)[1]
            log.set(null); DoseAlarms.snooze(ctx, s.key, far.atTime(23, 50).atZone(zone))
            DoseAlarms.remindAndSetNext(ctx, far.plusDays(10).atTime(9, 0).atZone(zone))
            waitUntil { shown("evening", far) != null }
            assertTrue(log.later().isEmpty())
            // Logged meanwhile: it stays away. (Skipped by hand here, never by itself.)
            DoseAlarms.snooze(ctx, s.key, far.atTime(23, 50).atZone(zone)); DoseAlarms.mark(ctx, s, DoseStatus.SKIPPED)
            assertTrue(log.later().isEmpty())
            DoseAlarms.remindLater(ctx, s); Thread.sleep(400)
            assertTrue(shown("evening", far) == null)
            DoseAlarms.mark(ctx, s, null)
        } finally {
            log.later().keys.forEach { log.setLater(it, null) }
            app.prefs.setSchedule(course); log.clear(); DoseAlarms.remindAndSetNext(ctx)
        }
    }

    /** Snoozed or swiped: it comes back at its time, whatever the phone or its clock does meanwhile, and is never lost. */
    @Test fun aSnoozedMedicationComesBackAtItsTime() = runBlocking {
        add(times = "08:00*1")
        val log = com.malluwayne.batbloom.meds.ReminderLog.meds(ctx)
        val zone = java.time.ZoneId.systemDefault()
        val day = today.plusDays(3)
        val due = day.atTime(8, 0)
        val snooze = app.prefs.snoozeMinutes.value.toLong()
        fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()
        fun up() = showing("Test med") || showing("8:00 AM medications")
        fun put(at: LocalDateTime) { clearAll(); log.set(null); MedAlarms.snooze(ctx, due, at) }
        try {
            // Restarts and small clock corrections before its time: it stays away, and its time stays.
            put(day.atTime(8, 10))
            MedAlarms.catchUp(ctx, day.atTime(8, 11)); MedAlarms.catchUp(ctx, day.atTime(8, 9)); Thread.sleep(400)
            assertTrue("came back early", !up())
            assertEquals(ms(day.atTime(8, 10).plusMinutes(snooze)), log.later()["$due"])
            // The phone was off at its time: it comes when it's on again, once, with its date.
            MedAlarms.catchUp(ctx, day.atTime(8, 12).plusMinutes(snooze)); waitUntil { up() }
            assertTrue(log.later().isEmpty())
            assertEquals(1, ctx.getSystemService(NotificationManager::class.java).activeNotifications.size)
            // Snoozed more than 3 hours late, and over midnight: not lost either, and it says which day.
            put(day.atTime(23, 58))
            MedAlarms.catchUp(ctx, day.plusDays(1).atTime(0, 1)); Thread.sleep(400); assertTrue(!up())
            MedAlarms.catchUp(ctx, day.plusDays(1).atTime(0, 5).plusMinutes(snooze)); waitUntil { up() }
            assertTrue(showing("8:00 AM medications · yesterday"))
            // The clock jumps days ahead: it isn't dropped.
            put(day.atTime(8, 10)); MedAlarms.scheduleNext(ctx, day.plusDays(5).atTime(7, 0)); waitUntil { up() }
            // Set back two hours, but still after the dose: no longer away than a snooze.
            put(day.atTime(10, 30)); MedAlarms.catchUp(ctx, day.atTime(8, 30)); Thread.sleep(400); assertTrue(!up())
            assertEquals(ms(day.atTime(8, 30).plusMinutes(snooze)), log.later()["$due"])
            // Set back to before the dose: reminded at the dose's own time.
            put(day.atTime(8, 10)); MedAlarms.catchUp(ctx, day.atTime(7, 0)); Thread.sleep(400); assertTrue(!up())
            assertTrue(log.later().isEmpty()); assertEquals("$due", log.awaited())
            // Swiped away: the same, but not more than 3 hours after the dose.
            clearAll(); log.set(null)
            MedAlarms.swiped(ctx, due, day.atTime(8, 10)); assertEquals(ms(day.atTime(8, 10).plusMinutes(snooze)), log.later()["$due"])
            MedAlarms.catchUp(ctx, day.atTime(8, 11)); Thread.sleep(400); assertTrue(!up())
            // Logged meanwhile: it stays away.
            Meds.mark(ctx, MedDose(med(), day, LocalTime.of(8, 0), 1.0), DoseStatus.SKIPPED); assertTrue(log.later().isEmpty())
            MedAlarms.catchUp(ctx, day.atTime(8, 40)); Thread.sleep(400); assertTrue(!up())
            MedAlarms.swiped(ctx, due, day.atTime(11, 5)); assertTrue(log.later().isEmpty())
            assertEquals("only what was logged by hand", 1, app.db.meds().slotLogs(today.toString(), day.plusDays(9).toString()).count { it.medId == id })
        } finally {
            log.later().keys.forEach { log.setLater(it, null) }
            MedAlarms.scheduleNext(ctx)
        }
    }

    /** The shared file holds every dose, also those from before the 90 days the page starts with. */
    @Test fun sharingTheHistoryLeavesNothingOut() = runBlocking {
        add(times = "08:00*1")
        val days = listOf(1L, 89L, 91L, 400L)
        days.forEach { d ->
            val at = today.minusDays(d).atTime(8, 5).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            Meds.mark(ctx, MedDose(med(), today.minusDays(d), LocalTime.of(8, 0), 1.0), DoseStatus.TAKEN, at)
        }
        val mine = com.malluwayne.batbloom.ui.fullHistory(app, "Test med")
        assertEquals(days.map { today.minusDays(it) }, mine.map { it.day })
        assertTrue(com.malluwayne.batbloom.ui.fullHistory(app, null).containsAll(mine))
        assertEquals(emptyList<Any>(), com.malluwayne.batbloom.ui.fullHistory(app, "Other"))
        val csv = com.malluwayne.batbloom.meds.MedHistory.csv(mine)
        days.forEach { assertTrue("${today.minusDays(it)}" in csv) }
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
