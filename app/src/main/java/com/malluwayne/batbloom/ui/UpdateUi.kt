package com.malluwayne.batbloom.ui

import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.malluwayne.batbloom.update.GITHUB_URL
import com.malluwayne.batbloom.update.Release
import com.malluwayne.batbloom.update.SelfUpdate
import com.malluwayne.batbloom.update.Updates
import kotlinx.coroutines.launch

/** Opens Android's "Update Batbloom?" screen as soon as the installer asks for it. */
@Composable
fun InstallConfirmLauncher() {
    val ctx = LocalContext.current
    val confirm = SelfUpdate.confirm
    LaunchedEffect(confirm) {
        if (confirm != null) {
            runCatching { ctx.startActivity(confirm) }
            SelfUpdate.confirm = null
        }
    }
}

@Composable
fun UpdateBanner(onOpen: () -> Unit) {
    val v = Updates.known ?: return
    Group { NavRow("Update available", "Batbloom $v", onClick = onOpen) }
}

@Composable
fun UpdatesPage(modifier: Modifier, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = remember { Updates.appVersion(ctx) }
    var checking by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<Release?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val state = SelfUpdate.state

    fun check() {
        checking = true
        message = null
        scope.launch {
            val r = Updates.latest()
            checking = false
            if (r == null) message = "Couldn't reach GitHub. Check your connection."
            else {
                Updates.remember(ctx, r)
                release = r
                if (!Updates.isNewer(r.version, current)) message = "You have the latest version."
            }
        }
    }
    LaunchedEffect(Updates.known) { if (Updates.known != null && release == null) check() }

    SubPage("Updates", "Settings", modifier, "Version $current", onBack = onBack) {
        val r = release
        when {
            state is SelfUpdate.State.Downloading -> SectionCard("Downloading") {
                Meter(if (state.total > 0) state.done.toFloat() / state.total else 0f, Accent)
                CardLink({ SelfUpdate.cancel() }) { Text("Cancel") }
            }
            state is SelfUpdate.State.Installing -> SectionCard("Installing") {
                Note("Android may ask you to confirm. If its question went away before you answered, try again.")
                CardLink({ SelfUpdate.cancel() }) { Text("Try again") }
            }
            r != null && Updates.isNewer(r.version, current) -> {
                SectionCard("Batbloom ${r.version} is available") { if (r.notes.isNotBlank()) Note(r.notes.take(600)) }
                if (!SelfUpdate.canInstall(ctx)) PrimaryButton("Allow installing updates") { SelfUpdate.openInstallPermission(ctx) }
                else if (r.apkUrl != null && SelfUpdate.trusted(r.apkUrl)) PrimaryButton("Update to ${r.version}") { SelfUpdate.start(ctx, r.apkUrl, r.version) }
                else PrimaryButton("Open on GitHub") { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, r.pageUrl.toUri())) } }
            }
            else -> Group {
                ActionRow(if (checking) "Checking…" else "Check for updates", !checking) { check() }
                RowLine()
                NavRow("Earlier versions", "On GitHub") { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, ("$GITHUB_URL/releases").toUri())) } }
            }
        }
        (state as? SelfUpdate.State.Failed)?.let { Note(it.message, MaterialTheme.colorScheme.error) }
        message?.let { Note(it) }
    }
}
