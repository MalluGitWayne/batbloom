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
import java.time.LocalDateTime

/**
 * Weekly backup into a folder you pick once (on the phone or a cloud drive). Each run writes a new
 * batbloom-auto-YYYY-MM-DD.json and keeps the newest [KEEP] days. It never replaces or removes a backup that holds
 * more than the new one, and an app with no data in it writes nothing where backups already are. Runs from a weekly alarm, and also when the app opens
 * if a week has passed (so a missed alarm catches up).
 */
object AutoBackup {
    const val KEEP = 4
    const val PREFIX = "batbloom-auto-"
    const val WEEK_MS = 7 * 24 * 3600_000L

    // --- pure parts (unit tested) ---

    fun fileName(day: LocalDate) = "$PREFIX$day.json"

    /** A name that isn't [taken]: a second backup on one day gets its time added, so the first is never written over. */
    fun freeName(now: LocalDateTime, taken: Collection<String>): String {
        val name = fileName(now.toLocalDate())
        if (name !in taken) return name
        return generateSequence(now) { it.plusSeconds(1) }.map { "$PREFIX${STAMP.format(it)}.json" }.first { it !in taken }
    }
    private val STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

    /** Batbloom's own backup files among [names], automatic or saved by hand, newest first. */
    fun backups(names: Collection<String>): List<String> = names
        .filter { it.startsWith("batbloom-") && it.endsWith(".json") && ".tmp" !in it }
        .sortedByDescending { n -> n.removeSuffix(".json").dropWhile { !it.isDigit() } }

    /**
     * Slack for the daily check: its alarm is inexact, so this week's run can come a little earlier in the day than
     * last week's. Without it the backup would wait a day and drift to every 8 days.
     */
    const val SLACK_MS = 12 * 3600_000L

    /**
     * Whether [everyMs] has passed since [thenMs]. A time still to come was saved while the phone's clock was wrong:
     * waiting for it could take years, so it counts as passed.
     */
    fun passed(thenMs: Long, nowMs: Long, everyMs: Long) = thenMs <= 0 || thenMs > nowMs + SLACK_MS || nowMs - thenMs >= everyMs

    /** A backup is due when it's on, a folder is set, and the last one is about a week old (or there is none). */
    fun isDue(enabled: Boolean, hasFolder: Boolean, lastMs: Long, nowMs: Long) =
        enabled && hasFolder && passed(lastMs, nowMs, WEEK_MS - SLACK_MS)

    /**
     * Which of the auto-backup files in the folder can go so the newest one of each of the last [keep] days remains.
     * (One that holds more than the newest backup stays all the same: see [write].) Files dated after [today], made
     * while the phone's clock was wrong, don't take the place of real ones; they stay until their day has come.
     */
    fun toDelete(names: List<String>, today: LocalDate = LocalDate.now(), keep: Int = KEEP): List<String> {
        val days = backups(names).filter { it.startsWith(PREFIX) }.groupBy { it.removePrefix(PREFIX).take(10) }
            .filterKeys { it <= today.toString() }.values
        return days.flatMapIndexed { i, files -> if (i < keep) files.drop(1) else files }
    }

    /** Unfinished files from a backup that was cut off; removed once a newer one is safely written. */
    fun leftovers(names: Collection<String>): List<String> = names.filter { it.startsWith(PREFIX) && ".json.tmp" in it }

    /** Tell about a failing automatic backup: once, then again each week it still fails (it's tried every day). */
    fun shouldTell(toldMs: Long, nowMs: Long) = passed(toldMs, nowMs, WEEK_MS - SLACK_MS)

