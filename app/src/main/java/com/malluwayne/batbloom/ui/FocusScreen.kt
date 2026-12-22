@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.malluwayne.batbloom.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.Starter
import com.malluwayne.batbloom.data.Tags
import com.malluwayne.batbloom.focus.Device
import com.malluwayne.batbloom.focus.FocusEngine
import com.malluwayne.batbloom.focus.FocusEngine.State
import com.malluwayne.batbloom.focus.Rules
import com.malluwayne.batbloom.plants.NightSky
import com.malluwayne.batbloom.plants.PlantArt
import com.malluwayne.batbloom.plants.PlantCatalog
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
fun FocusScreen(modifier: Modifier) {
    val state by FocusEngine.state.collectAsState()
    // A short fade between setup, running, break and result (keyed by screen, not by every tick).
    androidx.compose.animation.AnimatedContent(
        targetState = state,
        contentKey = { it::class },
        transitionSpec = {
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(250))
                .togetherWith(androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)))
        },
        modifier = modifier.fillMaxSize(),
        label = "focus",
    ) { st ->
        when (st) {
            State.Idle -> SetupView()
            is State.Running -> RunningView(st)
            is State.Break -> BreakView(st)
            is State.Finished -> ResultView(st)
        }
    }
}

/** The plant in its night: the one picture on the screen. Its height follows the window, so the controls stay in reach. */
@Composable
private fun SkyWithPlant(plantId: String, growth: Float, withered: Boolean, burst: Boolean = false) {
    val spec = PlantCatalog.byId(plantId)
    val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    Box(
        Modifier.fillMaxWidth().height((window * 0.3f).coerceIn(160.dp, 320.dp)).clip(RoundedCornerShape(Radius.large)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        NightSky(Modifier.fillMaxSize())
        PlantArt(spec, growth, withered, Modifier.fillMaxSize())
        if (burst) BloomBurst(Modifier.fillMaxSize(), spec.glow)
    }
}

@Composable
private fun SetupView() {
    val prefs = BatbloomApp.instance.prefs
    val ctx = LocalContext.current
    val minutes by prefs.minutes.collectAsState()
    val tag by prefs.tag.collectAsState()
    val subject by prefs.subject.collectAsState()
    val plant by prefs.selectedPlant.collectAsState()
    val pomodoro by prefs.pomodoro.collectAsState()
    val stopwatch by prefs.stopwatch.collectAsState()
    val plan by prefs.plan.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var pickWhat by remember { mutableStateOf(false) }
    var addPast by remember { mutableStateOf(false) }
    var pickPlant by remember { mutableStateOf(false) }
    var editPlan by remember { mutableStateOf(false) }
    var explainUsage by remember { mutableStateOf(false) }

    Page {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Focus", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).semantics { heading() })
            Box {
                IconButton({ menu = true }) { Icon(Lucide.More, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Garden") }, { menu = false; Nav.garden.value = 0; Nav.tab.value = 1 })
                    DropdownMenuItem({ Text("Add a session") }, { menu = false; addPast = true })
                }
            }
        }
        UpdateBanner { Nav.tab.value = 4 }
        Spacer(Modifier.height(Space.s))

        // The plant; tap it to choose another
        Box(Modifier.clip(RoundedCornerShape(Radius.large)).clickable(onClickLabel = "Choose a plant") { pickPlant = true }) {
            SkyWithPlant(plant, 1f, false)
            Row(Modifier.align(Alignment.BottomStart).padding(horizontal = Space.m, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(PlantCatalog.byId(plant).name, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                Icon(Lucide.Right, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(Space.l))

        Segments(listOf("Timer", "Pomodoro", "Stopwatch"), if (stopwatch) 2 else if (pomodoro) 1 else 0) {
            when (it) {
                0 -> { prefs.setPomodoro(false); prefs.setStopwatch(false) }
                1 -> prefs.setPomodoro(true)
                else -> prefs.setStopwatch(true)
            }
        }
        Spacer(Modifier.height(Space.m))
        Text(
            if (stopwatch) "Count up" else if (pomodoro) "${plan.rounds} \u00D7 ${plan.focusMinutes} min" else "$minutes min",
            style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        // The three modes keep the same height, so nothing below jumps when you switch.
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            when {
                stopwatch -> Text("Needs at least ${Rules.MIN_MINUTES} minutes", color = Muted)
                pomodoro -> Text("${Rules.formatMinutes(plan.totalMinutes())} with breaks", color = Muted)
                else -> LengthSlider(minutes) { prefs.setMinutes(it) }
            }
        }
        Spacer(Modifier.height(Space.s))

        Group {
            if (tag == Tags.FMGE) ValueRow("Subject", subject.ifBlank { "FMGE" }) { pickWhat = true }
            else ValueRow("Focusing on", tag) { pickWhat = true }
            if (pomodoro && !stopwatch) {
                RowLine()
                ValueRow("Rounds and breaks", "${plan.shortBreak} and ${plan.longBreak} min") { editPlan = true }
            }
        }
        Spacer(Modifier.height(Space.l))
        PrimaryButton(if (stopwatch) "Start stopwatch" else if (pomodoro) "Start Pomodoro" else "Start") { Starter.fromPrefs(ctx) }

        // With battery saving on for Batbloom, many phones close it mid-session. The session is recovered either way,
        // but it's better not to be closed at all. One hint at a time: this matters more than leave detection.
        val resumed = rememberResumeCount()
        val runsFreely = remember(resumed) {
            ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
        }
        val hasUsage = remember(resumed) { Device.hasUsageAccess(ctx) }
        Spacer(Modifier.height(Space.s))
        when {
            !runsFreely -> SetupHint("Your phone may close Batbloom during a session.", "Fix") { askToRunFreely(ctx) }
            !hasUsage -> SetupHint("Leave detection is off.", "Turn on") { explainUsage = true }
        }
    }

    if (pickWhat) FocusOnDialog { pickWhat = false }
    if (addPast) AddPastSessionDialog { addPast = false }
    if (pickPlant) PlantDialog { pickPlant = false }
    if (editPlan) AlertDialog(
        onDismissRequest = { editPlan = false },
        confirmButton = { TextButton({ editPlan = false }) { Text("Done") } },
        title = { Text("Pomodoro") },
        text = {
            Column {
                Stepper("Focus", plan.focusMinutes, 10, 60, 5, "min") { prefs.setPlan(plan.copy(focusMinutes = it)) }
                Stepper("Short break", plan.shortBreak, 1, 15, 1, "min") { prefs.setPlan(plan.copy(shortBreak = it)) }
                Stepper("Long break", plan.longBreak, 5, 40, 5, "min") { prefs.setPlan(plan.copy(longBreak = it)) }
                Stepper("Rounds", plan.rounds, 1, 8, 1, "") { prefs.setPlan(plan.copy(rounds = it)) }
                Text("Total ${Rules.formatMinutes(plan.totalMinutes())}", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        },
    )
    if (explainUsage) AlertDialog(
        onDismissRequest = { explainUsage = false },
        title = { Text("Leave detection") },
        text = {
            Text(
                "To notice when you switch to another app during a session, Batbloom needs Usage access. It only checks which app is on " +
                    "screen while a plant is growing, and that never leaves your phone.",
            )
        },
        confirmButton = {
            TextButton({ explainUsage = false; openSystemScreen(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Open Usage access") }
        },
        dismissButton = { TextButton({ explainUsage = false }) { Text("Not now") } },
    )
}

/** A thin line with a round thumb, in steps of five minutes. */
@Composable
private fun LengthSlider(minutes: Int, onChange: (Int) -> Unit) {
    val slider = androidx.compose.material3.rememberSliderState(
        minutes.toFloat(), (Rules.MAX_MINUTES - Rules.MIN_MINUTES) / 5 - 1,
        Rules.MIN_MINUTES.toFloat()..Rules.MAX_MINUTES.toFloat(),
    )
    // Keep the slider in step when the length changes elsewhere (a widget, a preset).
    androidx.compose.runtime.LaunchedEffect(minutes) { if (slider.value.roundToInt() != minutes) slider.value = minutes.toFloat() }
    Slider(
        slider,
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Length in minutes" },
        onValueChange = { slider.value = it; onChange((it / 5).roundToInt() * 5) },
        thumb = { Box(Modifier.size(28.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape)) },
        track = {
            androidx.compose.material3.SliderDefaults.Track(
                it, Modifier.height(4.dp), drawStopIndicator = null, drawTick = { _, _ -> }, thumbTrackGapSize = 0.dp,
            )
        },
    )
}

/** One quiet line under the button: what isn't set up yet, and the tap that fixes it. */
@Composable
private fun SetupHint(text: String, action: String, onClick: () -> Unit) {
    TextButton(onClick) {
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append("$text ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = Accent, fontWeight = FontWeight.SemiBold)); append(action); pop()
            },
            color = Muted, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center,
        )
    }
}

/** Tag, FMGE subject and custom tags, in one dialog. */
@Composable
internal fun FocusOnDialog(onClose: () -> Unit) {
    val prefs = BatbloomApp.instance.prefs
    val tag by prefs.tag.collectAsState()
    val subject by prefs.subject.collectAsState()
    val custom by prefs.customTags.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Done") } },
        title = { Text("Focusing on") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (Tags.all.filter { it != Tags.CRAVING } + custom).forEach { t -> ChoiceChip(t, tag == t) { prefs.setTag(t) } }
                    ChoiceChip("New tag", false) { adding = true }
                }
                if (adding) Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(text, { text = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("New tag") })
                    TextButton({
                        if (text.isNotBlank()) { prefs.addTag(text); prefs.setTag(text.trim().take(20)) }
                        adding = false; text = ""
                    }) { Text("Add") }
                }
                if (tag == Tags.FMGE) {
                    Text("Subject", color = Muted, fontSize = Type.small, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    Column(Modifier.selectableGroup()) { Tags.fmgeSubjects.forEach { s -> ChoiceRow(s, s == subject, inset = 0.dp) { prefs.setSubject(s) } } }
                }
            }
        },
    )
}

@Composable
private fun PlantDialog(onClose: () -> Unit) {
    val app = BatbloomApp.instance
    val owned by app.repo.unlocked.collectAsState(setOf("moonflower"))
    val blooms by app.repo.bloomCount.collectAsState(0)
    val plant by app.prefs.selectedPlant.collectAsState()
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("Close") } },
        title = { Text("Plant") },
        text = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PlantCatalog.all.forEach { p ->
                    val have = p.id in owned
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(76.dp).then(if (have) Modifier.clickable { app.prefs.setSelectedPlant(p.id); onClose() } else Modifier),
                    ) {
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(Radius.medium)).plantTile()
                                .border(2.dp, if (p.id == plant) Accent else Color.Transparent, RoundedCornerShape(Radius.medium))
                                .graphicsLayer(alpha = if (have) 1f else 0.35f),
                        ) { PlantArt(p, 1f, false, Modifier.fillMaxSize(), animate = false) }
                        Text(
                            when {
                                have -> p.name
                                p.badge != null -> "Finish course"
                                else -> "${blooms}/${p.cost} blooms"
                            },
                            fontSize = Type.caption, maxLines = 2, textAlign = TextAlign.Center, color = Muted,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun Stepper(label: String, value: Int, min: Int, max: Int, step: Int, unit: String, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        IconButton({ onChange((value - step).coerceAtLeast(min)) }, enabled = value > min) { Icon(Lucide.Minus, "Less, $label") }
        Text("$value $unit".trim(), Modifier.widthIn(min = 56.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
        IconButton({ onChange((value + step).coerceAtMost(max)) }, enabled = value < max) { Icon(Lucide.Plus, "More, $label") }
    }
}

@Composable
private fun RunningView(s: State.Running) {
    val ctx = LocalContext.current
    val now = rememberNow() + FocusEngine.clockOffset
    val sw = s.request.stopwatch
    val progress = if (sw) Rules.stopwatchGrowth(now - s.startAt) else Rules.progress(s.startAt, s.endAt, now)
    var confirm by remember { mutableStateOf(false) }
    var clockMode by remember { mutableStateOf(false) }
    if (clockMode) ClockMode(s, onExit = { clockMode = false })
    Page(centred = true) {
        RunningPlant(s)
        Spacer(Modifier.height(Space.l))
        Text(clock(if (sw) now - s.startAt else s.endAt - now), style = MaterialTheme.typography.displayLarge)
        Text(listOfNotNull(s.tag, s.subject).joinToString(" \u00B7 "), color = Muted, textAlign = TextAlign.Center)
        s.round?.let { Text("Round $it of ${s.request.plan?.rounds}", color = Muted) }

        s.warningSeconds?.let {
            Spacer(Modifier.height(Space.m))
            Text(
                "Your plant is wilting. Leave ${s.warningApp ?: "that app"} within $it seconds.",
                color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(Radius.medium)).padding(Space.m),
            )
        }
        Spacer(Modifier.height(Space.xl))
        if (sw) {
            val enough = Rules.stopwatchCounts(now - s.startAt)
            PrimaryButton(if (enough) "Stop and plant it" else "Stop (needs ${Rules.MIN_MINUTES} min)") { FocusEngine.stop(ctx) }
            Spacer(Modifier.height(Space.s))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            TextButton({ clockMode = true }) { Text("Clock mode") }
            TextButton({ confirm = true }) { Text("Give up", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        confirmButton = { TextButton({ confirm = false; FocusEngine.giveUp(ctx) }) { Text("Give up", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Keep going") } },
        title = { Text("Give up?") },
        text = { Text("Your ${PlantCatalog.byId(s.plantId).name} will wilt.") },
    )
}

@Composable
private fun BreakView(s: State.Break) {
    val ctx = LocalContext.current
    val now = rememberNow() + FocusEngine.clockOffset
    Page(centred = true) {
        SkyWithPlant(s.request.plantId, 1f, false)
        Spacer(Modifier.height(Space.l))
        Text(clock(s.endAt - now), style = MaterialTheme.typography.displayLarge)
        Text(if (s.long) "Long break" else "Short break", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(Space.s))
        Text(
            "${s.blooms} bloomed so far. Round ${s.nextRound} of ${s.request.plan?.rounds} starts by itself. Apps are free during the break.",
            textAlign = TextAlign.Center, color = Muted,
        )
        Spacer(Modifier.height(Space.l))
        TextButton({ FocusEngine.giveUp(ctx) }) { Text("End cycle now") }
    }
}

@Composable
private fun ResultView(s: State.Finished) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    androidx.compose.runtime.LaunchedEffect(s) { if (FocusEngine.buzzedFor !== s) { FocusEngine.buzzedFor = s; haptic.performHapticFeedback(if (s.success) androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm else androidx.compose.ui.hapticfeedback.HapticFeedbackType.Reject) } }
    Page(centred = true) {
        val name = PlantCatalog.byId(s.request.plantId).name
        SkyWithPlant(s.request.plantId, 1f, !s.success, burst = s.success)
        Spacer(Modifier.height(Space.l))
        Text(
            when {
                s.rounds != null -> "${s.blooms} of ${s.rounds} rounds bloomed"
                s.success -> "Your $name bloomed"
                else -> "Your $name wilted"
            },
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Space.s))
        val detail = when {
            s.reason == null -> "${s.minutes} min of ${listOfNotNull(s.request.tag, s.request.subject).joinToString(" · ")}"
            s.reason == "gave up" -> "You gave up. A shorter session next time?"
            s.reason == "too short" -> "Stopped before ${Rules.MIN_MINUTES} minutes, so nothing was planted this time."
            s.reason == "interrupted" -> "The session was interrupted."
            s.reason == "closed" && s.success -> "Batbloom was closed during the session, so the ${s.minutes} minutes you'd focused were kept."
            s.reason == "closed" -> "Batbloom was closed before the session reached ${Rules.MIN_MINUTES} minutes, so nothing was planted this time."
            else -> "You opened ${s.reason}. If you need it while focusing, add it to the allowed apps in Settings."
        }
        Text(detail, color = Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.xl))
        PrimaryButton("Done") { FocusEngine.dismiss() }
    }
}


/** The launcher icon, drawn in the app (its adaptive layers, cropped to a circle). */
@Composable
fun AppLogo(sizeDp: Int) {
    Box(Modifier.size(sizeDp.dp).clip(androidx.compose.foundation.shape.CircleShape)) {
        val m = Modifier.fillMaxSize().graphicsLayer(scaleX = 1.5f, scaleY = 1.5f)
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.malluwayne.batbloom.R.drawable.ic_launcher_background), null, m)
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.malluwayne.batbloom.R.drawable.ic_launcher_foreground), null, m)
    }
}


/**
 * Clock mode: black, dim, always-on screen with the timer, like an always-on display. The text drifts a little every
 * minute so the screen doesn't burn in. Tap anywhere to leave. The session keeps running either way.
 */
@Composable
private fun ClockMode(s: State.Running, onExit: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onExit,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.DisposableEffect(Unit) {
            val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            view.keepScreenOn = true
            window?.let { w ->
                w.attributes = w.attributes.apply { screenBrightness = 0.05f }
                androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
                    hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
            onDispose { view.keepScreenOn = false }
        }
        val now = rememberNow() + FocusEngine.clockOffset
        val sw = s.request.stopwatch
        val minute = (now / 60_000).toInt()
        val dx = ((minute * 37) % 61 - 30).dp
        val dy = ((minute * 53) % 121 - 60).dp
        val endsAt = remember(s.endAt) { java.time.format.DateTimeFormatter.ofPattern("h:mm a").format(java.time.Instant.ofEpochMilli(s.endAt).atZone(ZoneId.systemDefault())) }
        Box(
            Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onExit),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.offset(dx, dy)) {
                Box(Modifier.size(90.dp).graphicsLayer(alpha = 0.55f)) {
                    PlantArt(PlantCatalog.byId(s.plantId), if (sw) Rules.stopwatchGrowth(now - s.startAt) else Rules.progress(s.startAt, s.endAt, now), false, Modifier.fillMaxSize(), animate = false)
                }
                Text(
                    clock(if (sw) now - s.startAt else s.endAt - now),
                    color = Color(0xFFBDBDC8), fontSize = Type.display, fontWeight = FontWeight.Light,
                )
                Text(
                    listOfNotNull(s.tag, s.subject).joinToString(" \u00B7 ") + if (sw) "" else "  \u00B7  ends $endsAt",
                    color = Color(0xFF6E6E7A), fontSize = Type.small,
                )
            }
        }
    }
}

/** The growing plant on the session screen, on its own slow clock so the 1-second timer doesn't redraw it. */
@Composable
private fun RunningPlant(s: State.Running) {
    val now = rememberNow(10_000) + FocusEngine.clockOffset
    val g = if (s.request.stopwatch) Rules.stopwatchGrowth(now - s.startAt) else Rules.progress(s.startAt, s.endAt, now)
    SkyWithPlant(s.plantId, g, false)
}
