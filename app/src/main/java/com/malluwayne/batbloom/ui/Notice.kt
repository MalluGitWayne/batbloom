package com.malluwayne.batbloom.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.MutableStateFlow

/** A short line at the bottom of the screen saying what just happened, with Undo where it can be taken back. */
object Notice {
    class Message(val text: String, val undo: (() -> Unit)?)

    val current = MutableStateFlow<Message?>(null)

    fun show(text: String, undo: (() -> Unit)? = null) { current.value = Message(text, undo) }
}

@Composable
fun NoticeHost() {
    val host = remember { SnackbarHostState() }
    val message by Notice.current.collectAsState()
    // A new message takes the old one's place.
    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        val r = host.showSnackbar(m.text, if (m.undo != null) "Undo" else null, duration = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short)
        // Cleared first: Undo may show a message of its own.
        Notice.current.compareAndSet(m, null)
        if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
    }
    SnackbarHost(host)
}
