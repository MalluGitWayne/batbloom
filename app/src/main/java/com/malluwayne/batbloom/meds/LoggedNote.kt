package com.malluwayne.batbloom.meds

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.malluwayne.batbloom.Notify
import com.malluwayne.batbloom.R
import com.malluwayne.batbloom.data.DoseStatus

/**
 * After a dose is logged outside the app (a reminder's button or a widget) there's no screen to put it right on: a
 * silent notification says what was logged and can undo it. It leaves by itself after a few minutes.
 */
object LoggedNote {
    private const val CHANNEL = "logged"
    private const val ID = 3996 // its own: 3997 is the note about missed doses, which must not be replaced
    private const val STAYS_MS = 10 * 60_000L

    fun show(c: Context, what: String, status: String, undo: Intent) {
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Dose logged", NotificationManager.IMPORTANCE_LOW).apply { description = "Undo, after logging from a reminder or a widget" },
        )
        val tap = PendingIntent.getBroadcast(c, ID, undo, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Notify.post(
            c, ID,
            NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_bloom)
                .setContentTitle("$what logged as " + if (status == DoseStatus.TAKEN) "taken" else "skipped")
                .setContentText("Not right? Undo it here.")
                .addAction(0, "Undo", tap).setTimeoutAfter(STAYS_MS).setAutoCancel(true).build(),
        )
    }

    fun cancel(c: Context) = NotificationManagerCompat.from(c).cancel(ID)
}
