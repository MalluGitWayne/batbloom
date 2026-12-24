package com.malluwayne.batbloom

import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.malluwayne.batbloom.data.AppDatabase
import com.malluwayne.batbloom.data.Backup
import com.malluwayne.batbloom.data.BadgeEntity
import com.malluwayne.batbloom.data.DoseLogEntity
import com.malluwayne.batbloom.data.MIGRATION_1_2
import com.malluwayne.batbloom.data.MIGRATION_2_3
import com.malluwayne.batbloom.data.MedEntity
import com.malluwayne.batbloom.data.MedLogEntity
import com.malluwayne.batbloom.data.Prefs
import com.malluwayne.batbloom.data.SessionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Your data survives an update from an old version, and a restore. Uses its own database and settings files. */
class DataSafetyTest {
    /** Up to 1.46 the course's start and the quit day were saved only if edited: what isn't there is asked, never made up. */
    @Test fun datesAnOldInstallDidNotSaveAreAskedForNotGuessed() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val sp = base.getSharedPreferences("test_settle", Context.MODE_PRIVATE)
        fun settled(existing: Boolean, before: SharedPreferences.Editor.() -> Unit = {}): Map<String, *> {
            sp.edit().clear().apply(before).commit()
            Prefs.settleCourse(sp, existing)
            return sp.all
        }
        try {
            assertEquals(mapOf("course_on" to false, "ask_dates" to "course,quit"), settled(true))
            // What was saved stays, a cleared quit day (saved as "") included.
            assertEquals(
                mapOf("course_on" to true, "course_start" to "2026-12-01", "quit_date" to ""),
                settled(true) { putString("course_start", "2026-12-01"); putString("quit_date", "") },
            )
            assertEquals(mapOf("course_on" to false, "quit_date" to "2026-12-01", "ask_dates" to "course"), settled(true) { putString("quit_date", "2026-12-01") })
            assertEquals(mapOf("course_on" to false), settled(false))
            // Decided once: the next start, when the database exists, changes nothing.
            Prefs.settleCourse(sp, existing = true)
            assertEquals(mapOf("course_on" to false), sp.all)
            // 1.47 and later saved both: left exactly as they are.
            val saved = mapOf("course_on" to true, "course_start" to "2026-12-01", "quit_date" to "2026-12-08")
            assertEquals(saved, settled(true) { putBoolean("course_on", true); putString("course_start", "2026-12-01"); putString("quit_date", "2026-12-08") })
            // On, but without a first day: it must not start over every day.
            assertEquals(mapOf("course_on" to false, "ask_dates" to "course"), settled(true) { putBoolean("course_on", true) })
        } finally {
            sp.edit().clear().commit()
        }
    }

    /** Backups of every kind made so far, restored and then opened as the app does it. */
    @Test fun oldBackupsRestore() = runBlocking {
        val c = SeparatePrefs(ctx)
        val sp = c.getSharedPreferences("batbloom", Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()
        val session = """{"id":3,"startedAt":5,"plannedMinutes":25,"endedAt":9,"status":"DONE","tag":"Study","subject":null,"plantId":"moonflower","failReason":null,"round":null"""
        val dose = """"doses":[{"key":"2026-12-03-AM","day":3,"mg":0.5,"tablets":1,"status":"TAKEN","actedAt":7}]"""
        val med = """"meds":[{"id":4,"name":"Metformin","form":"Tablet","strength":500,"unit":"mg","shape":"Round","color1":1,"color2":1,"background":1,"notes":null,"frequency":"Daily","weekdays":0,"intervalDays":2,"times":"08:00*1","startDate":"2026-12-01","endDate":null,"stock":20,"archived":false,"createdAt":1}],"medLogs":[{"id":1,"medId":4,"slot":"2026-12-02T08:00","status":"TAKEN","quantity":1,"actedAt":8}]"""
        suspend fun restore(json: String): Prefs { Backup.restore(c, db, Backup.fromJson(json)); return Prefs(c) }
        val dates = """"course_start":{"t":"s","v":"2026-12-01"},"quit_date":{"t":"s","v":"2026-12-08"}"""
        try {
            // Format 1 (with coins and cravings) and 2, from before medications and without the dates.
            for (extra in listOf(""","coins":30,"cravingIntensity":4,"cravingTrigger":"Tea"}""" to """"format":1,"slips":[{"id":1,"at":5,"count":1,"note":null}]""", "}" to """"format":2""")) {
                val p = restore("""{"app":"batbloom",${extra.second},"sessions":[$session${extra.first}],$dose,"prefs":{"goal":{"t":"i","v":90},"am_time":{"t":"i","v":25200}}}""")
                assertEquals(25, db.backup().sessions().single().plannedMinutes); assertEquals(1, db.backup().doses().size)
                assertEquals("nothing is filled in", null to false, p.quitDate.value to p.schedule.value.on)
                assertEquals(setOf(Prefs.ASK_COURSE, Prefs.ASK_QUIT), p.askDates.value)
                assertTrue(!p.courseStarted && !sp.contains("quit_date"))
                assertEquals("the times that were saved are kept", 7, p.schedule.value.amTime.hour)
                // Answered: kept, and not asked again.
                p.setSchedule(p.schedule.value.copy(start = java.time.LocalDate.of(2026, 12, 1), on = true)); p.datesAsked(setOf(Prefs.ASK_COURSE)); p.datesAsked()
                val again = Prefs(c)
                assertTrue(again.askDates.value.isEmpty() && again.schedule.value.on); assertEquals(3, again.schedule.value.dayNumber(java.time.LocalDate.of(2026, 12, 3)))
            }
            // Before 1.47 with edited dates; 1.47 and 1.48, which always have them.
            for (on in listOf("", """"course_on":{"t":"b","v":true},""")) {
                val p = restore("""{"app":"batbloom","format":3,"sessions":[$session}],$dose,$med,"prefs":{$on$dates}}""")
                assertEquals("2026-12-01" to "2026-12-08", "${p.schedule.value.start}" to "${p.quitDate.value}")
                assertTrue(p.schedule.value.on && p.askDates.value.isEmpty())
                assertEquals("Metformin", db.backup().meds().single().name); assertEquals(1, db.backup().medLogs().size)
            }
        } finally {
            db.close(); sp.edit().clear().commit(); c.filesDir.deleteRecursively()
        }
    }

    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext

    /** The course times used before a change are kept in the settings, so they're in backups too. */
    @Test fun earlierCourseTimesAreRemembered() {
        val c = SeparatePrefs(ctx)
        val sp = c.getSharedPreferences("batbloom", Context.MODE_PRIVATE)
        try {
            sp.edit().clear().commit()
            val p = Prefs(c)
            val today = java.time.LocalDate.now()
            p.setCourseOn(true)
            val was = p.schedule.value.amTime
            p.setSchedule(p.schedule.value.copy(start = today.minusDays(5)))
            assertEquals(0, p.schedule.value.pastTimes.size)
            p.setSchedule(p.schedule.value.copy(amTime = was.plusHours(3)))
            val again = Prefs(c).schedule.value
            assertEquals(p.schedule.value, again)
            assertEquals(was, again.timeFor(today.minusDays(1), true)); assertEquals(was.plusHours(3), again.timeFor(today, true))
            // Damaged or from another version: the plan still opens.
            sp.edit().putString("past_times", "x;2026-01-01,1;,,").commit()
            assertEquals(emptyList<Any>(), Prefs(c).schedule.value.pastTimes)
        } finally {
            sp.edit().clear().commit()
        }
    }

    @Test fun updatingFromVersion2KeepsEverything() = runBlocking {
        val name = "migration-test.db"
        ctx.deleteDatabase(name)
        ctx.getDatabasePath(name).parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath(name), null).use { d ->
            // The tables as schemas/2.json has them.
            d.execSQL("CREATE TABLE `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `startedAt` INTEGER NOT NULL, `plannedMinutes` INTEGER NOT NULL, `endedAt` INTEGER, `status` TEXT NOT NULL, `tag` TEXT NOT NULL, `subject` TEXT, `plantId` TEXT NOT NULL, `coins` INTEGER NOT NULL, `failReason` TEXT, `cravingIntensity` INTEGER, `cravingTrigger` TEXT, `round` INTEGER)")
            d.execSQL("CREATE TABLE `unlocks` (`plantId` TEXT NOT NULL, `cost` INTEGER NOT NULL, `unlockedAt` INTEGER NOT NULL, PRIMARY KEY(`plantId`))")
            d.execSQL("CREATE TABLE `allowed_apps` (`packageName` TEXT NOT NULL, PRIMARY KEY(`packageName`))")
            d.execSQL("CREATE TABLE `dose_log` (`key` TEXT NOT NULL, `day` INTEGER NOT NULL, `mg` REAL NOT NULL, `tablets` REAL NOT NULL, `status` TEXT NOT NULL, `actedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))")
            d.execSQL("CREATE TABLE `slips` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `count` INTEGER NOT NULL, `note` TEXT)")
            d.execSQL("CREATE TABLE `side_effects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, `kind` TEXT NOT NULL, `severity` INTEGER NOT NULL, `note` TEXT)")
            d.execSQL("CREATE TABLE `badges` (`id` TEXT NOT NULL, `earnedAt` INTEGER NOT NULL, `coins` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            d.execSQL("INSERT INTO sessions VALUES (7, 1000, 50, 2000, 'DONE', 'FMGE', 'Anatomy', 'moonflower', 30, NULL, NULL, NULL, 2)")
            d.execSQL("INSERT INTO dose_log VALUES ('2026-01-01-AM', 1, 0.5, 1, 'TAKEN', 3000)")
            d.execSQL("INSERT INTO badges VALUES ('first_bloom', 4000, 50)")
            d.version = 2
        }
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        try {
            val s = db.backup().sessions().single()
            assertEquals(listOf(7L, 1000L, 50, "DONE", "Anatomy", 2), listOf(s.id, s.startedAt, s.plannedMinutes, s.status, s.subject, s.round))
            assertEquals("2026-01-01-AM", db.backup().doses().single().key)
            assertEquals(4000L, db.backup().badges().single().earnedAt)
            assertTrue(db.backup().meds().isEmpty())
        } finally {
            db.close(); ctx.deleteDatabase(name)
        }
    }

    private fun memoryDb() = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).build()

    private val med = MedEntity(id = 3, name = "Test", form = "Tablet", startDate = "2026-01-01", stock = 12.5)

    private suspend fun fill(db: AppDatabase) = db.backup().run {
        putSessions(listOf(SessionEntity(id = 7, startedAt = 1000, plannedMinutes = 50, tag = "FMGE", plantId = "moonflower", status = "DONE")))
        putDoses(listOf(DoseLogEntity("2026-01-01-AM", 1, 0.5, 1.0, "TAKEN", 3000)))
        putBadges(listOf(BadgeEntity("first_bloom", 4000)))
        putMeds(listOf(med)); putMedLogs(listOf(MedLogEntity(9, 3, "2026-01-01T08:00", "TAKEN", 1.0, 5000)))
    }

    @Test fun restoreReplacesTheDataAndSettings() = runBlocking {
        val c = SeparatePrefs(ctx)
        val from = memoryDb(); val to = memoryDb()
        try {
            fill(from)
            c.getSharedPreferences(Backup.PREFS_FILE, 0).edit().clear().putInt("minutes", 45).commit()
            val file = Backup.toJson(Backup.collect(c, from))
            // The phone being restored to holds other data, which must go.
            to.backup().putMeds(listOf(med.copy(id = 99, name = "Old")))
            c.getSharedPreferences(Backup.PREFS_FILE, 0).edit().clear().putInt("minutes", 10).putString("old", "x").commit()
            Backup.restore(c, to, Backup.fromJson(file))
            assertEquals(listOf(med), to.backup().meds())
            assertEquals(from.backup().sessions(), to.backup().sessions())
            assertEquals(from.backup().medLogs(), to.backup().medLogs())
            assertEquals(from.backup().doses(), to.backup().doses())
            assertEquals(mapOf("minutes" to 45), c.getSharedPreferences(Backup.PREFS_FILE, 0).all)
            // And back again: the phone's own data was kept.
            Backup.restore(c, to, Backup.fromJson(Backup.undoFile(c).readText()))
            assertEquals("Old", to.backup().meds().single().name)
            assertEquals(mapOf("minutes" to 10, "old" to "x"), c.getSharedPreferences(Backup.PREFS_FILE, 0).all)
        } finally {
            from.close(); to.close()
        }
    }

    private fun other(b: com.malluwayne.batbloom.data.BackupData) = b.copy(meds = listOf(med.copy(id = 50, name = "From the backup")), medLogs = emptyList(), prefs = mapOf("minutes" to 45))

    /** Leaving the page used to cancel a restore after the data was replaced, and put only the old settings back. */
    @Test fun aRestoreCancelledAtAnyMomentIsWholeOrNothing() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        val sp = c.getSharedPreferences(Backup.PREFS_FILE, 0)
        try {
            fill(db)
            sp.edit().clear().putInt("minutes", 10).commit()
            val old = Backup.collect(c, db)
            var done = 0
            repeat(60) { i ->
                val job = launch(Dispatchers.IO) { Backup.restore(c, db, other(old)) }
                delay(i / 4L); job.cancel(); job.join()
                val name = db.backup().meds().single().name
                if (name == "Test") { // cancelled before it began
                    assertEquals(10, sp.getInt("minutes", 0))
                } else {
                    done++
                    assertEquals("From the backup" to 45, name to sp.getInt("minutes", 0))
                    assertEquals("the undo copy", "Test", Backup.fromJson(Backup.undoFile(c).readText()).meds.single().name)
                    Backup.restore(c, db, old)
                }
                assertTrue(!Backup.journal(c).exists())
            }
            assertTrue("never got going", done > 0)
        } finally {
            db.close(); sp.edit().clear().commit()
        }
    }

    /** The app killed in the middle of a restore, at each of its steps: the next start takes it back. */
    @Test fun aRestoreCutOffByTheAppClosingIsTakenBackAtTheNextStart() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        val sp = c.getSharedPreferences(Backup.PREFS_FILE, 0)
        try {
            fill(db)
            sp.edit().clear().putInt("minutes", 10).commit()
            assertEquals(null, Backup.putBackIfCutOff(c) { db }) // nothing was cut off
            val old = Backup.collect(c, db)
            for (data in listOf(false, true)) for (settings in listOf(false, true)) {
                Backup.journal(c).writeText(Backup.toJson(old))
                if (data) { db.backup().run { putMeds(listOf(med.copy(id = 50, name = "From the backup"))) } }
                if (settings) sp.edit().clear().putInt("minutes", 45).commit()
                assertTrue(Backup.putBackIfCutOff(c) { db }!!.contains("as it was"))
                assertEquals(old, Backup.collect(c, db))
                assertTrue(!Backup.journal(c).exists())
            }
            // An unreadable one never keeps the app from opening.
            Backup.journal(c).writeText("{")
            assertTrue(Backup.putBackIfCutOff(c) { db } != null)
            assertTrue(!Backup.journal(c).exists())
            assertEquals(old, Backup.collect(c, db))
        } finally {
            db.close(); sp.edit().clear().commit(); Backup.undoFile(c).delete()
        }
    }

    @Test fun aRestoreThatCannotKeepItsUndoCopyChangesNothing() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        val sp = c.getSharedPreferences(Backup.PREFS_FILE, 0)
        // A folder with something in it where the undo copy should go: the rename fails after everything was replaced.
        Backup.undoFile(c).delete(); Backup.undoFile(c).mkdirs(); java.io.File(Backup.undoFile(c), "x").writeText("x")
        try {
            fill(db)
            sp.edit().clear().putInt("minutes", 10).commit()
            val old = Backup.collect(c, db)
            assertTrue(runCatching { Backup.restore(c, db, other(old)) }.isFailure)
            assertEquals(old, Backup.collect(c, db))
        } finally {
            Backup.undoFile(c).deleteRecursively()
            db.close(); sp.edit().clear().commit()
        }
    }

    /** An open medication form from before a restore could be saved over a different medication of the backup. */
    @Test fun aHalfEditedMedicationDoesNotSurviveARestore() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        val draft = com.malluwayne.batbloom.ui.MedDraft
        try {
            fill(db)
            val b = Backup.collect(c, db)
            draft.save(c, med.copy(name = "Half typed"), 1)
            // A restore that fails keeps it, with everything else.
            assertTrue(runCatching { Backup.restore(c, db, b.copy(meds = listOf(med, med))) }.isFailure)
            assertEquals("Half typed", draft.load(c)?.first?.name)
            Backup.restore(c, db, other(b))
            assertEquals(null, draft.load(c))
            assertTrue("on disk", "Half typed" !in java.io.File(ctx.dataDir, "shared_prefs/test_med_draft.xml").let { if (it.exists()) it.readText() else "" })
        } finally {
            db.close(); draft.clear(c)
        }
    }

    /** The app restarts right after a restore: what was only on its way to the disk would be lost. */
    @Test fun aRestoreIsOnDiskBeforeTheAppRestarts() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        fun onDisk(name: String) = java.io.File(ctx.dataDir, "shared_prefs/test_$name.xml").let { if (it.exists()) it.readText() else "" }
        try {
            fill(db)
            com.malluwayne.batbloom.focus.Dnd.setEnabled(c, true)
            val b = Backup.collect(c, db)
            repeat(20) {
                com.malluwayne.batbloom.focus.Dnd.setEnabled(c, false)
                com.malluwayne.batbloom.meds.StockShort.put(c, "9", 1.5)
                Backup.restore(c, db, b)
                assertTrue("Do Not Disturb", "name=\"on\" value=\"true\"" in onDisk("dnd"))
                assertTrue("stock notes", "name=\"9\"" !in onDisk("stock_short"))
            }
        } finally {
            db.close(); listOf("dnd", "stock_short", Backup.PREFS_FILE).forEach { c.getSharedPreferences(it, 0).edit().clear().commit() }
        }
    }

    /** Settings the app can't read would stop it from opening: refused before anything is replaced. */
    @Test fun damagedBackupsAreRefusedAndChangeNothing() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        try {
            fill(db)
            c.getSharedPreferences(Backup.PREFS_FILE, 0).edit().clear().putInt("minutes", 10).commit()
            val good = Backup.collect(c, db)
            val bad = good.copy(sessions = emptyList(), prefs = mapOf("minutes" to "ten"))
            assertTrue(runCatching { Backup.restore(c, db, bad) }.exceptionOrNull() is Backup.BadBackup)
            assertEquals(1, db.backup().sessions().size)
            assertEquals(mapOf("minutes" to 10), c.getSharedPreferences(Backup.PREFS_FILE, 0).all)
            val text = Backup.toJson(good)
            listOf("", "hello", "{}", text.dropLast(40), text.replace("\"startDate\": \"2026-01-01\"", "\"startDate\": \"soon\""), text.replace("\"startedAt\"", "\"x\"")).forEach {
                assertTrue(it.take(40), runCatching { Backup.fromJson(it) }.exceptionOrNull() is Backup.BadBackup)
            }
        } finally {
            db.close()
        }
    }

    @Test fun aRestoreThatFailsHalfwayLeavesTheOldData() = runBlocking {
        val c = SeparatePrefs(ctx)
        val db = memoryDb()
        try {
            fill(db)
            val good = Backup.collect(c, db)
            // Two medications with one id: the insert fails after everything was cleared.
            val bad = good.copy(sessions = emptyList(), meds = listOf(med, med))
            assertTrue(runCatching { Backup.restore(c, db, bad) }.isFailure)
            assertEquals(listOf(med), db.backup().meds())
            assertEquals(1, db.backup().sessions().size)
        } finally {
            db.close()
        }
    }
}
