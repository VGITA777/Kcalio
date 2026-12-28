package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.dao.DailySummaryRow
import com.kcalio.app.data.local.user.dao.FoodLogWithSourceRow
import com.kcalio.app.data.local.user.entity.FoodLogCustomSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogEntity
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

interface DiaryRepository {
    fun observeLogsForDate(dateIso: String): Flow<List<FoodLogEntry>>

    fun observeDailySummary(dateIso: String): Flow<DailyNutritionSummary>

    suspend fun logQuickAdd(
        date: LocalDate,
        mealSlot: MealSlot,
        foodName: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        grams: Double = 0.0,
        notes: String = "",
    ): Long

    suspend fun logCustomFood(
        date: LocalDate,
        mealSlot: MealSlot,
        customFoodId: Long,
        grams: Double,
        notes: String = "",
    ): Long

    suspend fun softDeleteLog(logId: Long)

    suspend fun undoSoftDeleteLog(logId: Long)
}

class RoomDiaryRepository(
    private val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : DiaryRepository {

    private val foodLogDao = database.foodLogDao()
    private val customFoodDao = database.customFoodDao()

    override fun observeLogsForDate(dateIso: String): Flow<List<FoodLogEntry>> {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return foodLogDao.observeLogsForDate(canonicalDate).map { rows ->
            rows.map { it.toDomain() }
        }
    }

    override fun observeDailySummary(dateIso: String): Flow<DailyNutritionSummary> {
        val canonicalDate = ValidationGuards.requireCanonicalDateIso(dateIso)
        return foodLogDao.observeDailySummary(canonicalDate).map { it.toDomain() }
    }

    override suspend fun logQuickAdd(
        date: LocalDate,
        mealSlot: MealSlot,
        foodName: String,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        grams: Double,
        notes: String,
    ): Long {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requireNonBlankText(foodName, "foodName")
        ValidationGuards.requireNonNegativeNutrition(kcal, "kcal")
        ValidationGuards.requireNonNegativeNutrition(proteinG, "proteinG")
        ValidationGuards.requireNonNegativeNutrition(carbsG, "carbsG")
        ValidationGuards.requireNonNegativeNutrition(fatG, "fatG")
        ValidationGuards.requireNonNegativeNutrition(grams, "grams")
        ValidationGuards.requireOptionalText(notes, "notes")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            foodLogDao.insertLog(
                FoodLogEntity(
                    dateIso = dateIso,
                    mealSlot = mealSlot.name,
                    foodName = foodName,
                    grams = grams,
                    kcal = kcal,
                    proteinG = proteinG,
                    carbsG = carbsG,
                    fatG = fatG,
                    aiSource = AiSource.MANUAL.name,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            )
        }
    }

    override suspend fun logCustomFood(
        date: LocalDate,
        mealSlot: MealSlot,
        customFoodId: Long,
        grams: Double,
        notes: String,
    ): Long {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requirePositiveId(customFoodId, "customFoodId")
        ValidationGuards.requirePositiveGrams(grams, "grams")
        ValidationGuards.requireOptionalText(notes, "notes")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            val customFood = customFoodDao.getActiveById(customFoodId)
                ?: throw NoSuchElementException("Active custom food $customFoodId not found")

            val scale = grams / 100.0
            val scaledKcal = ValidationGuards.requireNonNegativeNutrition(
                customFood.kcalPer100g * scale,
                "kcal",
            )
            val scaledProtein = ValidationGuards.requireNonNegativeNutrition(
                customFood.proteinPer100g * scale,
                "proteinG",
            )
            val scaledCarbs = ValidationGuards.requireNonNegativeNutrition(
                customFood.carbsPer100g * scale,
                "carbsG",
            )
            val scaledFat = ValidationGuards.requireNonNegativeNutrition(
                customFood.fatPer100g * scale,
                "fatG",
            )

            val logId = foodLogDao.insertLog(
                FoodLogEntity(
                    dateIso = dateIso,
                    mealSlot = mealSlot.name,
                    foodName = customFood.name,
                    grams = grams,
                    kcal = scaledKcal,
                    proteinG = scaledProtein,
                    carbsG = scaledCarbs,
                    fatG = scaledFat,
                    aiSource = AiSource.MANUAL.name,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            )
            foodLogDao.insertCustomSource(
                FoodLogCustomSourceEntity(
                    foodLogId = logId,
                    customFoodId = customFood.id,
                )
            )
            logId
        }
    }

    override suspend fun softDeleteLog(logId: Long) {
        ValidationGuards.requirePositiveId(logId, "logId")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        database.withWriteTransaction {
            foodLogDao.softDelete(logId = logId, deletedAt = now)
        }
    }

    override suspend fun undoSoftDeleteLog(logId: Long) {
        ValidationGuards.requirePositiveId(logId, "logId")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        database.withWriteTransaction {
            foodLogDao.undoSoftDelete(logId = logId, updatedAt = now)
        }
    }

    private fun FoodLogWithSourceRow.toDomain(): FoodLogEntry = FoodLogEntry(
        id = id,
        dateIso = dateIso,
        mealSlot = MealSlot.valueOf(mealSlot),
        foodName = foodName,
        grams = grams,
        kcal = kcal,
        proteinG = proteinG,
        carbsG = carbsG,
        fatG = fatG,
        aiSource = AiSource.valueOf(aiSource),
        notes = notes,
        catalogFoodId = catalogFoodId,
        customFoodId = customFoodId,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun DailySummaryRow.toDomain(): DailyNutritionSummary = DailyNutritionSummary(
        dateIso = dateIso,
        totalKcal = totalKcal,
        totalProteinG = totalProteinG,
        totalCarbsG = totalCarbsG,
        totalFatG = totalFatG,
        entryCount = entryCount,
    )
}
