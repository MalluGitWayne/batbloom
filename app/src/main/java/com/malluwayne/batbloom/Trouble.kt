package com.malluwayne.batbloom

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.malluwayne.batbloom.ui.Notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Work done in the background that goes wrong: always in the phone's log and never a crash. When it's about your
 * doses, reminders, sessions or backups you're also told, on the screen and with a notification.
 */
object Trouble {
    const val DOSE = "Something went wrong while saving a dose. Open Batbloom and check that it's logged."
    const val REMINDER = "A medication reminder couldn't be set or shown. Open Batbloom and check today's doses."
    const val OTHER_REMINDER = "A study, quitting or weekly reminder couldn't be set. Open Batbloom so it can try again."
    const val MEDICATION = "Your change to a medication couldn't be saved. Open Batbloom and check it."
    const val SESSION = "Something went wrong while saving a focus session. Check it in the Garden."
    const val BACKUP = "The automatic backup didn't work. Open Settings › Backup and tap Back up now."

    private const val CHANNEL = "trouble"
    private const val NOTIF = 44

    /** The last resort for background work nobody guards: logged, and the app goes on. */
    val handler = CoroutineExceptionHandler { _, e -> log(e) }

    fun log(e: Throwable) { Log.e("Batbloom", "Background work failed", e) }

    /** Runs [work]. If it fails, that's logged, and [say] is told to the user (null: not something they need to know). */
    inline fun <T> guard(context: Context, say: String?, work: () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log(e)
        say?.let { tell(context, it) }
        null
    }

    fun tell(context: Context, text: String) {
        try {
            Notice.show(text)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Problems", NotificationManager.IMPORTANCE_HIGH).apply { description = "When a dose, a reminder or a session couldn't be saved" },
            )
            val open = PendingIntent.getActivity(
                context, 209, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            Notify.post(
                context, NOTIF + (text.hashCode() and 0xFF) * 1_000_000, // one for each kind of problem
                NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_bloom).setContentTitle("Something didn't work")
                    .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(open).setAutoCancel(true).build(),
            )
        } catch (e: Exception) {
            log(e)
        }
    }
}
