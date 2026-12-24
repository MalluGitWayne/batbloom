package com.malluwayne.batbloom

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import com.malluwayne.batbloom.data.Tags
import com.malluwayne.batbloom.focus.FocusEngine
import com.malluwayne.batbloom.ui.BatbloomTheme
import com.malluwayne.batbloom.ui.FocusScreen
import com.malluwayne.batbloom.ui.GardenTab
import com.malluwayne.batbloom.ui.InstallConfirmLauncher
import com.malluwayne.batbloom.ui.QuitScreen
import com.malluwayne.batbloom.ui.SettingsScreen
import com.malluwayne.batbloom.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val mode by BatbloomApp.instance.prefs.theme.collectAsState()
            val palette = com.malluwayne.batbloom.ui.resolvePalette(mode)
            androidx.compose.runtime.LaunchedEffect(palette.isLight) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (palette.isLight) androidx.activity.SystemBarStyle.light(t, t) else androidx.activity.SystemBarStyle.dark(t)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            BatbloomTheme(palette) { AppRoot() }
        }
        Updates.load(this)
        lifecycleScope.launch { Trouble.guard(applicationContext, null) { Updates.dailyCheck(applicationContext) } }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { Trouble.guard(applicationContext, Trouble.BACKUP) { com.malluwayne.batbloom.data.AutoBackup.runIfDue(applicationContext) } }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            Trouble.guard(applicationContext, Trouble.REMINDER) { com.malluwayne.batbloom.quit.DoseAlarms.remindAndSetNext(applicationContext) }
            Trouble.guard(applicationContext, Trouble.REMINDER) { com.malluwayne.batbloom.meds.MedAlarms.scheduleNext(applicationContext) }
        }
        // Closed mid-session and reopened within a few minutes: the session carries on.
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            Trouble.guard(applicationContext, Trouble.SESSION) { com.malluwayne.batbloom.focus.LiveSessions.settle(applicationContext, canResume = true) }
        }
        // Only a fresh launch acts on its intent. When Android rebuilds the activity (after the app was closed in
        // the background) or it's reopened from Recents, the old "start focus" intent comes back: ignore it.
        val fromHistory = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !fromHistory) handle(intent)
    }

    override fun onResume() {
        super.onResume()
        Today.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        // Each launch intent is handled once (not again when the screen rotates). It's marked with an extra rather
        // than by clearing its action, so the intent still matches the one that started the activity.
        if (intent == null || intent.getBooleanExtra(HANDLED, false)) return
        // Tell Android which shortcut was used, so the launcher can rank them.
        when (intent.action) { ACTION_FOCUS -> "focus"; ACTION_BREATHE -> "breathe"; ACTION_MEDS -> "dose"; else -> null }
            ?.let { androidx.core.content.pm.ShortcutManagerCompat.reportShortcutUsed(this, it) }
        when (intent.action) {
            // Another app can send this too (launchers must be able to open the activity), so starting a session
            // takes Batbloom's own mark; without it only the Focus tab opens.
            ACTION_FOCUS -> if (LaunchMark.isOurs(this, intent)) Starter.fromPrefs(this)
            ACTION_QUIT -> Nav.openFresh(2)
            ACTION_OPEN -> Nav.tab.value = Tab.Home.ordinal
            ACTION_STATS -> { Nav.tab.value = 1; Nav.garden.value = 1 }
            ACTION_AWARDS -> { Nav.tab.value = 1; Nav.garden.value = 2 }
            // The list of doses, even if another page of the Meds tab was left open.
            ACTION_MEDS -> Nav.openFresh(3)
            ACTION_BREATHE -> { Nav.openFresh(Tab.Quit.ordinal); Nav.breathe.value = true }
            ACTION_SETTINGS -> { Nav.settingsPage.value = null; Nav.tab.value = Tab.Settings.ordinal }
            ACTION_OPEN_FOCUS -> Nav.tab.value = Tab.Focus.ordinal
            ACTION_FMGE -> {
                val p = BatbloomApp.instance.prefs
                p.setTag(Tags.FMGE)
                intent.getStringExtra(EXTRA_SUBJECT)?.takeIf { it in Tags.fmgeSubjects }?.let { p.setSubject(it) }
                Nav.tab.value = 0
            }
        }
        if (intent.action == ACTION_FOCUS) Nav.tab.value = 0
        intent.putExtra(HANDLED, true)
    }

    companion object {
        const val ACTION_OPEN = "batbloom.OPEN"
        const val ACTION_FOCUS = "batbloom.FOCUS"
        const val ACTION_QUIT = "batbloom.QUIT"
        const val ACTION_FMGE = "batbloom.FMGE"
        const val ACTION_STATS = "batbloom.STATS"
        const val ACTION_AWARDS = "batbloom.AWARDS"
        const val ACTION_MEDS = "batbloom.MEDS"
        const val ACTION_BREATHE = "batbloom.BREATHE"
        const val ACTION_OPEN_FOCUS = "batbloom.OPEN_FOCUS"
        const val ACTION_SETTINGS = "batbloom.SETTINGS"
        const val EXTRA_SUBJECT = "subject"
        private const val HANDLED = "batbloom.handled"
    }
}

