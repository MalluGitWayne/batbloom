package com.malluwayne.batbloom

import android.app.Application
import com.malluwayne.batbloom.data.AppDatabase
import com.malluwayne.batbloom.data.Prefs
import com.malluwayne.batbloom.data.Repository
import com.malluwayne.batbloom.focus.FocusEngine
import com.malluwayne.batbloom.quit.DoseAlarms
import com.malluwayne.batbloom.widget.BloomWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BatbloomApp : Application() {
    lateinit var db: AppDatabase private set
    lateinit var repo: Repository private set
    lateinit var prefs: Prefs private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + Trouble.handler)

    override fun onCreate() {
        super.onCreate()
        instance = this
        Today.watch(this)
        com.malluwayne.batbloom.data.Backup.putBackIfCutOff(this) { AppDatabase.create(this).also { db = it } }
            ?.let { com.malluwayne.batbloom.ui.Notice.show(it) }
        prefs = Prefs(this) // before the database: whether its file exists tells an updated app from a new one
        if (!::db.isInitialized) db = AppDatabase.create(this)
        repo = Repository(db, appScope)
        // A fresh process cannot have a live session, so a row still RUNNING was cut off (phone restart, app killed).
        // Closed mid-session (phone restart, app killed): undo the session's Do Not Disturb.
        if (FocusEngine.state.value is FocusEngine.State.Idle) com.malluwayne.batbloom.focus.Dnd.restore(this)
        // A session the app was closed in is kept on disk: settle it (keep its minutes, or leave it for the screen to
        // carry on), then clear out any other row still marked as running.
        if (FocusEngine.state.value is FocusEngine.State.Idle) repo.staleCheck = appScope.launch {
            Trouble.guard(this@BatbloomApp, Trouble.SESSION) { com.malluwayne.batbloom.focus.LiveSessions.settle(this@BatbloomApp, canResume = false) }
            BloomWidget.refresh(this@BatbloomApp)
        }
        DoseAlarms.ensureChannels(this)
        DoseAlarms.scheduleNext(this)
        com.malluwayne.batbloom.guard.Reminders.ensureChannels(this)
        Trouble.guard(this, Trouble.OTHER_REMINDER) { com.malluwayne.batbloom.guard.Reminders.scheduleAll(this) }
        appScope.launch { DoseAlarms.checkBadges(this@BatbloomApp) }
        Shortcuts.update(this)
        com.malluwayne.batbloom.meds.MedAlarms.ensureChannel(this)
        appScope.launch { com.malluwayne.batbloom.meds.MedAlarms.scheduleNext(this@BatbloomApp) }
    }

    /** The phone switched dark/light mode: widgets on System follow it. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        BloomWidget.refresh(this)
    }

    companion object {
        lateinit var instance: BatbloomApp private set
    }
}
