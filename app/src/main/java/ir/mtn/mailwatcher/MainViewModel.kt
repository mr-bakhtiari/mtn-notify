package ir.mtn.mailwatcher

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.mtn.mailwatcher.data.AccountSettings
import ir.mtn.mailwatcher.data.CacheStore
import ir.mtn.mailwatcher.data.EwsClient
import ir.mtn.mailwatcher.data.SecureSettings
import ir.mtn.mailwatcher.data.SyncSnapshot
import ir.mtn.mailwatcher.data.normalizeUsername
import ir.mtn.mailwatcher.sync.SyncScheduler
import ir.mtn.mailwatcher.sync.MeetingReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val settings: AccountSettings = AccountSettings(),
    val snapshot: SyncSnapshot = SyncSnapshot(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val showSettings: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val secureSettings = SecureSettings(application)
    private val cache = CacheStore(application)
    private val _uiState = MutableStateFlow(
        MainUiState(
            settings = secureSettings.load(),
            snapshot = cache.load(),
            showSettings = !secureSettings.load().isConfigured
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        // Opening the app acknowledges all currently displayed items. Future
        // background syncs will notify only for items that arrive afterwards.
        cache.updateBaselines(_uiState.value.snapshot)
        if (_uiState.value.settings.isConfigured) {
            SyncScheduler.schedule(application, _uiState.value.settings.intervalMinutes)
            refresh()
        }
    }

    fun openSettings() = _uiState.update { it.copy(showSettings = true) }
    fun closeSettings() = _uiState.update { it.copy(showSettings = false) }
    fun dismissError() = _uiState.update { it.copy(error = null) }

    fun saveSettings(username: String, password: String, intervalMinutes: Int, reminderMinutes: Int) {
        val settings = AccountSettings(
            normalizeUsername(username),
            password,
            intervalMinutes.coerceAtLeast(15),
            reminderMinutes.coerceAtLeast(0)
        )
        if (!settings.isConfigured) {
            _uiState.update { it.copy(error = "Enter your username and password.") }
            return
        }
        secureSettings.save(settings)
        SyncScheduler.schedule(getApplication(), settings.intervalMinutes)
        _uiState.update { it.copy(settings = settings, showSettings = false, error = null) }
        refresh()
    }

    fun refresh() {
        val settings = _uiState.value.settings
        if (!settings.isConfigured || _uiState.value.isLoading) return
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { EwsClient(settings).fetchSnapshot() } }
                .onSuccess { snapshot ->
                    withContext(Dispatchers.IO) {
                        cache.save(snapshot)
                        cache.updateBaselines(snapshot)
                        MeetingReminderScheduler.schedule(getApplication(), snapshot.meetings, settings.reminderMinutes)
                    }
                    _uiState.update { it.copy(snapshot = snapshot, isLoading = false) }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, error = error.message ?: "Refresh failed.")
                    }
                }
        }
    }
}