/**
 * A random value, made once per install, that Batbloom's own shortcut, widget and tile carry when they ask to start a
 * session. Kept out of the settings file, so it isn't in backups.
 */
object LaunchMark {
    private const val EXTRA = "batbloom.mark"

    @Synchronized private fun mark(c: Context): String {
        val sp = c.getSharedPreferences("launch", Context.MODE_PRIVATE)
        return sp.getString("mark", null) ?: java.util.UUID.randomUUID().toString().also { sp.edit(commit = true) { putString("mark", it) } }
    }

    fun add(c: Context, i: Intent): Intent = if (i.action == MainActivity.ACTION_FOCUS) i.putExtra(EXTRA, mark(c)) else i
    fun isOurs(c: Context, i: Intent): Boolean = i.getStringExtra(EXTRA) == mark(c)
}

/** Starts sessions from the saved choices (Focus button, widget). */
object Starter {
    fun fromPrefs(context: Context) {
        val p = BatbloomApp.instance.prefs
        val tag = p.tag.value
        Nav.wantNotifications(context)
        FocusEngine.start(
            context,
            FocusEngine.Request(
                minutes = p.minutes.value,
                tag = tag,
                subject = if (tag == Tags.FMGE) p.subject.value else null,
                plantId = p.selectedPlant.value,
                plan = if (p.pomodoro.value && !p.stopwatch.value) p.plan.value else null,
                stopwatch = p.stopwatch.value,
            ),
        )
    }

    /** Starts a session and shows it: one tap from Home or Exam. */
    fun startAndShow(context: Context) {
        fromPrefs(context)
        Nav.tab.value = 0
    }

    /** What "Start" starts, in a few words: "25 min · Anatomy". */
    fun label(minutes: Int, tag: String, subject: String, pomodoro: Boolean, stopwatch: Boolean, plan: com.malluwayne.batbloom.focus.PomodoroPlan): String {
        val length = if (stopwatch) "Stopwatch" else if (pomodoro) "${plan.rounds} \u00D7 ${plan.focusMinutes} min" else "$minutes min"
        return "$length \u00B7 " + if (tag == Tags.FMGE) subject.ifBlank { tag } else tag
    }
}

/** Which tab is showing. Widgets and notifications switch tabs through this. */
object Nav {
    val tab = MutableStateFlow(lastTab())
    private fun places() = BatbloomApp.instance.getSharedPreferences("nav", Context.MODE_PRIVATE)
    /** The app opens on the tab you left it on (Home the first time, and instead of Settings). */
    private fun lastTab(): Int = places().getInt("tab", 6)
    fun rememberTab(t: Int) = places().edit { putInt("tab", if (t == 4) 6 else t) }

