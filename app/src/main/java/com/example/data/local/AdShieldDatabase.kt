package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.dao.BlocklistDao
import com.example.data.local.dao.CustomRuleDao
import com.example.data.local.dao.DnsLogDao
import com.example.data.local.dao.ExcludedAppDao
import com.example.data.local.entity.BlockCategoryEntity
import com.example.data.local.entity.BlockDomainEntity
import com.example.data.local.entity.CustomRuleEntity
import com.example.data.local.entity.DnsLogEntity
import com.example.data.local.entity.ExcludedAppEntity

@Database(
    entities = [
        BlockCategoryEntity::class,
        BlockDomainEntity::class,
        CustomRuleEntity::class,
        ExcludedAppEntity::class,
        DnsLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AdShieldDatabase : RoomDatabase() {
    abstract fun blocklistDao(): BlocklistDao
    abstract fun customRuleDao(): CustomRuleDao
    abstract fun excludedAppDao(): ExcludedAppDao
    abstract fun dnsLogDao(): DnsLogDao

    companion object {
        @Volatile
        private var INSTANCE: AdShieldDatabase? = null

        fun getInstance(context: Context): AdShieldDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AdShieldDatabase::class.java,
                    "adshield_database.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
