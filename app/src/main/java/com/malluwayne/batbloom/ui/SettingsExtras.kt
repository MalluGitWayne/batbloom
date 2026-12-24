package com.malluwayne.batbloom.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.data.AutoBackup
import com.malluwayne.batbloom.data.Backup
import com.malluwayne.batbloom.guard.Reminders
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One line about the backups for the Settings list, and whether the last one failed. */
fun backupSummary(ctx: android.content.Context): Pair<String, Boolean> {
    val auto = AutoBackup
    val on = auto.enabled(ctx)
    val last = auto.lastMs(ctx)
    return when {
        on && auto.lastError(ctx) != null -> "Last backup failed" to true
        on && last > 0 -> "Weekly, last on ${DateTimeFormatter.ofPattern("d MMM").format(java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()))}" to false
        on -> "Weekly" to false
        else -> "Only when you save one" to false
    }
}

@Composable
fun BackupPage(modifier: Modifier, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = BatbloomApp.instance
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) } // what is being done now; one thing at a time
    fun work(what: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = what; message = null
        scope.launch { try { block() } finally { busy = null } }
    }
    var restoring by remember { mutableStateOf(false) }
    val undoAt = remember { Backup.undoFile(ctx).lastModified() }
    var pendingRestore by remember { mutableStateOf<com.malluwayne.batbloom.data.BackupData?>(null) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        work("Saving…") {
            runCatching {
                withContext(Dispatchers.IO) {
                    val json = Backup.toJson(Backup.collect(ctx, app.db))
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toByteArray()) }
                }
            }.onSuccess { Notice.show("Backup saved") }.onFailure { message = "The backup couldn't be saved there. Try another folder." }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        work("Opening…") {
            runCatching {
                withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { Backup.fromJson(it.readBytes().decodeToString()) } }
            }.onSuccess { pendingRestore = it }.onFailure { message = (it as? Backup.BadBackup)?.message ?: "That file couldn't be opened." }
        }
    }

    var undoing by remember { mutableStateOf(false) }

    // Automatic weekly backup
    val auto = AutoBackup
    var fromFolder by remember { mutableStateOf<String?>(null) } // the file offered because the app is empty
    var autoOn by remember { mutableStateOf(auto.enabled(ctx)) }
    var folderName by remember { mutableStateOf(auto.folderName(ctx)) }
    var last by remember { androidx.compose.runtime.mutableLongStateOf(auto.lastMs(ctx)) }
    var autoError by remember { mutableStateOf(auto.lastError(ctx)) }
    val runNow: () -> Unit = {
        work("Backing up…") {
            val done = withContext(Dispatchers.IO) { auto.runNow(ctx) }
            if (done == AutoBackup.Outcome.Saved) Notice.show("Backed up")
            last = auto.lastMs(ctx); autoError = auto.lastError(ctx)
            // A new install pointed at the folder of the old one: bring the data back rather than back up nothing.
            if (done == AutoBackup.Outcome.NothingToSave) runCatching { withContext(Dispatchers.IO) { auto.newest(ctx) } }
                .onSuccess { (name, b) -> fromFolder = name; pendingRestore = b }
                .onFailure { message = (it as? Backup.BadBackup)?.message ?: "The backup in this folder couldn't be opened." }
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        auto.setFolder(ctx, uri)
        autoOn = true
        folderName = auto.folderName(ctx)
        Reminders.scheduleAll(ctx)
        runNow()
    }
    // Share, then Drive (or mail, a chat): Android can't hand Drive over as a folder for the weekly backup.
    val share: () -> Unit = {
        work("Getting it ready…") {
            runCatching {
                val file = withContext(Dispatchers.IO) {
                    val dir = java.io.File(ctx.cacheDir, "shared").apply { mkdirs() }
                    java.io.File(dir, "batbloom-backup-${LocalDate.now()}.json").apply { writeText(Backup.toJson(Backup.collect(ctx, app.db))) }
                }
                val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.share", file)
                ctx.startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("application/json")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    "Save the backup to…",
                ))
            }.onFailure { message = "The backup couldn't be shared. Try Save to a file." }
        }
    }

    SubPage("Backup", "Settings", modifier, onBack = onBack) {
        Group {
            val fmt = remember { DateTimeFormatter.ofPattern("EEE d MMM, h:mm a") }
            SwitchRow(
                "Weekly backup",
                when {
                    !autoOn -> "Saves a copy to a folder you choose"
                    last > 0 -> "Last on ${fmt.format(java.time.Instant.ofEpochMilli(last).atZone(java.time.ZoneId.systemDefault()))}"
                    else -> "No backup yet"
                },
                autoOn,
            ) { on ->
                if (on && auto.folder(ctx) == null) pickFolder.launch(null)
                else { auto.setEnabled(ctx, on); autoOn = on; Reminders.scheduleAll(ctx) }
            }
            if (autoOn) {
                RowLine()
                ValueRow("Folder", folderName ?: "Choose") { pickFolder.launch(null) }
                RowLine()
                ActionRow("Back up now", busy == null, runNow)
            }
        }
        autoError?.takeIf { autoOn }?.let { Note(it, MaterialTheme.colorScheme.error) }
        SectionTitle("Your own copy")
        Group {
            ActionRow("Save to a file", busy == null) { save.launch("batbloom-backup-${LocalDate.now()}.json") }
            RowLine()
            ActionRow("Share", busy == null, share)
            RowLine()
            ActionRow("Restore from a file", busy == null) { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
            if (undoAt > 0) {
                RowLine()
                ActionRow("Undo the last restore", busy == null) {
                    work("Opening…") {
                        runCatching { withContext(Dispatchers.IO) { Backup.fromJson(Backup.undoFile(ctx).readText()) } }
                            .onSuccess { undoing = true; pendingRestore = it }.onFailure { message = "The earlier data couldn't be opened." }
                    }
                }
            }
        }
        Note("To keep a copy in Google Drive, tap Share and pick Drive.")
        (busy ?: message)?.let { Note(it, if (busy == null) MaterialTheme.colorScheme.error else Muted) }
    }

    // Covers everything, Back included, until the app restarts.
    if (restoring) AlertDialog(onDismissRequest = {}, confirmButton = {}, title = { Text("Restoring…") }, text = { Text("Batbloom restarts in a moment.") })
    pendingRestore?.let { b ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null; undoing = false; fromFolder = null },
            title = { Text(if (undoing) "Undo the last restore?" else if (fromFolder != null) "Restore your backup?" else "Restore this backup?") },
            text = {
                val at = remember { DateTimeFormatter.ofPattern("d MMM, h:mm a").format(java.time.Instant.ofEpochMilli(undoAt).atZone(java.time.ZoneId.systemDefault())) }
                Text(
                    (if (undoing) "Batbloom goes back to how it was on $at, before the restore. " else "") +
                        (fromFolder?.let { "Batbloom has no data yet, and this folder has a backup: $it. Nothing was written to the folder. " } ?: "") +
                        "It has ${plural(b.sessions.size, "session")}, ${plural(b.meds.size, "medication")} and ${plural(b.doses.size + b.medLogs.size, "dose entry", "dose entries")}. " +
                        "It replaces everything in Batbloom now, then Batbloom restarts. You can undo this here afterwards.",
                )
            },
            confirmButton = {
                TextButton({
                    if (busy != null || restoring) return@TextButton
                    pendingRestore = null; undoing = false; fromFolder = null
                    // The session in progress lives outside the database and would be written into the restored data
                    // under an id that may belong to another session there.
                    if (com.malluwayne.batbloom.focus.FocusEngine.isActive || com.malluwayne.batbloom.focus.LiveSessions.load(ctx) != null) {
                        message = "A focus session is running. Finish or give it up first, then restore."
                        return@TextButton
                    }
                    // Not tied to this page: leaving it must not stop a restore halfway, or skip the restart after it.
                    restoring = true; message = null
                    app.appScope.launch {
                        runCatching { Backup.restore(app, app.db, b) }
                            .onSuccess { restartApp(app) }
                            .onFailure {
                                val said = (it as? Backup.BadBackup)?.message ?: "This backup couldn't be restored. Nothing was changed."
                                if (scope.isActive) message = said else Notice.show(said)
                                restoring = false
                            }
                    }
                }) { Text("Replace and restart") }
            },
            dismissButton = { TextButton({ pendingRestore = null; undoing = false; fromFolder = null }) { Text("Cancel") } },
        )
    }
}

