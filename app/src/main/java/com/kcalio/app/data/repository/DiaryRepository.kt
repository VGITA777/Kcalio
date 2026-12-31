package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.catalog.CatalogDatabase
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.dao.DailySummaryRow
import com.kcalio.app.data.local.user.dao.FoodLogWithSourceRow
import com.kcalio.app.data.local.user.dao.MealSlotTotalRow
import com.kcalio.app.data.local.user.dao.TopFoodRow
import com.kcalio.app.data.local.user.entity.FoodLogCatalogSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogCustomSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogEntity
import com.kcalio.app.data.local.user.entity.FoodLogPortionEntity
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.CatalogFoodItem
import com.kcalio.app.domain.model.DailyNutritionSummary
import com.kcalio.app.domain.model.FoodLogEntry
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.LoggedDaySummary
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.MealSlotPeriodTotal
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.TopLoggedFoodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.LocalDate

interface DiaryRepository {
    fun observeLogsForDate(dateIso: String): Flow<List<FoodLogEntry>>

    fun observeDailySummary(dateIso: String): Flow<DailyNutritionSummary>

    fun observeLoggedDaySummaries(): Flow<Map<String, LoggedDaySummary>> = flowOf(emptyMap())

    fun observeDailySummariesInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<DailyNutritionSummary>> = flowOf(emptyList())

    fun observeMealSlotTotalsInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<MealSlotPeriodTotal>> = flowOf(emptyList())

    fun observeTopFoodsInRange(
        startDateIso: String,
        endDateIso: String,
        limit: Int = 5,
    ): Flow<List<TopLoggedFoodItem>> = flowOf(emptyList())

    fun observeLoggedDatesUpTo(endDateIso: String): Flow<List<String>> = flowOf(emptyList())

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
        portionQuantity: Double? = null,
        portionUnit: String? = null,
    ): Long

    suspend fun logCustomFood(
        date: LocalDate,
        mealSlot: MealSlot,
        customFoodId: Long,
        grams: Double,
        notes: String = "",
        portionQuantity: Double? = null,
        portionUnit: String? = null,
    ): Long

    suspend fun logCatalogFood(
        date: LocalDate,
        mealSlot: MealSlot,
        catalogFoodId: Long,
        grams: Double,
        notes: String = "",
        catalogFoodOverride: CatalogFoodItem? = null,
        portionQuantity: Double? = null,
        portionUnit: String? = null,
    ): Long

    suspend fun logScannedFood(
        date: LocalDate,
        mealSlot: MealSlot,
        foodName: String,
        grams: Double,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        aiSource: AiSource,
        customFoodId: Long? = null,
        notes: String = "",
        portionQuantity: Double? = null,
        portionUnit: String? = null,
    ): Long {
        throw UnsupportedOperationException("logScannedFood is not supported by this repository.")
    }

    suspend fun copyYesterdayLogs(targetDate: LocalDate): Int

    suspend fun softDeleteLog(logId: Long)

    suspend fun undoSoftDeleteLog(logId: Long)
}

