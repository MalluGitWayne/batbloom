package com.malluwayne.batbloom.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.MainActivity
import com.malluwayne.batbloom.Notify
import com.malluwayne.batbloom.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * Weekly backup into a folder you pick once (on the phone or a cloud drive). Each run writes
 * batbloom-auto-YYYY-MM-DD.json and keeps the newest [KEEP]. Runs from a weekly alarm, and also when the app opens
 * if a week has passed (so a missed alarm catches up).
 */
object AutoBackup {
    const val KEEP = 4
    const val PREFIX = "batbloom-auto-"
    const val WEEK_MS = 7 * 24 * 3600_000L

    // --- pure parts (unit tested) ---

    fun fileName(day: LocalDate) = "$PREFIX$day.json"

    /**
     * Slack for the daily check: its alarm is inexact, so this week's run can come a little earlier in the day than
     * last week's. Without it the backup would wait a day and drift to every 8 days.
     */
    const val SLACK_MS = 12 * 3600_000L

    /** A backup is due when it's on, a folder is set, and the last one is about a week old (or there is none). */
    fun isDue(enabled: Boolean, hasFolder: Boolean, lastMs: Long, nowMs: Long) =
        enabled && hasFolder && (lastMs <= 0 || nowMs - lastMs >= WEEK_MS - SLACK_MS)

    /** Which of the auto-backup files in the folder to delete so only the newest [keep] remain. */
    fun toDelete(names: List<String>, keep: Int = KEEP): List<String> =
        names.filter { it.startsWith(PREFIX) && it.endsWith(".json") && ".tmp" !in it }.sortedDescending().drop(keep)

    /** Unfinished files from a backup that was cut off; removed once a newer one is safely written. */
    fun leftovers(names: Collection<String>): List<String> = names.filter { it.startsWith(PREFIX) && ".json.tmp" in it }

    /** Tell about a failing automatic backup: once, then again each week it still fails (it's tried every day). */
    fun shouldTell(toldMs: Long, nowMs: Long) = toldMs <= 0 || nowMs - toldMs >= WEEK_MS - SLACK_MS

    // --- Android parts ---

    private const val CHANNEL = "backup"
    private const val NOTIF = 43
    private val lock = Mutex()

    private fun prefs(c: Context) = c.getSharedPreferences("backup", Context.MODE_PRIVATE)

    fun folder(c: Context): Uri? = prefs(c).getString("tree", null)?.let(Uri::parse)
    fun enabled(c: Context) = prefs(c).getBoolean("on", false)
    fun lastMs(c: Context) = prefs(c).getLong("last", 0L)
    fun lastError(c: Context): String? = prefs(c).getString("error", null)

    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit { putBoolean("on", on) }

    /** Saves the picked folder and keeps permission to write there after restarts. */
    fun setFolder(c: Context, tree: Uri) {
        runCatching {
            c.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        prefs(c).edit { putString("tree", tree.toString()).putBoolean("on", true) }
    }

    fun folderName(c: Context): String? {
        val tree = folder(c) ?: return null
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return runCatching {
            c.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
    }

    /** Runs a backup if one is due; returns true if it wrote one. */
    suspend fun runIfDue(c: Context): Boolean = lock.withLock {
        val now = System.currentTimeMillis()
        if (!isDue(enabled(c), folder(c) != null, lastMs(c), now)) return false
        val ok = write(c)
        if (!ok && shouldTell(prefs(c).getLong("told", 0L), now)) {
            prefs(c).edit { putLong("told", now) }
            notifyFailed(c)
        }
        ok
    }

    /** Nobody is looking when the weekly backup runs: without this, a folder that's gone would only show in Settings. */
    private fun notifyFailed(c: Context) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Backup problems", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When the automatic backup can't be saved" },
        )
        val open = PendingIntent.getActivity(
            c, 206, Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = "The weekly backup couldn't be written to your folder. Open Settings › Backup to choose the folder again."
        Notify.post(
            c, NOTIF,
            NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_bloom).setContentTitle("Backup didn't work")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    /** Writes a backup into the folder now and prunes old ones. Returns false (and remembers why) on failure. */
    suspend fun runNow(c: Context): Boolean = lock.withLock { write(c) }

    private suspend fun write(c: Context): Boolean {
        val tree = folder(c) ?: return false
        val app = c.applicationContext as BatbloomApp
        return runCatching {
            val resolver = c.contentResolver
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val existing = mutableMapOf<String, String>() // name -> document id
            resolver.query(
                children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null,
            )?.use { cur -> while (cur.moveToNext()) existing[cur.getString(0)] = cur.getString(1) }

            val name = fileName(LocalDate.now())
            // The data first, then a new file; the old same-day file goes only once the new one is written.
            val json = Backup.toJson(Backup.collect(c, app.db))
            val file = DocumentsContract.createDocument(resolver, parent, "application/json", "$name.tmp")
                ?: error("Couldn't create the backup file")
            try {
                resolver.openOutputStream(file, "wt")!!.use { it.write(json.toByteArray()) }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, file) }
                throw e
            }
            existing[name]?.let { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it)) }
            // Some storage (cloud drives) can't rename: then write the final file directly and drop the temporary one.
            if (runCatching { DocumentsContract.renameDocument(resolver, file, name) }.getOrNull() == null) {
                val final = DocumentsContract.createDocument(resolver, parent, "application/json", name) ?: error("Couldn't create the backup file")
                try {
                    resolver.openOutputStream(final, "wt")!!.use { it.write(json.toByteArray()) }
                } catch (e: Exception) {
                    // Half a file must not pass for a backup; the temporary one still has everything.
                    runCatching { DocumentsContract.deleteDocument(resolver, final) }
                    throw e
                }
                runCatching { DocumentsContract.deleteDocument(resolver, file) }
            }

            val names = existing.keys - name + name
            (toDelete(names.toList()) + leftovers(existing.keys)).forEach { old ->
                existing[old]?.let { id -> runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) } }
            }
            prefs(c).edit { putLong("last", System.currentTimeMillis()).remove("error").remove("told") }
            NotificationManagerCompat.from(c).cancel(NOTIF)
            true
        }.getOrElse {
            if (it is CancellationException) throw it // the app was closed meanwhile: tried again next time, not a failure
            prefs(c).edit { putString("error", "The last backup couldn't be saved to this folder. Tap Folder to choose it again.") }
            false
        }
    }
}
