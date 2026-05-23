package io.github.ezn24.dontspammeau.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

// ==========================================
// 1. ENTITIES
// ==========================================

@Entity(tableName = "block_rules")
data class BlockRule(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val pattern: String,      // e.g. "0423456789", "+6128888*", "1300*"
    val isBlacklist: Boolean, // true = block list, false = whitelist
    val label: String = "",   // e.g. "Mom", "Scammer Spam"
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "call_logs")
data class CallLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val number: String,
    val timestamp: Long = System.currentTimeMillis(),
    val carrier: String = "Unknown",
    val lineType: String = "Unknown",
    val isBlocked: Boolean,
    val blockReason: String = "", // e.g. "Custom Blacklist", "Reverse Australia: Spam", etc.
    val spamScore: Int = 0,       // 0 to 100
    val syncSource: String = ""   // e.g. "Veriphone", "Reverse Australia"
)

@Entity(tableName = "spam_cache")
data class SpamCache(
    @PrimaryKey val number: String,
    val isSpam: Boolean,
    val carrier: String = "Unknown",
    val lineType: String = "Unknown",
    val comments: String = "",
    val source: String = "",
    val cachedAt: Long = System.currentTimeMillis()
) {
    fun isExpired(): Boolean {
        // Cache is valid for 7 days
        val sevenDaysInMs = 7 * 24 * 60 * 60 * 1000L
        return System.currentTimeMillis() - cachedAt > sevenDaysInMs
    }
}

@Entity(tableName = "sync_logs")
data class SyncLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val sourceName: String, // e.g. "Reverse Australia", "All Sources"
    val status: String,     // "SUCCESS", "FAILED"
    val message: String = "",
    val recordsCount: Int = 0
)

// ==========================================
// 2. DAOs
// ==========================================

@Dao
interface BlockRuleDao {
    @Query("SELECT * FROM block_rules ORDER BY createdAt DESC")
    fun getAllRulesFlow(): Flow<List<BlockRule>>

    @Query("SELECT * FROM block_rules ORDER BY createdAt DESC")
    suspend fun getAllRules(): List<BlockRule>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRule(rule: BlockRule): Long

    @Delete
    suspend fun deleteRule(rule: BlockRule)

    @Query("DELETE FROM block_rules WHERE id = :id")
    suspend fun deleteRuleById(id: Int)
}

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC")
    fun getAllLogsFlow(): Flow<List<CallLogEntry>>

    @Query("SELECT * FROM call_logs ORDER BY timestamp DESC LIMIT :limit")
    fun getLatestLogsFlow(limit: Int): Flow<List<CallLogEntry>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(entry: CallLogEntry): Long

    @Query("DELETE FROM call_logs")
    suspend fun clearLogs()
}

@Dao
interface SpamCacheDao {
    @Query("SELECT * FROM spam_cache WHERE number = :number LIMIT 1")
    suspend fun getCacheForNumber(number: String): SpamCache?

    @Query("SELECT * FROM spam_cache WHERE number IN (:numbers)")
    suspend fun getCacheForNumbers(numbers: List<String>): List<SpamCache>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCache(cache: SpamCache)

    @Query("DELETE FROM spam_cache WHERE cachedAt < :expiryTimestamp")
    suspend fun clearExpired(expiryTimestamp: Long)

    @Query("SELECT * FROM spam_cache ORDER BY cachedAt DESC")
    fun getAllSpamCacheFlow(): Flow<List<SpamCache>>

    @Query("DELETE FROM spam_cache WHERE number = :number")
    suspend fun deleteCacheByNumber(number: String)

    @Query("DELETE FROM spam_cache")
    suspend fun clearAllCache()
}

@Dao
interface SyncLogDao {
    @Query("SELECT * FROM sync_logs ORDER BY timestamp DESC LIMIT 50")
    fun getAllSyncLogsFlow(): Flow<List<SyncLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSyncLog(log: SyncLog): Long
}

// ==========================================
// 3. DATABASE
// ==========================================

@Database(
    entities = [BlockRule::class, CallLogEntry::class, SpamCache::class, SyncLog::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun blockRuleDao(): BlockRuleDao
    abstract fun callLogDao(): CallLogDao
    abstract fun spamCacheDao(): SpamCacheDao
    abstract fun syncLogDao(): SyncLogDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dont_spam_me_database"
                )
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
