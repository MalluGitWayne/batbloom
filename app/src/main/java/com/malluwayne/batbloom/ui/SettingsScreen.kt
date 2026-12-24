package com.malluwayne.batbloom.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.Nav
import com.malluwayne.batbloom.Shortcuts
import com.malluwayne.batbloom.focus.Device
import com.malluwayne.batbloom.focus.Dnd
import com.malluwayne.batbloom.guard.Reminders
import com.malluwayne.batbloom.meds.MedAlarms
import com.malluwayne.batbloom.update.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings: a short list. Each line opens its own page. */
@Composable
fun SettingsScreen(modifier: Modifier) {
    val page by Nav.settingsPage.collectAsState()
    val back = { Nav.settingsPage.value = null }
    when (page) {
        SettingsPage.Appearance -> AppearancePage(modifier, back)
        SettingsPage.Focus -> FocusPage(modifier, back)
        SettingsPage.Tabs -> TabsPage(modifier, back)
        SettingsPage.Home -> HomePage(modifier, back)
        SettingsPage.Permissions -> PermissionsPage(modifier, back)
        SettingsPage.Backup -> BackupPage(modifier, back)
        SettingsPage.Updates -> UpdatesPage(modifier, back)
        null -> SettingsList(modifier) { Nav.settingsPage.value = it }
    }
}

enum class SettingsPage { Appearance, Focus, Tabs, Home, Permissions, Backup, Updates }

