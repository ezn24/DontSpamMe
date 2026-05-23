package io.github.ezn24.dontspammeau.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.ezn24.dontspammeau.data.BlockRule
import io.github.ezn24.dontspammeau.data.CallLogEntry
import io.github.ezn24.dontspammeau.data.CallRepository
import io.github.ezn24.dontspammeau.data.SyncLog
import io.github.ezn24.dontspammeau.data.SpamCache
import io.github.ezn24.dontspammeau.network.SpamCheckResult
import io.github.ezn24.dontspammeau.sync.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

data class DeviceCallLogEntry(
    val number: String,
    val name: String?,
    val type: Int,
    val date: Long,
    val duration: Long,
    val isSpam: Boolean,
    val spamSource: String = "",
    val spamReason: String = ""
)

class MainViewModel(private val repository: CallRepository, private val context: Context) : ViewModel() {

    // Database Flows
    val allRules: StateFlow<List<BlockRule>> = repository.allRulesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allLogs: StateFlow<List<CallLogEntry>> = repository.allLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val latestLogs: StateFlow<List<CallLogEntry>> = repository.latestLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncLogsFlow: StateFlow<List<SyncLog>> = repository.syncLogsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val syncLogs: StateFlow<List<SyncLog>> = syncLogsFlow

    val allSpamCache: StateFlow<List<SpamCache>> = repository.allSpamCacheFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // UI Configuration States
    private val _themeMode = MutableStateFlow(repository.getSetting("theme_mode_str", "system"))
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _pureBlackEnabled = MutableStateFlow(repository.getSetting("pure_black_enabled", true))
    val pureBlackEnabled: StateFlow<Boolean> = _pureBlackEnabled.asStateFlow()

    private val _useDynamicColor = MutableStateFlow(repository.getSetting("use_dynamic_color", false))
    val useDynamicColor: StateFlow<Boolean> = _useDynamicColor.asStateFlow()

    private val _language = MutableStateFlow(repository.getSetting("app_language", "en"))
    val language: StateFlow<String> = _language.asStateFlow()

    private val _blockHidden = MutableStateFlow(repository.getSetting("block_hidden_enabled", false))
    val blockHidden: StateFlow<Boolean> = _blockHidden.asStateFlow()

    private val _blockInternational = MutableStateFlow(repository.getSetting("block_international_enabled", false))
    val blockInternational: StateFlow<Boolean> = _blockInternational.asStateFlow()

    private val _bypassContacts = MutableStateFlow(repository.getSetting("bypass_contacts_enabled", true))
    val bypassContacts: StateFlow<Boolean> = _bypassContacts.asStateFlow()

    private val _onlineChecking = MutableStateFlow(repository.getSetting("online_checking_enabled", true))
    val onlineChecking: StateFlow<Boolean> = _onlineChecking.asStateFlow()

    private val _veriphoneKey = MutableStateFlow(repository.getVeriphoneKey())
    val veriphoneKey: StateFlow<String> = _veriphoneKey.asStateFlow()

    private val _reverseAuKey = MutableStateFlow(repository.getReverseAuKey())
    val reverseAuKey: StateFlow<String> = _reverseAuKey.asStateFlow()

    private val _syncInterval = MutableStateFlow(repository.getSyncInterval())
    val syncInterval: StateFlow<String> = _syncInterval.asStateFlow()

    // Sources Enabled States
    private val _veriphoneEnabled = MutableStateFlow(repository.isSourceEnabled("veriphone"))
    val veriphoneEnabled: StateFlow<Boolean> = _veriphoneEnabled.asStateFlow()

    private val _reverseAuEnabled = MutableStateFlow(repository.isSourceEnabled("reverse_australia"))
    val reverseAuEnabled: StateFlow<Boolean> = _reverseAuEnabled.asStateFlow()

    private val _unknownPhoneEnabled = MutableStateFlow(repository.isSourceEnabled("unknown_phone"))
    val unknownPhoneEnabled: StateFlow<Boolean> = _unknownPhoneEnabled.asStateFlow()

