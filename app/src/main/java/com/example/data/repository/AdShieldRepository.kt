package com.example.data.repository

import android.util.Log
import com.example.data.blocklist.DefaultBlocklists
import com.example.data.blocklist.HostsListParser
import com.example.data.local.AdShieldDatabase
import com.example.data.local.entity.BlockCategoryEntity
import com.example.data.local.entity.BlockDomainEntity
import com.example.data.local.entity.CustomRuleEntity
import com.example.data.local.entity.DnsLogEntity
import com.example.data.local.entity.ExcludedAppEntity
import com.example.domain.matcher.DomainMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class ListUpdateResult(
    val success: Boolean,
    val totalDomains: Int,
    val updatedFromNetwork: Int
)

class AdShieldRepository(
    private val database: AdShieldDatabase,
    val domainMatcher: DomainMatcher
) {
    private val blocklistDao = database.blocklistDao()
    private val customRuleDao = database.customRuleDao()
    private val excludedAppDao = database.excludedAppDao()
    private val dnsLogDao = database.dnsLogDao()

    private val seedMutex = Mutex()
    private val matcherMutex = Mutex()

    private val updateHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val categoriesFlow: Flow<List<BlockCategoryEntity>> = blocklistDao.observeCategories()
    val activeDomainCountFlow: Flow<Int> = blocklistDao.observeActiveDomainCount()
    val customRulesFlow: Flow<List<CustomRuleEntity>> = customRuleDao.observeRules()
    val excludedAppsFlow: Flow<List<ExcludedAppEntity>> = excludedAppDao.observeExcludedApps()
    val excludedPackagesFlow: Flow<List<String>> = excludedAppDao.observeExcludedPackageNames()
    val recentLogsFlow: Flow<List<DnsLogEntity>> = dnsLogDao.observeRecentLogs(limit = 350)
    val blockedCountFlow: Flow<Int> = dnsLogDao.observeBlockedCount()
    val blockedAdsCountFlow: Flow<Int> = dnsLogDao.observeBlockedAdsCount()
    val blockedTrackersCountFlow: Flow<Int> = dnsLogDao.observeBlockedTrackersCount()
    val totalQueriesCountFlow: Flow<Int> = dnsLogDao.observeTotalQueriesCount()
    val totalBytesSavedFlow: Flow<Long> = dnsLogDao.observeTotalBytesSaved()

    suspend fun ensureInitialized() {
        seedMutex.withLock {
            val existing = blocklistDao.getCategoriesOnce()
            if (existing.isEmpty()) {
                val now = System.currentTimeMillis()
                val defaults = DefaultBlocklists.defaultCategories(now)
                blocklistDao.upsertCategories(defaults)
                blocklistDao.replaceDomainsForCategory(
                    categoryId = DefaultBlocklists.CATEGORY_ADS,
                    domains = DefaultBlocklists.adsDomains.map {
                        BlockDomainEntity(domain = it, categoryId = DefaultBlocklists.CATEGORY_ADS)
                    },
                    updatedAt = now
                )
                blocklistDao.replaceDomainsForCategory(
                    categoryId = DefaultBlocklists.CATEGORY_TRACKERS,
                    domains = DefaultBlocklists.trackerDomains.map {
                        BlockDomainEntity(domain = it, categoryId = DefaultBlocklists.CATEGORY_TRACKERS)
                    },
                    updatedAt = now
                )
                blocklistDao.replaceDomainsForCategory(
                    categoryId = DefaultBlocklists.CATEGORY_MALWARE,
                    domains = DefaultBlocklists.malwareDomains.map {
                        BlockDomainEntity(domain = it, categoryId = DefaultBlocklists.CATEGORY_MALWARE)
                    },
                    updatedAt = now
                )
            }
        }
        reloadMatcher()
    }

    suspend fun reloadMatcher() {
        matcherMutex.withLock {
            val enabledDomains = withContext(Dispatchers.IO) {
                blocklistDao.getEnabledDomainsOnce()
            }
            val customRules = withContext(Dispatchers.IO) {
                customRuleDao.getRulesOnce()
            }
            val allowList = ArrayList<String>()
            val customBlockList = ArrayList<String>()
            for (rule in customRules) {
                if (rule.isAllowRule) allowList.add(rule.domain) else customBlockList.add(rule.domain)
            }
            domainMatcher.rebuild(
                categoryDomains = enabledDomains.map { it.domain to it.categoryId },
                customAllowDomains = allowList,
                customBlockDomains = customBlockList
            )
        }
    }

    suspend fun setCategoryEnabled(categoryId: String, enabled: Boolean) {
        blocklistDao.setCategoryEnabled(categoryId, enabled)
        reloadMatcher()
    }

    suspend fun addCustomRule(rawDomain: String, isAllowRule: Boolean): Boolean {
        val normalized = DomainMatcher.normalizeDomain(rawDomain)
        if (!DomainMatcher.isValidDomain(normalized)) return false
        customRuleDao.upsertRule(
            CustomRuleEntity(
                domain = normalized,
                isAllowRule = isAllowRule,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        reloadMatcher()
        return true
    }

    suspend fun removeCustomRule(domain: String) {
        customRuleDao.deleteRule(DomainMatcher.normalizeDomain(domain))
        reloadMatcher()
    }

    suspend fun setAppExcluded(packageName: String, appName: String, excluded: Boolean) {
        if (excluded) {
            excludedAppDao.insertExcludedApp(
                ExcludedAppEntity(packageName = packageName, appName = appName)
            )
        } else {
            excludedAppDao.deleteExcludedApp(packageName)
        }
    }

    suspend fun getExcludedPackagesOnce(): List<String> {
        return excludedAppDao.getExcludedPackageNamesOnce()
    }

    suspend fun recordDnsLogs(logs: List<DnsLogEntity>) {
        if (logs.isEmpty()) return
        dnsLogDao.insertLogs(logs)
        dnsLogDao.trimOldLogs(keepCount = 1500)
    }

    suspend fun clearLogs() {
        dnsLogDao.clearLogs()
    }

    suspend fun refreshBlocklists(): ListUpdateResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val now = System.currentTimeMillis()
        var networkUpdatedCount = 0

        val builtInByCategory = mapOf(
            DefaultBlocklists.CATEGORY_ADS to DefaultBlocklists.adsDomains,
            DefaultBlocklists.CATEGORY_TRACKERS to DefaultBlocklists.trackerDomains,
            DefaultBlocklists.CATEGORY_MALWARE to DefaultBlocklists.malwareDomains
        )

        for ((categoryId, fallbackList) in builtInByCategory) {
            val remoteUrl = DefaultBlocklists.remoteSources[categoryId]
            val fetchedDomains = if (remoteUrl != null) {
                fetchRemoteDomains(remoteUrl)
            } else {
                emptyList()
            }

            val merged = LinkedHashSet<String>(fallbackList.size + fetchedDomains.size)
            merged.addAll(fallbackList)
            if (fetchedDomains.isNotEmpty()) {
                // Cap single category sync to 25,000 entries to keep Room & Trie lean on mobile RAM
                merged.addAll(fetchedDomains.take(25_000))
                networkUpdatedCount++
            }

            blocklistDao.replaceDomainsForCategory(
                categoryId = categoryId,
                domains = merged.map { BlockDomainEntity(domain = it, categoryId = categoryId) },
                updatedAt = now
            )
        }

        reloadMatcher()
        ListUpdateResult(
            success = networkUpdatedCount > 0,
            totalDomains = domainMatcher.activeRuleCount(),
            updatedFromNetwork = networkUpdatedCount
        )
    }

    private fun fetchRemoteDomains(url: String): List<String> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "AdShield-Android/1.0")
                .build()
            updateHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string() ?: return emptyList()
                HostsListParser.parseDomains(body)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed remote blocklist refresh from $url: ${e.message}")
            emptyList()
        }
    }

    companion object {
        private const val TAG = "AdShieldRepository"
    }
}
