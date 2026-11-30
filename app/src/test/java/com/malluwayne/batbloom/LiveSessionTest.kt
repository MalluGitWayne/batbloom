package com.malluwayne.batbloom

import com.malluwayne.batbloom.focus.FocusEngine
import com.malluwayne.batbloom.focus.LiveSession
import com.malluwayne.batbloom.focus.LiveSessions
import com.malluwayne.batbloom.focus.LiveSessions.Recovery
import com.malluwayne.batbloom.focus.PomodoroPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What happens to a session the app was closed in the middle of. */
class LiveSessionTest {
    private val min = 60_000L
    private val req = FocusEngine.Request(25, "FMGE", "Anatomy", "moonflower")

    /** A 25-minute session started at 0, last saved [focusedMin] minutes in. */
    private fun live(focusedMin: Long, onBreak: Boolean = false, r: FocusEngine.Request = req, total: Int = 25) = LiveSession(
        7, r, total, 0, total * min, null, 0, onBreak = onBreak, nextRound = 2,
        beatAt = focusedMin * min, beatElapsed = 1_000_000, beatWall = 5_000_000, boot = 3,
    )

    @Test fun reopenedSoonCarriesOn() {
        // Closed at minute 15, reopened 2 minutes later: 17 minutes in, 8 to go
        assertEquals(Recovery.Resume(17 * min), LiveSessions.decide(live(15), 2 * min))
        // Right at the 5-minute limit still carries on
        assertEquals(Recovery.Resume(20 * min), LiveSessions.decide(live(15), 5 * min))
    }

    @Test fun awayTooLongKeepsTheMinutesDone() {
        // The case reported: 15-16 minutes in, app closed, not reopened in time -> 15 minutes kept, not a wilt
        assertEquals(Recovery.Keep(15), LiveSessions.decide(live(15), 6 * min))
        // Its time ran out while the app was closed but it was reopened in time: the whole session counts, as it
        // would have had the app stayed open
        assertEquals(Recovery.Keep(25), LiveSessions.decide(live(24), 2 * min))
        // ...not reopened in time: only the minutes before it closed
        assertEquals(Recovery.Keep(24), LiveSessions.decide(live(24), 10 * min))
        // A stopwatch has no set length: always the minutes before it closed
        assertEquals(Recovery.Keep(12), LiveSessions.decide(live(12, r = req.copy(stopwatch = true), total = 13), 2 * min))
        // Never more than the session's length
        assertEquals(Recovery.Keep(25), LiveSessions.decide(live(30), 60 * min))
    }

    @Test fun closedBeforeTenMinutesWilts() {
        assertEquals(Recovery.Wilt, LiveSessions.decide(live(9), 6 * min))
        // ...unless reopened in time
        assertEquals(Recovery.Resume(10 * min), LiveSessions.decide(live(9), 1 * min))
    }

    @Test fun breaksResumeOrJustEnd() {
        val b = live(2, onBreak = true, total = 5)
        assertEquals(Recovery.Resume(3 * min), LiveSessions.decide(b, 1 * min))
        assertEquals(Recovery.EndCycle, LiveSessions.decide(b, 10 * min))
    }

    @Test fun gapUsesUptimeWithinABootAndTheClockAcrossOne() {
        val s = live(15)
        // Same boot: the clock was changed by a day, uptime says 90 seconds
        assertEquals(90_000L, LiveSessions.gapMs(s, 1_090_000, 5_000_000 + 86_400_000, 3))
        // Rebooted: uptime restarted, so the clock is used
        assertEquals(120_000L, LiveSessions.gapMs(s, 20_000, 5_120_000, 4))
        // A negative gap (clock set back across a reboot) counts as no time away
        assertEquals(Recovery.Resume(15 * min), LiveSessions.decide(s, -50_000))
    }

    @Test fun roundTrip() {
        val plan = PomodoroPlan(30, 5, 20, 3, 3)
        val s = live(12, r = FocusEngine.Request(30, "Study", null, "bat_orchid", plan, stopwatch = false)).copy(round = 2, blooms = 1)
        assertEquals(s, LiveSessions.fromJson(LiveSessions.toJson(s)))
        val sw = live(12, r = req.copy(stopwatch = true))
        assertEquals(sw, LiveSessions.fromJson(LiveSessions.toJson(sw)))
        assertNull(LiveSessions.fromJson("not json"))
        assertNull(LiveSessions.fromJson("{}"))
    }

    @Test fun sessionAddedAfterwards() {
        val now = 10_000_000L
        // Ended 20 minutes ago, 45 minutes long: it started 65 minutes ago
        assertEquals((now - 65 * min) to 45, com.malluwayne.batbloom.focus.Rules.pastSession(now - 20 * min, 45, now))
        // An end time in the future is pulled back to now
        assertEquals((now - 30 * min) to 30, com.malluwayne.batbloom.focus.Rules.pastSession(now + 60 * min, 30, now))
        // Lengths stay within what a session can be (10 minutes to 3 hours)
        assertEquals(10, com.malluwayne.batbloom.focus.Rules.pastSession(now, 3, now).second)
        assertEquals(180, com.malluwayne.batbloom.focus.Rules.pastSession(now, 500, now).second)
    }
}