    enum class Outcome {
        Saved, Failed,
        /** The app has no data and the folder has backups (a new install, usually): nothing was written or removed. */
        NothingToSave,
    }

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
        val done = write(c)
        if (done != Outcome.Saved && shouldTell(prefs(c).getLong("told", 0L), now)) {
            prefs(c).edit { putLong("told", now) }
            notifyFailed(c, done)
        }
        done == Outcome.Saved
    }

    /** Nobody is looking when the weekly backup runs: without this, a folder that's gone would only show in Settings. */
    private fun notifyFailed(c: Context, why: Outcome) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Backup problems", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "When the automatic backup can't be saved" },
        )
        val open = PendingIntent.getActivity(
            c, 206, Intent(c, MainActivity::class.java).setAction(MainActivity.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (why == Outcome.NothingToSave) "Batbloom has no data, but your folder has a backup. Nothing was written. Open Settings › Backup to restore it."
        else "The weekly backup couldn't be written to your folder. Open Settings › Backup to choose the folder again."
        Notify.post(
            c, NOTIF,
            NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_bloom).setContentTitle("Backup didn't work")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    /** Writes a backup into the folder now and prunes old ones. Remembers why if it can't. */
    suspend fun runNow(c: Context): Outcome = lock.withLock {
        // Said on the screen already: the weekly check needn't say it again tomorrow.
        write(c).also { if (it == Outcome.NothingToSave) prefs(c).edit { putLong("told", System.currentTimeMillis()) } }
    }

    /** The files in the folder: name to document id. */
    private fun list(c: Context, tree: Uri): Map<String, String> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        // No answer isn't an empty folder: backups could be there.
        val cursor = c.contentResolver.query(children, columns, null, null, null) ?: error("Couldn't read the folder")
        return cursor.use { cur -> buildMap { while (cur.moveToNext()) put(cur.getString(0), cur.getString(1)) } }
    }

    private fun read(c: Context, tree: Uri, id: String): BackupData =
        c.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))!!.use { Backup.fromJson(it.readBytes().decodeToString()) }

    /** How much a backup in the folder holds, or null if it can't be read (then it's never removed). */
    private fun sizeOf(c: Context, tree: Uri, id: String): Int? = runCatching { Backup.size(read(c, tree, id)) }.getOrNull()

    /** The newest backup in the folder that has anything in it, and its name. Fails if there's none that can be read. */
    suspend fun newest(c: Context): Pair<String, BackupData> = lock.withLock {
        val tree = folder(c) ?: error("No folder")
        val files = list(c, tree)
        var problem: Throwable? = null
        for (name in backups(files.keys)) {
            val b = runCatching { read(c, tree, files.getValue(name)) }.onFailure { if (problem == null) problem = it }.getOrNull() ?: continue
            if (Backup.size(b) > 0) return name to b
        }
        throw problem ?: Backup.BadBackup("There's no backup in this folder.")
    }

    internal suspend fun write(c: Context, db: AppDatabase = (c.applicationContext as BatbloomApp).db): Outcome {
        val tree = folder(c) ?: return Outcome.Failed
        return runCatching {
            val resolver = c.contentResolver
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val existing = list(c, tree)
            val data = Backup.collect(c, db)
            val size = Backup.size(data)
            if (size == 0 && backups(existing.keys).any { sizeOf(c, tree, existing.getValue(it)) != 0 }) {
                prefs(c).edit { putString("error", "Batbloom has no data, and this folder has a backup. Nothing was written. Pick the folder again to restore it.") }
                return Outcome.NothingToSave
            }

            val name = freeName(LocalDateTime.now(), existing.keys)
            // Written under a temporary name first, so half a file never passes for a backup.
            val json = Backup.toJson(data)
            val file = DocumentsContract.createDocument(resolver, parent, "application/json", "$name.tmp")
                ?: error("Couldn't create the backup file")
            try {
                resolver.openOutputStream(file, "wt")!!.use { it.write(json.toByteArray()) }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, file) }
                throw e
            }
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

            // Only now do old ones go, and never one that holds more than this one or can't be read.
            val old = toDelete((existing.keys + name).toList()).filter { n -> n != name && existing[n]?.let { sizeOf(c, tree, it) }.let { it != null && it <= size } }
            (old + leftovers(existing.keys)).forEach { n ->
                existing[n]?.let { id -> runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) } }
            }
            prefs(c).edit { putLong("last", System.currentTimeMillis()).remove("error").remove("told") }
            NotificationManagerCompat.from(c).cancel(NOTIF)
            Outcome.Saved
        }.getOrElse {
            if (it is CancellationException) throw it // the app was closed meanwhile: tried again next time, not a failure
            android.util.Log.w("Batbloom", "Couldn't write the backup", it)
            prefs(c).edit { putString("error", "The last backup couldn't be saved to this folder. Tap Folder to choose it again.") }
            Outcome.Failed
        }
    }
}
