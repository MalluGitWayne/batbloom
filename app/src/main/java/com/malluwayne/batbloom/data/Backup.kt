package com.malluwayne.batbloom.data

import androidx.core.content.edit
import android.content.Context
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.withTransaction
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Everything Batbloom stores, in one file you can keep and restore (new phone, reinstall). */
data class BackupData(
    val sessions: List<SessionEntity>,
    val unlocks: List<UnlockEntity>,
    val allowed: List<AllowedAppEntity>,
    val doses: List<DoseLogEntity>,
    val badges: List<BadgeEntity>,
    val prefs: Map<String, Any?>,
    val meds: List<MedEntity> = emptyList(),
    val medLogs: List<MedLogEntity> = emptyList(),
)

@Dao
interface BackupDao {
    @Query("SELECT * FROM sessions WHERE status != 'RUNNING'") suspend fun sessions(): List<SessionEntity>
    @Query("SELECT * FROM unlocks") suspend fun unlocks(): List<UnlockEntity>
    @Query("SELECT * FROM allowed_apps") suspend fun allowed(): List<AllowedAppEntity>
    @Query("SELECT * FROM dose_log") suspend fun doses(): List<DoseLogEntity>
    @Query("SELECT * FROM badges") suspend fun badges(): List<BadgeEntity>
    @Query("SELECT * FROM meds") suspend fun meds(): List<MedEntity>
    @Query("SELECT * FROM med_log") suspend fun medLogs(): List<MedLogEntity>

    @Insert suspend fun putSessions(l: List<SessionEntity>)
    @Insert suspend fun putUnlocks(l: List<UnlockEntity>)
    @Insert suspend fun putAllowed(l: List<AllowedAppEntity>)
    @Insert suspend fun putDoses(l: List<DoseLogEntity>)
    @Insert suspend fun putBadges(l: List<BadgeEntity>)
    @Insert suspend fun putMeds(l: List<MedEntity>)
    @Insert suspend fun putMedLogs(l: List<MedLogEntity>)
}

object Backup {
    /** 2: no coins, cravings, slips or side effects. 3: medications. Older files still restore (missing parts are empty). */
    const val FORMAT = 3
    const val PREFS_FILE = "batbloom"
    private const val DND_KEY = "focus_dnd"

    suspend fun collect(context: Context, db: AppDatabase): BackupData {
        val d = db.backup()
        val sp = context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        // Do Not Disturb's switch lives in its own file (beside the state it restores); it travels with the settings.
        val prefs = sp.all + (DND_KEY to com.malluwayne.batbloom.focus.Dnd.enabled(context))
        return BackupData(d.sessions(), d.unlocks(), d.allowed(), d.doses(), d.badges(), prefs, d.meds(), d.medLogs())
    }

    /** How many things a backup holds: sessions, medications, doses, awards, test results… 0 for an app never used. */
    fun size(b: BackupData): Int {
        fun many(key: String) = (b.prefs[key] as? Set<*>)?.size ?: 0
        val tests = (b.prefs["mock_tests"] as? String)?.let { com.malluwayne.batbloom.stats.ExamPlan.parseTests(it).size } ?: 0
        val questions = if (((b.prefs["mcq_total"] as? Int) ?: 0) > 0) 1 else 0
        return b.sessions.size + b.doses.size + b.meds.size + b.medLogs.size + b.badges.size + many("cravings") + many("slips") + tests + questions
    }

