package com.example.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "block_categories")
data class BlockCategoryEntity(
    @PrimaryKey val id: String,
    val titleAr: String,
    val descriptionAr: String,
    val enabled: Boolean,
    val domainCount: Int,
    val lastUpdatedMillis: Long
)

@Entity(
    tableName = "block_domains",
    indices = [Index(value = ["categoryId"])]
)
data class BlockDomainEntity(
    @PrimaryKey val domain: String,
    val categoryId: String
)

@Entity(tableName = "custom_rules")
data class CustomRuleEntity(
    @PrimaryKey val domain: String,
    val isAllowRule: Boolean,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "excluded_apps")
data class ExcludedAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "dns_logs",
    indices = [Index(value = ["timestampMillis"])]
)
data class DnsLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val domain: String,
    val appName: String,
    val packageName: String,
    val isBlocked: Boolean,
    val matchReason: String,
    val queryType: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val bytesSaved: Long = 0L
)
