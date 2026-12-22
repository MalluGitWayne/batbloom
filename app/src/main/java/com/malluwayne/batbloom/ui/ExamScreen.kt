@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.data.Status
import com.malluwayne.batbloom.data.Tags
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.stats.ExamPlan
import com.malluwayne.batbloom.stats.MockTest
import com.malluwayne.batbloom.stats.Revision
import com.malluwayne.batbloom.stats.Stats
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The Exam tab: the countdown with today's study and the next subject, questions, and the week. Subjects and mock tests
 * have their own pages. "Study" sets up a Focus session for that subject.
 */
@Composable
fun ExamScreen(modifier: Modifier) {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val sessions by app.repo.sessions.collectAsState(emptyList())
    val exam by prefs.examDate.collectAsState()
    val goal by prefs.dailyGoal.collectAsState()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val summary = remember(sessions, today) { Stats.compute(sessions, today, zone) }

    val subjects = remember(sessions, today) { Revision.subjects(sessions, today, zone) }
    val studiedDays = remember(sessions) {
        sessions.filter { it.tag == Tags.FMGE && it.status == Status.DONE && it.subject != null }
            .groupBy({ it.subject!! }, { Stats.dayOf(it.startedAt, zone) }).mapValues { it.value.toSet() }
    }
    val streak = remember(sessions, today) { Revision.streak(sessions, today, zone) }
    val week = remember(sessions, today) {
        (6 downTo 0).map { today.minusDays(it.toLong()) }.map { d ->
            d to sessions.filter { it.tag == Tags.FMGE && it.status == Status.DONE && Stats.dayOf(it.startedAt, zone) == d }.sumOf { it.plannedMinutes }
        }
    }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val mcqJson by prefs.mcq.collectAsState()
    val mcqGoal by prefs.mcqGoal.collectAsState()
    val testsJson by prefs.mockTests.collectAsState()
    val practiceJson by prefs.mcqPractice.collectAsState()
    val practice = remember(practiceJson) { ExamPlan.parseTests(practiceJson) }
    var askMcq by remember { mutableStateOf(false) }
    // What's typed in the two forms stays when a sheet is closed by accident; saving empties them.
    val set = remember { QuestionSet() }
    var newTest by remember { mutableStateOf(TestForm()) }
    var test by remember { mutableStateOf<TestForm?>(null) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    /** Adds [k] questions to [day] (a minus takes them away) and returns how much the count really changed. */
    fun addMcq(k: Int, day: LocalDate = LocalDate.now(zone)): Int {
        val m = ExamPlan.parseMcq(prefs.mcq.value).toMutableMap()
        val before = m[day] ?: 0
        m[day] = (before + k).coerceAtLeast(0)
        prefs.setMcq(ExamPlan.formatMcq(m, LocalDate.now(zone)))
        prefs.addMcqTotal(m.getValue(day) - before)
        app.appScope.launch { com.malluwayne.batbloom.quit.DoseAlarms.checkBadges(app) }
        return m.getValue(day) - before
    }

    fun study(subject: String) {
        prefs.setTag(Tags.FMGE); prefs.setSubject(subject); Nav.tab.value = 0
    }

    val tests = remember(testsJson) { ExamPlan.parseTests(testsJson) }
    val covered = subjects.count { it.minutes > 0 }
    val dayMonth = { d: LocalDate -> DateTimeFormatter.ofPattern(if (d.year == today.year) "d MMM" else "d MMM yyyy", locale).format(d) }
    when (page) {
        "subjects" -> SubjectsPage(modifier, subjects, studiedDays, exam, today, dayMonth, ::study) { page = "" }
        "tests" -> TestsPage(modifier, tests, practice, dayMonth, ::study, { i -> test = if (i == null) newTest.takeIf { !it.saved } ?: TestForm().also { newTest = it } else TestForm(i, tests[i]) }) { page = "" }
        "settings" -> ExamSettingsPage(modifier) { page = "" }
        else -> Page(modifier, gap = Space.m, scroll = scroll) {
            ScreenHeader("Exam", "FMGE preparation") { TextButton({ page = "settings" }) { Text("Edit") } }

            // The countdown, today's study, and what to study next
            SectionCard {
                val e = exam
                if (e == null) {
                    Text("When is your exam?", style = MaterialTheme.typography.titleLarge)
                    Text("Set the date to see a countdown and whether your pace will cover every subject in time.", color = Muted)
                    CardLink({ page = "settings" }) { Text("Set exam date") }
                } else {
                    val days = ChronoUnit.DAYS.between(today, e)
                    Column {
                        Text(
                            when { days > 0 -> "$days"; days == 0L -> "Today"; else -> "Done" },
                            style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold,
                        )
                        Text(when { days > 1 -> "days to FMGE"; days == 1L -> "day to FMGE"; days == 0L -> "Exam day. Good luck!"; days == -1L -> "Exam was yesterday"; else -> "Exam was ${-days} days ago" })
                        Text(
                            DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy").format(e) + if (days >= 14) " \u00B7 ${days / 7} weeks" else "",
                            color = Muted, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Column(Modifier.padding(vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                    Row {
                        Text("Studied today", Modifier.weight(1f))
                        Text(Rules.formatMinutes(summary.fmgeTodayMinutes) + if (goal > 0) " of ${Rules.formatMinutes(goal)}" else "", color = Muted)
                    }
                    if (goal > 0) Meter(summary.fmgeTodayMinutes.toFloat() / goal, Accent)
                }
                val current by prefs.subject.collectAsState()
                val next = ExamPlan.suggest(subjects).firstOrNull() ?: current
                val ctx = androidx.compose.ui.platform.LocalContext.current
                PrimaryButton("Study now \u00B7 $next") { prefs.setTag(Tags.FMGE); prefs.setSubject(next); com.malluwayne.batbloom.Starter.startAndShow(ctx) }
            }

            // Questions (MCQs) done today
            val mcq = remember(mcqJson) { ExamPlan.parseMcq(mcqJson) }
            SectionCard {
                val done = mcq[today] ?: 0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Questions", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("$done of $mcqGoal", color = Muted)
                }
                Meter(done.toFloat() / mcqGoal.coerceAtLeast(1), Accent)
                val timed = remember(sessions, today) {
                    sessions.filter { it.tag == Tags.FMGE && it.subject == Tags.MCQ && it.status == Status.DONE && Stats.dayOf(it.startedAt, zone) == today }.sumOf { it.plannedMinutes }
                }
                val days = ExamPlan.mcqStreak(mcq, today)
                Text(
                    listOfNotNull(
                        "${ExamPlan.mcqWeek(mcq, today)} this week" + if (days > 0) " \u00B7 $days-day streak" else "",
                        ExamPlan.accuracy(practice, today)?.let { (right, asked) -> "${right * 100 / asked}% right this week, $right of $asked" },
                        if (timed > 0) "Plus ${Rules.formatMinutes(timed)} of timed practice today" else null,
                    ).joinToString("\n"),
                    color = Muted, style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                    listOf(10, 25, 50).forEach { k ->
                        androidx.compose.material3.FilledTonalButton(
                            { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.ContextClick); val day = today; val n = addMcq(k, day); Notice.show("$n questions added") { addMcq(-n, day) } },
                            Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(Radius.medium),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                        ) { Text("+$k", maxLines = 1) }
                    }
                }
                CardLink({ askMcq = true }) { Text("Log a set") }
            }

            SectionCard {
                Row {
                    Text("This week", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (streak > 0) Text("$streak-day streak", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                val dayFmt = remember(locale) { DateTimeFormatter.ofPattern("EEE d MMM", locale) }
                BarChart(
                    values = week.map { it.second.toFloat() },
                    labels = week.map { (d, _) -> d.dayOfWeek.getDisplayName(TextStyle.NARROW, locale) },
                    names = week.map { (d, _) -> if (d == today) "today" else dayFmt.format(d) },
                    color = Accent,
                    format = { Rules.formatMinutes(it.toInt()) },
                    reference = goal.toFloat().takeIf { goal > 0 },
                    referenceLabel = "Daily goal ${Rules.formatMinutes(goal)}",
                    height = 110.dp,
                )
            }

            Group {
                NavRow("Subjects", "$covered of ${subjects.size} started") { page = "subjects" }
                RowLine()
                NavRow("Mock tests", tests.lastOrNull()?.let { "Latest ${it.score} of ${it.total}" } ?: "Add your scores to see the trend", tests.lastOrNull()?.let { "${it.percent}%" }) { page = "tests" }
            }
        }
    }

    if (askMcq) QuestionsSheet(set, today, practice, { askMcq = false }, ::addMcq)
    test?.let { form -> TestSheet(form, subjects.map { it.subject }, today) { test = null } }
}

/** Every subject with its time, and when all of them will have been started. Tap one to study it. */
@Composable
private fun SubjectsPage(
    modifier: Modifier, subjects: List<Revision.SubjectStatus>, studiedDays: Map<String, Set<LocalDate>>, exam: LocalDate?, today: LocalDate,
    dayMonth: (LocalDate) -> String, study: (String) -> Unit, onBack: () -> Unit,
) = SubPage("Subjects", "Exam", modifier, onBack = onBack) {
    val covered = subjects.count { it.minutes > 0 }
    SectionCard {
        Text("$covered of ${subjects.size} started", style = MaterialTheme.typography.titleMedium)
        Meter(covered.toFloat() / subjects.size, Accent)
        // Pace: when every subject will have been started, at the rate so far.
        val first = remember(studiedDays) { studiedDays.values.flatten().minOrNull() }
        ExamPlan.pace(subjects, first, today, exam)?.let { p ->
            val by = "At this pace, all ${p.total} started by ${p.finishOn?.let(dayMonth).orEmpty()}"
            Text(
                when {
                    p.started == p.total -> "Every subject started. Keep revising."
                    p.onTrack -> by + if (exam != null) ", before your exam." else "."
                    // The exam is today or has passed: there's no "new a week" that could still make it.
                    exam?.isBefore(today) == true -> "$by. Your exam date has passed: set the next one to plan again."
                    exam == today -> "$by. Your exam is today: good luck!"
                    else -> "$by, after your exam. Start about ${p.neededPerWeek} new a week to finish in time."
                },
                color = if (p.onTrack || p.started == p.total) Muted else Late, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    Group {
        subjects.sortedWith(compareByDescending<Revision.SubjectStatus> { it.minutes > 0 }.thenByDescending { it.minutes }).forEachIndexed { i, s ->
            if (i > 0) RowLine()
            NavRow(s.subject, if (s.minutes > 0) "Studied " + ago(s.lastStudied!!, today) else "Not started", if (s.minutes > 0) Rules.formatMinutes(s.minutes) else null) { study(s.subject) }
        }
    }
}

/** Mock test scores: the latest, the trend, the weakest subjects and the results. */
@Composable
private fun TestsPage(
    modifier: Modifier, tests: List<MockTest>, practice: List<MockTest>, dayMonth: (LocalDate) -> String,
    study: (String) -> Unit, onOpen: (Int?) -> Unit, onBack: () -> Unit,
) = SubPage("Mock tests", "Exam", modifier, onBack = onBack) {
    if (tests.isEmpty()) Text("Add your grand test and mock scores to see your trend against the pass mark (150 of 300).", Modifier.fillMaxWidth(), color = Muted)
    else {
        val last = tests.last()
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${last.percent}%", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                if (tests.size > 1) {
                    val diff = last.percent - tests[tests.size - 2].percent
                    Text((if (diff >= 0) "+" else "\u2212") + "${kotlin.math.abs(diff)}% since the last one", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                (if (last.percent >= ExamPlan.PASS_PERCENT) "Above" else "Below") + " the pass mark of ${ExamPlan.PASS_PERCENT}%", color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
            val shown = tests.takeLast(10)
            LineChart(shown.map { it.percent }, shown.map { dayMonth(it.date) }, ExamPlan.PASS_PERCENT, Accent)
        }
    }
    PrimaryButton("Add a result") { onOpen(null) }
    val weak = remember(tests, practice) { ExamPlan.weakSubjects(tests + practice) }
    if (tests.isNotEmpty() && weak.isNotEmpty()) {
        SectionTitle("Weakest subjects")
        Group {
            weak.forEachIndexed { i, w ->
                if (i > 0) RowLine()
                NavRow(w.subject, "${w.correct} of ${w.asked} right", "${w.percent}%") { study(w.subject) }
            }
        }
    }
    if (tests.isNotEmpty()) {
        SectionTitle("Results")
        var all by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        Group {
            tests.indices.reversed().take(if (all) tests.size else 5).forEachIndexed { n, i ->
                val t = tests[i]
                if (n > 0) RowLine()
                NavRow(t.name.ifBlank { "Test" }, dayMonth(t.date), "${t.score}/${t.total} \u00B7 ${t.percent}%") { onOpen(i) }
            }
        }
        if (!all && tests.size > 5) CardLink({ all = true }) { Text("Show all ${tests.size}") }
    }
}

private fun ago(d: LocalDate, today: LocalDate): String = when (val n = ChronoUnit.DAYS.between(d, today)) {
    0L -> "today"; 1L -> "yesterday"; else -> "$n days ago"
}
