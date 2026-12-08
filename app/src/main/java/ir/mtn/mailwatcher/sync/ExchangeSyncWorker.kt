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
import ir.mtn.mailwatcher.data.CalendarItem
import ir.mtn.mailwatcher.data.CacheStore
import ir.mtn.mailwatcher.data.EwsClient
import ir.mtn.mailwatcher.data.MailItem
import ir.mtn.mailwatcher.data.SecureSettings

class ExchangeSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val settings = SecureSettings(applicationContext).load()
        if (!settings.isConfigured) return Result.success()

        return try {
            val cache = CacheStore(applicationContext)
            val hadMailBaseline = cache.hasMailBaseline()
            val hadMeetingBaseline = cache.hasMeetingBaseline()
            val knownMailIds = cache.knownMailIds()
            val knownMeetingIds = cache.knownMeetingIds()
            val snapshot = EwsClient(settings).fetchSnapshot()
            val newMails = if (hadMailBaseline) snapshot.mails.filter { it.id !in knownMailIds } else emptyList()
            val newMeetings = if (hadMeetingBaseline) snapshot.meetings.filter {
                CacheStore.meetingKey(it) !in knownMeetingIds && it.startAt > System.currentTimeMillis()
            } else emptyList()
            cache.save(snapshot)
            cache.updateBaselines(snapshot)
            MeetingReminderScheduler.schedule(applicationContext, snapshot.meetings, settings.reminderMinutes)
            newMails.take(MAX_NOTIFICATIONS).forEach(::notifyMail)
            newMeetings.take(MAX_NOTIFICATIONS).forEach(::notifyMeeting)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun notifyMail(mail: MailItem) {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            mail.id.hashCode(),
            WebMailActivity.mailIntent(applicationContext, mail.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, MailWatcherApp.NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(mail.subject)
            .setContentText(if (mail.sender.isBlank()) "New email" else mail.sender)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java)
            .notify(mail.id.hashCode(), notification)
    }

    private fun notifyMeeting(meeting: CalendarItem) {
        if (ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            CacheStore.meetingKey(meeting).hashCode(),
            WebMailActivity.meetingIntent(applicationContext, meeting.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, MailWatcherApp.NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(meeting.subject)
            .setContentText("New meeting added to your calendar")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        applicationContext.getSystemService(NotificationManager::class.java)
            .notify(CacheStore.meetingKey(meeting).hashCode(), notification)
    }

    companion object { private const val MAX_NOTIFICATIONS = 5 }
}
