package com.malluwayne.batbloom

import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.data.MedLogEntity
import com.malluwayne.batbloom.meds.DoseLogs
import com.malluwayne.batbloom.meds.LoggedSlots
import com.malluwayne.batbloom.meds.MedHistory
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.quit.DoseSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Bugs found and fixed in the December 2026 review. */
class ReviewFixesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val start = LocalDate.of(2026, 11, 23) // a Monday
    private val noCourse = DoseSchedule(start = LocalDate.of(2020, 1, 1), courseDays = 1)

    private fun med(freq: String, times: String = "08:00*1", interval: Int = 2, stock: Double = -1.0, from: LocalDate = start) =
        MedEntity(id = 1, name = "Test", form = "Tablet", frequency = freq, times = times, intervalDays = interval, startDate = from.toString(), stock = stock)

    private fun taken(day: LocalDate, hour: Int, slotHour: Int) = MedLogEntity(
        0, 1, "${day}T%02d:00".format(slotHour), DoseStatus.TAKEN, 1.0, day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(),
    )

    @Test fun stockOfAFortnightlyDoseIsCounted() {
        // One tablet every 14 days, 2 left, asked the day after a dose: two more doses are covered, so it's known.
        val s = MedSchedule.supply(med("Interval", interval = 14, stock = 2.0), start.plusDays(1))!!
        assertEquals(start.plusDays(41) to 2, s.until to s.doses) // doses on days 14 and 28; the one on day 42 isn't
        assertFalse(s.low)
    }

    @Test fun stockOfATaperLastsUntilTheDoseItCannotCover() {
        // 4 a day for 7 days, then 1 a day for 21: 28 + 21 = 49 tablets cover the whole course.
        val m = med("Taper", times = "1-7=08:00*4|8-28=08:00*1", stock = 49.0)
        val s = MedSchedule.supply(m, start)!!
        assertEquals(start.plusDays(27), s.until)
        assertTrue(s.enough && !s.low)
        assertEquals("49 left · enough for the whole course", MedSchedule.supplyText(m, s))
        assertEquals(start.plusDays(26), MedSchedule.supply(m.copy(stock = 48.0), start)!!.until)
    }

    @Test fun stockOfAnEveryThirdDayDose() {
        // One tablet every 3 days, 2 left: doses on day 1 and day 4, the next one (day 7) isn't covered.
        val m = med("Interval", interval = 3, stock = 2.0)
        assertEquals(start.plusDays(5), MedSchedule.supply(m, start)!!.until)
    }

    @Test fun todaysLoggedDoseIsNotCountedAgain() {
        val m = med("Daily", stock = 3.0)
        val logs = DoseLogs(listOf(taken(start, 8, 8)))
        assertEquals(start.plusDays(2), MedSchedule.supply(m, start)!!.until) // today's still to come: today and two more
        val after = MedSchedule.supply(m, start, logs)!!
        assertEquals(start.plusDays(3) to 3, after.until to after.days) // today's already came off
        assertTrue(after.low)
        assertFalse(MedSchedule.supply(m.copy(stock = 4.0), start, logs)!!.low)
    }

    @Test fun warnsInTimeForAWeeklyDose() {
        val weekly = med("Interval", interval = 7)
        val logs = DoseLogs(listOf(taken(start, 8, 8)))
        assertFalse(MedSchedule.supply(weekly.copy(stock = 2.0), start, logs)!!.low)
        assertTrue(MedSchedule.supply(weekly.copy(stock = 1.0), start, logs)!!.low)
        val none = weekly.copy(stock = 0.0)
        assertTrue(MedSchedule.supply(none, start, logs)!!.low)
        assertEquals("0 left · not enough for the next dose", MedSchedule.supplyText(none, MedSchedule.supply(none, start, logs)))
        // As needed, archived, or enough for years: nothing to say.
        assertNull(MedSchedule.supply(med("AsNeeded", stock = 5.0), start))
        assertNull(MedSchedule.supply(med("Daily", stock = 5.0).copy(archived = true), start))
        assertNull(MedSchedule.supply(med("Daily", stock = 99999.0), start))
    }

    @Test fun anEarlyDoseDoesNotHideAMissedOne() {
        // Yesterday's dose was missed; today's 8 PM dose was taken early, at noon. At 1 PM: one due, none of it taken.
        val today = start.plusDays(1)
        val m = med("Daily", times = "20:00*1")
        val entries = MedHistory.entries(listOf(m), listOf(taken(today, 12, 20)), emptyList(), noCourse, zone)
        assertEquals(0 to 1, MedHistory.adherence(listOf(m), noCourse, entries, start, today.atTime(13, 0), zone))
    }

    @Test fun widgetOnlySaysAllTakenWhenTheyWere() {
        fun t(taken: Int, due: Int, vararg missed: String) = com.malluwayne.batbloom.widget.MedsWidget.restText(taken, due, missed.toList())
        assertEquals("All taken", t(2, 2))
        assertEquals("All logged", t(1, 2)) // one skipped
        assertEquals("Not logged: Varenicline", t(1, 2, "Varenicline")) // too late to take, never logged
        assertEquals("Nothing due today", t(0, 0))
    }

    @Test fun aSlipShowsOnTheSmokeFreeCalendar() {
        val quit = LocalDate.of(2026, 11, 3)
        val today = LocalDate.of(2026, 11, 10)
        fun ms(day: Int, h: Int, s: Int = 0) = LocalDate.of(2026, 11, day).atTime(h, 0, s).atZone(zone).toInstant().toEpochMilli()
        fun cal(vararg slips: Long) = com.malluwayne.batbloom.widget.Calendars
            .smokeFree(quit, today, zone, 10, 20, 340.0, quit.atTime(9, 0).atZone(zone), slips.toList())
        assertEquals((3..10).toSet(), cal().level.keys)
        assertEquals(listOf("8", "8"), cal().figures.take(2).map { it.first })
        // Two slips on the 7th: one day ringed, and three clean days since.
        val c = cal(ms(7, 15), ms(7, 20))
        assertEquals(setOf(7), c.slips)
        assertEquals((3..10).toSet() - 7, c.level.keys)
        assertEquals(listOf("7", "3"), c.figures.take(2).map { it.first })
        assertEquals("0", cal(ms(10, 8)).figures[1].first) // slipped today
        // Before quitting, or the one "Restart from now" logs in the minute the new quit time starts: not counted.
        assertEquals(cal(), cal(ms(1, 12), ms(3, 9, 30)))
    }

    @Test fun failedBackupsAreToldAboutWeekly() {
        val b = com.malluwayne.batbloom.data.AutoBackup
        val day = 24 * 3600_000L
        assertTrue(b.shouldTell(0, 5 * day))
        assertFalse(b.shouldTell(5 * day, 6 * day)) // tried again every day, said once
        assertTrue(b.shouldTell(5 * day, 12 * day))
        // Unfinished files never count as backups, and are the only ones swept up.
        val ok = b.fileName(start)
        assertEquals(listOf("$ok.tmp", "$ok.tmp.json"), b.leftovers(listOf(ok, "$ok.tmp", "$ok.tmp.json", "notes.json.tmp")))
        assertEquals(emptyList<String>(), b.toDelete(listOf(ok, "$ok.tmp.json"), keep = 1))
    }

    /** Moving the morning dose from 8:00 to 11:00 must not turn doses already taken at 8:00 into early ones. */
    @Test fun changingTheCourseTimesKeepsTheHistory() {
        fun t(h: Int) = java.time.LocalTime.of(h, 0)
        val s = DoseSchedule(start, mg = List(3) { 1.0 to 1.0 })
        val changed = s.copy(amTime = t(11)).after(s, start.plusDays(3))
        val doses = (0L..4L).map { d ->
            val at = start.plusDays(d).atTime(if (d < 3) 8 else 11, 5).atZone(zone).toInstant().toEpochMilli()
            com.malluwayne.batbloom.data.DoseLogEntity("${start.plusDays(d)}-AM", (d + 1).toInt(), 1.0, 1.0, DoseStatus.TAKEN, at)
        }
        val h = com.malluwayne.batbloom.meds.MedHistory
        val entries = h.entries(emptyList(), emptyList(), doses, changed, zone)
        assertEquals(List(5) { 5L }, entries.map { it.minutesLate })
        assertEquals(listOf(11, 11, 8, 8, 8), entries.map { it.scheduled!!.hour })
        assertEquals(5 to 9, h.adherence(emptyList(), changed, entries, start, start.plusDays(4).atTime(12, 0), zone))
        // Again the same day: yesterday still keeps the time it had. Later: every period keeps its own.
        val twice = changed.copy(amTime = t(10)).after(changed, start.plusDays(3))
        assertEquals(listOf(8, 10), listOf(2L, 3L).map { twice.timeFor(start.plusDays(it), true).hour })
        val later = twice.copy(pmTime = t(22)).after(twice, start.plusDays(6))
        assertEquals(listOf(8, 10, 10), listOf(2L, 5L, 6L).map { later.timeFor(start.plusDays(it), true).hour })
        assertEquals(listOf(20, 20, 22), listOf(2L, 5L, 6L).map { later.timeFor(start.plusDays(it), false).hour })
        // Other changes leave the times alone.
        assertEquals(later.pastTimes, DoseSchedule(start, courseDays = 70, amTime = t(10), pmTime = t(22)).after(later, start.plusDays(8)).pastTimes)
    }

    @Test fun onlyDosesWhoseTimeChangedCountAsMoved() {
        val old = med("Daily", times = "08:00*1;20:00*1")
        fun moved(times: String) = MedSchedule.movedDoses(old, old.copy(times = times), start).map { (a, b) -> a.hour to b.hour }
        assertEquals(listOf(20 to 18), moved("08:00*1;18:00*1"))
        assertEquals(listOf(8 to 9, 20 to 21), moved("09:00*1;21:00*1"))
        assertEquals("another amount, one more, one less", List(3) { emptyList<Any>() }, listOf(moved("08:00*2;20:00*1"), moved("06:00*1;08:00*1;20:00*1"), moved("08:00*1")))
        assertEquals("not a dose of that day", emptyList<Any>(), MedSchedule.movedDoses(old, old.copy(times = "08:00*1;18:00*1"), start.minusDays(1)))
    }

    @Test fun missedDosesAreListedWithTheirDates() {
        val d = LocalDate.of(2026, 12, 23)
        fun dose(day: Long, h: Int, name: String) = com.malluwayne.batbloom.meds.MissedDoses.Dose(d.plusDays(day).atTime(h, 0), name)
        val m = com.malluwayne.batbloom.meds.MissedDoses
        val one = listOf(dose(0, 20, "Metformin"))
        assertEquals("A dose passed without a reminder", m.title(one))
        assertTrue(m.lines(one).single().startsWith("Metformin: Wed 23 Dec, 8:00"))
        val many = (0L..9L).flatMap { listOf(dose(it, 8, "Metformin"), dose(it, 20, "Metformin")) } + dose(3, 9, "Aspirin")
        assertEquals("21 doses passed without a reminder", m.title(many))
        assertEquals("Metformin: 20 doses, Wed 23 Dec to Fri 1 Jan", m.lines(many)[0])
        assertTrue(m.lines(many)[1].startsWith("Aspirin: Sat 26 Dec"))
        assertEquals(listOf("", " · yesterday", " · Mon 21 Dec"), listOf(0L, 1L, 2L).map { m.dayNote(d.minusDays(it), d) })
        // Every time from the first missed one up to now, in order, and none after.
        val med = med("Daily", times = "08:00*1;20:00*1")
        val times = MedSchedule.timesBetween(listOf(med), start.atTime(20, 0), start.plusDays(2).atTime(8, 0))
        assertEquals(listOf(start.atTime(20, 0), start.plusDays(1).atTime(8, 0), start.plusDays(1).atTime(20, 0), start.plusDays(2).atTime(8, 0)), times)
    }

    @Test fun theSharedListLeavesOutFinishedCourses() {
        val antibiotic = med("Daily").copy(name = "Amoxicillin", endDate = start.plusDays(6).toString())
        fun names(day: Long) = com.malluwayne.batbloom.ui.MedListPdf.rows(listOf(med("Daily"), antibiotic), noCourse, start.plusDays(day)).map { it.name }
        assertEquals(listOf("Amoxicillin", "Test"), names(6)) // its last day
        assertEquals(listOf("Test"), names(7))
    }

    @Test fun courseProgressCountsOnlyThisCourse() {
        val s = DoseSchedule(start, mg = List(3) { 1.0 to 1.0 })
        fun key(d: Long, part: String) = "${start.plusDays(d)}-$part"
        val old = (1L..20L).map { key(-it, "AM") }.toSet() // logged before Day 1 was moved
        val now = start.plusDays(1).atTime(12, 0).atZone(zone) // day 2, noon: three doses have come
        assertEquals(0 to 3, s.progress(old, old, now))
        val mine = setOf(key(0, "AM"), key(0, "PM"))
        assertEquals(2 to 3, s.progress(old + mine, old + mine, now))
        // This evening's taken early counts on both sides; a skipped one is due but not taken.
        assertEquals(3 to 4, s.progress(mine + key(1, "PM"), mine + key(1, "PM") + key(1, "AM"), now))
    }

    /** Someone who sleeps by day may take the "morning" dose at 9 PM and the "evening" one at 8 AM. */
    @Test fun courseDosesComeInTheOrderOfTheirTimes() {
        val s = DoseSchedule(start, mg = List(3) { 1.0 to 0.5 }, amTime = java.time.LocalTime.of(21, 0), pmTime = java.time.LocalTime.of(8, 0))
        fun at(h: Int, m: Int = 0) = start.plusDays(10).atTime(h, m).atZone(zone)
        val pm = "${start.plusDays(10)}-PM"; val am = "${start.plusDays(10)}-AM"
        assertEquals(listOf(pm, am), s.slotsOn(start.plusDays(10)).map { it.key })
        assertEquals("the 8 AM one is reminded about", pm, s.nextSlot(at(7))!!.key)
        assertEquals(am, s.nextSlot(at(8))!!.key)
        assertEquals("not offered at 11 PM", listOf(true, false), s.slotsOn(start.plusDays(10)).map { s.tooLate(it, at(23), 4) })
        assertEquals(pm, s.missedSlot(at(9), 4)!!.key); assertEquals(am, s.missedSlot(at(22), 4)!!.key)
        // Every dose of the course gets its turn, each after the one before.
        var now = start.atStartOfDay(zone).minusMinutes(1)
        var n = 0
        while (true) { val next = s.nextSlot(now) ?: break; assertTrue(s.timeOf(next, zone).isAfter(now)); now = s.timeOf(next, zone); n++ }
        assertEquals(84 * 2, n)
        // One 0.5 mg tablet: today's first dose (called evening) is covered, the second isn't.
        val stock = com.malluwayne.batbloom.quit.Doses.stock(s, 1.0, 0.5, start.plusDays(10))
        assertTrue(com.malluwayne.batbloom.quit.Doses.coveredText(stock)!!.startsWith("the evening of"))
    }

    @Test fun aMockTestOnlyPassesWhenTheScoreReachesTheMark() {
        fun test(score: Int, total: Int = 300) = com.malluwayne.batbloom.stats.MockTest(start, "GT", score, total)
        fun awards(score: Int) = com.malluwayne.batbloom.quit.Badges.earned(
            start, noCourse, null, facts = com.malluwayne.batbloom.quit.FocusFacts(bestMock = test(score).percent),
        ).filter { it.startsWith("mock") }
        val pass = com.malluwayne.batbloom.stats.ExamPlan.PASS_PERCENT
        assertEquals(49, test(149).percent); assertTrue(test(149).percent < pass)
        assertEquals(50, test(150).percent); assertTrue(test(150).percent >= pass)
        assertEquals(emptyList<String>(), awards(149)); assertEquals(listOf("mock_pass"), awards(150))
        assertEquals(listOf("mock_pass"), awards(179)); assertEquals(setOf("mock_pass", "mock60"), awards(180).toSet())
        // Never at or over a mark unless the score really is, for any total.
        for (t in 1..200) for (s in 0..t) assertEquals(s * 2 >= t, test(s, t).percent >= 50)
        assertEquals(100, test(300).percent); assertEquals(0, test(0, 0).percent)
    }

    @Test fun oneTodayFollowsTheDateTheClockAndTheTimeZone() {
        val t = com.malluwayne.batbloom.Today
        fun at(s: String, zone: String) = java.time.Clock.fixed(java.time.Instant.parse(s), ZoneId.of(zone))
        try {
            t.refresh(at("2026-12-24T18:29:59Z", "Asia/Kolkata")); assertEquals(LocalDate.of(2026, 12, 24), t.day.value.date)
            t.refresh(at("2026-12-24T18:30:00Z", "Asia/Kolkata")); assertEquals(LocalDate.of(2026, 12, 25), t.day.value.date) // midnight
            t.refresh(at("2026-12-24T18:30:00Z", "Europe/London")); assertEquals(LocalDate.of(2026, 12, 24), t.day.value.date) // flown west
            assertEquals(ZoneId.of("Europe/London"), t.day.value.zone)
            t.refresh(at("2026-12-20T18:30:00Z", "Europe/London")); assertEquals(LocalDate.of(2026, 12, 20), t.day.value.date) // set back by hand
        } finally {
            t.refresh()
        }
    }

    @Test fun theFilePageIsFineFromBatbloomAndNotAsAnAppOfItsOwn() {
        val files = "com.google.android.documentsui"
        val share = "com.android.intentresolver"
        val helpers = com.malluwayne.batbloom.focus.Device.HELPERS
        val policy = com.malluwayne.batbloom.focus.AllowPolicy("bat", setOf("home"), emptySet(), helpers)
        fun after(vararg apps: String) = com.malluwayne.batbloom.focus.Trail("bat", helpers).run { apps.forEach(::moved); policy.isAllowed(current, from) }
        assertTrue(after(files)); assertTrue(after(files, files)); assertTrue(after(share, files)); assertTrue(after(files, "bat", share))
        assertFalse(after("home", files)) // the Files app opened by itself
        assertFalse(after("home", share, files)); assertFalse(after("video", "home", files))
        assertFalse(after(share, "drive")) // on to another app: that's leaving
        assertFalse(after("drive", files))
    }

    @Test fun anAlarmOverTheLockScreenIsNotLeavingButAnAppAfterUnlockingIs() {
        val g = com.malluwayne.batbloom.focus.LeaveGuard(10_000)
        val ok = com.malluwayne.batbloom.focus.Verdict.Ok
        // The clock app rings over the lock screen for a minute, screen on.
        for (s in 0..60) assertEquals(ok, g.update("clock", false, true, s * 1000L, locked = true))
        // Unlocked with another app open: the full grace period starts now, and then it counts.
        assertEquals(com.malluwayne.batbloom.focus.Verdict.Warning(10, "clock"), g.update("clock", false, true, 61_000, locked = false))
        assertEquals(com.malluwayne.batbloom.focus.Verdict.Fail("video"), g.update("video", false, true, 71_000, locked = false))
        // Locking in the middle of a warning ends it.
        val h = com.malluwayne.batbloom.focus.LeaveGuard(10_000)
        h.update("video", false, true, 0); assertEquals(ok, h.update("video", false, true, 9_000, locked = true))
        assertEquals(com.malluwayne.batbloom.focus.Verdict.Warning(10, "video"), h.update("video", false, true, 12_000))
    }

    @Test fun theMainWidgetCanBeMadeAsNarrowAsALauncherAllows() {
        fun side(space: Float, wDp: Int, share: Float) = com.malluwayne.batbloom.widget.BloomWidget.plantSide(space, wDp * share)
        for (w in 1..400) for (space in listOf(-80f, 0f, 60f, 300f)) for (share in listOf(0.46f, 0.62f)) assertTrue(side(space, w, share) in 0f..w * share)
        assertEquals(56f, side(10f, 330, 0.46f)); assertEquals(114f, side(114f, 330, 0.46f)) // as before where there's room
        assertEquals(100 * 0.46f, side(114f, 100, 0.46f))
    }

    @Test fun theOnlyAdviceToUninstallSaysWhatItDeletesAndToBackUpFirst() {
        val s = com.malluwayne.batbloom.update.SelfUpdate.OTHER_KEY
        assertTrue("deletes all your data" in s)
        assertTrue(s.indexOf("Back up first") in 0 until s.indexOf("then uninstall"))
    }

    @Test fun aSecondBackupOnOneDayGetsItsOwnName() {
        val b = com.malluwayne.batbloom.data.AutoBackup
        val at = start.atTime(19, 5, 9)
        assertEquals("batbloom-auto-2026-11-23.json", b.freeName(at, listOf("x")))
        val second = b.freeName(at, listOf(b.fileName(start)))
        assertEquals("batbloom-auto-2026-11-23-190509.json", second)
        val third = b.freeName(at, listOf(b.fileName(start), second))
        assertEquals("batbloom-auto-2026-11-23-190510.json", third)
        // Newest first, by hand or automatic; one day's copies count as one of the days kept.
        val byHand = "batbloom-backup-2026-11-22.json"
        assertEquals(listOf(third, second, b.fileName(start), byHand), b.backups(listOf(byHand, b.fileName(start), third, second, "notes.json", "$third.tmp")))
        val weeks = (0L..3L).map { b.fileName(start.minusWeeks(it)) }
        assertEquals(listOf(second, b.fileName(start)), b.toDelete(weeks + second + third + byHand))
    }

    @Test fun aClockThatWasWrongDoesNotStopBackupsOrUpdateChecks() {
        val b = com.malluwayne.batbloom.data.AutoBackup
        val u = com.malluwayne.batbloom.update.Updates
        val now = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val hour = 3600_000L
        val nextYear = now + 365 * 24 * hour
        assertTrue(b.isDue(true, true, nextYear, now)); assertTrue(b.shouldTell(nextYear, now)); assertTrue(u.checkDue(nextYear, now))
        assertFalse(b.isDue(true, true, now + 60_000, now)) // the clock corrected by a minute: nothing special
        assertFalse(b.isDue(true, true, now - hour, now)); assertFalse(u.checkDue(now - hour, now)); assertTrue(u.checkDue(now - 25 * hour, now))
        // Files from the wrong year neither push the real ones out nor go themselves.
        val real = (0L..3L).map { b.fileName(start.minusWeeks(it)) }
        val wrong = (1L..4L).map { b.fileName(start.plusYears(1).plusWeeks(it)) }
        assertEquals(emptyList<String>(), b.toDelete(real + wrong, today = start))
        assertEquals(listOf(b.fileName(start.minusWeeks(4))), b.toDelete(real + wrong + b.fileName(start.minusWeeks(4)), today = start))
    }

    private fun slot(h: Int, m: Int = 0, day: LocalDate = start) = 1L to "${day}T%02d:%02d".format(h, m)

    @Test fun logsSurviveATimeChange() {
        fun match(times: String, vararg logged: Pair<Long, String>) = MedSchedule.dosesOn(listOf(med("Daily", times)), start)
            .associate { it.time.toString() to LoggedSlots(logged.toList()).of(it)?.takeLast(5) }
        // Moved by half an hour: the old log still counts. Other medications' logs and other days' never do.
        assertEquals(mapOf("08:30" to "08:00"), match("08:30*1", slot(8)))
        assertEquals(mapOf("08:30" to null), match("08:30*1", 2L to slot(8).second, slot(8, day = start.plusDays(1))))
        // Both times moved, only the evening one logged: it stands for the evening dose, not the missed morning one.
        assertEquals(mapOf("09:00" to null, "21:00" to "20:00"), match("09:00*1;21:00*1", slot(20)))
        assertEquals(mapOf("09:00" to "08:00", "21:00" to "20:00"), match("09:00*1;21:00*1", slot(20), slot(8)))
        // A dose added beside the logged one is still open; a removed dose's log is spare.
        assertEquals(mapOf("08:00" to "08:00", "20:00" to null), match("08:00*1;20:00*1", slot(8)))
        assertEquals(mapOf("08:00" to "08:00"), match("08:00*1", slot(8), slot(20)))
        // A streak isn't lost by editing the time.
        val days = (0L..4L).map { start.plusDays(it) }
        assertEquals(5, com.malluwayne.batbloom.quit.Badges.bestMedStreak(listOf(med("Daily", "09:00*1")), days.map { slot(8, day = it) }.toSet(), days.last(), start))
    }

    @Test fun aMedicationStartingInThreeMonthsHasANextTime() {
        val late = med("Daily", from = start.plusDays(90))
        assertEquals(start.plusDays(90).atTime(8, 0), MedSchedule.nextTime(listOf(late), start.atTime(9, 0)))
        // The soonest of several, the exact minute itself not included; a gap in a taper is looked past; none when over.
        assertEquals(start.plusDays(1).atTime(8, 0), MedSchedule.nextTime(listOf(late, med("Daily")), start.atTime(8, 0)))
        val gap = med("Taper", times = "1-2=08:00*1|100-101=09:00*1")
        assertEquals(start.plusDays(99).atTime(9, 0), MedSchedule.nextTime(listOf(gap), start.plusDays(3).atTime(9, 0)))
        assertNull(MedSchedule.nextTime(listOf(gap), start.plusDays(101).atTime(9, 0)))
        assertEquals(start.plusDays(30).atTime(8, 0), MedSchedule.nextTime(listOf(med("Interval", interval = 30)), start.atTime(8, 0)))
    }

    /** All times in minutes here: due at 0, snoozed at 10 for 15, so it comes back at 25. */
    @Test fun aSnoozeKeepsItsTimeWhenTheClockChanges() {
        fun back(at: Int, now: Int, due: Int = 0) = com.malluwayne.batbloom.meds.ReminderLog.comesBack(at * 60_000L, due * 60_000L, now * 60_000L, 15)?.div(60_000L)?.toInt()
        assertEquals("an ordinary restart", 25, back(25, now = 12))
        assertEquals("past already: shown by whoever asked", 25, back(25, now = 500))
        assertEquals("a small correction backwards", 25, back(25, now = 3))
        assertEquals("a full hour's snooze is fine", 70, back(70, now = 10))
        assertEquals("set back two hours", 45, back(165, now = 30))
        assertNull("before the dose", back(25, now = -1))
    }
}
