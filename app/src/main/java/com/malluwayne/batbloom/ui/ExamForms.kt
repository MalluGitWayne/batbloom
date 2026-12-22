package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.Tags
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.guard.Reminders
import com.malluwayne.batbloom.stats.ExamPlan
import com.malluwayne.batbloom.stats.MockTest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

// The Exam tab's forms: a set of questions, a test result, and the exam's settings.

private const val MAX_SET = 1000

/** What's typed in the questions form. */
class QuestionSet {
    var takeAway by mutableStateOf(false)
    var count by mutableStateOf("")
    var right by mutableStateOf("")
    var subject by mutableStateOf<String?>(null)
    var checked by mutableStateOf(false)

    fun clear() { takeAway = false; count = ""; right = ""; subject = null; checked = false }

    val countError: String? get() {
        val n = count.toIntOrNull() ?: 0
        // A slip of the finger ("1000" for "100") would spoil the totals; taking away has no limit, to put such a one right.
        return if (n <= 0) "Enter how many questions" else if (!takeAway && n > MAX_SET) "Enter $MAX_SET or fewer at a time" else null
    }
    val rightError: String? get() {
        val n = count.toIntOrNull() ?: return null
        return if (!takeAway && (right.toIntOrNull() ?: 0) > n) "That's more than the $n you did" else null
    }
}

/** Logs a set of questions, with how many were right if you know; or takes some off when the count is too high. */
@Composable
internal fun QuestionsSheet(f: QuestionSet, today: LocalDate, practice: List<MockTest>, onClose: () -> Unit, add: (Int, LocalDate) -> Int) {
    val prefs = BatbloomApp.instance.prefs
    var pick by remember { mutableStateOf(false) }
    Sheet("Log questions", onClose, "Save", onDone = {
        f.checked = true
        val ok = f.countError == null && f.rightError == null
        if (ok) {
            val n = f.count.toInt()
            val before = prefs.mcqPractice.value
            val changed = add(if (f.takeAway) -n else n, today)
            val r = f.right.toIntOrNull()
            if (!f.takeAway && r != null) prefs.setMcqPractice(
                ExamPlan.formatTests(ExamPlan.trimPractice(practice + MockTest(today, "Practice", r, n, f.subject?.let { mapOf(it to (r to n)) } ?: emptyMap()))),
            )
            f.clear()
            Notice.show(if (changed >= 0) "$changed questions added" else "${-changed} questions taken away") { add(-changed, today); prefs.setMcqPractice(before) }
        }
        ok
    }) {
        Segments(listOf("Add", "Take away"), if (f.takeAway) 1 else 0) { f.takeAway = it == 1 }
        NumberBox("How many?", f.count, whole = true, error = f.countError.takeIf { f.checked }) { f.count = it }
        if (!f.takeAway) {
            NumberBox("How many right? (optional)", f.right, whole = true, error = f.rightError) { f.right = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Subject", Modifier.weight(1f))
                TextButton({ pick = true }) {
                    Text(f.subject ?: "Mixed"); Icon(Lucide.Down, null)
                    DropdownMenu(pick, { pick = false }) {
                        DropdownMenuItem({ Text("Mixed") }, { f.subject = null; pick = false })
                        Tags.fmgeSubjects.filter { it != Tags.MCQ }.forEach { s -> DropdownMenuItem({ Text(s) }, { f.subject = s; pick = false }) }
                    }
                }
            }
            Note("With the number right, Batbloom tracks your accuracy and finds weak subjects.")
        }
    }
}

/** What's typed for a test result: a new one, or number [index] in the saved list. */
class TestForm(val index: Int? = null, val old: MockTest? = null) {
    var name by mutableStateOf(old?.name ?: "")
    var score by mutableStateOf(old?.score?.toString() ?: "")
    var total by mutableStateOf((old?.total ?: 300).toString())
    var breakdown by mutableStateOf(old?.parts?.isNotEmpty() == true)
    /** Per subject: correct and asked, both optional; a subject counts only when both are filled in. */
    val correct = mutableStateMapOf<String, String>().apply { old?.parts?.forEach { (k, v) -> put(k, "${v.first}") } }
    val asked = mutableStateMapOf<String, String>().apply { old?.parts?.forEach { (k, v) -> put(k, "${v.second}") } }
    var checked by mutableStateOf(false)
    var saved = false

    val totalError get() = if ((total.toIntOrNull() ?: 0) <= 0) "Enter the number of questions" else null
    val scoreError: String? get() {
        val s = score.toIntOrNull() ?: return "Enter your score"
        return if (totalError == null && s > total.toInt()) "That's more than the total of $total" else null
    }
    fun partError(s: String): Boolean {
        val c = correct[s]?.toIntOrNull(); val a = asked[s]?.toIntOrNull()
        return if (c == null && a == null) false else c == null || a == null || a == 0 || c > a
    }
}

