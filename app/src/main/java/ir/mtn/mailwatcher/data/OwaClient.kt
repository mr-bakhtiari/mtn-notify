package ir.mtn.mailwatcher.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Uses the same Forms Based Authentication and JSON service as Outlook Web App.
 * This transport is needed when EWS is published but disabled for regular users.
 */
class OwaClient(private val settings: AccountSettings) {
    private val cookies = linkedMapOf<String, String>()

    fun fetchSnapshot(): SyncSnapshot {
        login()
        val mails = parseMails(service("FindItem", mailRequest()))
        val meetings = parseMeetings(service("FindItem", calendarRequest()))
        return SyncSnapshot(mails, meetings, System.currentTimeMillis())
    }

    private fun login() {
        val identities = listOf(
            normalizeUsername(settings.username),
            "MTNIRANCELL\\${usernameLocalPart(settings.username)}",
            "mtnirancell.ir\\${usernameLocalPart(settings.username)}"
        ).distinct()
        var lastReason = ""
        identities.forEach { identity ->
            cookies.clear()
            request(LOGIN_PAGE, "GET")
            val form = formEncode(mapOf(
                "destination" to OWA_ROOT,
                "flags" to "4",
                "forcedownlevel" to "0",
                "username" to identity,
                "password" to settings.password,
                "passwordText" to "",
                "isUtf8" to "1"
            ))
            val response = request(
                AUTH_URL,
                "POST",
                form.toByteArray(StandardCharsets.UTF_8),
                mapOf("Content-Type" to "application/x-www-form-urlencoded")
            )
            val location = response.header("Location").orEmpty()
            if (location.contains("reason=", ignoreCase = true)) {
                lastReason = location.substringAfter("reason=", "")
                return@forEach
            }
            val landing = if (location.isBlank()) OWA_ROOT else absoluteUrl(location)
            val page = request(landing, "GET")
            if (page.code in 200..299 && canary().isNotBlank()) return
        }
        val detail = if (lastReason.isBlank()) "" else " (OWA code: $lastReason)"
        throw EwsException("Webmail login was rejected. Check your username and password.$detail")
    }

    private fun service(action: String, json: JSONObject): ByteArray {
        val canary = canary()
        if (canary.isBlank()) throw EwsException("The webmail session could not be created.")
        val payload = json.toString()
        val response = request(
            "$SERVICE_URL?action=$action&EP=1",
            "POST",
            payload.toByteArray(StandardCharsets.UTF_8),
            mapOf(
                "Content-Type" to "application/json; charset=utf-8",
                "Accept" to "application/json",
                "Action" to action,
                "X-OWA-CANARY" to canary,
                "X-Requested-With" to "XMLHttpRequest",
                "Referer" to OWA_ROOT
            )
        )
        if (response.code == 440 || response.code == 401) throw EwsException("The webmail session expired or was rejected.")
        if (response.code !in 200..299) throw EwsException("Webmail returned error ${response.code}.")
        return response.body
    }

    private fun request(
        url: String,
        method: String,
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap()
    ): HttpResult {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", ANDROID_USER_AGENT)
        connection.setRequestProperty("Accept-Language", "fa-IR,fa;q=0.9,en;q=0.8")
        if (cookies.isNotEmpty()) connection.setRequestProperty("Cookie", cookieHeader())
        headers.forEach(connection::setRequestProperty)
        if (body != null) {
            connection.doOutput = true
            connection.outputStream.use { it.write(body) }
        }
        return try {
            val code = connection.responseCode
            absorbCookies(connection)
            val stream = if (code in 200..399) connection.inputStream else connection.errorStream
            HttpResult(code, connection.headerFields, stream?.use { it.readBytes() } ?: ByteArray(0))
        } catch (error: Exception) {
            throw EwsException("Could not connect to webmail: ${error.message ?: "network error"}", error)
        } finally {
            connection.disconnect()
        }
    }

    private fun absorbCookies(connection: HttpURLConnection) {
        connection.headerFields.entries
            .filter { it.key?.equals("Set-Cookie", ignoreCase = true) == true }
            .flatMap { it.value }
            .forEach { raw ->
                val first = raw.substringBefore(';')
                val separator = first.indexOf('=')
                if (separator > 0) cookies[first.substring(0, separator).trim()] = first.substring(separator + 1).trim()
            }
    }

    private fun cookieHeader() = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
    private fun canary() = cookies.entries.firstOrNull { it.key.equals("X-OWA-CANARY", true) }?.value.orEmpty()

    private fun mailRequest(): JSONObject = requestEnvelope().put("Body", JSONObject()
        .put("__type", "FindItemRequest:#Exchange")
        .put("ItemShape", JSONObject().put("__type", "ItemResponseShape:#Exchange").put("BaseShape", "IdOnly"))
        .put("ParentFolderIds", JSONArray().put(distinguishedFolder("inbox")))
        .put("Traversal", "Shallow")
        .put("Paging", JSONObject()
            .put("__type", "IndexedPageView:#Exchange")
            .put("BasePoint", "Beginning").put("Offset", 0).put("MaxEntriesReturned", 50))
        .put("ViewFilter", "All")
        .put("ClutterFilter", "All")
        .put("IsWarmUpSearch", false)
        .put("FocusedViewFilter", -1)
        .put("Grouping", JSONObject.NULL)
        .put("ShapeName", "MailListItem")
        .put("SortOrder", JSONArray().put(JSONObject()
            .put("__type", "SortResults:#Exchange")
            .put("Order", "Descending")
            .put("Path", propertyUri("DateTimeReceived")))))