@Composable
private fun SettingsList(modifier: Modifier, open: (SettingsPage) -> Unit) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val ctx = LocalContext.current
    // Re-checked when you come back from Android's settings.
    val now = rememberResumeCount()
    val access = remember(now) { Access.of(ctx) }
    val dndOn = remember(now) { Dnd.enabled(ctx) && Dnd.hasAccess(ctx) }
    val allowed by app.repo.allowedApps.collectAsState(emptySet())
    val mode by prefs.theme.collectAsState()
    val examTab by prefs.examTab.collectAsState()
    val quitTab by prefs.quitTab.collectAsState()
    val medsTab by prefs.medsTab.collectAsState()
    val homeOrder by prefs.homeOrder.collectAsState()
    val homeHidden by prefs.homeHidden.collectAsState()

    SubPage("Settings", "Home", modifier, onBack = { Nav.tab.value = TabIds.HOME }) {
        Group {
            NavRow("Appearance", value = mode.label, icon = Lucide.Moon) { open(SettingsPage.Appearance) }
            RowLine()
            NavRow(
                "Focus", listOfNotNull(
                    if (allowed.isEmpty()) "No allowed apps" else "${allowed.size} allowed app${if (allowed.size == 1) "" else "s"}",
                    if (dndOn) "Do Not Disturb on" else null,
                ).joinToString(" · "), icon = Lucide.Timer,
            ) { open(SettingsPage.Focus) }
            RowLine()
            NavRow(
                "Tabs", listOfNotNull("Exam".takeIf { examTab }, "Quit".takeIf { quitTab }, "Meds".takeIf { medsTab })
                    .joinToString(", ").ifBlank { "Only Home and Focus" }, icon = Lucide.Rows,
            ) { open(SettingsPage.Tabs) }
            RowLine()
            NavRow(
                "Home", HomeCards.ordered(homeOrder).filter { it !in homeHidden }
                    .joinToString(", ") { id -> HomeCards.all.first { it.first == id }.second }.ifBlank { "Focus only" }, icon = Lucide.House,
            ) { open(SettingsPage.Home) }
        }
        Group {
            NavRow(
                "Permissions", if (access.toFix == 0) "All set" else "${access.toFix} to fix", icon = Lucide.Lock,
                subtitleColor = if (access.toFix == 0) Muted else Late,
            ) { open(SettingsPage.Permissions) }
            RowLine()
            val (backup, failed) = remember(now) { backupSummary(ctx) }
            NavRow("Backup", backup, icon = Lucide.Save, subtitleColor = if (failed) MaterialTheme.colorScheme.error else Muted) { open(SettingsPage.Backup) }
            RowLine()
            val version = Updates.appVersion(ctx)
            NavRow("Updates", Updates.known?.let { "Batbloom $it is available" } ?: "Version $version", icon = Lucide.Refresh) { open(SettingsPage.Updates) }
        }
        Text(
            "Data stays on this phone. Not a substitute for medical advice.",
            Modifier.fillMaxWidth(), color = Muted, fontSize = Type.small, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AppearancePage(modifier: Modifier, onBack: () -> Unit) = SubPage("Appearance", "Settings", modifier, onBack = onBack) {
    val prefs = BatbloomApp.instance.prefs
    val mode by prefs.theme.collectAsState()
    Group(Modifier.selectableGroup()) {
        ThemeMode.entries.forEachIndexed { i, m -> if (i > 0) RowLine(); ChoiceRow(m.label, mode == m) { prefs.setTheme(m) } }
    }
    Note("System follows your phone's light or dark setting.")
}

@Composable
private fun FocusPage(modifier: Modifier, onBack: () -> Unit) {
    val app = BatbloomApp.instance
    val prefs = app.prefs
    val ctx = LocalContext.current
    val now = rememberResumeCount()
    val allowed by app.repo.allowedApps.collectAsState(emptySet())
    val custom by prefs.customTags.collectAsState()
    val weekly by prefs.weekly.collectAsState()
    var showApps by remember { mutableStateOf(false) }
    SubPage("Focus", "Settings", modifier, onBack = onBack) {
        Group {
            NavRow("Allowed apps", "Can be used during a session", if (allowed.isEmpty()) "None" else "${allowed.size}") { showApps = true }
            RowLine()
            DndRow(now)
            RowLine()
            SwitchRow("Weekly summary", "Sundays at 7 PM: focus, doses and cravings against last week", weekly) {
                prefs.setWeekly(it); Reminders.scheduleAll(ctx)
            }
        }
        if (custom.isNotEmpty()) {
            SectionTitle("Your tags")
            Group {
                custom.forEachIndexed { i, t ->
                    if (i > 0) RowLine()
                    Row(Modifier.fillMaxWidth().padding(start = Space.m, end = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                        Text(t, Modifier.weight(1f))
                        IconButton({
                            val was = prefs.tag.value
                            prefs.removeTag(t)
                            Notice.show("$t removed") { prefs.addTag(t); prefs.setTag(was) }
                        }) { Icon(Lucide.Close, "Remove $t", tint = Muted) }
                    }
                }
            }
        }
    }
    if (showApps) AllowListDialog(allowed) { showApps = false }
}

@Composable
private fun TabsPage(modifier: Modifier, onBack: () -> Unit) = SubPage("Tabs", "Settings", modifier, onBack = onBack) {
    val prefs = BatbloomApp.instance.prefs
    val ctx = LocalContext.current
    val examTab by prefs.examTab.collectAsState()
    val quitTab by prefs.quitTab.collectAsState()
    val medsTab by prefs.medsTab.collectAsState()
    Group {
        SwitchRow("Exam", if (examTab) "FMGE countdown, subjects, questions and mock tests" else "Hidden. The daily study reminder is paused.", examTab) {
            prefs.setExamTab(it); Shortcuts.update(ctx); Reminders.scheduleAll(ctx)
        }
        RowLine()
        SwitchRow("Quit", if (quitTab) "Smoke-free timer, savings and milestones" else "Hidden. Milestone notifications are paused.", quitTab) {
            prefs.setQuitTab(it); Shortcuts.update(ctx); Reminders.scheduleMilestone(ctx)
        }
        RowLine()
        SwitchRow("Meds", if (medsTab) "Your medications and the varenicline course" else "Hidden. Reminders for medications you added are paused.", medsTab) {
            prefs.setMedsTab(it); Shortcuts.update(ctx)
            BatbloomApp.instance.appScope.launch { MedAlarms.scheduleNext(ctx) }
        }
    }
}

@Composable
private fun HomePage(modifier: Modifier, onBack: () -> Unit) = SubPage("Home", "Settings", modifier, onBack = onBack) {
    val prefs = BatbloomApp.instance.prefs
    val order by prefs.homeOrder.collectAsState()
    val hidden by prefs.homeHidden.collectAsState()
    val ids = HomeCards.ordered(order)
    Note("What Home shows under your focus time, and in which order.")
    Group {
        ids.forEachIndexed { i, id ->
            val name = HomeCards.all.first { it.first == id }.second
            if (i > 0) RowLine()
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = Space.m, end = Space.m), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f))
                IconButton({ prefs.setHomeOrder(HomeCards.move(ids, i, -1)) }, enabled = i > 0) { Icon(Lucide.Up, "Move $name up") }
                IconButton({ prefs.setHomeOrder(HomeCards.move(ids, i, 1)) }, enabled = i < ids.lastIndex) { Icon(Lucide.Down, "Move $name down") }
                Switch(id !in hidden, { on -> prefs.setHomeHidden(if (on) hidden - id else hidden + id) }, Modifier.semantics { contentDescription = "Show $name" })
            }
        }
    }
}