    /**
     * Replaces all data with the backup's. Settings are written too; the app restarts to load them.
     * What was there before is kept in [undoFile]. It finishes or changes nothing: once begun it can't be cancelled, a
     * failure puts everything back at once, and if the app is closed meanwhile [putBackIfCutOff] does so at the next start.
     */
    suspend fun restore(context: Context, db: AppDatabase, b: BackupData) = withContext(NonCancellable) {
        checkSettings(context, b.prefs)
        val before = collect(context, db)
        val journal = journal(context)
        writeWhole(journal, toJson(before))
        var replaced = false
        try {
            replaceAll(context, db, b)
            replaced = true
            // The last step, and all or nothing: from here on the restore is done and the old data is its "undo".
            if (!journal.renameTo(undoFile(context))) throw java.io.IOException("Couldn't keep the undo copy")
        } catch (e: Throwable) {
            // A failed database part has already undone itself; the settings are put back here. If this fails too, the
            // journal is still there for the next start.
            if (replaced) replaceAll(context, db, before) else writeSettings(context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE), before.prefs)
            journal.delete()
            throw e
        }
    }

    /** Holds the data from before while a restore is under way; still there at a start means it was cut off. */
    internal fun journal(context: Context) = java.io.File(context.filesDir, "restoring.json")

    /** Written in full and on the disk, or not there at all. */
    private fun writeWhole(file: java.io.File, text: String) {
        val part = java.io.File(file.path + ".part")
        java.io.FileOutputStream(part).use { it.write(text.toByteArray()); it.fd.sync() }
        if (!part.renameTo(file)) { part.delete(); throw java.io.IOException("Couldn't write ${file.name}") }
    }

    /**
     * At the start of the app, before its settings are read: a restore that was cut off (the phone went off, the app
     * was stopped) is taken back completely. Returns what to tell, or null if there was none.
     */
    fun putBackIfCutOff(context: Context, db: () -> AppDatabase): String? {
        val journal = journal(context)
        if (!journal.exists()) return null
        return try {
            kotlinx.coroutines.runBlocking { replaceAll(context, db(), fromJson(journal.readText())) }
            journal.delete()
            "The restore was cut off. Your data is as it was before."
        } catch (e: Exception) {
            android.util.Log.e("Batbloom", "Couldn't take back an unfinished restore", e)
            journal.renameTo(undoFile(context)) // not tried at every start: by hand instead
            "A restore was cut off. Open Settings › Backup and tap Undo the last restore."
        }
    }

    /** The data as it was before the last restore. Restoring it undoes that restore. */
    fun undoFile(context: Context) = java.io.File(context.filesDir, "before-restore.json")

    /** Settings the app can't read would stop it from opening: tried on a spare file before anything is replaced. */
    private fun checkSettings(context: Context, prefs: Map<String, Any?>) {
        val spare = object : android.content.ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("restore_check", mode)
        }
        val sp = spare.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        try {
            writeSettings(sp, prefs)
            Prefs(spare)
        } catch (_: Exception) {
            throw BadBackup(DAMAGED)
        } finally {
            sp.edit(commit = true) { clear() }
        }
    }

    // commit = true: written before the app restarts to load them.
    private fun writeSettings(sp: android.content.SharedPreferences, prefs: Map<String, Any?>) = sp.edit(commit = true) {
        clear()
        prefs.filterKeys { it != DND_KEY }.forEach { (k, v) ->
            when (v) {
                is Boolean -> putBoolean(k, v)
                is Int -> putInt(k, v)
                is Long -> putLong(k, v)
                is Float -> putFloat(k, v)
                is String -> putString(k, v)
                is Set<*> -> putStringSet(k, v.filterIsInstance<String>().toSet())
            }
        }
    }

    private suspend fun replaceAll(context: Context, db: AppDatabase, b: BackupData) {
        db.withTransaction {
            db.clearAllTables()
            val d = db.backup()
            d.putSessions(b.sessions); d.putUnlocks(b.unlocks); d.putAllowed(b.allowed)
            d.putDoses(b.doses); d.putBadges(b.badges)
            d.putMeds(b.meds); d.putMedLogs(b.medLogs)
            // Inside the transaction: if the settings can't be written, the data goes back too.
            writeSettings(context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE), b.prefs)
        }
        (b.prefs[DND_KEY] as? Boolean)?.let { com.malluwayne.batbloom.focus.Dnd.setEnabled(context, it) }
        com.malluwayne.batbloom.meds.StockShort.clear(context)
        // A half-edited medication belongs to the data just replaced: saved later, it would overwrite whichever one
        // now has its number. (Last, so a restore that fails keeps it.)
        com.malluwayne.batbloom.ui.MedDraft.clear(context)
    }

    // --- JSON (pure, unit tested) ---

    fun toJson(b: BackupData): String = JSONObject().apply {
        put("app", "batbloom")
        put("format", FORMAT)
        put("sessions", JSONArray(b.sessions.map { s ->
            JSONObject().put("id", s.id).put("startedAt", s.startedAt).put("plannedMinutes", s.plannedMinutes)
                .put("endedAt", s.endedAt ?: JSONObject.NULL).put("status", s.status).put("tag", s.tag)
                .put("subject", s.subject ?: JSONObject.NULL).put("plantId", s.plantId)
                .put("failReason", s.failReason ?: JSONObject.NULL).put("round", s.round ?: JSONObject.NULL)
        }))
        put("unlocks", JSONArray(b.unlocks.map { JSONObject().put("plantId", it.plantId).put("cost", it.cost).put("unlockedAt", it.unlockedAt) }))
        put("allowed", JSONArray(b.allowed.map { it.packageName }))
        put("doses", JSONArray(b.doses.map {
            JSONObject().put("key", it.key).put("day", it.day).put("mg", it.mg).put("tablets", it.tablets).put("status", it.status).put("actedAt", it.actedAt)
        }))
        put("badges", JSONArray(b.badges.map { JSONObject().put("id", it.id).put("earnedAt", it.earnedAt) }))
        put("meds", JSONArray(b.meds.map { medToJson(it) }))
        put("medLogs", JSONArray(b.medLogs.map { l ->
            JSONObject().put("id", l.id).put("medId", l.medId).put("slot", l.slot ?: JSONObject.NULL).put("status", l.status)
                .put("quantity", l.quantity).put("actedAt", l.actedAt)
        }))
        put("prefs", JSONObject().apply {
            b.prefs.forEach { (k, v) ->
                val (t, value) = when (v) {
                    is Boolean -> "b" to v
                    is Int -> "i" to v
                    is Long -> "l" to v
                    is Float -> "f" to v.toDouble()
                    is String -> "s" to v
                    is Set<*> -> "set" to JSONArray(v.map { it.toString() })
                    else -> return@forEach
                }
                put(k, JSONObject().put("t", t).put("v", value))
            }
        })
    }.toString(2)

    /** One medication as JSON: used by backups and by the editor's saved draft. */
    fun medToJson(m: MedEntity): JSONObject =
        JSONObject().put("id", m.id).put("name", m.name).put("form", m.form).put("strength", m.strength).put("unit", m.unit)
            .put("shape", m.shape).put("color1", m.color1).put("color2", m.color2).put("background", m.background)
            .put("notes", m.notes ?: JSONObject.NULL).put("frequency", m.frequency).put("weekdays", m.weekdays)
            .put("intervalDays", m.intervalDays).put("times", m.times).put("startDate", m.startDate)
            .put("endDate", m.endDate ?: JSONObject.NULL).put("stock", m.stock).put("archived", m.archived).put("createdAt", m.createdAt)

    fun medFromJson(o: JSONObject): MedEntity {
        fun str(k: String) = if (o.isNull(k)) null else o.optString(k)
        return MedEntity(
            o.getLong("id"), o.getString("name"), o.getString("form"), o.getDouble("strength"), o.getString("unit"),
            o.getString("shape"), o.getLong("color1"), o.getLong("color2"), o.getLong("background"), str("notes"),
            o.getString("frequency"), o.getInt("weekdays"), o.getInt("intervalDays"), o.getString("times"),
            o.getString("startDate"), str("endDate"), o.getDouble("stock"), o.getBoolean("archived"), o.getLong("createdAt"),
        )
    }

    class BadBackup(msg: String) : Exception(msg)

    private const val DAMAGED = "This backup file is damaged, so it can't be restored. Nothing was changed. Try an older one."

    fun fromJson(text: String): BackupData = try {
        read(text)
    } catch (e: BadBackup) {
        throw e
    } catch (_: Exception) {
        throw BadBackup(DAMAGED)
    }

    private fun read(text: String): BackupData {
        val j = runCatching { JSONObject(text) }.getOrElse { throw BadBackup("This isn't a Batbloom backup file.") }
        if (j.optString("app") != "batbloom") throw BadBackup("This isn't a Batbloom backup file.")
        if (j.optInt("format") > FORMAT) throw BadBackup("This backup is from a newer Batbloom. Update the app first.")
        fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k)
        fun JSONObject.int(k: String) = if (isNull(k) || !has(k)) null else getInt(k)
        fun JSONObject.long(k: String) = if (isNull(k) || !has(k)) null else getLong(k)
        fun arr(k: String): List<JSONObject> = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()
        val prefs = mutableMapOf<String, Any?>()
        j.optJSONObject("prefs")?.let { p ->
            p.keys().forEach { k ->
                val o = p.getJSONObject(k)
                prefs[k] = when (o.getString("t")) {
                    "b" -> o.getBoolean("v")
                    "i" -> o.getInt("v")
                    "l" -> o.getLong("v")
                    "f" -> o.getDouble("v").toFloat()
                    "s" -> o.getString("v")
                    "set" -> o.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                    else -> null
                }
            }
        }
        return BackupData(
            sessions = arr("sessions").map {
                SessionEntity(
                    it.getLong("id"), it.getLong("startedAt"), it.getInt("plannedMinutes"), it.long("endedAt"), it.getString("status"),
                    it.getString("tag"), it.str("subject"), it.getString("plantId"), it.str("failReason"), it.int("round"),
                )
            },
            unlocks = arr("unlocks").map { UnlockEntity(it.getString("plantId"), it.getInt("cost"), it.getLong("unlockedAt")) },
            allowed = j.optJSONArray("allowed")?.let { a -> (0 until a.length()).map { AllowedAppEntity(a.getString(it)) } } ?: emptyList(),
            doses = arr("doses").map {
                DoseLogEntity(it.getString("key"), it.getInt("day"), it.getDouble("mg"), it.getDouble("tablets"), it.getString("status"), it.getLong("actedAt"))
            },
            badges = arr("badges").map { BadgeEntity(it.getString("id"), it.getLong("earnedAt")) },
            prefs = prefs,
            meds = arr("meds").map { o -> medFromJson(o).also { m -> java.time.LocalDate.parse(m.startDate); m.endDate?.let { java.time.LocalDate.parse(it) } } },
            medLogs = arr("medLogs").map {
                MedLogEntity(it.getLong("id"), it.getLong("medId"), it.str("slot"), it.getString("status"), it.getDouble("quantity"), it.getLong("actedAt"))
            },
        )
    }
}
