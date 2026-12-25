package com.malluwayne.batbloom.focus

import kotlin.math.ceil

/** Pure rules for a focus session: durations, rewards and growth. No Android code, so it is unit tested. */
object Rules {
    const val MIN_MINUTES = 10
    const val MAX_MINUTES = 120
    const val GRACE_MS = 10_000L

    fun clampMinutes(minutes: Int): Int = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES)

    /** How long a session can be cancelled without a wilted plant (only a first round: later ones follow a bloom). */
    const val CANCEL_MS = 15_000L
    fun canCancel(elapsedMs: Long, round: Int?): Boolean = elapsedMs < CANCEL_MS && (round == null || round == 1)

    /** Fraction of the session done, 0..1. */
    fun progress(startAt: Long, endAt: Long, now: Long): Float {
        if (endAt <= startAt) return 1f
        return ((now - startAt).toFloat() / (endAt - startAt)).coerceIn(0f, 1f)
    }


    /** Stopwatch sessions: the longest run (it stops itself here) and when the plant is in full bloom. */
    const val STOPWATCH_MAX_MINUTES = 180
    const val STOPWATCH_BLOOM_MINUTES = 60

    fun stopwatchGrowth(elapsedMs: Long): Float = (elapsedMs / (STOPWATCH_BLOOM_MINUTES * 60_000f)).coerceIn(0f, 1f)

    /** A stopwatch session counts if it ran at least [MIN_MINUTES]; it's credited with the whole minutes it ran. */
    fun stopwatchMinutes(elapsedMs: Long): Int = (elapsedMs / 60_000).toInt().coerceAtMost(STOPWATCH_MAX_MINUTES)
    fun stopwatchCounts(elapsedMs: Long): Boolean = stopwatchMinutes(elapsedMs) >= MIN_MINUTES

    /**
     * A session you forgot to time, added afterwards: when it started, given when it ended. The end is never in the
     * future, and the length stays within what a timed or stopwatch session can be.
     */
    fun pastSession(endMs: Long, minutes: Int, nowMs: Long): Pair<Long, Int> {
        val m = minutes.coerceIn(MIN_MINUTES, STOPWATCH_MAX_MINUTES)
        val end = endMs.coerceAtMost(nowMs)
        return (end - m * 60_000L) to m
    }

    /** "1h 05m", "25m", "0m". */
    fun formatMinutes(total: Int): String {
        val h = total / 60
        val m = total % 60
        return if (h > 0) "${h}h ${m.toString().padStart(2, '0')}m" else "${m}m"
    }
}

/** Pomodoro: focus rounds with a short break between them and a long break every [longEvery] rounds. */
data class PomodoroPlan(
    val focusMinutes: Int = 25,
    val shortBreak: Int = 5,
    val longBreak: Int = 15,
    val rounds: Int = 4,
    val longEvery: Int = 4,
) {
    fun isLast(round: Int) = round >= rounds
    /** Break after [round] (1-based), in minutes. */
    fun breakAfter(round: Int): Int = if (round % longEvery == 0) longBreak else shortBreak
    fun isLongBreak(round: Int) = round % longEvery == 0
    /** Whole cycle length, breaks included (no break after the last round). */
    fun totalMinutes(): Int = focusMinutes * rounds + (1 until rounds).sumOf { breakAfter(it) }
}

enum class Stage(val label: String) { Seed("Seed"), Sprout("Sprout"), Sapling("Sapling"), Bud("Bud"), Bloom("Bloom") }

fun stageFor(growth: Float): Stage = when {
    growth < 0.10f -> Stage.Seed
    growth < 0.35f -> Stage.Sprout
    growth < 0.65f -> Stage.Sapling
    growth < 1.00f -> Stage.Bud
    else -> Stage.Bloom
}

/** Decides which packages may be on screen during a session without failing it. */
class AllowPolicy(
    private val ownPackage: String,
    private val systemAllowed: Set<String>,
    private val userAllowed: Set<String>,
    /** Pages of Android that Batbloom opens itself (choosing a file, sharing): fine only when reached from Batbloom. */
    private val helpers: Set<String> = emptySet(),
) {
    /** [from]: the app that was on screen before [pkg], helper pages left out. */
    fun isAllowed(pkg: String, from: String? = null): Boolean =
        pkg == ownPackage || pkg in systemAllowed || pkg in userAllowed || (pkg in helpers && from == ownPackage)
}

/** Which app is on screen, and which one it was opened from (pages in [helpers] don't count as one). */
class Trail(var current: String, private val helpers: Set<String> = emptySet()) {
    var from: String? = null
        private set

    fun moved(to: String) {
        if (to != current && current !in helpers) from = current
        current = to
    }
}

sealed interface Verdict {
    data object Ok : Verdict
    data class Warning(val secondsLeft: Int, val pkg: String) : Verdict
    data class Fail(val pkg: String) : Verdict
}

/**
 * Leaving for a non-allowed app starts a grace period; coming back (or going to an allowed app) within it
 * cancels the warning, otherwise the session fails. Screen off never counts as leaving, and neither does anything over
 * the lock screen (an alarm, a call): no other app can be opened there. Once unlocked, the app on screen counts again.
 */
class LeaveGuard(private val graceMs: Long = Rules.GRACE_MS) {
    private var awaySince: Long? = null

    fun update(foreground: String?, allowed: Boolean, interactive: Boolean, now: Long, locked: Boolean = false): Verdict {
        if (!interactive || locked || foreground == null || allowed) {
            awaySince = null
            return Verdict.Ok
        }
        val since = awaySince ?: now.also { awaySince = it }
        val left = graceMs - (now - since)
        return if (left <= 0) Verdict.Fail(foreground)
        else Verdict.Warning(ceil(left / 1000.0).toInt(), foreground)
    }
}
