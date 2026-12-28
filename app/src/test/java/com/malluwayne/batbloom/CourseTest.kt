package com.malluwayne.batbloom

import com.malluwayne.batbloom.quit.Badges
import com.malluwayne.batbloom.quit.DoseSchedule
import com.malluwayne.batbloom.quit.Doses
import com.malluwayne.batbloom.quit.Milestones
import com.malluwayne.batbloom.quit.QuitMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class CourseTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val s = DoseSchedule(LocalDate.of(2026, 3, 7)) // the usual plan
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)

    @Test fun defaultPlan() {
        assertEquals(1, s.dayNumber(d(3, 7)))
        assertEquals(8, s.dayNumber(d(3, 14)))
        assertEquals(d(5, 29), s.endDate)
        assertEquals(84, s.dayNumber(d(5, 29)))
        assertEquals(0.5 to 0.0, s.dosesOnDay(1))
        assertEquals(0.5 to 0.0, s.dosesOnDay(3))
        assertEquals(0.5 to 0.5, s.dosesOnDay(4))
        assertEquals(0.5 to 0.5, s.dosesOnDay(7))
        assertEquals(1.0 to 1.0, s.dosesOnDay(8))
        assertEquals(1.0 to 1.0, s.dosesOnDay(84))
        assertEquals(0.0 to 0.0, s.dosesOnDay(85))
        assertEquals(0.0 to 0.0, s.dosesOnDay(0))
    }

    @Test fun aCourseThatIsOffHasNoDosesOrBadges() {
        val off = s.copy(on = false)
        assertEquals(0.0 to 0.0, off.dosesOnDay(5))
        assertTrue(off.slotsOn(d(3, 10)).isEmpty() && off.slotsFrom(d(2, 15)).isEmpty())
        assertNull(off.nextSlot(d(3, 10).atTime(12, 0).atZone(zone)))
        assertNull(off.missedSlot(d(3, 10).atTime(8, 30).atZone(zone), 4))
        assertEquals(emptySet<String>(), Badges.earned(d(5, 29), off, null))
        assertNull(Badges.dueDate("course", off, null))
        assertNull(Badges.progress("halfway", d(3, 17), off, null, com.malluwayne.batbloom.quit.FocusFacts()))
        // A long dose streak from before still counts toward its badges.
        assertEquals(84, Badges.target("dose_all"))
    }

    @Test fun slotsAndNextDose() {
        assertEquals(1, s.slotsOn(d(3, 7)).size)
        assertEquals(2, s.slotsOn(d(3, 10)).size)
        assertEquals("2026-03-07-AM", s.slotsOn(d(3, 7)).first().key)
        // Day 1 after the morning dose: next is Day 2 morning (no evening dose on days 1-3)
        val afterAm = d(3, 7).atTime(9, 0).atZone(zone)
        val next = s.nextSlot(afterAm)!!
        assertEquals(d(3, 8), next.date)
        assertTrue(next.morning)
        // Day 4 midday: next is the evening dose
        val n2 = s.nextSlot(d(3, 10).atTime(12, 0).atZone(zone))!!
        assertFalse(n2.morning)
        assertEquals(0.5, n2.mg, 0.0)
        assertNull(s.nextSlot(d(5, 29).atTime(21, 0).atZone(zone)))
        // 3 + 4*2 + 77*2 doses
        assertEquals(3 + 8 + 154, s.slotsFrom(d(2, 15)).size)
    }

    @Test fun tabletsAndStock() {
        assertEquals(2.0, Doses.tablets(1.0, 0.5), 0.0)
        assertEquals(1.0, Doses.tablets(1.0, 1.0), 0.0)
        assertEquals("2 tablets", Doses.formatTablets(2.0))
        assertEquals("0.5 mg", Doses.formatMg(0.5))
        // Day 8 onwards with 1 mg tablets: 2 a day. 9 tablets cover 4 days and half of day 5.
        val today = d(3, 14)
        val st = Doses.stock(s, 9.0, 1.0, today)
        assertEquals(d(3, 18), st.runsOutOn)
        assertEquals(d(3, 18), st.coveredUntil) // the morning of day 5 is covered
        assertEquals(4L, st.daysLeft)
        assertTrue(Doses.lowStock(st))
        val plenty = Doses.stock(s, 56.0, 1.0, today)
        assertFalse(Doses.lowStock(plenty))
        // Enough for the whole course from Day 8: 77 days × 2
        assertNull(Doses.stock(s, 154.0, 1.0, today).runsOutOn)
        // Doses already logged today are not counted again
        val skipToday = Doses.stock(s, 2.0, 1.0, today, setOf("2026-03-14-AM", "2026-03-14-PM"))
        assertEquals(d(3, 15), skipToday.coveredUntil)
    }

    @Test fun coveredTextSaysWhenOnlyTheMorningIsCovered() {
        val today = d(3, 14)
        // 9 tablets of 1 mg from Day 8: 18 Mar's morning is covered, its evening isn't.
        assertTrue(Doses.coveredText(Doses.stock(s, 9.0, 1.0, today))!!.startsWith("the morning of "))
        // 10 tablets cover all of 18 Mar: no "morning of".
        val ten = Doses.stock(s, 10.0, 1.0, today)
        assertEquals(d(3, 18), ten.coveredUntil)
        assertFalse(Doses.coveredText(ten)!!.startsWith("the morning of "))
        // Not even the next dose.
        assertNull(Doses.coveredText(Doses.stock(s, 0.0, 1.0, today)))
    }

    @Test fun missedSlotAfterReboot() {
        // Day 25 (31 Mar): doses at 8:00 and 20:00. The phone was off at 20:00 and comes back at 20:40.
        val day = d(3, 31)
        val back = day.atTime(20, 40).atZone(zone)
        val missed = s.missedSlot(back, 4)!!
        assertEquals(day, missed.date)
        assertFalse(missed.morning)
        // More than 3 hours later it's too late for a reminder.
        assertNull(s.missedSlot(day.atTime(23, 1).atZone(zone), 4))
        // Back at 9:00 the 8:00 dose is offered once, not yesterday's evening one as well.
        val morning = s.missedSlot(day.atTime(9, 0).atZone(zone), 4)!!
        assertTrue(morning.morning)
        assertEquals(day, morning.date)
        // With a 12-hour "next dose is close" rule, 21:00 is already too close to 8:00 tomorrow: skip, no reminder.
        assertNull(s.missedSlot(day.atTime(21, 0).atZone(zone), 12))
        // Before the course starts there's nothing to catch up.
        assertNull(s.missedSlot(d(3, 6).atTime(9, 0).atZone(zone), 4))
    }

    @Test fun tooLateNeverOffersADoubleDose() {
        val day = d(3, 31)
        val (am, pm) = s.slotsOn(day)
        val nine = day.atTime(21, 0).atZone(zone)
        // At 21:00 the missed morning dose is too late (the 20:00 dose has come), the evening one isn't.
        assertTrue(s.tooLate(am, nine, 4))
        assertFalse(s.tooLate(pm, nine, 4))
        // At 10:00 the morning dose can still be taken; a dose still to come is never "too late".
        assertFalse(s.tooLate(am, day.atTime(10, 0).atZone(zone), 4))
        assertFalse(s.tooLate(pm, day.atTime(10, 0).atZone(zone), 4))
        // At 17:00, 3 hours before the evening dose with a 4-hour rule: skip the morning one.
        assertTrue(s.tooLate(am, day.atTime(17, 0).atZone(zone), 4))
    }

    @Test fun missedDoseRule() {
        val now = d(3, 17).atTime(15, 0).atZone(zone)
        val nextPm = d(3, 17).atTime(20, 0).atZone(zone)
        assertEquals(Doses.Missed.TakeNow, Doses.missedAdvice(now, nextPm, 4))
        assertEquals(Doses.Missed.Skip, Doses.missedAdvice(now.plusHours(2), nextPm, 4))
        assertEquals(Doses.Missed.TakeNow, Doses.missedAdvice(now, null, 4))
    }

    /** Dose times set no further apart than the "skip a late dose" hours: a dose on its own time is never "too late". */
    @Test fun aDoseOnItsOwnTimeIsRemindedHoweverCloseTheNext() {
        val day = d(3, 31)
        fun at(h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone)
        val close = s.copy(amTime = LocalTime.of(8, 0), pmTime = LocalTime.of(11, 0))
        val (am, pm) = close.slotsOn(day)
        assertEquals(am, close.missedSlot(at(8), 4))
        assertEquals(am, close.missedSlot(at(8, 40), 4))
        assertFalse(close.tooLate(am, at(8, 40), 4))
        // Late, with the next one close: skip it, as before. And only the evening one once that has come.
        assertNull(close.missedSlot(at(9), 4))
        assertTrue(close.tooLate(am, at(9), 4))
        assertEquals(pm, close.missedSlot(at(11), 4))
        assertTrue(close.tooLate(am, at(11), 4))
        // It reminds again while the dose counts as on time, then stops.
        assertEquals(at(8, 30), Doses.remindAgainAt(at(8), at(8), 30, at(11), 4))
        assertNull(Doses.remindAgainAt(at(8), at(8, 30), 30, at(11), 4))
        // Over midnight: 10 PM, then 1 AM.
        val night = s.copy(amTime = LocalTime.of(1, 0), pmTime = LocalTime.of(22, 0))
        val late = night.slotsOn(day).last()
        assertEquals(late, night.missedSlot(at(22), 4))
        assertNull(night.missedSlot(at(23), 4))
        // An hour apart: on time ends half-way, so the two are never both offered.
        val hour = s.copy(amTime = LocalTime.of(8, 0), pmTime = LocalTime.of(9, 0))
        assertEquals(hour.slotsOn(day).first(), hour.missedSlot(at(8, 29), 4))
        assertNull(hour.missedSlot(at(8, 30), 4))
    }

    @Test fun remindAgainRule() {
        val due = d(3, 17).atTime(8, 0).atZone(zone)
        // A follow-up 30 minutes on, well inside the 3-hour window
        assertEquals(due.plusMinutes(40), Doses.remindAgainAt(due, due.plusMinutes(10), 30))
        // Exactly at the window's end still reminds; past it, stop
        assertEquals(due.plusHours(3), Doses.remindAgainAt(due, due.plusMinutes(150), 30))
        assertNull(Doses.remindAgainAt(due, due.plusMinutes(151), 30))
        // Swiped long after: nothing more
        assertNull(Doses.remindAgainAt(due, due.plusHours(5), 10))
        // Varenicline: next dose at 10:00, skip window 4 hours -> no reminder once inside it
        val next = due.plusHours(10)
        assertEquals(due.plusMinutes(30), Doses.remindAgainAt(due, due, 30, next, 4))
        val lateDue = d(3, 17).atTime(20, 0).atZone(zone)
        val nextAm = d(3, 18).atTime(8, 0).atZone(zone)
        assertNull(Doses.remindAgainAt(lateDue, lateDue.plusHours(9), 10, nextAm, 4, windowHours = 12))
    }

    @Test fun quitProgress() {
        val quit = d(3, 14).atStartOfDay(zone)
        val p = QuitMath.progress(quit, quit.plusDays(3), perDay = 10, packSize = 20, packPrice = 340.0)
        assertEquals(Duration.ofDays(3), p.sinceQuit)
        assertEquals(30, p.notSmoked)
        assertEquals(30 / 20.0 * 340.0, p.moneySaved, 0.001)
        assertEquals(Duration.ofMinutes(30 * QuitMath.MINUTES_PER_CIGARETTE), p.lifeRegained)
        val before = QuitMath.progress(quit, quit.minusDays(1), 10, 20, 340.0)
        assertEquals(0, before.notSmoked)
        assertEquals("3d 0h", QuitMath.formatDuration(p.sinceQuit))
    }

    @Test fun milestones() {
        val first = Milestones.all.first()
        assertEquals(0.5f, Milestones.progress(first, Duration.ofMinutes(10)), 0.001f)
        assertEquals(1f, Milestones.progress(first, Duration.ofDays(2)), 0f)
        assertEquals(0f, Milestones.progress(first, Duration.ofMinutes(-5)), 0f)
        assertTrue(Milestones.all.zipWithNext().all { (a, b) -> a.after < b.after })
    }

    @Test fun badges() {
        val quit = d(3, 14)
        assertEquals(setOf("course_start"), Badges.earned(d(3, 13), s, quit))
        assertEquals(emptySet<String>(), Badges.earned(d(3, 6), s, quit))
        assertEquals(setOf("course_start", "quit_day"), Badges.earned(quit, s, quit))
        assertEquals(setOf("course_start", "quit_day", "day3", "week1"),Badges.earned(d(3, 21), s, quit))
        assertTrue("month1" in Badges.earned(d(4, 13), s, quit))
        assertEquals(setOf("bloom1", "bloom10", "streak3", "streak7"), Badges.earned(d(3, 6), s, quit, blooms = 12, streak = 8))
        assertTrue("day3" in Badges.earned(quit.plusDays(3), s, quit))
        assertTrue("year1" !in Badges.earned(quit.plusDays(364), s, quit))
        assertTrue("year1" in Badges.earned(quit.plusDays(365), s, quit))
        val f = com.malluwayne.batbloom.quit.FocusFacts(focusMinutes = 600, longestMinutes = 125, nightOwl = 5, fmgeMinutes = 59)
        val e = Badges.earned(d(3, 6), s, quit, facts = f)
        assertTrue("hours10" in e && "marathon" in e && "night_owl" in e)
        assertTrue("fmge10" !in e && "early_bird" !in e)
        assertEquals(10 to 10, Badges.progress("hours10", d(3, 6), s, quit, f))
        assertEquals(7 to 14, Badges.progress("week2", quit.plusDays(7), s, quit, f))
        assertEquals(Badges.all.size, Badges.all.map { it.id }.toSet().size)

        // Dose streaks: every slot of the day must be taken. Days 1-3 have one dose, day 4 on have two.
        val day = { n: Int -> s.start.plusDays(n - 1L) }
        val takenAll = (1..5).flatMap { s.slotsOn(day(it)) }.map { it.key }.toSet()
        assertEquals(5, Badges.bestDoseStreak(s, takenAll, day(5)))
        val missedPm4 = takenAll - "${day(4)}-PM"
        assertEquals(3, Badges.bestDoseStreak(s, missedPm4, day(5)))
        // Today not finished yet doesn't break the run.
        assertEquals(4, Badges.bestDoseStreak(s, takenAll - "${day(5)}-PM", day(5)))
        val g = Badges.earned(d(3, 6), s, quit, facts = com.malluwayne.batbloom.quit.FocusFacts(doseStreak = 7, maxBloomsInDay = 3))
        assertTrue("dose3" in g && "dose7" in g && "hat_trick" in g && "dose21" !in g && "dose_all" !in g)
        assertTrue("dose_all" in Badges.earned(d(3, 6), s, quit, facts = com.malluwayne.batbloom.quit.FocusFacts(doseStreak = 84)))
        assertTrue(Badges.byId("night_owl").secret && !Badges.byId("week1").secret)
        assertEquals(d(3, 21), Badges.dueDate("week1", s, quit))
        assertEquals(d(5, 29), Badges.dueDate("course", s, quit))
        assertEquals(10, Badges.target("bloom10"))
        assertTrue("halfway" in Badges.earned(s.start.plusDays(41), s, quit))
        assertTrue("course" in Badges.earned(d(5, 29), s, quit))
    }

    @Test fun takenAtPickedTime() {
        val z = ZoneId.of("Asia/Kolkata")
        val pm = d(3, 10).atTime(20, 0).atZone(z)
        val now = d(3, 11).atTime(9, 0).atZone(z)
        // Evening dose, picked 9:30 PM -> same day
        assertEquals(d(3, 10).atTime(21, 30).atZone(z), Doses.takenAt(pm, java.time.LocalTime.of(21, 30), now))
        // Picked 12:30 AM -> it was after midnight, so the next day
        assertEquals(d(3, 11).atTime(0, 30).atZone(z), Doses.takenAt(pm, java.time.LocalTime.of(0, 30), now))
        // Taken early: 5 PM the same day
        assertEquals(d(3, 10).atTime(17, 0).atZone(z), Doses.takenAt(pm, java.time.LocalTime.of(17, 0), now))
    }

    /** A time still to come today isn't saved as yesterday's, nor as taken in the future: it isn't accepted. */
    @Test fun aTimeStillToComeIsNotTaken() {
        val z = ZoneId.of("Asia/Kolkata")
        fun taken(due: Int, picked: Int, now: java.time.LocalDateTime) = Doses.takenAt(d(3, 10).atTime(due, 0).atZone(z), java.time.LocalTime.of(picked, 0), now.atZone(z))
        assertEquals("8 PM dose, 10 PM picked at 8:15 PM", null, taken(20, 22, d(3, 10).atTime(20, 15)))
        assertEquals("8 PM dose, 9 AM picked at 8 AM", null, taken(20, 9, d(3, 10).atTime(8, 0)))
        assertEquals("yesterday's, 1 AM picked at 12:30 AM", null, taken(20, 1, d(3, 11).atTime(0, 30)))
        // Times that have come still count, on their own day.
        assertEquals("8 PM dose taken at 7 AM", d(3, 10).atTime(7, 0).atZone(z), taken(20, 7, d(3, 10).atTime(8, 0)))
        assertEquals("yesterday's, 10 PM picked at 12:30 AM", d(3, 10).atTime(22, 0).atZone(z), taken(20, 22, d(3, 11).atTime(0, 30)))
        assertEquals("1 AM dose taken the evening before", d(3, 9).atTime(23, 0).atZone(z), taken(1, 23, d(3, 10).atTime(0, 30)))
    }

    @Test fun bestStreak() {
        val days = setOf(d(2, 15), d(2, 16), d(2, 17), d(2, 24), d(2, 25))
        assertEquals(3, com.malluwayne.batbloom.stats.Stats.bestRun(days))
        assertEquals(0, com.malluwayne.batbloom.stats.Stats.bestRun(emptySet()))
    }
}
