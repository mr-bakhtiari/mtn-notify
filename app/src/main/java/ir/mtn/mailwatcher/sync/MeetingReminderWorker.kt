package ir.mtn.mailwatcher.sync

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ir.mtn.mailwatcher.MailWatcherApp
import ir.mtn.mailwatcher.R
import ir.mtn.mailwatcher.WebMailActivity

class MeetingReminderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return Result.success()
        }
        val id = inputData.getString(KEY_ID).orEmpty()
        val subject = inputData.getString(KEY_SUBJECT).orEmpty().ifBlank { "Meeting reminder" }
        val minutes = inputData.getInt(KEY_MINUTES, 15)
        val intent = WebMailActivity.meetingIntent(applicationContext, id)
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            (id + inputData.getLong(KEY_START, 0L)).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, MailWatcherApp.NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(subject)
            .setContentText("Starts in $minutes minutes")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java)
            .notify(("reminder:$id:${inputData.getLong(KEY_START, 0L)}").hashCode(), notification)
        return Result.success()
    }

    companion object {
        const val KEY_ID = "id"
        const val KEY_SUBJECT = "subject"
        const val KEY_START = "start"
        const val KEY_MINUTES = "minutes"
    }
}
