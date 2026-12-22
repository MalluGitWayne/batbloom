package com.malluwayne.batbloom.data

import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.plants.PlantCatalog
import com.malluwayne.batbloom.quit.Badges
import com.malluwayne.batbloom.quit.DoseSchedule
import com.malluwayne.batbloom.quit.DoseSlot
import com.malluwayne.batbloom.quit.Doses
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import java.time.LocalDate

class Repository(private val db: AppDatabase, scope: kotlinx.coroutines.CoroutineScope) {
    private val quit = db.quit()

    /**
     * Finished sessions, newest first. Shared: Home, Focus, Stats, Garden and Exam all watch it, and each used to run
     * its own query (and start empty) on every tab switch. The last list is kept for 5 seconds after the last watcher.
     */
    val sessions: Flow<List<SessionEntity>> = db.sessions().finished()
        .shareIn(scope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), replay = 1)
    /**
     * Finished sessions read now from the database. Widgets and reminders use this, not [sessions].first(): that
     * returns the shared list's last cached copy, which misses a session that just ended once no screen is watching.
     */
    suspend fun sessionsNow(): List<SessionEntity> = db.sessions().finishedNow()
    val allowedApps: Flow<Set<String>> = db.allowed().all().map { it.toSet() }
    val badges: Flow<List<BadgeEntity>> = quit.badges()
    /** Finished sessions; plants unlock as this grows. */
    val bloomCount: Flow<Int> = sessions.map { l -> l.count { it.status == Status.DONE } }
    val unlocked: Flow<Set<String>> = combine(db.unlocks().all(), quit.badges(), bloomCount) { list, badges, blooms ->
        val earned = badges.map { it.id }.toSet()
        list.map { it.plantId }.toSet() + PlantCatalog.all.filter {
            if (it.badge != null) it.badge in earned else blooms >= it.cost
        }.map { it.id }
    }

    val doses: Flow<List<DoseLogEntity>> = quit.doses()

    /** The launch-time cleanup of sessions cut off by a restart; new sessions wait for it (see BatbloomApp). */
    @Volatile var staleCheck: kotlinx.coroutines.Job? = null

    suspend fun startSession(s: SessionEntity): Long {
        staleCheck?.join()
        return db.sessions().insert(s)
    }
    /** [actualMinutes]: for stopwatch sessions, the minutes it really ran (replaces the planned length). */
    suspend fun finishSession(id: Long, success: Boolean, endedAt: Long, reason: String?, actualMinutes: Int? = null): Int {
        val s = db.sessions().get(id) ?: return 0
        if (actualMinutes != null) db.sessions().setMinutes(id, actualMinutes)
        db.sessions().finish(id, if (success) Status.DONE else Status.FAILED, endedAt, reason)
        return actualMinutes ?: s.plannedMinutes
    }
    /**
     * Counts a session that was cut off (the app closed, the phone restarted) as [minutes] of focus after all.
     * Only for "interrupted" ones: giving up or opening a blocked app stays a wilt.
     */
    suspend fun countInterrupted(id: Long, minutes: Int): Boolean {
        val s = db.sessions().get(id) ?: return false
        if (s.status != Status.FAILED || s.failReason != "interrupted") return false
        db.sessions().setMinutes(id, minutes)
        db.sessions().finish(id, Status.DONE, s.startedAt + minutes * 60_000L, null)
        return true
    }
    /** Adds a finished session that wasn't timed (you forgot to start the timer). It blooms like any other. */
    suspend fun addPastSession(endMs: Long, minutes: Int, tag: String, subject: String?, plantId: String): Long {
        val (start, m) = com.malluwayne.batbloom.focus.Rules.pastSession(endMs, minutes, System.currentTimeMillis())
        return db.sessions().insert(
            SessionEntity(startedAt = start, plannedMinutes = m, endedAt = start + m * 60_000L, status = Status.DONE, tag = tag, subject = subject, plantId = plantId),
        )
    }
    suspend fun clearWilted() = db.sessions().clearWilted()
    suspend fun removeWilted(id: Long) = db.sessions().removeWilted(id)
    suspend fun failStaleRunning() = db.sessions().failStaleRunning()

    suspend fun setAllowed(pkg: String, allowed: Boolean) =
        if (allowed) db.allowed().add(AllowedAppEntity(pkg)) else db.allowed().remove(pkg)

    // --- Doses ---

    suspend fun doseStatus(key: String): String? = quit.dose(key)?.status
    suspend fun doseLoggedAt(key: String): Long? = quit.dose(key)?.actedAt

    /**
     * Marks a dose Taken or Skipped ([status] null clears it). Taking a dose uses tablets from the stock;
     * changing your mind gives them back. Returns the stock change in tablets.
     */
    suspend fun markDose(slot: DoseSlot, status: String?, strength: Double, at: Long = System.currentTimeMillis()): Double {
        val before = quit.dose(slot.key)
        val tablets = Doses.tablets(slot.mg, strength)
        if (status == null) quit.deleteDose(slot.key)
        else quit.logDose(DoseLogEntity(slot.key, slot.day, slot.mg, tablets, status, at))
        val wasTaken = before?.status == DoseStatus.TAKEN
        val isTaken = status == DoseStatus.TAKEN
        return when {
            isTaken && !wasTaken -> -tablets
            wasTaken && !isTaken -> before!!.tablets
            else -> 0.0
        }
    }

    /** Achievement facts kept outside the session list: questions, mock tests, breathing, medication streak. */
    suspend fun extraFacts(prefs: Prefs, today: LocalDate): Badges.Extra {
        val meds = db.meds().allNow()
        val taken = db.meds().takenScheduled().map { it.medId to it.slot!! }.toSet()
        val from = meds.mapNotNull { runCatching { LocalDate.parse(it.startDate) }.getOrNull() }.minOrNull()?.coerceAtLeast(today.minusDays(400)) ?: today
        return Badges.Extra(
            mcqTotal = prefs.mcqTotal.value,
            bestMock = com.malluwayne.batbloom.stats.ExamPlan.parseTests(prefs.mockTests.value).maxOfOrNull { it.percent } ?: 0,
            breathing = prefs.breathing.value,
            medStreak = Badges.bestMedStreak(meds, taken, today, from),
        )
    }

    /** Awards any badges now earned and returns the new ones. */
    suspend fun awardBadges(today: LocalDate, schedule: DoseSchedule, quitDate: LocalDate?, extra: Badges.Extra = Badges.Extra()): List<String> {
        val done = db.backup().sessions()
        val zone = java.time.ZoneId.systemDefault()
        val st = com.malluwayne.batbloom.stats.Stats.compute(done, today, zone)
        val earned = Badges.earned(today, schedule, quitDate, facts = Badges.facts(
            done, maxOf(st.bestStreak, st.streakDays), zone,
            doseStreak = Badges.bestDoseStreak(schedule, db.backup().doses().filter { it.status == DoseStatus.TAKEN }.map { it.key }.toSet(), today),
            extra = extra,
        ))
        return earned.filter { id ->
            quit.award(BadgeEntity(id, System.currentTimeMillis())) != -1L
        }
    }
}
