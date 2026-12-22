@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.malluwayne.batbloom.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.quit.DoseAlarms
import com.malluwayne.batbloom.quit.QuitMath
import com.malluwayne.batbloom.stats.Treat
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Short, general tips; one a day. */
private val QuitTips = listOf(
    "A craving usually fades in 3 to 5 minutes. Wait it out: drink a glass of water or take a short walk.",
    "Change the routines that went with smoking: a different chair, tea instead of coffee, a walk after meals.",
    "Tell a friend you've quit. Saying it out loud makes it easier to keep.",
    "Keep your hands busy: a pen, a stress ball, a short focus session.",
    "Alcohol makes slips more likely. Go easy, especially in the first weeks.",
    "Deep breaths help: in for 4, hold for 4, out for 6. Repeat five times.",
    "Sleep badly? It's common in the first weeks and gets better.",
    "Remember why you started. Read your reason out loud.",
    "Every craving you ride out makes the next one weaker.",
    "Slipped? Don't give up. One cigarette doesn't undo your progress: start again now.",
    "Snack on fruit, carrots or sugar-free gum instead of sweets.",
    "Exercise, even ten minutes, cuts cravings and lifts your mood.",
)

@Composable
fun QuitScreen(modifier: Modifier) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val ctx = LocalContext.current
    val quit by prefs.quitDate.collectAsState()
    val quitTime by prefs.quitTime.collectAsState()
    val smoking by prefs.smoking.collectAsState()
    val setupDone by prefs.smokingSetupDone.collectAsState()
    val reason by prefs.quitReason.collectAsState()
    val treat by prefs.treat.collectAsState()
    val nowMs = rememberNow(30_000)
    val zone = ZoneId.systemDefault()
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val today = now.toLocalDate()
    var setup by remember { mutableStateOf(false) }
    var breathe by remember { mutableStateOf(false) }
    val askBreathe by com.malluwayne.batbloom.Nav.breathe.collectAsState()
    LaunchedEffect(askBreathe) { if (askBreathe) { breathe = true; com.malluwayne.batbloom.Nav.breathe.value = false } }
    var slipAsk by remember { mutableStateOf(false) }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val slips by prefs.slips.collectAsState()
    val since = remember { DateTimeFormatter.ofPattern("EEE d MMM, h:mm a") }

    LaunchedEffect(quit, today) { DoseAlarms.checkBadges(ctx) }

    val cravings by prefs.cravings.collectAsState()
    val start = quit?.atTime(quitTime)?.atZone(zone)
    val passed = start?.let { java.time.Duration.between(it, now) }
    val progress = start?.let { QuitMath.progress(it, now, smoking.perDay, smoking.packSize, smoking.packPrice) }
    val saving = treat.name.isNotBlank() && treat.price > 0
    when {
        page == "health" && start != null && passed != null -> MilestonesPage(modifier, start, passed) { page = "" }
        page == "savings" && progress != null -> SavingsPage(modifier, progress, smoking, treat) { page = "" }
        page == "cravings" && cravings.isNotEmpty() -> CravingsPage(modifier, cravings, today, zone) { page = "" }
        else -> Page(modifier, gap = Space.m) {
            ScreenHeader(
                "Quit",
                when {
                    start == null -> "Set your quit day to start"
                    start.isAfter(now) -> "Quit day: " + since.format(start)
                    else -> "Smoke-free since " + since.format(start)
                },
            ) { TextButton({ setup = true }) { Text("Edit") } }

            if (start == null || passed == null || progress == null) SectionCard {
                Text("Ready to quit?", style = MaterialTheme.typography.titleLarge)
                Text("Pick your quit day, or start now. Batbloom counts your smoke-free time, the money you save and your health milestones.", color = Muted)
                PrimaryButton("I've quit now") { prefs.quitNow() }
                TextButton({ setup = true }, Modifier.fillMaxWidth()) { Text("Pick a day") }
            }
            else {
                SmokeFreeCard(start, passed, onQuitNow = { prefs.quitNow() }, onBreathe = { breathe = true }, onSlip = { slipAsk = true })
                if (slips.isNotEmpty()) Text(
                    "${slips.size} slip${if (slips.size == 1) "" else "s"} logged, last ${sinceLabel(nowMs - slips.last())}. Every smoke-free day still counts.",
                    Modifier.fillMaxWidth(), color = Muted, style = MaterialTheme.typography.bodySmall,
                )
            }

            // Not set up yet: a gentle prompt instead of a dialog that pops up on its own.
            if (!setupDone) Group { NavRow("Set up your tracker", "Add how much you smoked and what a pack costs, for your savings.") { setup = true } }

            if (start != null && passed != null && progress != null) Group {
                NavRow("Health milestones", "${com.malluwayne.batbloom.quit.Milestones.reached(passed).size} of ${com.malluwayne.batbloom.quit.Milestones.all.size} reached") { page = "health" }
                if (!passed.isNegative || saving) {
                    RowLine()
                    NavRow("Savings", if (saving) "For ${treat.name}" else "${progress.notSmoked} cigarettes not smoked", rupees(progress.moneySaved)) { page = "savings" }
                }
                if (cravings.isNotEmpty()) {
                    RowLine()
                    NavRow("Cravings", null, "${com.malluwayne.batbloom.quit.Cravings.perDay(cravings, today, zone).takeLast(7).sum()} this week") { page = "cravings" }
                }
            }
            else if (cravings.isNotEmpty()) Group { NavRow("Cravings") { page = "cravings" } }

            // Why I'm quitting (written in Edit)
            if (reason.isNotBlank()) SectionCard {
                Text("Why I'm quitting", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(reason)
            }

            // Tips: today's first, swipe for more, or hide them (turn back on in Edit).
            val showTips by prefs.quitTips.collectAsState()
            if (showTips) SectionCard {
                val first = (today.toEpochDay() % QuitTips.size).toInt()
                val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = first) { QuitTips.size }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tip ${pager.currentPage + 1} of ${QuitTips.size}", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    androidx.compose.material3.IconButton({ prefs.setQuitTips(false) }) {
                        androidx.compose.material3.Icon(Lucide.Close, contentDescription = "Hide tips", tint = Muted, modifier = Modifier.size(20.dp))
                    }
                }
                androidx.compose.foundation.pager.HorizontalPager(pager, pageSpacing = 16.dp, verticalAlignment = Alignment.Top) { i -> Text(QuitTips[i], Modifier.fillMaxWidth()) }
            }
        }
    }

    if (setup) QuitSetupDialog(firstRun = !setupDone) { saved -> setup = false; if (saved) { prefs.setSmokingSetupDone(); com.malluwayne.batbloom.Nav.wantNotifications(ctx) } }
    if (breathe) BreathingDialog { done, trigger ->
        breathe = false
        trigger?.let { prefs.addCraving(com.malluwayne.batbloom.quit.Craving(System.currentTimeMillis(), it)) }
        if (done) { prefs.addBreathing(); app.appScope.launch { DoseAlarms.checkBadges(app) } }
    }
    if (slipAsk) AlertDialog(
        onDismissRequest = { slipAsk = false },
        title = { Text("It happens") },
        text = { Text("A slip isn't a failure. Most people who quit for good slipped along the way. Do you want to keep your smoke-free time, or start again from now?") },
        confirmButton = { TextButton({ prefs.addSlip(System.currentTimeMillis()); slipAsk = false }) { Text("Keep my progress") } },
        dismissButton = { TextButton({ prefs.addSlip(System.currentTimeMillis()); prefs.quitNow(); slipAsk = false }) { Text("Restart from now") } },
    )
}