    private fun calendarRequest(): JSONObject {
        val zone = ZoneId.systemDefault()
        val start = LocalDate.now(zone).atStartOfDay(zone).toOffsetDateTime()
        val end = start.plusDays(30)
        val fields = JSONArray()
        listOf("Subject", "Start", "End", "Location", "Organizer", "IsAllDayEvent").forEach { fields.put(propertyUri(it)) }
        return requestEnvelope().put("Body", JSONObject()
            .put("__type", "FindItemRequest:#Exchange")
            .put("ItemShape", JSONObject()
                .put("__type", "ItemResponseShape:#Exchange")
                .put("BaseShape", "IdOnly")
                .put("AdditionalProperties", fields))
            .put("ParentFolderIds", JSONArray().put(distinguishedFolder("calendar")))
            .put("Traversal", "Shallow")
            .put("Paging", JSONObject()
                .put("__type", "CalendarPageView:#Exchange")
                .put("StartDate", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(start))
                .put("EndDate", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(end))
                .put("MaxEntriesReturned", 200)))
    }

    private fun requestEnvelope() = JSONObject()
        .put("__type", "FindItemJsonRequest:#Exchange")
        .put("Header", JSONObject()
            .put("__type", "JsonRequestHeaders:#Exchange")
            .put("RequestServerVersion", "Exchange2013")
            .put("TimeZoneContext", JSONObject()
                .put("__type", "TimeZoneContext:#Exchange")
                .put("TimeZoneDefinition", JSONObject()
                    .put("__type", "TimeZoneDefinitionType:#Exchange")
                    .put("Id", "Iran Standard Time"))))

    private fun distinguishedFolder(id: String) = JSONObject()
        .put("__type", "DistinguishedFolderId:#Exchange").put("Id", id)

    private fun propertyUri(field: String) = JSONObject()
        .put("__type", "PropertyUri:#Exchange").put("FieldURI", field)

    private fun parseMails(bytes: ByteArray): List<MailItem> = responseItems(bytes).mapNotNull { item ->
        val id = item.optJSONObject("ItemId")?.optString("Id").orEmpty()
        if (id.isBlank()) return@mapNotNull null
        MailItem(
            id = id,
            subject = item.optString("Subject").ifBlank { "(No subject)" },
            sender = mailboxName(item.optJSONObject("From") ?: item.optJSONObject("Sender")),
            receivedAt = parseTime(item.optString("DateTimeReceived")),
            isRead = item.optBoolean("IsRead", false)
        )
    }.sortedByDescending { it.receivedAt }

    private fun parseMeetings(bytes: ByteArray): List<CalendarItem> = responseItems(bytes).mapNotNull { item ->
        val id = item.optJSONObject("ItemId")?.optString("Id").orEmpty()
        if (id.isBlank()) return@mapNotNull null
        val locationValue = item.opt("Location")
        val location = when (locationValue) {
            is JSONObject -> locationValue.optString("DisplayName")
            is String -> locationValue
            else -> ""
        }
        CalendarItem(
            id = id,
            subject = item.optString("Subject").ifBlank { "(No subject)" },
            startAt = parseTime(item.optString("Start")),
            endAt = parseTime(item.optString("End")),
            location = location,
            organizer = mailboxName(item.optJSONObject("Organizer")),
            isAllDay = item.optBoolean("IsAllDayEvent", false)
        )
    }.sortedBy { it.startAt }

    private fun responseItems(bytes: ByteArray): List<JSONObject> {
        val text = String(bytes, StandardCharsets.UTF_8)
        val root = runCatching { JSONObject(text) }.getOrElse {
            throw EwsException("The webmail response could not be read.")
        }
        val response = root.optJSONObject("Body")
            ?.optJSONObject("ResponseMessages")
            ?.optJSONArray("Items")
            ?.optJSONObject(0)
            ?: throw EwsException("The webmail response had an unexpected format.")
        val responseCode = response.optString("ResponseCode")
        if (responseCode.isNotBlank() && responseCode != "NoError") throw EwsException("Webmail error: $responseCode")
        val items = response.optJSONObject("RootFolder")?.optJSONArray("Items") ?: JSONArray()
        return buildList { for (index in 0 until items.length()) items.optJSONObject(index)?.let(::add) }
    }

    private fun mailboxName(value: JSONObject?): String {
        val mailbox = value?.optJSONObject("Mailbox") ?: value
        return mailbox?.optString("Name")?.ifBlank { mailbox.optString("EmailAddress") }.orEmpty()
    }

    private fun parseTime(value: String): Long {
        val dotNetMillis = Regex("/Date\\((-?\\d+)").find(value)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (dotNetMillis != null) return dotNetMillis
        return runCatching { Instant.parse(value).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli() }
            .getOrDefault(0L)
    }

    private fun formEncode(values: Map<String, String>) = values.entries.joinToString("&") {
        "${encode(it.key)}=${encode(it.value)}"
    }
    private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.toString())
    private fun absoluteUrl(location: String) = if (location.startsWith("http", true)) location else "https://mail.mtnirancell.ir$location"

    private data class HttpResult(val code: Int, val headers: Map<String?, List<String>>, val body: ByteArray) {
        fun header(name: String): String? = headers.entries.firstOrNull { it.key?.equals(name, true) == true }?.value?.firstOrNull()
    }

    companion object {
        private const val OWA_ROOT = "https://mail.mtnirancell.ir/owa/"
        private const val LOGIN_PAGE = "https://mail.mtnirancell.ir/owa/auth/logon.aspx?replaceCurrent=1&url=https%3a%2f%2fmail.mtnirancell.ir%2fowa%2f"
        private const val AUTH_URL = "https://mail.mtnirancell.ir/owa/auth.owa"
        private const val SERVICE_URL = "https://mail.mtnirancell.ir/owa/service.svc"
        private const val ANDROID_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"
    }
}
