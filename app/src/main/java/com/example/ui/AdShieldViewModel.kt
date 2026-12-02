package com.example.ui

import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AdShieldApplication
import com.example.R
import com.example.data.apps.InstalledAppInfo
import com.example.data.local.entity.BlockCategoryEntity
import com.example.data.local.entity.CustomRuleEntity
import com.example.data.local.entity.DnsLogEntity
import com.example.data.preferences.AppThemeMode
import com.example.data.preferences.UpstreamDnsServer
import com.example.data.preferences.UserPreferences
import com.example.domain.matcher.DomainMatcher
import com.example.vpn.AdShieldVpnService
import com.example.vpn.VpnConnectionState
import com.example.vpn.VpnRuntimeStatus
import com.example.vpn.VpnStateHolder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ActivityFilter {
    ALL,
    BLOCKED,
    ALLOWED
}

data class HomeStatsState(
    val vpnStatus: VpnRuntimeStatus = VpnRuntimeStatus(),
    val blockedAdsCount: Int = 0,
    val blockedTrackersCount: Int = 0,
    val totalBlockedCount: Int = 0,
    val totalQueriesCount: Int = 0,
    val totalBytesSaved: Long = 0L,
    val activeDomainCount: Int = 0
)

data class ActivityUiState(
    val logs: List<DnsLogEntity> = emptyList(),
    val filter: ActivityFilter = ActivityFilter.ALL,
    val searchQuery: String = ""
)

data class AppsUiState(
    val apps: List<InstalledAppInfo> = emptyList(),
    val searchQuery: String = "",
    val isLoading: Boolean = true,
    val excludedCount: Int = 0
)

data class BlocklistsUiState(
    val categories: List<BlockCategoryEntity> = emptyList(),
    val customRules: List<CustomRuleEntity> = emptyList(),
    val isUpdating: Boolean = false
)

class AdShieldViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as AdShieldApplication
    private val repository = app.repository
    private val preferencesRepository = app.preferencesRepository
    private val appsDataSource = app.installedAppsDataSource

    private val _activityFilter = MutableStateFlow(ActivityFilter.ALL)
    private val _activitySearch = MutableStateFlow("")
    private val _appsSearch = MutableStateFlow("")
    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _appsLoading = MutableStateFlow(true)
    private val _isUpdatingLists = MutableStateFlow(false)
    private val _batteryExempted = MutableStateFlow(checkBatteryExempted(application))
    private val _diagnosticsResult = MutableStateFlow<String?>(null)

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    val userPreferences: StateFlow<UserPreferences> = preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val homeStatsState: StateFlow<HomeStatsState> = combine(
        VpnStateHolder.status,
        repository.blockedAdsCountFlow,
        repository.blockedTrackersCountFlow,
        repository.blockedCountFlow,
        repository.totalQueriesCountFlow,
        repository.totalBytesSavedFlow,
        repository.activeDomainCountFlow
    ) { values ->
        HomeStatsState(
            vpnStatus = values[0] as VpnRuntimeStatus,
            blockedAdsCount = values[1] as Int,
            blockedTrackersCount = values[2] as Int,
            totalBlockedCount = values[3] as Int,
            totalQueriesCount = values[4] as Int,
            totalBytesSaved = values[5] as Long,
            activeDomainCount = values[6] as Int
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeStatsState())

    val activityUiState: StateFlow<ActivityUiState> = combine(
        repository.recentLogsFlow,
        _activityFilter,
        _activitySearch
    ) { logs, filter, query ->
        val trimmedQuery = query.trim().lowercase()
        val filtered = logs.filter { entry ->
            val matchesFilter = when (filter) {
                ActivityFilter.ALL -> true
                ActivityFilter.BLOCKED -> entry.isBlocked
                ActivityFilter.ALLOWED -> !entry.isBlocked
            }
            val matchesQuery = if (trimmedQuery.isEmpty()) {
                true
            } else {
                entry.domain.contains(trimmedQuery, ignoreCase = true) ||
                    entry.appName.contains(trimmedQuery, ignoreCase = true) ||
                    entry.packageName.contains(trimmedQuery, ignoreCase = true)
            }
            matchesFilter && matchesQuery
        }
        ActivityUiState(
            logs = filtered,
            filter = filter,
            searchQuery = query
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ActivityUiState())

    val appsUiState: StateFlow<AppsUiState> = combine(
        _installedApps,
        repository.excludedPackagesFlow,
        _appsSearch,
        _appsLoading
    ) { apps, excludedPackages, query, isLoading ->
        val excludedSet = excludedPackages.toSet()
        val trimmed = query.trim().lowercase()
        val merged = apps.map { it.copy(isExcluded = excludedSet.contains(it.packageName)) }
            .filter { item ->
                trimmed.isEmpty() ||
                    item.appName.lowercase().contains(trimmed) ||
                    item.packageName.lowercase().contains(trimmed)
            }
            .sortedWith(
                compareByDescending<InstalledAppInfo> { it.isExcluded }
                    .thenBy { it.appName.lowercase() }
            )
        AppsUiState(
            apps = merged,
            searchQuery = query,
            isLoading = isLoading,
            excludedCount = excludedSet.size
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppsUiState())

    val blocklistsUiState: StateFlow<BlocklistsUiState> = combine(
        repository.categoriesFlow,
        repository.customRulesFlow,
        _isUpdatingLists
    ) { categories, customRules, isUpdating ->
        BlocklistsUiState(
            categories = categories,
            customRules = customRules,
            isUpdating = isUpdating
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BlocklistsUiState())

    val batteryExempted: StateFlow<Boolean> = _batteryExempted.asStateFlow()
    val diagnosticsResult: StateFlow<String?> = _diagnosticsResult.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
            loadInstalledApps()
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            _appsLoading.value = true
            val excludedSet = repository.getExcludedPackagesOnce().toSet()
            _installedApps.value = appsDataSource.getLaunchableApps(excludedSet)
            _appsLoading.value = false
        }
    }

    fun stopVpnProtection() {
        AdShieldVpnService.stop(app)
    }

    fun startVpnProtection() {
        VpnStateHolder.clearError()
        AdShieldVpnService.start(app)
    }

    fun onVpnPermissionDenied() {
        VpnStateHolder.setConnectionState(
            VpnConnectionState.DISCONNECTED,
            app.getString(R.string.error_vpn_permission_denied)
        )
        _snackbarMessages.tryEmit(app.getString(R.string.error_vpn_permission_denied))
    }

    fun setActivityFilter(filter: ActivityFilter) {
        _activityFilter.value = filter
    }

    fun setActivitySearch(query: String) {
        _activitySearch.value = query
    }

    fun whitelistDomainFromLog(domain: String) {
        viewModelScope.launch {
            if (repository.addCustomRule(domain, isAllowRule = true)) {
                _snackbarMessages.tryEmit(app.getString(R.string.snackbar_domain_whitelisted, domain))
            }
        }
    }

    fun blockDomainFromLog(domain: String) {
        viewModelScope.launch {
            if (repository.addCustomRule(domain, isAllowRule = false)) {
                _snackbarMessages.tryEmit(app.getString(R.string.snackbar_domain_blocked, domain))
            }
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
        }
    }

    fun setAppsSearch(query: String) {
        _appsSearch.value = query
    }

    fun toggleAppExclusion(appInfo: InstalledAppInfo, excluded: Boolean) {
        viewModelScope.launch {
            repository.setAppExcluded(appInfo.packageName, appInfo.appName, excluded)
            AdShieldVpnService.reloadExclusionsIfActive(app)
        }
    }

    fun toggleCategory(categoryId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setCategoryEnabled(categoryId, enabled)
        }
    }

    suspend fun addCustomRule(domain: String, isAllowRule: Boolean): Boolean {
        val ok = repository.addCustomRule(domain, isAllowRule)
        if (ok) {
            val normalized = DomainMatcher.normalizeDomain(domain)
            val msg = if (isAllowRule) {
                app.getString(R.string.snackbar_domain_whitelisted, normalized)
            } else {
                app.getString(R.string.snackbar_domain_blocked, normalized)
            }
            _snackbarMessages.tryEmit(msg)
        }
        return ok
    }

    fun removeCustomRule(domain: String) {
        viewModelScope.launch {
            repository.removeCustomRule(domain)
        }
    }

    fun refreshBlocklists() {
        if (_isUpdatingLists.value) return
        viewModelScope.launch {
            _isUpdatingLists.value = true
            val result = repository.refreshBlocklists()
            _isUpdatingLists.value = false
            if (result.success) {
                _snackbarMessages.tryEmit(
                    app.getString(R.string.list_updated_message, result.totalDomains)
                )
            } else {
                _snackbarMessages.tryEmit(app.getString(R.string.list_update_failed))
            }
        }
    }

    fun setUpstreamDnsServer(server: UpstreamDnsServer) {
        viewModelScope.launch {
            preferencesRepository.setUpstreamDnsServer(server)
        }
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutoStartOnBoot(enabled)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun refreshBatteryStatus() {
        _batteryExempted.value = checkBatteryExempted(app)
    }

    fun testDomainLookup(rawDomain: String) {
        val normalized = DomainMatcher.normalizeDomain(rawDomain)
        if (!DomainMatcher.isValidDomain(normalized)) {
            _diagnosticsResult.value = app.getString(R.string.error_invalid_domain)
            return
        }
        val result = repository.domainMatcher.match(normalized)
        val dnsName = userPreferences.value.upstreamDnsServer.titleAr
        _diagnosticsResult.value = if (result.isBlocked) {
            app.getString(R.string.diagnostics_result_blocked, normalized)
        } else {
            app.getString(R.string.diagnostics_result_allowed, normalized, dnsName)
        }
    }

    private fun checkBatteryExempted(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }
}