    private val _popupEnabled = MutableStateFlow(repository.getSetting("popup_enabled", true))
    val popupEnabled: StateFlow<Boolean> = _popupEnabled.asStateFlow()

    private val _popupYPosition = MutableStateFlow(repository.getSetting("popup_y_position", 300))
    val popupYPosition: StateFlow<Int> = _popupYPosition.asStateFlow()

    private val _spamAction = MutableStateFlow(repository.getSetting("spam_action", "block"))
    val spamAction: StateFlow<String> = _spamAction.asStateFlow()

    private val _deviceCallLogs = MutableStateFlow<List<DeviceCallLogEntry>?>(null)
    val deviceCallLogs: StateFlow<List<DeviceCallLogEntry>?> = _deviceCallLogs.asStateFlow()

    // Operation states
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _manualCheckResult = MutableStateFlow<SpamCheckResult?>(null)
    val manualCheckResult: StateFlow<SpamCheckResult?> = _manualCheckResult.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private var autoCheckJob: kotlinx.coroutines.Job? = null

    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "popup_y_position") {
            _popupYPosition.value = repository.getSetting("popup_y_position", 300)
        } else if (key == "popup_enabled") {
            _popupEnabled.value = repository.getSetting("popup_enabled", true)
        } else if (key == "spam_action") {
            _spamAction.value = repository.getSetting("spam_action", "block")
        }
    }

    init {
        val prefs = context.getSharedPreferences("dont_spam_me_prefs", Context.MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        // Enforce the current background sync setting on launch
        scheduleSyncWork(repository.getSyncInterval())
    }

    override fun onCleared() {
        super.onCleared()
        val prefs = context.getSharedPreferences("dont_spam_me_prefs", Context.MODE_PRIVATE)
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
    }

    // Toggle setting helpers
    fun toggleBlockHidden(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("block_hidden_enabled", enabled)
            _blockHidden.value = enabled
        }
    }

    fun toggleBlockInternational(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("block_international_enabled", enabled)
            _blockInternational.value = enabled
        }
    }

    fun toggleBypassContacts(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("bypass_contacts_enabled", enabled)
            _bypassContacts.value = enabled
        }
    }

    fun toggleOnlineChecking(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("online_checking_enabled", enabled)
            _onlineChecking.value = enabled
        }
    }

    fun toggleSource(source: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setSourceEnabled(source, enabled)
            when (source) {
                "veriphone" -> _veriphoneEnabled.value = enabled
                "reverse_australia" -> _reverseAuEnabled.value = enabled
                "unknown_phone" -> _unknownPhoneEnabled.value = enabled
            }
        }
    }

    fun saveVeriphoneKey(key: String) {
        viewModelScope.launch {
            repository.setVeriphoneKey(key)
            _veriphoneKey.value = key
        }
    }

    fun saveReverseAuKey(key: String) {
        viewModelScope.launch {
            repository.setReverseAuKey(key)
            _reverseAuKey.value = key
        }
    }

    fun updateThemeMode(mode: String) {
        viewModelScope.launch {
            repository.setSetting("theme_mode_str", mode)
            _themeMode.value = mode
        }
    }

    fun togglePureBlack(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("pure_black_enabled", enabled)
            _pureBlackEnabled.value = enabled
        }
    }

    fun toggleUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("use_dynamic_color", enabled)
            _useDynamicColor.value = enabled
        }
    }

    fun updateLanguage(lang: String) {
        viewModelScope.launch {
            repository.setSetting("app_language", lang)
            _language.value = lang
        }
    }

    fun togglePopup(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSetting("popup_enabled", enabled)
            _popupEnabled.value = enabled
        }
    }

    fun updateSpamAction(action: String) {
        viewModelScope.launch {
            repository.setSetting("spam_action", action)
            _spamAction.value = action
        }
    }

    fun resetPopupPosition() {
        viewModelScope.launch {
            repository.setSetting("popup_y_position", 300)
            _popupYPosition.value = 300
            val intent = android.content.Intent(context, io.github.ezn24.dontspammeau.service.SpamOverlayService::class.java).apply {
                action = io.github.ezn24.dontspammeau.service.SpamOverlayService.ACTION_DISMISS_POPUP
            }
            context.startService(intent)
        }
    }

    fun showTestPopup() {
        val language = repository.getSetting("app_language", "en")
        val strings = if (language == "zh-TW") TraditionalChineseStrings else EnglishStrings

        val intent = android.content.Intent(context, io.github.ezn24.dontspammeau.service.SpamOverlayService::class.java).apply {
            action = io.github.ezn24.dontspammeau.service.SpamOverlayService.ACTION_SHOW_TEST_POPUP
            putExtra(io.github.ezn24.dontspammeau.service.SpamOverlayService.EXTRA_NUMBER, "+61 488 880 006")
            putExtra(io.github.ezn24.dontspammeau.service.SpamOverlayService.EXTRA_CARRIER, "Optus Mobile Pty Ltd")
            putExtra(io.github.ezn24.dontspammeau.service.SpamOverlayService.EXTRA_SCORE, 92)
            putExtra(io.github.ezn24.dontspammeau.service.SpamOverlayService.EXTRA_REASON, strings.testSpamReason)
        }
        context.startService(intent)
    }

    fun deleteSpamCache(number: String) {
        viewModelScope.launch {
            repository.deleteSpamCache(number)
        }
    }

    fun clearAllSpamCache() {
        viewModelScope.launch {
            repository.clearAllSpamCache()
        }
    }

    // Rules managers
    fun addRule(pattern: String, isBlacklist: Boolean, label: String) {
        viewModelScope.launch {
            val rule = BlockRule(pattern = pattern.trim(), isBlacklist = isBlacklist, label = label.trim())
            repository.blockRuleDao.insertRule(rule)
        }
    }

    fun deleteRule(rule: BlockRule) {
        viewModelScope.launch {
            repository.blockRuleDao.deleteRule(rule)
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.callLogDao.clearLogs()
        }
    }

    // Manual sync execution
    fun triggerManualSync() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                repository.syncLatestSpamData()
            } catch (e: Exception) {
                // Handled internally, sync log written
            } finally {
                _isSyncing.value = false
            }
        }
    }

    // Manual phone checking
    fun performManualCheck(number: String) {
        if (number.trim().isEmpty()) return
        viewModelScope.launch {
            _isChecking.value = true
            _manualCheckResult.value = null
            try {
                val res = repository.evaluateNumber(number)
                _manualCheckResult.value = res
                refreshDeviceCallLogs()
            } catch (e: Exception) {
                _manualCheckResult.value = SpamCheckResult(
                    isSpam = false,
                    comments = "Lookup failed: ${e.message}"
                )
            } finally {
                _isChecking.value = false
            }
        }
    }

    fun clearManualCheck() {
        _manualCheckResult.value = null
    }

    // WorkManager configurations
    fun updateSyncInterval(interval: String) {
        viewModelScope.launch {
            repository.setSyncInterval(interval)
            _syncInterval.value = interval
            scheduleSyncWork(interval)
        }
    }

    private fun scheduleSyncWork(interval: String) {
        val workManager = WorkManager.getInstance(context)
        if (interval == "none") {
            workManager.cancelUniqueWork("SpamDbSyncWork")
            return
        }

        val repeatIntervalHours = when (interval) {
            "12h" -> 12L
            "24h" -> 24L
            "48h" -> 48L
            else -> 24L
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val syncRequest = PeriodicWorkRequestBuilder<SyncWorker>(
            repeatIntervalHours, TimeUnit.HOURS
        )
        .setConstraints(constraints)
        .build()

        workManager.enqueueUniquePeriodicWork(
            "SpamDbSyncWork",
            ExistingPeriodicWorkPolicy.UPDATE,
            syncRequest
        )
    }

    fun refreshDeviceCallLogs(triggerAutoCheck: Boolean = true) {
        android.util.Log.d("MainViewModel", "Refreshing device call logs (autoCheck=$triggerAutoCheck)")
        if (triggerAutoCheck) {
            _deviceCallLogs.value = null
            autoCheckJob?.cancel()
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) 
                != PackageManager.PERMISSION_GRANTED) {
                _deviceCallLogs.value = emptyList()
                return@launch
            }
            
            val logs = mutableListOf<DeviceCallLogEntry>()
            val uri = CallLog.Calls.CONTENT_URI
            val projection = arrayOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION
            )
            
            try {
                val cursor = context.contentResolver.query(
                    uri,
                    projection,
                    null,
                    null,
                    "${CallLog.Calls.DATE} DESC"
                )
                
                val uncheckedNumbers = mutableListOf<String>()
                cursor?.use { cur ->
                    val numberIndex = cur.getColumnIndex(CallLog.Calls.NUMBER)
                    val nameIndex = cur.getColumnIndex(CallLog.Calls.CACHED_NAME)
                    val typeIndex = cur.getColumnIndex(CallLog.Calls.TYPE)
                    val dateIndex = cur.getColumnIndex(CallLog.Calls.DATE)
                    val durationIndex = cur.getColumnIndex(CallLog.Calls.DURATION)
                    
                    val rawCalls = mutableListOf<RawCallData>()
                    val cleanedNumbers = mutableSetOf<String>()
                    
                    var count = 0
                    while (cur.moveToNext() && count < 50) {
                        val number = cur.getString(numberIndex) ?: ""
                        val name = cur.getString(nameIndex)
                        val type = cur.getInt(typeIndex)
                        val date = cur.getLong(dateIndex)
                        val duration = cur.getLong(durationIndex)
                        val cleaned = number.replace(Regex("[()\\s\\-]"), "")
                        
                        rawCalls.add(RawCallData(number, name, type, date, duration, cleaned))
                        if (cleaned.isNotEmpty()) {
                            cleanedNumbers.add(cleaned)
                        }
                        count++
                    }
                    
                    // Batch query Room database for all cleaned numbers at once
                    val cacheList = if (cleanedNumbers.isNotEmpty()) {
                        repository.spamCacheDao.getCacheForNumbers(cleanedNumbers.toList())
                    } else {
                        emptyList()
                    }
                    val cacheMap = cacheList.associateBy { it.number }
                    
                    for (raw in rawCalls) {
                        val cacheEntry = cacheMap[raw.cleaned]
                        logs.add(
                            DeviceCallLogEntry(
                                number = raw.number,
                                name = raw.name,
                                type = raw.type,
                                date = raw.date,
                                duration = raw.duration,
                                isSpam = cacheEntry?.isSpam ?: false,
                                spamSource = cacheEntry?.source ?: "",
                                spamReason = cacheEntry?.comments ?: ""
                            )
                        )
                        
                        if (raw.cleaned.isNotEmpty() && !cacheMap.containsKey(raw.cleaned)) {
                            uncheckedNumbers.add(raw.number)
                        }
                    }
                    
                    android.util.Log.d("MainViewModel", "Fetched ${logs.size} call logs. Unchecked: ${uncheckedNumbers.size}")
                    _deviceCallLogs.value = logs
                    
                    if (triggerAutoCheck) {
                        val onlineCheckingEnabled = repository.getSetting("online_checking_enabled", true)
                        if (onlineCheckingEnabled && uncheckedNumbers.isNotEmpty()) {
                            autoCheckJob = viewModelScope.launch(Dispatchers.IO) {
                                for (number in uncheckedNumbers.distinct()) {
                                    if (!isActive) break
                                    try {
                                        android.util.Log.d("MainViewModel", "Auto checking call log number: $number")
                                        repository.evaluateNumber(number)
                                        // Refresh view locally (do not restart auto-checking loop)
                                        refreshDeviceCallLogs(triggerAutoCheck = false)
                                        // Throttle checks
                                        kotlinx.coroutines.delay(2000)
                                    } catch (e: Exception) {
                                        android.util.Log.e("MainViewModel", "Auto check failed for $number: ${e.message}")
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("MainViewModel", "Error fetching call logs: ${e.message}")
            }
        }
    }
}

private data class RawCallData(
    val number: String,
    val name: String?,
    val type: Int,
    val date: Long,
    val duration: Long,
    val cleaned: String
)
