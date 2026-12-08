package ir.mtn.mailwatcher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class CacheStore(context: Context) {
    private val preferences = context.getSharedPreferences("exchange_cache", Context.MODE_PRIVATE)

    fun load(): SyncSnapshot {
        val raw = preferences.getString(KEY_SNAPSHOT, null) ?: return SyncSnapshot()
        return runCatching {
            val root = JSONObject(raw)
            SyncSnapshot(
                mails = root.getJSONArray("mails").toMailItems(),
                meetings = root.getJSONArray("meetings").toCalendarItems(),
                syncedAt = root.optLong("syncedAt")
            )
        }.getOrDefault(SyncSnapshot())
    }

    fun save(snapshot: SyncSnapshot) {
        val root = JSONObject()
            .put("syncedAt", snapshot.syncedAt)
            .put("mails", JSONArray().also { array ->
                snapshot.mails.forEach { mail ->
                    array.put(JSONObject()
                        .put("id", mail.id)
                        .put("subject", mail.subject)
                        .put("sender", mail.sender)
                        .put("receivedAt", mail.receivedAt)
                        .put("isRead", mail.isRead))
                }
            })
            .put("meetings", JSONArray().also { array ->
                snapshot.meetings.forEach { meeting ->
                    array.put(JSONObject()
                        .put("id", meeting.id)
                        .put("subject", meeting.subject)
                        .put("startAt", meeting.startAt)
                        .put("endAt", meeting.endAt)
                        .put("location", meeting.location)
                        .put("organizer", meeting.organizer)
                        .put("isAllDay", meeting.isAllDay))
                }
            })
        preferences.edit().putString(KEY_SNAPSHOT, root.toString()).apply()
    }

    fun knownMailIds(): Set<String> = preferences.getStringSet(KEY_KNOWN_IDS, emptySet()) ?: emptySet()

    fun knownMeetingIds(): Set<String> = preferences.getStringSet(KEY_KNOWN_MEETINGS, emptySet()) ?: emptySet()

    fun hasMailBaseline(): Boolean = preferences.getBoolean(KEY_HAS_BASELINE, false)

    fun hasMeetingBaseline(): Boolean = preferences.getBoolean(KEY_HAS_MEETING_BASELINE, false)

    fun saveKnownMailIds(ids: Collection<String>) {
        preferences.edit()
            .putStringSet(KEY_KNOWN_IDS, ids.take(100).toSet())
            .putBoolean(KEY_HAS_BASELINE, true)
            .apply()
    }

    fun saveKnownMeetingIds(ids: Collection<String>) {
        preferences.edit()
            .putStringSet(KEY_KNOWN_MEETINGS, ids.take(300).toSet())
            .putBoolean(KEY_HAS_MEETING_BASELINE, true)
            .apply()
    }

    fun updateBaselines(snapshot: SyncSnapshot) {
        saveKnownMailIds(snapshot.mails.map { it.id })
        saveKnownMeetingIds(snapshot.meetings.map { meetingKey(it) })
    }

    private fun JSONArray.toMailItems() = buildList {
        for (index in 0 until length()) getJSONObject(index).run {
            add(MailItem(
                id = getString("id"),
                subject = optString("subject"),
                sender = optString("sender"),
                receivedAt = optLong("receivedAt"),
                isRead = optBoolean("isRead")
            ))
        }
    }

    private fun JSONArray.toCalendarItems() = buildList {
        for (index in 0 until length()) getJSONObject(index).run {
            add(CalendarItem(
                id = getString("id"),
                subject = optString("subject"),
                startAt = optLong("startAt"),
                endAt = optLong("endAt"),
                location = optString("location"),
                organizer = optString("organizer"),
                isAllDay = optBoolean("isAllDay")
            ))
        }
    }

    companion object {
        private const val KEY_SNAPSHOT = "snapshot"
        private const val KEY_KNOWN_IDS = "known_mail_ids"
        private const val KEY_HAS_BASELINE = "has_mail_baseline"
        private const val KEY_KNOWN_MEETINGS = "known_meeting_ids"
        private const val KEY_HAS_MEETING_BASELINE = "has_meeting_baseline"

        fun meetingKey(item: CalendarItem): String = "${item.id}:${item.startAt}"
    }
}
