package ir.mtn.mailwatcher

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.mtn.mailwatcher.data.CalendarItem
import ir.mtn.mailwatcher.data.MailItem
import ir.mtn.mailwatcher.data.usernameLocalPart
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                MailWatcherTheme { MainScreen(viewModel) }
            }
        }
    }
}

@Composable
private fun MailWatcherTheme(content: @Composable () -> Unit) {
    val colors = lightColorScheme(
        primary = Color(0xFF5B4A00), onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE16A), onPrimaryContainer = Color(0xFF211B00),
        secondary = Color(0xFF5D5B4B), background = Color(0xFFFFFBFF), surface = Color(0xFFFFFBFF)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(Unit) { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); viewModel.dismissError() }
    }
    if (state.showSettings) {
        SettingsDialog(
            usernameLocalPart(state.settings.username), state.settings.password,
            state.settings.intervalMinutes, state.settings.reminderMinutes,
            !state.settings.isConfigured, viewModel::closeSettings, viewModel::saveSettings
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("MTN notify") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                actions = {
                    if (state.isLoading) CircularProgressIndicator(Modifier.width(28.dp), strokeWidth = 3.dp)
                    else IconButton(viewModel::refresh) { Icon(Icons.Default.Refresh, "Refresh") }
                    IconButton(viewModel::openSettings) { Icon(Icons.Default.Settings, "Settings") }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selectedTab == 0, { selectedTab = 0 }, { Icon(Icons.Default.Email, null) }, label = { Text("Emails") })
                NavigationBarItem(selectedTab == 1, { selectedTab = 1 }, { Icon(Icons.Default.CalendarMonth, null) }, label = { Text("Meetings") })
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LastSyncRow(state.snapshot.syncedAt, state.settings.intervalMinutes)
            if (selectedTab == 0) MailList(state.snapshot.mails) else CalendarList(state.snapshot.meetings)
        }
    }
}

@Composable
private fun LastSyncRow(syncedAt: Long, interval: Int) {
    val text = if (syncedAt == 0L) "Not synced yet" else "Last update: ${formatDateTime(syncedAt)}"
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.SpaceBetween) {
        Text(text, style = MaterialTheme.typography.labelMedium)
        Text("Every $interval min", style = MaterialTheme.typography.labelMedium)
    }
    HorizontalDivider()
}

private data class MailThread(val subject: String, val mails: List<MailItem>) {
    val latest: MailItem get() = mails.maxBy { it.receivedAt }
    val hasUnread: Boolean get() = mails.any { !it.isRead }
}

@Composable
private fun MailList(mails: List<MailItem>) {
    if (mails.isEmpty()) return EmptyState("No emails to display")
    val threads = mails.groupBy { normalizedSubject(it.subject) }
        .map { (_, group) -> MailThread(group.maxBy { it.receivedAt }.subject, group) }
        .sortedByDescending { it.latest.receivedAt }
    LazyColumn(Modifier.fillMaxSize()) {
        items(threads, key = { normalizedSubject(it.subject) }) { MailThreadRow(it) }
    }
}

@Composable
private fun MailThreadRow(thread: MailThread) {
    val context = LocalContext.current
    val latest = thread.latest
    Column(
        Modifier.fillMaxWidth().clickable { context.startActivity(WebMailActivity.mailIntent(context, latest.id)) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (thread.hasUnread) Box(
                Modifier.padding(end = 8.dp).size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
            )
            Text(thread.subject, fontWeight = if (thread.hasUnread) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
            Text(formatTime(latest.receivedAt), style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(latest.sender.ifBlank { "Unknown sender" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            if (thread.mails.size > 1) Text("${thread.mails.size} messages", style = MaterialTheme.typography.labelSmall)
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

private fun normalizedSubject(subject: String): String = subject
    .replace(Regex("(?i)^(\\s*(re|fw|fwd)\\s*:\\s*)+"), "")
    .trim().lowercase(Locale.ROOT).ifBlank { "(no subject)" }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CalendarList(meetings: List<CalendarItem>) {
    if (meetings.isEmpty()) return EmptyState("No meetings in the next 30 days")
    val zone = ZoneId.systemDefault()
    val grouped = meetings.groupBy { Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalDate() }.toSortedMap()
    LazyColumn(Modifier.fillMaxSize()) {
        grouped.forEach { (date, dailyMeetings) ->
            stickyHeader {
                Text(
                    date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)),
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold
                )
            }
            items(dailyMeetings, key = { it.id + it.startAt }) { MeetingCard(it) }
        }
    }
}

@Composable
private fun MeetingCard(meeting: CalendarItem) {
    val context = LocalContext.current
    val hasEnded = meeting.endAt <= System.currentTimeMillis()
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)
            .clickable { context.startActivity(WebMailActivity.meetingIntent(context, meeting.id)) }
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(meeting.subject, style = MaterialTheme.typography.titleMedium, fontWeight = if (hasEnded) FontWeight.Normal else FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            InfoRow(Icons.Default.Schedule, if (meeting.isAllDay) "All day" else "${formatTime(meeting.startAt)} – ${formatTime(meeting.endAt)}")
            if (meeting.location.isNotBlank()) InfoRow(Icons.Default.LocationOn, meeting.location)
            if (meeting.organizer.isNotBlank()) InfoRow(Icons.Default.Person, meeting.organizer)
        }
    }
}

@Composable
private fun InfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
        Icon(icon, null, Modifier.width(18.dp), tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(6.dp)); Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EmptyState(message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(message, color = MaterialTheme.colorScheme.secondary) }
}

@Composable
private fun SettingsDialog(
    initialUsername: String, initialPassword: String, initialInterval: Int, initialReminder: Int,
    required: Boolean, onDismiss: () -> Unit, onSave: (String, String, Int, Int) -> Unit
) {
    var username by remember(initialUsername) { mutableStateOf(initialUsername) }
    var password by remember(initialPassword) { mutableStateOf(initialPassword) }
    var interval by remember(initialInterval) { mutableStateOf(initialInterval.toString()) }
    var reminder by remember(initialReminder) { mutableStateOf(initialReminder.toString()) }
    AlertDialog(
        onDismissRequest = { if (!required) onDismiss() },
        title = { Text("Connection settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Credentials are encrypted and stored only on this device.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(username, { username = it }, Modifier.fillMaxWidth(), label = { Text("Username") },
                    suffix = { Text("@mtnirancell.ir") }, supportingText = { Text("Enter only the part before @") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(interval, { if (it.all(Char::isDigit)) interval = it }, Modifier.fillMaxWidth(),
                    label = { Text("Background refresh interval (minutes)") }, supportingText = { Text("Android minimum: 15 minutes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(reminder, { if (it.all(Char::isDigit)) reminder = it }, Modifier.fillMaxWidth(),
                    label = { Text("Meeting reminder (minutes before)") }, supportingText = { Text("Set to 0 to disable reminders") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            }
        },
        confirmButton = {
            Button({ onSave(username, password, interval.toIntOrNull() ?: 15, reminder.toIntOrNull() ?: 15) }) {
                Text("Save and connect")
            }
        },
        dismissButton = { if (!required) TextButton(onDismiss) { Text("Cancel") } }
    )
}

private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val dateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)
private fun formatTime(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(timeFormatter)
private fun formatDateTime(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateTimeFormatter)
