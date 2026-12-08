package ir.mtn.mailwatcher.data

data class MailItem(
    val id: String,
    val subject: String,
    val sender: String,
    val receivedAt: Long,
    val isRead: Boolean
)

data class CalendarItem(
    val id: String,
    val subject: String,
    val startAt: Long,
    val endAt: Long,
    val location: String,
    val organizer: String,
    val isAllDay: Boolean
)

data class SyncSnapshot(
    val mails: List<MailItem> = emptyList(),
    val meetings: List<CalendarItem> = emptyList(),
    val syncedAt: Long = 0L
)

data class AccountSettings(
    val username: String = "",
    val password: String = "",
    val intervalMinutes: Int = 15,
    val reminderMinutes: Int = 15
) {
    val isConfigured: Boolean get() = username.isNotBlank() && password.isNotBlank()
}

private const val MAIL_DOMAIN = "mtnirancell.ir"

/**
 * Users only need to enter the local part. Legacy DOMAIN\\user and full UPN
 * inputs are accepted as well and converted to the UPN expected by Exchange.
 */
fun normalizeUsername(input: String): String {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return ""
    val withoutDomainPrefix = trimmed.substringAfterLast('\\')
    val localPart = withoutDomainPrefix.substringBefore('@').trim()
    return if (localPart.isEmpty()) "" else "$localPart@$MAIL_DOMAIN"
}

fun usernameLocalPart(input: String): String = input.trim()
    .substringAfterLast('\\')
    .substringBefore('@')
    .trim()