    /** How often each tab was sent back to its first page; its saved place (open page, filters, scroll) goes with it. */
    val resets = MutableStateFlow<Map<Int, Int>>(emptyMap())

    /** Shows a tab's first page, scrolled to the top: tapping the tab you're on, or arriving from a notification. */
    fun openFresh(t: Int) {
        resets.value = resets.value + (t to (resets.value[t] ?: 0) + 1)
        tab.value = t
    }
    /** The Meds tab's number ([Tab.Meds]). */
    const val MEDS = 3
    /** Inside the Garden tab: 0 = garden, 1 = stats. */
    val garden = MutableStateFlow(0)
    /** The page open inside Settings, or null for its list. */
    val settingsPage = MutableStateFlow<com.malluwayne.batbloom.ui.SettingsPage?>(null)
    /** Opens the craving breathing exercise on the Quit tab (from the shortcut). */
    val breathe = MutableStateFlow(false)

    /** Set when something that needs notifications was just set up; the app then explains and asks once. */
    val askNotifications = MutableStateFlow(false)

    /**
     * Call when the user starts a session, adds a medication or sets up the quit tracker: the first time, if
     * notifications aren't allowed yet, they're asked for with the reason. Never more than once on its own (Settings >
     * Permissions always has the switch).
     */
    fun wantNotifications(c: Context) {
        if (Notify.allowed(c)) return
        val sp = c.getSharedPreferences("asks", Context.MODE_PRIVATE)
        if (sp.getBoolean("notifications", false)) return
        sp.edit { putBoolean("notifications", true) }
        askNotifications.value = true
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Focus("Focus", com.malluwayne.batbloom.ui.Lucide.Timer),
    Garden("Garden", com.malluwayne.batbloom.ui.Lucide.Sprout),
    Quit("Quit", com.malluwayne.batbloom.ui.Lucide.SmokeFree),
    Meds("Meds", com.malluwayne.batbloom.ui.Lucide.Pill),
    Settings("Settings", com.malluwayne.batbloom.ui.Lucide.Settings),
    // Added last so the numbers above (used by notifications and widgets) stay the same.
    Exam("Exam", com.malluwayne.batbloom.ui.Lucide.Book),
    Home("Home", com.malluwayne.batbloom.ui.Lucide.House),
}

/** The order tabs show in the bar. Garden opens from Home and Focus, Settings from the gear on Home. */
private val TabOrder = listOf(Tab.Home, Tab.Focus, Tab.Exam, Tab.Quit, Tab.Meds)

@Composable
private fun AppRoot() {
    val rawTab by Nav.tab.collectAsState()
    val prefs = BatbloomApp.instance.prefs
    val medsTab by prefs.medsTab.collectAsState()
    val quitTab by prefs.quitTab.collectAsState()
    val examTab by prefs.examTab.collectAsState()
    val hidden = buildSet { if (!medsTab) add(Tab.Meds); if (!quitTab) add(Tab.Quit); if (!examTab) add(Tab.Exam) }
    // Tab numbers stay fixed (notifications and widgets use them); a hidden tab falls back to Focus.
    val tab = if (Tab.entries.getOrNull(rawTab)?.let { it in hidden } != false) Tab.Home.ordinal else rawTab
    // Back goes Home first (Garden goes back to where it was opened from: Home).
    BackHandler(enabled = tab != Tab.Home.ordinal) { Nav.tab.value = Tab.Home.ordinal }
    InstallConfirmLauncher()
    NotificationAsk()
    com.malluwayne.batbloom.ui.MissingDatesAsk()
    com.malluwayne.batbloom.ui.AchievementCelebrations()
    // While a plant grows, the Focus tab shows only the session. Back still leads to Home and the other tabs.
    val session by FocusEngine.state.collectAsState()
    val quiet = tab == Tab.Focus.ordinal && session is FocusEngine.State.Running
    androidx.compose.runtime.LaunchedEffect(tab) { Nav.rememberTab(tab) }
    val resets by Nav.resets.collectAsState()
    // Each tab keeps its place (open page, filters, scroll) while you visit another.
    val places = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    Scaffold(
        snackbarHost = { com.malluwayne.batbloom.ui.NoticeHost() },
        bottomBar = {
            // A plain bar a shade off the background; only the chosen tab is in colour.
            if (!quiet) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                TabOrder.filter { it !in hidden }.forEach { t ->
                    val i = t.ordinal
                    NavigationBarItem(
                        selected = tab == i || (t == Tab.Home && (tab == Tab.Settings.ordinal || tab == Tab.Garden.ordinal)),
                        onClick = { if (tab == i) Nav.openFresh(i) else Nav.tab.value = i },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                            selectedIconColor = com.malluwayne.batbloom.ui.Accent, selectedTextColor = com.malluwayne.batbloom.ui.Accent,
                            indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unselectedIconColor = com.malluwayne.batbloom.ui.Muted, unselectedTextColor = com.malluwayne.batbloom.ui.Muted,
                        ),
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        // Six labels share the width: past 115% text they'd touch the edges, so they stop growing there.
                        label = {
                            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                            Text(t.label, maxLines = 1, softWrap = false, fontSize = (12f * minOf(1f, 1.15f / scale)).sp)
                        },
                    )
                }
            }
        },
    ) { pad ->
        // The keyboard covers the tab bar, so only what sticks out above it is added.
        val m = Modifier.padding(pad).consumeWindowInsets(pad).imePadding()
        androidx.compose.animation.Crossfade(tab.coerceIn(0, Tab.entries.size - 1), animationSpec = androidx.compose.animation.core.tween(260), label = "tab") { t ->
            val shown = Tab.entries[t]
            places.SaveableStateProvider("$t-${resets[t] ?: 0}") { when (shown) {
                Tab.Focus -> FocusScreen(m)
                Tab.Garden -> GardenTab(m)
                Tab.Quit -> QuitScreen(m)
                Tab.Meds -> com.malluwayne.batbloom.ui.MedsScreen(m)
                Tab.Settings -> SettingsScreen(m)
                Tab.Exam -> com.malluwayne.batbloom.ui.ExamScreen(m)
                Tab.Home -> com.malluwayne.batbloom.ui.HomeScreen(m)
            } }
        }
    }
}

