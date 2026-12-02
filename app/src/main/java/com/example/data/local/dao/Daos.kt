package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.local.entity.BlockCategoryEntity
import com.example.data.local.entity.BlockDomainEntity
import com.example.data.local.entity.CustomRuleEntity
import com.example.data.local.entity.DnsLogEntity
import com.example.data.local.entity.ExcludedAppEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BlocklistDao {
    @Query("SELECT * FROM block_categories ORDER BY id ASC")
    fun observeCategories(): Flow<List<BlockCategoryEntity>>

    @Query("SELECT * FROM block_categories ORDER BY id ASC")
    suspend fun getCategoriesOnce(): List<BlockCategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategories(categories: List<BlockCategoryEntity>)

    @Query("UPDATE block_categories SET enabled = :enabled WHERE id = :id")
    suspend fun setCategoryEnabled(id: String, enabled: Boolean)

    @Query("UPDATE block_categories SET domainCount = :count, lastUpdatedMillis = :updatedAt WHERE id = :id")
    suspend fun updateCategoryStats(id: String, count: Int, updatedAt: Long)

    @Query(
        """
        SELECT d.* FROM block_domains d
        INNER JOIN block_categories c ON d.categoryId = c.id
        WHERE c.enabled = 1
        """
    )
    suspend fun getEnabledDomainsOnce(): List<BlockDomainEntity>

    @Query(
        """
        SELECT COALESCE(SUM(domainCount), 0) FROM block_categories
        WHERE enabled = 1
        """
    )
    fun observeActiveDomainCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDomains(domains: List<BlockDomainEntity>)

    @Query("DELETE FROM block_domains WHERE categoryId = :categoryId")
    suspend fun deleteDomainsByCategory(categoryId: String)

    @Transaction
    suspend fun replaceDomainsForCategory(
        categoryId: String,
        domains: List<BlockDomainEntity>,
        updatedAt: Long
    ) {
        deleteDomainsByCategory(categoryId)
        insertDomains(domains)
        updateCategoryStats(categoryId, domains.size, updatedAt)
    }
}

@Dao
interface CustomRuleDao {
    @Query("SELECT * FROM custom_rules ORDER BY createdAtMillis DESC")
    fun observeRules(): Flow<List<CustomRuleEntity>>

    @Query("SELECT * FROM custom_rules")
    suspend fun getRulesOnce(): List<CustomRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRule(rule: CustomRuleEntity)

    @Query("DELETE FROM custom_rules WHERE domain = :domain")
    suspend fun deleteRule(domain: String)
}

@Dao
interface ExcludedAppDao {
    @Query("SELECT * FROM excluded_apps ORDER BY appName ASC")
    fun observeExcludedApps(): Flow<List<ExcludedAppEntity>>

    @Query("SELECT packageName FROM excluded_apps")
    fun observeExcludedPackageNames(): Flow<List<String>>

    @Query("SELECT packageName FROM excluded_apps")
    suspend fun getExcludedPackageNamesOnce(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExcludedApp(app: ExcludedAppEntity)

    @Query("DELETE FROM excluded_apps WHERE packageName = :packageName")
    suspend fun deleteExcludedApp(packageName: String)
}

@Dao
interface DnsLogDao {
    @Query("SELECT * FROM dns_logs ORDER BY timestampMillis DESC, id DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 300): Flow<List<DnsLogEntity>>

    @Query("SELECT COUNT(*) FROM dns_logs WHERE isBlocked = 1")
    fun observeBlockedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dns_logs WHERE isBlocked = 1 AND matchReason = 'ads'")
    fun observeBlockedAdsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dns_logs WHERE isBlocked = 1 AND (matchReason = 'trackers' OR matchReason = 'malware')")
    fun observeBlockedTrackersCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dns_logs")
    fun observeTotalQueriesCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(bytesSaved), 0) FROM dns_logs WHERE isBlocked = 1")
    fun observeTotalBytesSaved(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLogs(logs: List<DnsLogEntity>)

    @Query("DELETE FROM dns_logs")
    suspend fun clearLogs()

    @Query(
        """
        DELETE FROM dns_logs WHERE id NOT IN (
            SELECT id FROM dns_logs ORDER BY timestampMillis DESC, id DESC LIMIT :keepCount
        )
        """
    )
    suspend fun trimOldLogs(keepCount: Int = 1500)
}