/** What Batbloom has been allowed to do on this phone. */
private data class Access(val usage: Boolean, val notifications: Boolean, val background: Boolean) {
    val toFix get() = listOf(usage, notifications, background).count { !it }

    companion object {
        fun of(ctx: Context) = Access(
            Device.hasUsageAccess(ctx),
            Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName),
        )
    }
}

@Composable
private fun PermissionsPage(modifier: Modifier, onBack: () -> Unit) = SubPage("Permissions", "Settings", modifier, onBack = onBack) {
    val ctx = LocalContext.current
    val now = rememberResumeCount()
    val access = remember(now) { Access.of(ctx) }
    Group {
        AccessRow("Usage access", "Notices when you leave during a session", access.usage) { openSystemScreen(ctx, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        RowLine()
        AccessRow("Notifications", "The timer, reminders and milestones", access.notifications) {
            openSystemScreen(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
        RowLine()
        AccessRow("Run in the background", "Keeps reminders on time", access.background) { askToRunFreely(ctx) }
        RowLine()
        NavRow("App info", "Android's own page for Batbloom") {
            openSystemScreen(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:${ctx.packageName}").toUri()))
        }
    }
    batteryTip()?.let { Note(it) }
}

/** A permission: "On", or a button-like line that opens the place to allow it. */
@Composable
private fun AccessRow(title: String, why: String, on: Boolean, onFix: () -> Unit) =
    if (on) NavRow(title, why, "On", onClick = null) else NavRow(title, why, "Allow", subtitleColor = Late, onClick = onFix)

/** Do Not Disturb during sessions. Needs Android's "Do Not Disturb access" once; [now] re-checks it on return. */
@Composable
private fun DndRow(now: Long) {
    val ctx = LocalContext.current
    val access = remember(now) { Dnd.hasAccess(ctx) }
    var on by remember { mutableStateOf(Dnd.enabled(ctx)) }
    val ask = { openSystemScreen(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
    SwitchRow(
        "Do Not Disturb while focusing",
        if (on && !access) "Needs Do Not Disturb access" else "Silences notifications. Medication reminders and alarms still come.",
        on && access,
    ) {
        on = it; Dnd.setEnabled(ctx, it)
        if (it && !access) ask()
    }
    if (on && !access) ActionRow("Allow access") { ask() }
}

private data class AppRow(val pkg: String, val label: String, val icon: ImageBitmap?)

@Composable
private fun AllowListDialog(allowed: Set<String>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = BatbloomApp.instance.repo
    var apps by remember { mutableStateOf<List<AppRow>?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launch, 0)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != ctx.packageName }
                .map { ai ->
                    AppRow(
                        ai.packageName, pm.getApplicationLabel(ai).toString(),
                        runCatching { pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap() }.getOrNull(),
                    )
                }
                .sortedBy { it.label.lowercase() }
        }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(Space.m), verticalArrangement = Arrangement.spacedBy(Space.s)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Allowed apps", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClose) { Text("Done") }
                }
                Note("Use these during a session without the plant wilting: a dictionary, your notes, a PDF reader.")
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search") }, singleLine = true)
                val list = apps
                if (list == null) Text("Loading apps…", color = Muted)
                else LazyColumn {
                    val shown = list.filter { query.isBlank() || it.label.contains(query, true) }
                        .sortedByDescending { it.pkg in allowed }
                    items(shown, key = { it.pkg }) { a ->
                        val on = a.pkg in allowed
                        Row(
                            Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { scope.launch { com.malluwayne.batbloom.Trouble.guard(BatbloomApp.instance, null) { repo.setAllowed(a.pkg, it) } } }.heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            a.icon?.let { Image(it, null, Modifier.size(36.dp)) }
                            Text(a.label, Modifier.weight(1f).padding(start = 12.dp))
                            Checkbox(on, null)
                        }
                    }
                }
            }
        }
    }
}
