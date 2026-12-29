package com.kcalio.app.data.local.user.dao

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.FoodLogCatalogSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogCustomSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogEntity
import com.kcalio.app.data.local.user.entity.FoodLogPortionEntity
import kotlinx.coroutines.flow.Flow

data class FoodLogWithSourceRow(
    @ColumnInfo(name = "id")
    val id: Long,
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "meal_slot")
    val mealSlot: String,
    @ColumnInfo(name = "food_name")
    val foodName: String,
    @ColumnInfo(name = "grams")
    val grams: Double,
    @ColumnInfo(name = "kcal")
    val kcal: Double,
    @ColumnInfo(name = "protein_g")
    val proteinG: Double,
    @ColumnInfo(name = "carbs_g")
    val carbsG: Double,
    @ColumnInfo(name = "fat_g")
    val fatG: Double,
    @ColumnInfo(name = "ai_source")
    val aiSource: String,
    @ColumnInfo(name = "notes")
    val notes: String,
    @ColumnInfo(name = "catalog_food_id")
    val catalogFoodId: Long?,
    @ColumnInfo(name = "custom_food_id")
    val customFoodId: Long?,
    @ColumnInfo(name = "portion_quantity")
    val portionQuantity: Double?,
    @ColumnInfo(name = "portion_unit")
    val portionUnit: String?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

data class DailySummaryRow(
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "total_kcal")
    val totalKcal: Double,
    @ColumnInfo(name = "total_protein_g")
    val totalProteinG: Double,
    @ColumnInfo(name = "total_carbs_g")
    val totalCarbsG: Double,
    @ColumnInfo(name = "total_fat_g")
    val totalFatG: Double,
    @ColumnInfo(name = "entry_count")
    val entryCount: Int,
)

data class LoggedDaySummaryRow(
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "total_kcal")
    val totalKcal: Double,
    @ColumnInfo(name = "entry_count")
    val entryCount: Int,
)

data class RecentFoodTimestampRow(
    @ColumnInfo(name = "food_id")
    val foodId: Long,
    @ColumnInfo(name = "last_logged_at")
    val lastLoggedAt: Long,
    @ColumnInfo(name = "last_log_id")
    val lastLogId: Long,
)

data class MealSlotTotalRow(
    @ColumnInfo(name = "meal_slot")
    val mealSlot: String,
    @ColumnInfo(name = "total_kcal")
    val totalKcal: Double,
    @ColumnInfo(name = "entry_count")
    val entryCount: Int,
)

data class TopFoodRow(
    @ColumnInfo(name = "food_name")
    val foodName: String,
    @ColumnInfo(name = "log_count")
    val logCount: Int,
    @ColumnInfo(name = "total_kcal")
    val totalKcal: Double,
)

@Dao
interface FoodLogDao {

    @Query(
        """
        SELECT
            fl.id,
            fl.date_iso,
            fl.meal_slot,
            fl.food_name,
            fl.grams,
            fl.kcal,
            fl.protein_g,
            fl.carbs_g,
            fl.fat_g,
            fl.ai_source,
            fl.notes,
            flcat.catalog_food_id,
            flcust.custom_food_id,
            flp.quantity AS portion_quantity,
            flp.unit_label AS portion_unit,
            fl.created_at,
            fl.updated_at
        FROM food_logs fl
        LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
        LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
        LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id
        WHERE fl.deleted_at IS NULL
          AND fl.date_iso = :dateIso
        ORDER BY fl.created_at ASC, fl.id ASC
        """
    )
    fun observeLogsForDate(dateIso: String): Flow<List<FoodLogWithSourceRow>>

    @Query(
        """
        SELECT
            fl.id,
            fl.date_iso,
            fl.meal_slot,
            fl.food_name,
            fl.grams,
            fl.kcal,
            fl.protein_g,
            fl.carbs_g,
            fl.fat_g,
            fl.ai_source,
            fl.notes,
            flcat.catalog_food_id,
            flcust.custom_food_id,
            flp.quantity AS portion_quantity,
            flp.unit_label AS portion_unit,
            fl.created_at,
            fl.updated_at
        FROM food_logs fl
        LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
        LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
        LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id
        WHERE fl.deleted_at IS NULL
          AND fl.date_iso = :dateIso
        ORDER BY fl.created_at ASC, fl.id ASC
        """
    )
    suspend fun getActiveLogsWithSourcesForDate(dateIso: String): List<FoodLogWithSourceRow>

    @Query(
        """
        SELECT
            fl.id,
            fl.date_iso,
            fl.meal_slot,
            fl.food_name,
            fl.grams,
            fl.kcal,
            fl.protein_g,
            fl.carbs_g,
            fl.fat_g,
            fl.ai_source,
            fl.notes,
            flcat.catalog_food_id,
            flcust.custom_food_id,
            flp.quantity AS portion_quantity,
            flp.unit_label AS portion_unit,
            fl.created_at,
            fl.updated_at
        FROM food_logs fl
        LEFT JOIN food_log_catalog_sources flcat ON flcat.food_log_id = fl.id
        LEFT JOIN food_log_custom_sources flcust ON flcust.food_log_id = fl.id
        LEFT JOIN food_log_portions flp ON flp.food_log_id = fl.id
        WHERE fl.deleted_at IS NULL
        ORDER BY fl.date_iso ASC, fl.created_at ASC, fl.id ASC
        """
    )
    suspend fun getAllActiveLogsWithSources(): List<FoodLogWithSourceRow>

