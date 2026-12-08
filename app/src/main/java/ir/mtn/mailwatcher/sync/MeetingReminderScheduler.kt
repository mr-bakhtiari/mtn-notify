package ir.mtn.mailwatcher.sync

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import ir.mtn.mailwatcher.data.CalendarItem
import ir.mtn.mailwatcher.data.CacheStore
import java.util.concurrent.TimeUnit

object MeetingReminderScheduler {
    private const val PREFS = "meeting_reminders"
    private const val KEY_WORK_NAMES = "work_names"

    fun schedule(context: Context, meetings: List<CalendarItem>, reminderMinutes: Int) {
        val workManager = WorkManager.getInstance(context)
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previousNames = preferences.getStringSet(KEY_WORK_NAMES, emptySet()).orEmpty()
        if (reminderMinutes <= 0) {
            previousNames.forEach(workManager::cancelUniqueWork)
            preferences.edit().remove(KEY_WORK_NAMES).apply()
            return
        }

        val now = System.currentTimeMillis()
        val newNames = mutableSetOf<String>()
        meetings.filter { !it.isAllDay }.forEach { meeting ->
            val reminderAt = meeting.startAt - TimeUnit.MINUTES.toMillis(reminderMinutes.toLong())
            if (reminderAt <= now) return@forEach
            val key = CacheStore.meetingKey(meeting)
            val workName = "meeting_reminder_${key.hashCode()}"
            newNames += workName
            val data = Data.Builder()
                .putString(MeetingReminderWorker.KEY_ID, meeting.id)
                .putString(MeetingReminderWorker.KEY_SUBJECT, meeting.subject)
                .putLong(MeetingReminderWorker.KEY_START, meeting.startAt)
                .putInt(MeetingReminderWorker.KEY_MINUTES, reminderMinutes)
                .build()
            val request = OneTimeWorkRequestBuilder<MeetingReminderWorker>()
                .setInitialDelay(reminderAt - now, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .build()
            workManager.enqueueUniqueWork(workName, ExistingWorkPolicy.REPLACE, request)
        }
        (previousNames - newNames).forEach(workManager::cancelUniqueWork)
        preferences.edit().putStringSet(KEY_WORK_NAMES, newNames).apply()
    }
}
