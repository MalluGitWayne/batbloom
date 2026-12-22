package com.malluwayne.batbloom

import com.malluwayne.batbloom.data.DoseStatus
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.data.MedLogEntity
import com.malluwayne.batbloom.meds.MedHistory
import com.malluwayne.batbloom.meds.MedSchedule
import com.malluwayne.batbloom.quit.DoseSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Ignore
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Bugs found in the December 2026 review. Each test states the right
 * behaviour and fails today: remove its @Ignore when the bug is fixed.
 */
class KnownIssuesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val start = LocalDate.of(2026, 11, 23) // a Monday
    private val noCourse = DoseSchedule(start = LocalDate.of(2020, 1, 1), courseDays = 1)

    private fun med(freq: String, times: String = "08:00*1", interval: Int = 2, stock: Double = -1.0, from: LocalDate = start) =
        MedEntity(id = 1, name = "Test", form = "Tablet", frequency = freq, times = times, intervalDays = interval, startDate = from.toString(), stock = stock)

    private fun taken(day: LocalDate, hour: Int, slotHour: Int) = MedLogEntity(
        0, 1, "${day}T%02d:00".format(slotHour), DoseStatus.TAKEN, 1.0, day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(),
    )

    @Ignore("Known bug, not fixed yet") @Test fun stockOfAFortnightlyDoseIsCounted() {
        // One tablet every 14 days, 2 left, asked the day after a dose: two more doses are covered, so it's known.
        assertNotNull(MedSchedule.runsOutOn(med("Interval", interval = 14, stock = 2.0), start.plusDays(1)))
    }

    @Ignore("Known bug, not fixed yet") @Test fun stockOfATaperLastsUntilTheDoseItCannotCover() {
        // 4 a day for 7 days, then 1 a day for 21: 28 + 21 = 49 tablets cover the whole course.
        val m = med("Taper", times = "1-7=08:00*4|8-28=08:00*1", stock = 49.0)
        assertEquals(start.plusDays(27), MedSchedule.runsOutOn(m, start))
    }

    @Ignore("Known bug, not fixed yet") @Test fun stockOfAnEveryThirdDayDose() {
        // One tablet every 3 days, 2 left: doses on day 1 and day 4, the next one (day 7) isn't covered.
        val m = med("Interval", interval = 3, stock = 2.0)
        assertEquals(start.plusDays(5), MedSchedule.runsOutOn(m, start))
    }

    @Ignore("Known bug, not fixed yet") @Test fun anEarlyDoseDoesNotHideAMissedOne() {
        // Yesterday's dose was missed; today's 8 PM dose was taken early, at noon. At 1 PM: one due, none of it taken.
        val today = start.plusDays(1)
        val m = med("Daily", times = "20:00*1")
        val entries = MedHistory.entries(listOf(m), listOf(taken(today, 12, 20)), emptyList(), noCourse, zone)
        assertEquals(0 to 1, MedHistory.adherence(listOf(m), noCourse, entries, start, today.atTime(13, 0), zone))
    }

    @Ignore("Known bug, not fixed yet") @Test fun aMedicationStartingInThreeMonthsHasANextTime() {
        assertNotNull(MedSchedule.nextTime(listOf(med("Daily", from = start.plusDays(90))), start.atTime(9, 0)))
    }
}
