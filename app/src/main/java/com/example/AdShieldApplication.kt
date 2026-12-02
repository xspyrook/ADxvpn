package com.example

import android.app.Application
import com.example.data.apps.InstalledAppsDataSource
import com.example.data.local.AdShieldDatabase
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.AdShieldRepository
import com.example.domain.matcher.DomainMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AdShieldApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: AdShieldDatabase by lazy { AdShieldDatabase.getInstance(this) }
    val domainMatcher: DomainMatcher by lazy { DomainMatcher() }
    val repository: AdShieldRepository by lazy { AdShieldRepository(database, domainMatcher) }
    val preferencesRepository: UserPreferencesRepository by lazy { UserPreferencesRepository(this) }
    val installedAppsDataSource: InstalledAppsDataSource by lazy { InstalledAppsDataSource(this) }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            repository.ensureInitialized()
        }
    }
}