/**
 * Guided breathing for a craving: in for 4, hold for 4, out for 6, for about two minutes.
 * [onClose] gets true when the exercise ran to the end or the craving passed (counts toward achievements), and the
 * trigger picked ("" for none, null when it was closed straight away and shouldn't count as a craving).
 */
@Composable
private fun BreathingDialog(onClose: (Boolean, String?) -> Unit) {
    var trigger by remember { mutableStateOf("") }
    val scale = remember { androidx.compose.animation.core.Animatable(0.55f) }
    var phase by remember { mutableStateOf("Breathe in") }
    var left by remember { mutableIntStateOf(112) }
    LaunchedEffect(Unit) {
        // The breath is timed on its own, so with the phone's animations off the circle jumps but the pace stays right.
        suspend fun breath(to: Float, seconds: Int) = kotlinx.coroutines.coroutineScope {
            launch { scale.animateTo(to, androidx.compose.animation.core.tween(seconds * 1000, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            kotlinx.coroutines.delay(seconds * 1000L)
            left -= seconds
        }
        while (left > 0) {
            phase = "Breathe in"; breath(1f, 4)
            phase = "Hold"; breath(1f, 4)
            phase = "Breathe out"; breath(0.55f, 6)
        }
        phase = "Well done"
    }
    // Closed within a few seconds without picking anything: opened by mistake, so not logged (null).
    androidx.compose.ui.window.Dialog({ onClose(left <= 0, if (trigger.isBlank() && left > 104) null else trigger) }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Dark in both themes: it's a calm moment, often at night.
        BatbloomTheme(DarkPalette) {
            Page(Modifier.safeDrawingPadding(), centred = true) {
                Text(phase, style = MaterialTheme.typography.headlineMedium)
                val circle = Accent
                androidx.compose.foundation.Canvas(Modifier.padding(vertical = Space.xl).size(240.dp)) { drawCircle(circle, size.minDimension / 2 * scale.value) }
                Text(if (left > 0) "${left / 60}:${"%02d".format(left % 60)} left" else "The craving should be easing now.")
                Text("Cravings usually pass in 3 to 5 minutes.", color = Muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(Space.l))
                Text("What set it off?", color = Muted, style = MaterialTheme.typography.bodySmall)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally)) {
                    com.malluwayne.batbloom.quit.Cravings.triggers.forEach { t -> ChoiceChip(t, trigger == t) { trigger = if (trigger == t) "" else t } }
                }
                Spacer(Modifier.height(Space.l))
                PrimaryButton("The craving has passed") { onClose(true, trigger) }
            }
        }
    }
}

/** Everything about your quit in one place. [onClose] gets true when saved. */
@Composable
private fun QuitSetupDialog(firstRun: Boolean, onClose: (Boolean) -> Unit) {
    val prefs = BatbloomApp.instance.prefs
    // "I've quit now" and "Clear" reset your smoke-free time at once, so they ask first.
    var confirm by remember { mutableStateOf<String?>(null) }
    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "now") "Restart from now?" else "Clear your quit day?") },
            text = { Text(if (what == "now") "Your smoke-free time starts again from this moment." else "Your smoke-free time and milestones reset until you set a new quit day.") },
            confirmButton = { TextButton({ if (what == "now") prefs.quitNow() else prefs.setQuitDate(null); confirm = null }) { Text(if (what == "now") "Restart" else "Clear") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } },
        )
    }
    val quit by prefs.quitDate.collectAsState()
    val quitTime by prefs.quitTime.collectAsState()
    val smoking by prefs.smoking.collectAsState()
    val reason by prefs.quitReason.collectAsState()
    val treat by prefs.treat.collectAsState()
    var perDay by remember { mutableStateOf(smoking.perDay.toString()) }
    var pack by remember { mutableStateOf(smoking.packSize.toString()) }
    var price by remember { mutableStateOf(smoking.packPrice.roundToInt().toString()) }
    var why by remember { mutableStateOf(reason) }
    var treatName by remember { mutableStateOf(treat.name) }
    var treatPrice by remember { mutableStateOf(if (treat.price > 0) treat.price.roundToInt().toString() else "") }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var tips by remember { mutableStateOf(prefs.quitTips.value) }
    val fmt = remember { DateTimeFormatter.ofPattern("EEE d MMM yyyy") }
    val tf = remember { DateTimeFormatter.ofPattern("h:mm a") }

    fun save() {
        prefs.setSmoking(
            smoking.copy(
                perDay = perDay.toIntOrNull()?.takeIf { it >= 0 } ?: smoking.perDay,
                packSize = pack.toIntOrNull()?.takeIf { it > 0 } ?: smoking.packSize,
                packPrice = price.toDoubleOrNull() ?: smoking.packPrice,
            ),
        )
        prefs.setQuitReason(why.trim())
        prefs.setTreat(Treat(treatName.trim(), treatPrice.toDoubleOrNull() ?: 0.0))
        prefs.setQuitTips(tips)
        onClose(true)
    }

    AlertDialog(
        onDismissRequest = { onClose(false) },
        title = { Text(if (firstRun) "Set up your quit tracker" else "Your quit") },
        confirmButton = { TextButton(::save) { Text("Save") } },
        dismissButton = { TextButton({ onClose(false) }) { Text(if (firstRun) "Later" else "Cancel") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quit day", Modifier.weight(1f))
                    TextButton({ pickDate = true }) { Text(quit?.let { fmt.format(it) } ?: "Set") }
                }
                if (quit != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Last cigarette at", Modifier.weight(1f))
                    TextButton({ pickTime = true }) { Text(tf.format(quitTime)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ if (quit == null) prefs.quitNow() else confirm = "now" }) { Text("I've quit now") }
                    if (quit != null) TextButton({ confirm = "clear" }) { Text("Clear") }
                }
                NumberBox("Cigarettes a day (before quitting)", perDay, whole = true) { perDay = it }
                NumberBox("Cigarettes per pack", pack, whole = true) { pack = it }
                NumberBox("Price per pack (₹)", price) { price = it }
                OutlinedTextField(why, { why = it.take(120) }, Modifier.fillMaxWidth(), label = { Text("Why I'm quitting") }, placeholder = { Text("e.g. To breathe easy on my runs") })
                OutlinedTextField(treatName, { treatName = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Treat I'm saving for") }, placeholder = { Text("e.g. New headphones") })
                NumberBox("Treat price (₹)", treatPrice) { treatPrice = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show tips", Modifier.weight(1f))
                    androidx.compose.material3.Switch(tips, { tips = it })
                }
            }
        },
    )
    if (pickDate) {
        val st = rememberDatePickerState((quit ?: java.time.LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    st.selectedDateMillis?.let { prefs.setQuitDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(st) }
    }
    if (pickTime) {
        val st = rememberTimePickerState(quitTime.hour, quitTime.minute, false)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton({ prefs.setQuitTime(LocalTime.of(st.hour, st.minute)); pickTime = false }) { Text("OK") } },
            dismissButton = { TextButton({ pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(st) },
        )
    }
}

@Composable
fun NumberBox(label: String, value: String, whole: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        // Whole numbers take digits only (a leading minus stays, for corrections); amounts also take one decimal
        // point, with a decimal comma read as a point.
        value, { onChange(if (whole) (if (it.startsWith("-")) "-" else "") + it.filter(Char::isDigit).take(6) else decimalInput(it).take(7)) },
        label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}
