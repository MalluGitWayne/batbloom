package com.malluwayne.batbloom.data

import androidx.core.content.edit

import android.content.Context
import com.malluwayne.batbloom.focus.PomodoroPlan
import com.malluwayne.batbloom.stats.SmokingProfile
import com.malluwayne.batbloom.stats.Treat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.malluwayne.batbloom.quit.DoseSchedule
import java.time.LocalDate
import java.time.LocalTime

/** Small settings kept in SharedPreferences, exposed as flows for the UI. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("batbloom", Context.MODE_PRIVATE)

    // First, before anything below is read.
    init { settleCourse(sp, existing = sp.all.isNotEmpty() || context.getDatabasePath(AppDatabase.FILE).exists()) }

    private val _selectedPlant = MutableStateFlow(sp.getString("plant", "moonflower")!!)
    val selectedPlant: StateFlow<String> = _selectedPlant
    fun setSelectedPlant(id: String) { sp.edit { putString("plant", id) }; _selectedPlant.value = id }

    /** Whether the Meds tab shows. Off also pauses reminders for the medications added there (not varenicline). */
    private val _medsTab = MutableStateFlow(sp.getBoolean("meds_tab", true))
    val medsTab: StateFlow<Boolean> = _medsTab
    fun setMedsTab(on: Boolean) { sp.edit { putBoolean("meds_tab", on) }; _medsTab.value = on }

    /** Question sets logged with how many were right: same shape as mock tests, kept apart from them. */
    private val _mcqPractice = MutableStateFlow(sp.getString("mcq_practice", "[]")!!)
    val mcqPractice: StateFlow<String> = _mcqPractice
    fun setMcqPractice(json: String) { sp.edit { putString("mcq_practice", json) }; _mcqPractice.value = json }

    /** Mock test results as JSON (see [com.malluwayne.batbloom.stats.ExamPlan]). */
    private val _mockTests = MutableStateFlow(sp.getString("mock_tests", "[]")!!)
    val mockTests: StateFlow<String> = _mockTests
    fun setMockTests(json: String) { sp.edit { putString("mock_tests", json) }; _mockTests.value = json }

    /** Home's cards: their order and which are hidden (ids in com.malluwayne.batbloom.ui.HomeCards). */
    private val _homeOrder = MutableStateFlow(sp.getString("home_order", "")!!.split(',').filter { it.isNotBlank() })
    val homeOrder: StateFlow<List<String>> = _homeOrder
    fun setHomeOrder(ids: List<String>) { sp.edit { putString("home_order", ids.joinToString(",")) }; _homeOrder.value = ids }
    // Achievements live in Garden; on Home they show only when switched on in Settings.
    private val _homeHidden = MutableStateFlow(sp.getStringSet("home_hidden", setOf("awards"))!!.toSet())
    val homeHidden: StateFlow<Set<String>> = _homeHidden
    fun setHomeHidden(ids: Set<String>) { sp.edit { putStringSet("home_hidden", ids) }; _homeHidden.value = ids }
    private val _weekly = MutableStateFlow(sp.getBoolean("weekly_summary", true))
    val weekly: StateFlow<Boolean> = _weekly
    fun setWeekly(on: Boolean) { sp.edit { putBoolean("weekly_summary", on) }; _weekly.value = on }
    private val _roundup = MutableStateFlow(sp.getBoolean("med_roundup", true))
    val roundup: StateFlow<Boolean> = _roundup
    fun setRoundup(on: Boolean) { sp.edit { putBoolean("med_roundup", on) }; _roundup.value = on }
    /** The tip card on the Quit tab (hidden with its ✕, back on in Quit > Edit). */
    private val _quitTips = MutableStateFlow(sp.getBoolean("quit_tips", true))
    val quitTips: StateFlow<Boolean> = _quitTips
    fun setQuitTips(on: Boolean) { sp.edit { putBoolean("quit_tips", on) }; _quitTips.value = on }

    /** Questions done per day as JSON {"2026-11-25": 120}. */
    private val _mcq = MutableStateFlow(sp.getString("mcq_log", "{}")!!)
    val mcq: StateFlow<String> = _mcq
    fun setMcq(json: String) { sp.edit { putString("mcq_log", json) }; _mcq.value = json }

    /** All-time questions done (the daily log only keeps 120 days). */
    private val _mcqTotal = MutableStateFlow(sp.getInt("mcq_total", 0))
    val mcqTotal: StateFlow<Int> = _mcqTotal
    fun addMcqTotal(k: Int) { val v = (_mcqTotal.value + k).coerceAtLeast(0); sp.edit { putInt("mcq_total", v) }; _mcqTotal.value = v }

    /** Craving breathing exercises finished. */
    private val _breathing = MutableStateFlow(sp.getInt("breathing_done", 0))
    val breathing: StateFlow<Int> = _breathing
    fun addBreathing() { val v = _breathing.value + 1; sp.edit { putInt("breathing_done", v) }; _breathing.value = v }

    private val _mcqGoal = MutableStateFlow(sp.getInt("mcq_goal", 100))
    val mcqGoal: StateFlow<Int> = _mcqGoal
    fun setMcqGoal(n: Int) { sp.edit { putInt("mcq_goal", n) }; _mcqGoal.value = n }

    /** Cravings logged from the breathing exercise, newest kept. */
    private val _cravings = MutableStateFlow(
        sp.getStringSet("cravings", emptySet())!!.mapNotNull { com.malluwayne.batbloom.quit.Cravings.parse(it) }.sortedBy { it.at },
    )
    val cravings: StateFlow<List<com.malluwayne.batbloom.quit.Craving>> = _cravings
    fun addCraving(c: com.malluwayne.batbloom.quit.Craving) {
        val l = (_cravings.value + c).sortedBy { it.at }.takeLast(com.malluwayne.batbloom.quit.Cravings.KEEP)
        sp.edit { putStringSet("cravings", l.map { com.malluwayne.batbloom.quit.Cravings.format(it) }.toSet()) }; _cravings.value = l
    }

    /** Slips logged on the Quit tab (epoch millis). */
    private val _slips = MutableStateFlow(sp.getStringSet("slips", emptySet())!!.mapNotNull { it.toLongOrNull() }.sorted())
    val slips: StateFlow<List<Long>> = _slips
    fun addSlip(at: Long) {
        val l = (_slips.value + at).sorted()
        sp.edit { putStringSet("slips", l.map { it.toString() }.toSet()) }; _slips.value = l
        runCatching { com.malluwayne.batbloom.widget.BloomWidget.refresh(com.malluwayne.batbloom.BatbloomApp.instance) }
    }

    /** Takes back a slip logged by mistake. */
    fun removeSlip(at: Long) {
        val l = _slips.value - at
        sp.edit { putStringSet("slips", l.map { it.toString() }.toSet()) }; _slips.value = l
        runCatching { com.malluwayne.batbloom.widget.BloomWidget.refresh(com.malluwayne.batbloom.BatbloomApp.instance) }
    }

    /** Whether the Exam tab shows. Off also pauses the daily study reminder. */
    private val _examTab = MutableStateFlow(sp.getBoolean("exam_tab", true))
    val examTab: StateFlow<Boolean> = _examTab
    fun setExamTab(on: Boolean) { sp.edit { putBoolean("exam_tab", on) }; _examTab.value = on }

    /** Whether the Quit tab shows. Off also pauses health-milestone notifications. */
    private val _quitTab = MutableStateFlow(sp.getBoolean("quit_tab", true))
    val quitTab: StateFlow<Boolean> = _quitTab
    fun setQuitTab(on: Boolean) { sp.edit { putBoolean("quit_tab", on) }; _quitTab.value = on }

    /** Achievements whose unlock celebration has been shown. Null until first set (then everything already earned counts as seen). */
    private val _seenBadges = MutableStateFlow(sp.getStringSet("seen_badges", null)?.toSet())
    val seenBadges: StateFlow<Set<String>?> = _seenBadges
    fun markBadgesSeen(ids: Collection<String>) {
        val s = (_seenBadges.value ?: emptySet()) + ids
        sp.edit { putStringSet("seen_badges", s) }; _seenBadges.value = s
    }

    private val _minutes = MutableStateFlow(sp.getInt("minutes", 25))
    val minutes: StateFlow<Int> = _minutes
    fun setMinutes(m: Int) { sp.edit { putInt("minutes", m) }; _minutes.value = m }

    private val _tag = MutableStateFlow(sp.getString("tag", Tags.FMGE)!!)
    val tag: StateFlow<String> = _tag
    fun setTag(t: String) { sp.edit { putString("tag", t) }; _tag.value = t }

    private val _subject = MutableStateFlow(sp.getString("subject", "Anatomy")!!)
    val subject: StateFlow<String> = _subject
    fun setSubject(s: String) { sp.edit { putString("subject", s) }; _subject.value = s }

    private val _quitDate = MutableStateFlow(date("quit_date", null))
    val quitDate: StateFlow<LocalDate?> = _quitDate
    fun setQuitDate(d: LocalDate?) {
        putDate("quit_date", d); _quitDate.value = d
        quitChanged()
    }

    /** Time of the last cigarette on the quit day (milestones count from here). Default: midnight. */
    private val _quitTime = MutableStateFlow(LocalTime.ofSecondOfDay(sp.getInt("quit_time", 0).toLong()))
    val quitTime: StateFlow<LocalTime> = _quitTime
    fun setQuitTime(t: LocalTime) { sp.edit { putInt("quit_time", t.toSecondOfDay()) }; _quitTime.value = t; quitChanged() }

    /** Quit right now: today, this minute. */
    fun quitNow() {
        val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
        putDate("quit_date", now.toLocalDate()); _quitDate.value = now.toLocalDate()
        sp.edit { putInt("quit_time", now.toLocalTime().toSecondOfDay()) }; _quitTime.value = now.toLocalTime()
        quitChanged()
    }

    fun quitStart(zone: java.time.ZoneId): java.time.ZonedDateTime? = _quitDate.value?.atTime(_quitTime.value)?.atZone(zone)

    private fun quitChanged() {
        runCatching {
            val app = com.malluwayne.batbloom.BatbloomApp.instance
            com.malluwayne.batbloom.guard.Reminders.scheduleMilestone(app)
            com.malluwayne.batbloom.widget.BloomWidget.refresh(app)
        }
    }

    private val _examDate = MutableStateFlow(date("exam_date", null))
    val examDate: StateFlow<LocalDate?> = _examDate
    fun setExamDate(d: LocalDate?) { putDate("exam_date", d); _examDate.value = d }

    /** Daily FMGE study goal in minutes. */
    private val _dailyGoal = MutableStateFlow(sp.getInt("daily_goal", 240))
    val dailyGoal: StateFlow<Int> = _dailyGoal
    fun setDailyGoal(m: Int) { sp.edit { putInt("daily_goal", m) }; _dailyGoal.value = m }

    private val _stopwatch = MutableStateFlow(sp.getBoolean("stopwatch", false))
    val stopwatch: StateFlow<Boolean> = _stopwatch
    fun setStopwatch(on: Boolean) { sp.edit { putBoolean("stopwatch", on) }; _stopwatch.value = on; if (on) setPomodoro(false) }

    private val _pomodoro = MutableStateFlow(sp.getBoolean("pomodoro", false))
    val pomodoro: StateFlow<Boolean> = _pomodoro
    fun setPomodoro(on: Boolean) {
        sp.edit { putBoolean("pomodoro", on) }; _pomodoro.value = on
        if (on && _stopwatch.value) { sp.edit { putBoolean("stopwatch", false) }; _stopwatch.value = false }
    }

    private val _plan = MutableStateFlow(
        PomodoroPlan(sp.getInt("p_focus", 25), sp.getInt("p_short", 5), sp.getInt("p_long", 15), sp.getInt("p_rounds", 4)),
    )
    val plan: StateFlow<PomodoroPlan> = _plan
    fun setPlan(p: PomodoroPlan) {
        sp.edit {
            putInt("p_focus", p.focusMinutes).putInt("p_short", p.shortBreak).putInt("p_long", p.longBreak)
                .putInt("p_rounds", p.rounds)
        }
        _plan.value = p
    }

    private val _customTags = MutableStateFlow(sp.getStringSet("custom_tags", emptySet())!!.sorted())
    val customTags: StateFlow<List<String>> = _customTags
    fun addTag(t: String) {
        val clean = t.trim().take(20)
        if (clean.isEmpty() || clean in Tags.all || clean in _customTags.value) return
        val next = (_customTags.value + clean).sorted()
        sp.edit { putStringSet("custom_tags", next.toSet()) }; _customTags.value = next
    }
    fun removeTag(t: String) {
        val next = _customTags.value - t
        sp.edit { putStringSet("custom_tags", next.toSet()) }; _customTags.value = next
        if (_tag.value == t) setTag(Tags.STUDY)
    }

    /** Smoking numbers for the smoke-free card. */
    private val _smoking = MutableStateFlow(
        SmokingProfile(sp.getInt("cigs_day", 10), sp.getInt("pack_size", 20), sp.getFloat("pack_price", 340f).toDouble()),
    )
    val smoking: StateFlow<SmokingProfile> = _smoking
    fun setSmoking(s: SmokingProfile) {
        sp.edit { putInt("cigs_day", s.perDay).putInt("pack_size", s.packSize).putFloat("pack_price", s.packPrice.toFloat()) }
        _smoking.value = s
    }

    private val _quitReason = MutableStateFlow(sp.getString("quit_reason", "")!!)
    val quitReason: StateFlow<String> = _quitReason
    fun setQuitReason(s: String) { sp.edit { putString("quit_reason", s) }; _quitReason.value = s }

    private val _treat = MutableStateFlow(Treat(sp.getString("treat_name", "")!!, sp.getFloat("treat_price", 0f).toDouble()))
    val treat: StateFlow<Treat> = _treat
    fun setTreat(t: Treat) {
        sp.edit { putString("treat_name", t.name).putFloat("treat_price", t.price.toFloat()) }; _treat.value = t
    }

    // --- Varenicline course (off until it's set up; then the usual plan, editable) ---

    private fun readSchedule(): DoseSchedule {
        val d = DoseSchedule(LocalDate.now())
        fun dbl(k: String, v: Double) = sp.getFloat(k, v.toFloat()).toDouble()
        return DoseSchedule(
            start = date("course_start", d.start.toString()) ?: d.start,
            courseDays = sp.getInt("course_days", d.courseDays),
            phase1End = sp.getInt("p1_end", d.phase1End),
            phase2End = sp.getInt("p2_end", d.phase2End),
            mg = listOf(
                dbl("mg1a", d.mg[0].first) to dbl("mg1p", d.mg[0].second),
                dbl("mg2a", d.mg[1].first) to dbl("mg2p", d.mg[1].second),
                dbl("mg3a", d.mg[2].first) to dbl("mg3p", d.mg[2].second),
            ),
            amTime = LocalTime.ofSecondOfDay(sp.getInt("am_time", d.amTime.toSecondOfDay()).toLong()),
            pmTime = LocalTime.ofSecondOfDay(sp.getInt("pm_time", d.pmTime.toSecondOfDay()).toLong()),
            on = sp.getBoolean(COURSE_ON, false),
            // "2026-12-24,28800,72000;…": until which day, and the two times in seconds of the day.
            pastTimes = sp.getString("past_times", null).orEmpty().split(';').mapNotNull { p ->
                runCatching {
                    val (until, am, pm) = p.split(',')
                    DoseSchedule.PastTimes(LocalDate.parse(until), LocalTime.ofSecondOfDay(am.toLong()), LocalTime.ofSecondOfDay(pm.toLong()))
                }.getOrNull()
            }.sortedBy { it.until },
        )
    }
    private val _schedule = MutableStateFlow(readSchedule())
    val schedule: StateFlow<DoseSchedule> = _schedule
    fun setSchedule(new: DoseSchedule) {
        val s = new.after(_schedule.value, LocalDate.now())
        sp.edit {
            putString("course_start", s.start.toString()).putInt("course_days", s.courseDays)
                .putInt("p1_end", s.phase1End).putInt("p2_end", s.phase2End)
                .putFloat("mg1a", s.mg[0].first.toFloat()).putFloat("mg1p", s.mg[0].second.toFloat())
                .putFloat("mg2a", s.mg[1].first.toFloat()).putFloat("mg2p", s.mg[1].second.toFloat())
                .putFloat("mg3a", s.mg[2].first.toFloat()).putFloat("mg3p", s.mg[2].second.toFloat())
                .putInt("am_time", s.amTime.toSecondOfDay()).putInt("pm_time", s.pmTime.toSecondOfDay())
                .putBoolean(COURSE_ON, s.on)
                .putString("past_times", s.pastTimes.joinToString(";") { "${it.until},${it.am.toSecondOfDay()},${it.pm.toSecondOfDay()}" })
        }
        _schedule.value = s
    }

    /** Whether a course was ever set up: until then its start date is only a placeholder. */
    val courseStarted: Boolean get() = sp.contains("course_start")

    /** Switches the course on (from today, the first time) or off. The plan and the dose log are kept. */
    fun setCourseOn(on: Boolean) = setSchedule(_schedule.value.let { it.copy(on = on, start = if (on && !courseStarted) LocalDate.now() else it.start) })

    /** Tablets left; negative means "not entered yet". */
    private val _tablets = MutableStateFlow(sp.getFloat("tablets_left", -1f).toDouble())
    val tabletsLeft: StateFlow<Double> = _tablets
    fun setTabletsLeft(t: Double) { sp.edit { putFloat("tablets_left", t.toFloat()) }; _tablets.value = t }

    private val _strength = MutableStateFlow(sp.getFloat("tablet_mg", 0.5f).toDouble())
    val tabletStrength: StateFlow<Double> = _strength
    fun setTabletStrength(mg: Double) { sp.edit { putFloat("tablet_mg", mg.toFloat()) }; _strength.value = mg }

    private val _reminders = MutableStateFlow(sp.getBoolean("reminders", true))
    val reminders: StateFlow<Boolean> = _reminders
    fun setReminders(on: Boolean) { sp.edit { putBoolean("reminders", on) }; _reminders.value = on }

    private val _snooze = MutableStateFlow(sp.getInt("snooze_min", 15))
    val snoozeMinutes: StateFlow<Int> = _snooze
    fun setSnoozeMinutes(m: Int) { sp.edit { putInt("snooze_min", m) }; _snooze.value = m }

    /** A missed dose is skipped when the next one is this close. */
    private val _closeHours = MutableStateFlow(sp.getInt("close_hours", 4))
    val closeHours: StateFlow<Int> = _closeHours
    fun setCloseHours(h: Int) { sp.edit { putInt("close_hours", h) }; _closeHours.value = h }

    private val _smokingSetup = MutableStateFlow(sp.getBoolean("smoking_setup", false))
    val smokingSetupDone: StateFlow<Boolean> = _smokingSetup
    fun setSmokingSetupDone() { sp.edit { putBoolean("smoking_setup", true) }; _smokingSetup.value = true }

    /** The Sunday (yyyy-MM-dd) whose weekly summary was last sent or skipped, so each week is handled once. */
    var lastWeeklySummary: String
        get() = sp.getString("weekly_last", "")!!
        set(v) { sp.edit { putString("weekly_last", v) } }

    /** Last low-stock warning, so it is sent once a day at most. */
    var lastStockWarning: String
        get() = sp.getString("stock_warn", "")!!
        set(v) { sp.edit { putString("stock_warn", v) } }

    private val _theme = MutableStateFlow(
        runCatching { com.malluwayne.batbloom.ui.ThemeMode.valueOf(sp.getString("theme", "System")!!) }.getOrDefault(com.malluwayne.batbloom.ui.ThemeMode.System),
    )
    val theme: StateFlow<com.malluwayne.batbloom.ui.ThemeMode> = _theme
    fun setTheme(t: com.malluwayne.batbloom.ui.ThemeMode) {
        sp.edit { putString("theme", t.name) }; _theme.value = t
        runCatching { com.malluwayne.batbloom.widget.BloomWidget.refresh(com.malluwayne.batbloom.BatbloomApp.instance) }
    }

    // --- Reminders ---

    private val _fmgeReminder = MutableStateFlow(sp.getBoolean("fmge_rem", true))
    val fmgeReminder: StateFlow<Boolean> = _fmgeReminder
    fun setFmgeReminder(on: Boolean) { sp.edit { putBoolean("fmge_rem", on) }; _fmgeReminder.value = on }

    private val _fmgeTime = MutableStateFlow(LocalTime.ofSecondOfDay(sp.getInt("fmge_time", 9 * 3600).toLong()))
    val fmgeTime: StateFlow<LocalTime> = _fmgeTime
    fun setFmgeTime(t: LocalTime) { sp.edit { putInt("fmge_time", t.toSecondOfDay()) }; _fmgeTime.value = t }

    companion object {
        private const val COURSE_ON = "course_on"

        /** Dates only the user knows: [ASK_DATES] lists which are still to be asked for. */
        const val ASK_COURSE = "course"
        const val ASK_QUIT = "quit"
        private const val ASK_DATES = "ask_dates"

        /**
         * Up to 1.46 the course's start and the quit day were saved only if edited, so an install or a backup from then
         * ([existing]) may not have them. They're never guessed: the course stays off and the quit day empty, and the
         * user is asked. A new install starts with neither. Committed at once: from the next start on, a new install
         * looks like an old one.
         */
        fun settleCourse(sp: android.content.SharedPreferences, existing: Boolean) {
            val started = sp.contains("course_start")
            if (sp.contains(COURSE_ON)) {
                // On without a first day (a damaged or edited backup): it would start over every day.
                if (sp.getBoolean(COURSE_ON, false) && !started) sp.edit(commit = true) { putBoolean(COURSE_ON, false).putString(ASK_DATES, ASK_COURSE) }
                return
            }
            val missing = listOfNotNull(if (existing && !started) ASK_COURSE else null, if (existing && !sp.contains("quit_date")) ASK_QUIT else null)
            sp.edit(commit = true) {
                putBoolean(COURSE_ON, existing && started)
                if (missing.isNotEmpty()) putString(ASK_DATES, missing.joinToString(","))
            }
        }
    }

    /** What an old version or backup didn't have (see [settleCourse]): asked for once, when the app is opened. */
    private val _askDates = MutableStateFlow(sp.getString(ASK_DATES, null).orEmpty().split(',').filter { it.isNotBlank() }.toSet())
    val askDates: StateFlow<Set<String>> = _askDates
    fun datesAsked(which: Set<String> = _askDates.value) {
        val left = _askDates.value - which
        sp.edit { if (left.isEmpty()) remove(ASK_DATES) else putString(ASK_DATES, left.joinToString(",")) }
        _askDates.value = left
    }

    private fun date(key: String, default: String?): LocalDate? {
        val s = if (sp.contains(key)) sp.getString(key, null) else default
        return s?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
    private fun putDate(key: String, d: LocalDate?) { sp.edit { putString(key, d?.toString() ?: "") } }
}
