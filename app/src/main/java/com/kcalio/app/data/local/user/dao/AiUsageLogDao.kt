package com.kcalio.app.data.local.user.dao

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.AiUsageLogEntity
import kotlinx.coroutines.flow.Flow

data class AiUsageStatsRow(
    @ColumnInfo(name = "total_count")
    val totalCount: Int,
    @ColumnInfo(name = "success_count")
    val successCount: Int,
)

@Dao
interface AiUsageLogDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: AiUsageLogEntity): Long

    @Query(
        """
        SELECT COUNT(*) FROM ai_usage_logs
        WHERE engine = :engine AND timestamp_epoch_ms >= :sinceEpochMs AND success = 1
        """
    )
    suspend fun countSuccessSince(engine: String, sinceEpochMs: Long): Int

    @Query(
        """
        SELECT COUNT(*) AS total_count, COALESCE(SUM(success), 0) AS success_count
        FROM ai_usage_logs
        WHERE engine = :engine
        """
    )
    fun observeUsageStats(engine: String): Flow<AiUsageStatsRow>

    @Query(
        """
        SELECT * FROM ai_usage_logs
        ORDER BY timestamp_epoch_ms ASC, id ASC
        """
    )
    suspend fun getAllUsageLogs(): List<AiUsageLogEntity>
}
