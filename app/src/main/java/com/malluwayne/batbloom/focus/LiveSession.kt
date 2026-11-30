package com.malluwayne.batbloom.focus

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.R
import com.malluwayne.batbloom.plants.PlantCatalog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * The session in progress, written to disk every few seconds. A phone can close the whole app when it's swiped out
 * of Recents (many do, even with the timer's notification showing); the timer lived only in memory, so the session
 * used to come back wilted with nothing saved. With this copy the app can carry on, or keep the minutes done.
 */
data class LiveSession(
    val sessionId: Long,
    val request: FocusEngine.Request,
    val minutes: Int,
    val startAt: Long,
    val endAt: Long,
    val round: Int?,
    val blooms: Int,
    /** A Pomodoro break rather than a focus round. */
    val onBreak: Boolean = false,
    val nextRound: Int = 0,
    val longBreak: Boolean = false,
    /** The session clock at the last save (same clock as [startAt] and [endAt]). */
    val beatAt: Long,
    /** The phone's uptime and wall clock at the last save, and which boot it was: to measure how long the app was gone. */
    val beatElapsed: Long,
    val beatWall: Long,
    val boot: Int,
    /** Whether Batbloom's Do Not Disturb was on at the last save (off if the user turned it off mid-session). */
    val dnd: Boolean = true,
)

object LiveSessions {
    /** Reopened within this long, the session carries on as if nothing happened. */
    const val RESUME_WITHIN_MS = 5 * 60_000L

    sealed interface Recovery {
        /** Carry on; [elapsedMs] of the round or break have passed, the time away included. */
        data class Resume(val elapsedMs: Long) : Recovery
        /** Too long away, or its time ran out while the app was closed: keep the minutes focused before that. */
        data class Keep(val minutes: Int) : Recovery
        /** Closed before the 10-minute minimum: nothing to keep. */
        data object Wilt : Recovery
        /** It was a break: the rounds before it are already saved, the cycle just ends. */
        data object EndCycle : Recovery
    }

    /** What to do with a session found on disk, [gapMs] after its last save. Pure, so it is unit tested. */
    fun decide(s: LiveSession, gapMs: Long): Recovery {
        val gap = gapMs.coerceAtLeast(0)
        val focused = (s.beatAt - s.startAt).coerceAtLeast(0)
        val elapsed = focused + gap
        return when {
            gap <= RESUME_WITHIN_MS && s.startAt + elapsed < s.endAt -> Recovery.Resume(elapsed)
            s.onBreak -> Recovery.EndCycle
            gap <= RESUME_WITHIN_MS && !s.request.stopwatch -> Recovery.Keep(s.minutes)
            Rules.stopwatchCounts(focused) -> Recovery.Keep(Rules.stopwatchMinutes(focused).coerceAtMost(s.minutes))
            else -> Recovery.Wilt
        }
    }

    /** How long ago the last save was: by uptime within the same boot (clock changes don't matter), else by the clock. */
    fun gapMs(s: LiveSession, nowElapsed: Long, nowWall: Long, boot: Int): Long =
        if (boot == s.boot && nowElapsed >= s.beatElapsed) nowElapsed - s.beatElapsed else nowWall - s.beatWall

    fun toJson(s: LiveSession): String = JSONObject().apply {
        put("id", s.sessionId); put("min", s.minutes); put("start", s.startAt); put("end", s.endAt)
        s.round?.let { put("round", it) }
        put("blooms", s.blooms); put("break", s.onBreak); put("next", s.nextRound); put("long", s.longBreak)
        put("beat", s.beatAt); put("beatElapsed", s.beatElapsed); put("beatWall", s.beatWall); put("boot", s.boot); put("dnd", s.dnd)
        val r = s.request
        put("rMin", r.minutes); put("tag", r.tag); r.subject?.let { put("subject", it) }; put("plant", r.plantId); put("sw", r.stopwatch)
        r.plan?.let { p -> put("plan", listOf(p.focusMinutes, p.shortBreak, p.longBreak, p.rounds, p.longEvery).joinToString(",")) }
    }.toString()

    fun fromJson(text: String): LiveSession? = runCatching {
        val o = JSONObject(text)
        val plan = o.optString("plan").takeIf { it.isNotBlank() }?.split(',')?.map { it.toInt() }
            ?.let { PomodoroPlan(it[0], it[1], it[2], it[3], it[4]) }
        LiveSession(
            o.getLong("id"),
            FocusEngine.Request(o.getInt("rMin"), o.getString("tag"), o.optString("subject").takeIf { it.isNotBlank() }, o.getString("plant"), plan, o.optBoolean("sw")),
            o.getInt("min"), o.getLong("start"), o.getLong("end"),
            if (o.has("round")) o.getInt("round") else null,
            o.optInt("blooms"), o.optBoolean("break"), o.optInt("next"), o.optBoolean("long"),
            o.getLong("beat"), o.getLong("beatElapsed"), o.getLong("beatWall"), o.optInt("boot"), o.optBoolean("dnd", true),
        )
    }.getOrNull()

    // --- Android parts ---

    private fun sp(c: Context) = c.getSharedPreferences("focus_live", Context.MODE_PRIVATE)
    fun bootCount(c: Context): Int = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun save(c: Context, s: LiveSession) = sp(c).edit { putString("s", toJson(s)) }
    fun load(c: Context): LiveSession? = sp(c).getString("s", null)?.let(::fromJson)
    fun clear(c: Context) = sp(c).edit { remove("s") }

    /** The session to pick up, with how far in it is: read once by the service when it starts with ACTION_RESUME. */
    @Volatile internal var pendingResume: Pair<LiveSession, Long>? = null

    private val lock = Mutex()

    /**
     * Deals with a session the app was closed in the middle of. Runs when the app starts and when its screen opens.
     * Only the screen can carry a session on ([canResume]): Android doesn't let a timer service start from the
     * background. Started any other way (a dose alarm, the session's own end alarm), a session that could still be
     * resumed is left waiting; one that can't is settled at once.
     */
    suspend fun settle(c: Context, canResume: Boolean) = lock.withLock {
        val app = c.applicationContext as BatbloomApp
        if (FocusEngine.isActive) return@withLock
        val live = load(c)
        if (live == null) { if (!canResume) app.repo.failStaleRunning(); return@withLock }
        val r = decide(live, gapMs(live, SystemClock.elapsedRealtime(), System.currentTimeMillis(), bootCount(c)))
        if (r is Recovery.Resume) {
            if (canResume) {
                pendingResume = live to r.elapsedMs
                runCatching {
                    ContextCompat.startForegroundService(c, Intent(c, FocusService::class.java).setAction(FocusService.ACTION_RESUME))
                }.onFailure { pendingResume = null }
            }
            return@withLock
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            clear(c)
            finish(c, live, r, show = true)
            if (!canResume) app.repo.failStaleRunning()
        }
    }

    /** Ends a saved session for good: keeps its minutes or wilts it. Also used when a new session replaces it. */
    suspend fun finish(c: Context, live: LiveSession, how: Recovery = decide(live, Long.MAX_VALUE / 4), show: Boolean = false) {
        val app = c.applicationContext as BatbloomApp
        val plant = PlantCatalog.byId(live.request.plantId).name
        when (how) {
            is Recovery.Keep -> {
                app.repo.finishSession(live.sessionId, true, live.beatWall, null, how.minutes)
                notify(c, "${how.minutes} min saved", "Batbloom was closed during your session, so the $plant kept the ${how.minutes} minutes you'd focused.")
            }
            Recovery.Wilt -> {
                app.repo.finishSession(live.sessionId, false, live.beatWall, "interrupted")
                notify(c, "Your $plant wilted", "Batbloom was closed before the session reached ${Rules.MIN_MINUTES} minutes.")
            }
            else -> Unit // a break: nothing to save
        }
        // On the Focus screen too, not only as a notification (unless a new session has already taken over).
        if (show && !FocusEngine.isActive) when (how) {
            is Recovery.Keep -> FocusEngine.state.compareAndSet(FocusEngine.State.Idle, FocusEngine.State.Finished(true, live.request, how.minutes, "closed"))
            Recovery.Wilt -> FocusEngine.state.compareAndSet(FocusEngine.State.Idle, FocusEngine.State.Finished(false, live.request, live.minutes, "closed"))
            else -> Unit
        }
        com.malluwayne.batbloom.widget.BloomWidget.refresh(c)
        com.malluwayne.batbloom.quit.DoseAlarms.checkBadges(c)
    }

    private fun notify(c: Context, title: String, text: String) {
        FocusService.ensureChannels(c)
        val n = NotificationCompat.Builder(c, FocusService.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_bloom)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        com.malluwayne.batbloom.Notify.post(c, FocusService.NOTIF_RESULT, n)
    }
}