/** One short explanation, then Android's own prompt. Shown the first time notifications are actually needed. */
@Composable
private fun NotificationAsk() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val ask by Nav.askNotifications.collectAsState()
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && FocusEngine.isActive) runCatching { ctx.startService(Intent(ctx, com.malluwayne.batbloom.focus.FocusService::class.java)) }
    }
    // 2. Reminders that already exist (a restored backup, a quit plan set before this version) need permission too.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val app = BatbloomApp.instance
        // Only things the user set up themselves: an older version came with a quit plan, which doesn't count.
        val has = app.prefs.smokingSetupDone.value ||
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.db.meds().allNow().any { !it.archived } }
        if (has) Nav.wantNotifications(ctx)
    }
    if (!ask) return
    // Before Android 13 there's nothing to ask (wantNotifications never sets the flag there).
    if (Build.VERSION.SDK_INT < 33) return
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { Nav.askNotifications.value = false },
        title = { Text("Allow notifications?") },
        text = { Text("Batbloom uses them for the session timer, dose reminders and milestones. Nothing else.") },
        confirmButton = {
            androidx.compose.material3.TextButton({
                Nav.askNotifications.value = false
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("Continue") }
        },
        dismissButton = { androidx.compose.material3.TextButton({ Nav.askNotifications.value = false }) { Text("Not now") } },
    )
}
