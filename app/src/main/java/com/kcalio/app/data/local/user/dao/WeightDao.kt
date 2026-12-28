package com.kcalio.app.data.local.user.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import com.kcalio.app.data.local.user.entity.WeightLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WeightDao {

    @Query(
        """
        SELECT * FROM weight_logs
        WHERE deleted_at IS NULL AND date_iso <= :dateIso
        ORDER BY date_iso DESC
        LIMIT 1
        """
    )
    suspend fun getLatestWeightAsOf(dateIso: String): WeightLogEntity?

    @Query(
        """
        SELECT * FROM weight_logs
        WHERE deleted_at IS NULL
        ORDER BY date_iso ASC
        """
    )
    suspend fun getAllActiveWeights(): List<WeightLogEntity>

    @Query(
        """
        SELECT * FROM weight_logs
        WHERE deleted_at IS NULL
          AND date_iso BETWEEN :startDateIso AND :endDateIso
        ORDER BY date_iso DESC
        """
    )
    fun observeWeightsInRange(startDateIso: String, endDateIso: String): Flow<List<WeightLogEntity>>

    @Query(
        """
        SELECT * FROM weight_logs
        WHERE deleted_at IS NULL AND date_iso <= :dateIso
        ORDER BY date_iso DESC
        LIMIT 1
        """
    )
    fun observeLatestWeightAsOf(dateIso: String): Flow<WeightLogEntity?>

    @Query(
        """
        SELECT * FROM weight_logs
        WHERE deleted_at IS NULL AND date_iso = :dateIso
        LIMIT 1
        """
    )
    fun observeWeightForDate(dateIso: String): Flow<WeightLogEntity?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWeight(entity: WeightLogEntity)

    @Query(
        """
        UPDATE weight_logs
        SET weight_kg = :weightKg,
            updated_at = :updatedAt,
            deleted_at = NULL
        WHERE date_iso = :dateIso
        """
    )
    suspend fun updateWeight(
        dateIso: String,
        weightKg: Double,
        updatedAt: Long,
    ): Int

    @Transaction
    suspend fun upsertWeight(
        dateIso: String,
        weightKg: Double,
        updatedAt: Long,
    ) {
        val updatedRows = updateWeight(
            dateIso = dateIso,
            weightKg = weightKg,
            updatedAt = updatedAt,
        )
        if (updatedRows == 0) {
            insertWeight(
                WeightLogEntity(
                    dateIso = dateIso,
                    weightKg = weightKg,
                    updatedAt = updatedAt,
                    deletedAt = null,
                )
            )
        }
    }

    @Query(
        """
        UPDATE weight_logs
        SET deleted_at = :deletedAt,
            updated_at = :deletedAt
        WHERE date_iso = :dateIso AND deleted_at IS NULL
        """
    )
    suspend fun softDelete(dateIso: String, deletedAt: Long): Int
}
