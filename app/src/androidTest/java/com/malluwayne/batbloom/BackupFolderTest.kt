package com.malluwayne.batbloom

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.room.Room
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.malluwayne.batbloom.data.AppDatabase
import com.malluwayne.batbloom.data.AutoBackup
import com.malluwayne.batbloom.data.AutoBackup.Outcome
import com.malluwayne.batbloom.data.Backup
import com.malluwayne.batbloom.data.BackupData
import com.malluwayne.batbloom.data.SessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** The weekly backup against a real folder, handed over the way Android's folder picker does. */
@SdkSuppress(minSdkVersion = 29) // ContentResolver.wrap
class BackupFolderTest {
    /** A folder on disk behind Android's documents interface. */
    private class Folder(val dir: File, val refuse: () -> Boolean) : DocumentsProvider() {
        private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)
        private val flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_WRITE or Document.FLAG_DIR_SUPPORTS_CREATE
        private fun file(id: String) = if (id == "root") dir else File(dir, id)
        override fun onCreate() = true
        override fun isChildDocument(parent: String, id: String) = true
        override fun queryRoots(projection: Array<String>?) = MatrixCursor(columns)
        override fun queryDocument(id: String, projection: Array<String>?) = MatrixCursor(projection ?: columns).also { c -> row(c, id) }
        override fun queryChildDocuments(parent: String, projection: Array<String>?, order: String?) =
            MatrixCursor(projection ?: columns).also { c -> dir.list()!!.forEach { row(c, it) } }
        private fun row(c: MatrixCursor, id: String) = c.addRow(c.columnNames.map {
            when (it) {
                Document.COLUMN_MIME_TYPE -> if (id == "root") Document.MIME_TYPE_DIR else "application/json"
                Document.COLUMN_FLAGS -> flags
                else -> id
            }
        })
        override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
            if (refuse() && 'w' in mode) throw java.io.FileNotFoundException("no space")
            return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))
        }
        override fun createDocument(parent: String, mime: String, name: String): String { File(dir, name).createNewFile(); return name }
        override fun renameDocument(id: String, name: String): String { check(file(id).renameTo(File(dir, name))); return name }
        override fun deleteDocument(id: String) { check(file(id).delete()) }
    }

    private val base: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(base.cacheDir, "backup-folder-test")
    private var full = false
    private lateinit var db: AppDatabase
    private lateinit var ctx: Context
    private val today = LocalDate.now()

    @Before fun setUp() {
        dir.deleteRecursively(); dir.mkdirs()
        val folder = Folder(dir) { full }.apply {
            attachInfo(base, ProviderInfo().apply {
                authority = "test.folder"; exported = true; grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS; writePermission = readPermission
            })
        }
        ctx = object : ContextWrapper(SeparatePrefs(base)) {
            override fun getContentResolver(): ContentResolver = ContentResolver.wrap(folder)
        }
        clearSettings()
        AutoBackup.setFolder(ctx, DocumentsContract.buildTreeDocumentUri("test.folder", "root"))
        db = Room.inMemoryDatabaseBuilder(base, AppDatabase::class.java).build()
    }

    @After fun tearDown() { db.close(); dir.deleteRecursively(); clearSettings() }

    private fun clearSettings() = listOf("backup", Backup.PREFS_FILE, "dnd").forEach { SeparatePrefs(base).getSharedPreferences(it, 0).edit().clear().commit() }
    private fun names() = dir.list()!!.sorted()
    private fun backup(sessions: Int) = BackupData(
        List(sessions) { SessionEntity(id = it + 1L, startedAt = it * 1000L, plannedMinutes = 25, tag = "FMGE", plantId = "moonflower", status = "DONE") },
        emptyList(), emptyList(), emptyList(), emptyList(), emptyMap(),
    )
    private fun put(day: LocalDate, sessions: Int) = File(dir, AutoBackup.fileName(day)).writeText(Backup.toJson(backup(sessions)))
    private fun sessionsIn(name: String) = Backup.fromJson(File(dir, name).readText()).sessions.size
    private suspend fun log(n: Int) = db.backup().putSessions(backup(n).sessions)

    /** The loss this review found: reinstall, pick the old folder, and the empty app wrote over today's backup. */
    @Test fun anEmptyAppLeavesTheFolderAloneAndOffersTheNewestBackup() = runBlocking {
        (0L..3L).forEach { put(today.minusWeeks(it), 20 - it.toInt()) }
        File(dir, "batbloom-auto-x.json.tmp").writeText("half a file")
        val before = dir.listFiles()!!.associate { it.name to it.readText() }
        assertEquals(Outcome.NothingToSave, AutoBackup.write(ctx, db))
        assertEquals(before, dir.listFiles()!!.associate { it.name to it.readText() })
        assertNotNull(AutoBackup.lastError(ctx))
        assertEquals("nothing was backed up", 0L, AutoBackup.lastMs(ctx))
        val (name, b) = AutoBackup.newest(ctx)
        assertEquals(AutoBackup.fileName(today) to 20, name to b.sessions.size)
    }

    @Test fun theOfferSkipsEmptyAndDamagedFiles() = runBlocking {
        put(today, 0); File(dir, AutoBackup.fileName(today.minusDays(1))).writeText("{ half"); put(today.minusDays(2), 7)
        assertEquals(Outcome.NothingToSave, AutoBackup.write(ctx, db))
        assertEquals(7, AutoBackup.newest(ctx).second.sessions.size)
        assertEquals(3, names().size)
    }

    @Test fun anEmptyAppAndAnEmptyFolderStillGetABackup() = runBlocking {
        assertEquals(Outcome.Saved, AutoBackup.write(ctx, db))
        assertEquals(listOf(AutoBackup.fileName(today)), names())
        assertNull(AutoBackup.lastError(ctx))
    }

    @Test fun aSmallerBackupNeverRemovesABiggerOne() = runBlocking {
        (0L..4L).forEach { put(today.minusWeeks(it), 20) }
        log(1)
        assertEquals(Outcome.Saved, AutoBackup.write(ctx, db))
        assertEquals("all five fuller ones and the new one", 6, names().size)
        (0L..4L).forEach { assertEquals(20, sessionsIn(AutoBackup.fileName(today.minusWeeks(it)))) }
    }

    @Test fun backupsOnOneDayAndOldWeeksAreTidiedOnceTheNewOneIsThere() = runBlocking {
        (0L..5L).forEach { put(today.minusWeeks(it), 3) }
        File(dir, AutoBackup.fileName(today.minusWeeks(9))).writeText("damaged")
        log(5)
        assertEquals(Outcome.Saved, AutoBackup.write(ctx, db))
        val kept = names()
        assertEquals("today, three weeks before it, and the unreadable one: $kept", 5, kept.size)
        assertEquals(5, sessionsIn(kept.single { today.toString() in it }))
        assertTrue(AutoBackup.fileName(today.minusWeeks(9)) in kept)
    }

    @Test fun aFailedBackupIsSaidAndLosesNothing() = runBlocking {
        put(today, 3); log(5); full = true
        assertEquals(Outcome.Failed, AutoBackup.write(ctx, db))
        assertEquals(listOf(AutoBackup.fileName(today)), names())
        assertEquals(3, sessionsIn(AutoBackup.fileName(today)))
        assertNotNull(AutoBackup.lastError(ctx))
    }
}