/** Adds a test result, or corrects or deletes one. */
@Composable
internal fun TestSheet(f: TestForm, subjects: List<String>, today: LocalDate, onClose: () -> Unit) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    fun put(change: (MutableList<MockTest>) -> Unit, said: String) {
        val before = prefs.mockTests.value
        prefs.setMockTests(ExamPlan.formatTests(ExamPlan.parseTests(before).toMutableList().also(change)))
        Notice.show(said) { prefs.setMockTests(before) }
    }
    Sheet(if (f.index == null) "Add a test result" else "Edit result", onClose, "Save", onDone = {
        f.checked = true
        val ok = f.scoreError == null && f.totalError == null && subjects.none(f::partError)
        if (ok) {
            val parts = (subjects + f.correct.keys).distinct().mapNotNull { s ->
                val c = f.correct[s]?.toIntOrNull(); val a = f.asked[s]?.toIntOrNull()
                if (c != null && a != null) s to (c to a) else null
            }.toMap()
            val t = MockTest(f.old?.date ?: today, f.name.trim(), f.score.toInt(), f.total.toInt(), parts)
            put({ l -> if (f.index == null) l.add(t) else l[f.index] = t }, "Result saved")
            f.saved = true
            app.appScope.launch { com.malluwayne.batbloom.quit.DoseAlarms.checkBadges(app) }
        }
        ok
    }) { close ->
        OutlinedTextField(
            f.name, { f.name = it.take(30) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name (e.g. GT 3)") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )
        NumberBox("Score", f.score, whole = true, error = f.scoreError.takeIf { f.checked }) { f.score = it }
        NumberBox("Out of", f.total, whole = true, error = f.totalError.takeIf { f.checked }) { f.total = it }
        TextButton({ f.breakdown = !f.breakdown }) { Text(if (f.breakdown) "Hide subject scores" else "Add subject scores (optional)") }
        if (f.breakdown) {
            Note("Right / asked, for any subjects you know. This finds your weakest subjects.")
            subjects.forEach { s ->
                val bad = f.checked && f.partError(s)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    SmallNumber("$s, right", f.correct[s].orEmpty(), bad) { f.correct[s] = it }
                    Text("/", color = Muted)
                    SmallNumber("$s, asked", f.asked[s].orEmpty(), bad) { f.asked[s] = it }
                }
            }
        }
        if (f.checked && subjects.any(f::partError)) Note("Check the subject scores marked in red: right can't be more than asked, and both are needed.", MaterialTheme.colorScheme.error)
        if (f.index != null) ActionRow("Delete this result") { put({ it.removeAt(f.index) }, "Result deleted"); close() }
    }
}

@Composable
private fun SmallNumber(said: String, value: String, error: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { onChange(it.filter(Char::isDigit).take(3)) }, Modifier.width(72.dp).semantics { contentDescription = said }, singleLine = true, isError = error,
        textStyle = MaterialTheme.typography.bodyMedium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

/** Exam date, daily goals and the study reminder. Everything is saved as you change it. */
@Composable
internal fun ExamSettingsPage(modifier: Modifier, onBack: () -> Unit) = SubPage("Exam settings", "Exam", modifier, onBack = onBack) {
    val ctx = LocalContext.current
    val prefs = BatbloomApp.instance.prefs
    val exam by prefs.examDate.collectAsState()
    val goal by prefs.dailyGoal.collectAsState()
    val mcqGoal by prefs.mcqGoal.collectAsState()
    val remind by prefs.fmgeReminder.collectAsState()
    val time by prefs.fmgeTime.collectAsState()
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    Group {
        ValueRow("Exam date", exam?.let { DateTimeFormatter.ofPattern("EEE d MMM yyyy").format(it) } ?: "Set") { pickDate = true }
        exam?.let { was -> RowLine(); ActionRow("Clear the exam date") { prefs.setExamDate(null); Notice.show("Exam date cleared") { prefs.setExamDate(was) } } }
    }
    SectionTitle("Each day")
    Group {
        StepLine("Study", Rules.formatMinutes(goal), goal > 30, goal < 720, { prefs.setDailyGoal((goal - 30).coerceAtLeast(30)) }) { prefs.setDailyGoal((goal + 30).coerceAtMost(720)) }
        RowLine()
        StepLine("Questions", "$mcqGoal", mcqGoal > 10, mcqGoal < 1000, { prefs.setMcqGoal((mcqGoal - 10).coerceAtLeast(10)) }) { prefs.setMcqGoal((mcqGoal + 10).coerceAtMost(1000)) }
        RowLine()
        SwitchRow("Study reminder", "Suggests what to study", remind) { prefs.setFmgeReminder(it); Reminders.scheduleAll(ctx) }
        if (remind) { RowLine(); ValueRow("Remind me at", DateTimeFormatter.ofPattern("h:mm a").format(time)) { pickTime = true } }
    }
    if (pickDate) DateDialog(exam ?: LocalDate.now().plusMonths(3), { pickDate = false }) { prefs.setExamDate(it) }
    if (pickTime) TimeDialog(time, { pickTime = false }) { prefs.setFmgeTime(it); Reminders.scheduleAll(ctx) }
}