private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

private fun restartApp(ctx: android.content.Context) {
    val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    ctx.startActivity(i)
    Runtime.getRuntime().exit(0)
}

/**
 * Opens a system screen. Some phones (Android Go, some makers' builds) don't have every one: then the app's own
 * info page opens instead, or a short note says so, rather than the app crashing.
 */
fun openSystemScreen(ctx: android.content.Context, intent: Intent) {
    if (runCatching { ctx.startActivity(intent) }.isSuccess) return
    val info = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:${ctx.packageName}").toUri())
    if (runCatching { ctx.startActivity(info) }.isSuccess) return
    android.widget.Toast.makeText(ctx, "This phone doesn't have that settings screen", android.widget.Toast.LENGTH_LONG).show()
}

/** Opens Android's "let this app run in the background" prompt. */
@SuppressLint("BatteryLife")
fun askToRunFreely(ctx: android.content.Context) {
    runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, ("package:${ctx.packageName}").toUri())) }
}

/** Some phone makers stop apps in the background in their own way: where to change that, or null. */
fun batteryTip(): String? {
    val maker = Build.MANUFACTURER.lowercase()
    return when {
        listOf("oneplus", "oppo", "realme").any { it in maker } ->
            "On ${Build.MANUFACTURER}: App info › Battery › allow background activity and auto-launch, and lock Batbloom in Recents."
        listOf("xiaomi", "redmi", "poco").any { it in maker } -> "On Xiaomi: App info › Autostart on, and Battery saver › No restrictions."
        listOf("samsung").any { it in maker } -> "On Samsung: Battery › Background usage limits › add Batbloom to Never sleeping apps."
        listOf("vivo", "iqoo").any { it in maker } -> "On vivo: allow Autostart and High background power consumption for Batbloom."
        else -> null
    }
}