    @Query(
        """
        SELECT s.catalog_food_id AS food_id, MAX(fl.created_at) AS last_logged_at, MAX(fl.id) AS last_log_id
        FROM food_log_catalog_sources s
        CROSS JOIN food_logs fl ON fl.id = s.food_log_id
        WHERE fl.deleted_at IS NULL
        GROUP BY s.catalog_food_id
        ORDER BY last_logged_at DESC, last_log_id DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentCatalogFoodRows(limit: Int = 50): List<RecentFoodTimestampRow>

    @Query(
        """
        SELECT s.custom_food_id AS food_id, MAX(fl.created_at) AS last_logged_at, MAX(fl.id) AS last_log_id
        FROM food_log_custom_sources s
        CROSS JOIN food_logs fl ON fl.id = s.food_log_id
        CROSS JOIN custom_foods cf ON cf.id = s.custom_food_id
        WHERE fl.deleted_at IS NULL AND cf.deleted_at IS NULL
        GROUP BY s.custom_food_id
        ORDER BY last_logged_at DESC, last_log_id DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentCustomFoodRows(limit: Int = 50): List<RecentFoodTimestampRow>

    @Query(
        """
        SELECT
            :dateIso AS date_iso,
            COALESCE(SUM(kcal), 0.0) AS total_kcal,
            COALESCE(SUM(protein_g), 0.0) AS total_protein_g,
            COALESCE(SUM(carbs_g), 0.0) AS total_carbs_g,
            COALESCE(SUM(fat_g), 0.0) AS total_fat_g,
            COUNT(*) AS entry_count
        FROM food_logs
        WHERE deleted_at IS NULL
          AND date_iso = :dateIso
        """
    )
    fun observeDailySummary(dateIso: String): Flow<DailySummaryRow>

    @Query(
        """
        SELECT
            date_iso,
            COALESCE(SUM(kcal), 0.0) AS total_kcal,
            COUNT(*) AS entry_count
        FROM food_logs
        WHERE deleted_at IS NULL
        GROUP BY date_iso
        ORDER BY date_iso DESC
        """
    )
    fun observeLoggedDaySummaries(): Flow<List<LoggedDaySummaryRow>>

    @Query(
        """
        SELECT
            date_iso,
            COALESCE(SUM(kcal), 0.0) AS total_kcal,
            COALESCE(SUM(protein_g), 0.0) AS total_protein_g,
            COALESCE(SUM(carbs_g), 0.0) AS total_carbs_g,
            COALESCE(SUM(fat_g), 0.0) AS total_fat_g,
            COUNT(*) AS entry_count
        FROM food_logs
        WHERE deleted_at IS NULL
          AND date_iso BETWEEN :startDateIso AND :endDateIso
        GROUP BY date_iso
        ORDER BY date_iso ASC
        """
    )
    fun observeDailySummariesInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<DailySummaryRow>>

    @Query(
        """
        SELECT
            meal_slot,
            COALESCE(SUM(kcal), 0.0) AS total_kcal,
            COUNT(*) AS entry_count
        FROM food_logs
        WHERE deleted_at IS NULL
          AND date_iso BETWEEN :startDateIso AND :endDateIso
        GROUP BY meal_slot
        """
    )
    fun observeMealSlotTotalsInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<MealSlotTotalRow>>

    @Query(
        """
        SELECT
            MIN(food_name) AS food_name,
            COUNT(*) AS log_count,
            COALESCE(SUM(kcal), 0.0) AS total_kcal
        FROM food_logs
        WHERE deleted_at IS NULL
          AND date_iso BETWEEN :startDateIso AND :endDateIso
        GROUP BY food_name COLLATE NOCASE
        ORDER BY log_count DESC, total_kcal DESC, food_name COLLATE NOCASE ASC
        LIMIT :limit
        """
    )
    fun observeTopFoodsInRange(
        startDateIso: String,
        endDateIso: String,
        limit: Int = 5,
    ): Flow<List<TopFoodRow>>

    @Query(
        """
        SELECT DISTINCT date_iso
        FROM food_logs
        WHERE deleted_at IS NULL
          AND date_iso <= :endDateIso
        ORDER BY date_iso DESC
        """
    )
    fun observeLoggedDatesUpTo(endDateIso: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertLog(entity: FoodLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCatalogSource(entity: FoodLogCatalogSourceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomSource(entity: FoodLogCustomSourceEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPortion(entity: FoodLogPortionEntity)

    @Query("DELETE FROM food_log_catalog_sources WHERE food_log_id = :foodLogId")
    suspend fun deleteCatalogSourceByLogId(foodLogId: Long)

    @Query("DELETE FROM food_log_custom_sources WHERE food_log_id = :foodLogId")
    suspend fun deleteCustomSourceByLogId(foodLogId: Long)

    @Query("DELETE FROM food_log_portions WHERE food_log_id = :foodLogId")
    suspend fun deletePortionByLogId(foodLogId: Long)

    @Query(
        """
        UPDATE food_logs
        SET deleted_at = :deletedAt,
            updated_at = :deletedAt
        WHERE id = :logId AND deleted_at IS NULL
        """
    )
    suspend fun softDelete(logId: Long, deletedAt: Long): Int

    @Query(
        """
        UPDATE food_logs
        SET deleted_at = NULL,
            updated_at = :updatedAt
        WHERE id = :logId AND deleted_at IS NOT NULL
        """
    )
    suspend fun undoSoftDelete(logId: Long, updatedAt: Long): Int
}
