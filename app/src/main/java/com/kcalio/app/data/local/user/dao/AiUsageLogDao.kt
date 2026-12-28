package com.kcalio.app.data.local.user.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.AiUsageLogEntity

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
}