class RoomDiaryRepository(
    private val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
    private val catalogDatabase: CatalogDatabase? = null,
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

    override fun observeLoggedDaySummaries(): Flow<Map<String, LoggedDaySummary>> {
        return foodLogDao.observeLoggedDaySummaries().map { rows ->
            val map = LinkedHashMap<String, LoggedDaySummary>(rows.size)
            for (i in rows.indices) {
                val row = rows[i]
                map[row.dateIso] = LoggedDaySummary(
                    dateIso = row.dateIso,
                    totalKcal = row.totalKcal,
                    entryCount = row.entryCount,
                )
            }
            map
        }.flowOn(Dispatchers.Default)
    }

    override fun observeDailySummariesInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<DailyNutritionSummary>> {
        val canonicalStart = ValidationGuards.requireCanonicalDateIso(startDateIso, "startDateIso")
        val canonicalEnd = ValidationGuards.requireCanonicalDateIso(endDateIso, "endDateIso")
        require(canonicalStart <= canonicalEnd) {
            "startDateIso ($canonicalStart) must be <= endDateIso ($canonicalEnd)"
        }
        return foodLogDao.observeDailySummariesInRange(canonicalStart, canonicalEnd)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)
    }

    override fun observeMealSlotTotalsInRange(
        startDateIso: String,
        endDateIso: String,
    ): Flow<List<MealSlotPeriodTotal>> {
        val canonicalStart = ValidationGuards.requireCanonicalDateIso(startDateIso, "startDateIso")
        val canonicalEnd = ValidationGuards.requireCanonicalDateIso(endDateIso, "endDateIso")
        require(canonicalStart <= canonicalEnd) {
            "startDateIso ($canonicalStart) must be <= endDateIso ($canonicalEnd)"
        }
        return foodLogDao.observeMealSlotTotalsInRange(canonicalStart, canonicalEnd)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)
    }

    override fun observeTopFoodsInRange(
        startDateIso: String,
        endDateIso: String,
        limit: Int,
    ): Flow<List<TopLoggedFoodItem>> {
        val canonicalStart = ValidationGuards.requireCanonicalDateIso(startDateIso, "startDateIso")
        val canonicalEnd = ValidationGuards.requireCanonicalDateIso(endDateIso, "endDateIso")
        require(canonicalStart <= canonicalEnd) {
            "startDateIso ($canonicalStart) must be <= endDateIso ($canonicalEnd)"
        }
        require(limit >= 1) { "limit must be >= 1, got $limit" }
        return foodLogDao.observeTopFoodsInRange(canonicalStart, canonicalEnd, limit)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.Default)
    }

    override fun observeLoggedDatesUpTo(endDateIso: String): Flow<List<String>> {
        val canonicalEnd = ValidationGuards.requireCanonicalDateIso(endDateIso, "endDateIso")
        return foodLogDao.observeLoggedDatesUpTo(canonicalEnd)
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
        portionQuantity: Double?,
        portionUnit: String?,
    ): Long {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requireNonBlankText(foodName, "foodName")
        ValidationGuards.requireNonNegativeNutrition(kcal, "kcal")
        ValidationGuards.requireNonNegativeNutrition(proteinG, "proteinG")
        ValidationGuards.requireNonNegativeNutrition(carbsG, "carbsG")
        ValidationGuards.requireNonNegativeNutrition(fatG, "fatG")
        ValidationGuards.requireNonNegativeNutrition(grams, "grams")
        ValidationGuards.requireOptionalText(notes, "notes")
        val normalizedPortion = validateAndNormalizePortion(portionQuantity, portionUnit)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            val logId = foodLogDao.insertLog(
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
            if (normalizedPortion != null) {
                foodLogDao.insertPortion(
                    FoodLogPortionEntity(
                        foodLogId = logId,
                        quantity = normalizedPortion.first,
                        unitLabel = normalizedPortion.second,
                    )
                )
            }
            logId
        }
    }

    override suspend fun logCustomFood(
        date: LocalDate,
        mealSlot: MealSlot,
        customFoodId: Long,
        grams: Double,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
    ): Long {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requirePositiveId(customFoodId, "customFoodId")
        ValidationGuards.requirePositiveGrams(grams, "grams")
        ValidationGuards.requireOptionalText(notes, "notes")
        val normalizedPortion = validateAndNormalizePortion(portionQuantity, portionUnit)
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
            if (normalizedPortion != null) {
                foodLogDao.insertPortion(
                    FoodLogPortionEntity(
                        foodLogId = logId,
                        quantity = normalizedPortion.first,
                        unitLabel = normalizedPortion.second,
                    )
                )
            }
            logId
        }
    }

    override suspend fun logCatalogFood(
        date: LocalDate,
        mealSlot: MealSlot,
        catalogFoodId: Long,
        grams: Double,
        notes: String,
        catalogFoodOverride: CatalogFoodItem?,
        portionQuantity: Double?,
        portionUnit: String?,
    ): Long {
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requirePositiveId(catalogFoodId, "catalogFoodId")
        ValidationGuards.requirePositiveGrams(grams, "grams")
        ValidationGuards.requireOptionalText(notes, "notes")
        val normalizedPortion = validateAndNormalizePortion(portionQuantity, portionUnit)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        val resolvedFood = if (catalogFoodOverride != null) {
            require(catalogFoodOverride.id == catalogFoodId) {
                "catalogFoodOverride.id (${catalogFoodOverride.id}) must match catalogFoodId ($catalogFoodId)"
            }
            catalogFoodOverride
        } else {
            val row = catalogDatabase?.catalogDao()?.getById(catalogFoodId)
                ?: throw NoSuchElementException("Catalog food $catalogFoodId not found")
            val defaultPortions = if (
                row.defaultUnitLabel != null &&
                row.defaultGramsPerUnit != null &&
                row.defaultQuantity != null
            ) {
                listOf(
                    FoodPortion(
                        unitLabel = row.defaultUnitLabel,
                        gramsPerUnit = row.defaultGramsPerUnit,
                        defaultQuantity = row.defaultQuantity,
                        sortOrder = 0,
                    )
                )
            } else {
                emptyList()
            }
            CatalogFoodItem(
                id = row.id,
                name = row.name,
                brand = row.brand,
                kcalPer100g = row.kcalPer100g,
                proteinPer100g = row.proteinPer100g,
                carbsPer100g = row.carbsPer100g,
                fatPer100g = row.fatPer100g,
                portions = defaultPortions,
            )
        }

        val foodName = ValidationGuards.requireNonBlankText(resolvedFood.name, "foodName")
        val scale = grams / 100.0
        val scaledKcal = ValidationGuards.requireNonNegativeNutrition(
            resolvedFood.kcalPer100g * scale,
            "kcal",
        )
        val scaledProtein = ValidationGuards.requireNonNegativeNutrition(
            resolvedFood.proteinPer100g * scale,
            "proteinG",
        )
        val scaledCarbs = ValidationGuards.requireNonNegativeNutrition(
            resolvedFood.carbsPer100g * scale,
            "carbsG",
        )
        val scaledFat = ValidationGuards.requireNonNegativeNutrition(
            resolvedFood.fatPer100g * scale,
            "fatG",
        )

        return database.withWriteTransaction {
            val logId = foodLogDao.insertLog(
                FoodLogEntity(
                    dateIso = dateIso,
                    mealSlot = mealSlot.name,
                    foodName = foodName,
                    grams = grams,
                    kcal = scaledKcal,
                    proteinG = scaledProtein,
                    carbsG = scaledCarbs,
                    fatG = scaledFat,
                    aiSource = AiSource.CATALOG.name,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            )
            foodLogDao.insertCatalogSource(
                FoodLogCatalogSourceEntity(
                    foodLogId = logId,
                    catalogFoodId = resolvedFood.id,
                )
            )
            if (normalizedPortion != null) {
                foodLogDao.insertPortion(
                    FoodLogPortionEntity(
                        foodLogId = logId,
                        quantity = normalizedPortion.first,
                        unitLabel = normalizedPortion.second,
                    )
                )
            }
            logId
        }
    }

    override suspend fun logScannedFood(
        date: LocalDate,
        mealSlot: MealSlot,
        foodName: String,
        grams: Double,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        aiSource: AiSource,
        customFoodId: Long?,
        notes: String,
        portionQuantity: Double?,
        portionUnit: String?,
    ): Long {
        require(aiSource == AiSource.BARCODE || aiSource == AiSource.LABEL_OCR) {
            "logScannedFood requires aiSource to be BARCODE or LABEL_OCR, got $aiSource"
        }
        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        ValidationGuards.requireNonBlankText(foodName, "foodName")
        ValidationGuards.requirePositiveGrams(grams, "grams")
        ValidationGuards.requireNonNegativeNutrition(kcal, "kcal")
        ValidationGuards.requireNonNegativeNutrition(proteinG, "proteinG")
        ValidationGuards.requireNonNegativeNutrition(carbsG, "carbsG")
        ValidationGuards.requireNonNegativeNutrition(fatG, "fatG")
        if (customFoodId != null) {
            ValidationGuards.requirePositiveId(customFoodId, "customFoodId")
        }
        ValidationGuards.requireOptionalText(notes, "notes")
        val normalizedPortion = validateAndNormalizePortion(portionQuantity, portionUnit)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            val logId = foodLogDao.insertLog(
                FoodLogEntity(
                    dateIso = dateIso,
                    mealSlot = mealSlot.name,
                    foodName = foodName,
                    grams = grams,
                    kcal = kcal,
                    proteinG = proteinG,
                    carbsG = carbsG,
                    fatG = fatG,
                    aiSource = aiSource.name,
                    notes = notes,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            )
            if (customFoodId != null) {
                foodLogDao.insertCustomSource(
                    FoodLogCustomSourceEntity(
                        foodLogId = logId,
                        customFoodId = customFoodId,
                    )
                )
            }
            if (normalizedPortion != null) {
                foodLogDao.insertPortion(
                    FoodLogPortionEntity(
                        foodLogId = logId,
                        quantity = normalizedPortion.first,
                        unitLabel = normalizedPortion.second,
                    )
                )
            }
            logId
        }
    }

    override suspend fun copyYesterdayLogs(targetDate: LocalDate): Int {
        val targetDateIso = ValidationGuards.requireCanonicalDateIso(targetDate.toString(), "targetDate")
        val sourceDateIso = ValidationGuards.requireCanonicalDateIso(
            targetDate.minusDays(1).toString(),
            "sourceDate",
        )
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            val sourceRows = foodLogDao.getActiveLogsWithSourcesForDate(sourceDateIso)
            if (sourceRows.isEmpty()) {
                return@withWriteTransaction 0
            }

            sourceRows.forEachIndexed { idx, source ->
                val timestamp = now + idx
                val newLogId = foodLogDao.insertLog(
                    FoodLogEntity(
                        id = 0L,
                        dateIso = targetDateIso,
                        mealSlot = source.mealSlot,
                        foodName = source.foodName,
                        grams = source.grams,
                        kcal = source.kcal,
                        proteinG = source.proteinG,
                        carbsG = source.carbsG,
                        fatG = source.fatG,
                        aiSource = source.aiSource,
                        notes = source.notes,
                        createdAt = timestamp,
                        updatedAt = timestamp,
                        deletedAt = null,
                    )
                )
                if (source.catalogFoodId != null) {
                    foodLogDao.insertCatalogSource(
                        FoodLogCatalogSourceEntity(
                            foodLogId = newLogId,
                            catalogFoodId = source.catalogFoodId,
                        )
                    )
                } else if (source.customFoodId != null) {
                    foodLogDao.insertCustomSource(
                        FoodLogCustomSourceEntity(
                            foodLogId = newLogId,
                            customFoodId = source.customFoodId,
                        )
                    )
                }
                if (source.portionQuantity != null &&
                    source.portionUnit != null &&
                    !PortionUnitNormalizer.isGramUnit(source.portionUnit)
                ) {
                    foodLogDao.insertPortion(
                        FoodLogPortionEntity(
                            foodLogId = newLogId,
                            quantity = source.portionQuantity,
                            unitLabel = source.portionUnit,
                        )
                    )
                }
            }
            sourceRows.size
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

    private fun validateAndNormalizePortion(
        portionQuantity: Double?,
        portionUnit: String?,
    ): Pair<Double, String>? {
        require((portionQuantity == null) == (portionUnit == null)) {
            "portionQuantity and portionUnit must either both be null or both be provided"
        }
        if (portionQuantity == null || portionUnit == null) {
            return null
        }
        ValidationGuards.requirePositiveQuantity(portionQuantity, "portionQuantity")
        if (PortionUnitNormalizer.isGramUnit(portionUnit)) {
            return null
        }
        val normalizedUnit = ValidationGuards.requireNonGramUnitLabel(portionUnit, "portionUnit")
        return portionQuantity to normalizedUnit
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
        portionQuantity = portionQuantity,
        portionUnit = portionUnit,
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

    private fun MealSlotTotalRow.toDomain(): MealSlotPeriodTotal = MealSlotPeriodTotal(
        mealSlot = MealSlot.valueOf(mealSlot),
        totalKcal = totalKcal,
        entryCount = entryCount,
    )

    private fun TopFoodRow.toDomain(): TopLoggedFoodItem = TopLoggedFoodItem(
        foodName = foodName,
        logCount = logCount,
        totalKcal = totalKcal,
        avgKcal = if (logCount > 0) totalKcal / logCount else 0.0,
    )
}
