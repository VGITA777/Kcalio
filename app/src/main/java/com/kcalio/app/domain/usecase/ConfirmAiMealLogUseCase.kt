package com.kcalio.app.domain.usecase

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import com.kcalio.app.data.local.user.entity.FoodLogCatalogSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogCustomSourceEntity
import com.kcalio.app.data.local.user.entity.FoodLogEntity
import com.kcalio.app.data.local.user.entity.FoodLogPortionEntity
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.ReviewMealItem
import java.time.LocalDate
import java.util.Locale

class ConfirmAiMealLogUseCase(
    private val userDatabase: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) {

    private val foodLogDao = userDatabase.foodLogDao()
    private val customFoodDao = userDatabase.customFoodDao()

    suspend operator fun invoke(
        date: LocalDate,
        mealSlot: MealSlot,
        items: List<ReviewMealItem>,
    ): List<Long> {
        val includedItems = items.filter { it.included }
        require(includedItems.isNotEmpty()) {
            "At least one included item is required to log a meal"
        }

        val dateIso = ValidationGuards.requireCanonicalDateIso(date.toString(), "date")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        val validatedItems = includedItems.map { validateItem(it) }

        return userDatabase.withWriteTransaction {
            val insertedIds = ArrayList<Long>(validatedItems.size)
            validatedItems.forEachIndexed { index, validated ->
                val timestamp = now + index
                val item = validated.item
                val logId = when {
                    item.isUnmodifiedCatalogMatch -> {
                        val catalogMatch = requireNotNull(item.catalogMatch)
                        val insertedLogId = foodLogDao.insertLog(
                            FoodLogEntity(
                                dateIso = dateIso,
                                mealSlot = mealSlot.name,
                                foodName = validated.foodName,
                                grams = item.estimatedGrams,
                                kcal = item.kcal,
                                proteinG = item.proteinG,
                                carbsG = item.carbsG,
                                fatG = item.fatG,
                                aiSource = AiSource.CATALOG.name,
                                notes = item.assumptions,
                                createdAt = timestamp,
                                updatedAt = timestamp,
                                deletedAt = null,
                            )
                        )
                        foodLogDao.insertCatalogSource(
                            FoodLogCatalogSourceEntity(
                                foodLogId = insertedLogId,
                                catalogFoodId = catalogMatch.catalogFoodId,
                            )
                        )
                        insertedLogId
                    }

                    item.saveToMyFoods -> {
                        val per100g = requireNotNull(validated.per100g)
                        val customFoodId = customFoodDao.insert(
                            CustomFoodEntity(
                                name = validated.foodName,
                                brand = "",
                                kcalPer100g = per100g.kcalPer100g,
                                proteinPer100g = per100g.proteinPer100g,
                                carbsPer100g = per100g.carbsPer100g,
                                fatPer100g = per100g.fatPer100g,
                                isFavorite = false,
                                createdAt = timestamp,
                                updatedAt = timestamp,
                                deletedAt = null,
                            )
                        )
                        val customPortions = buildCustomFoodPortions(
                            customFoodId = customFoodId,
                            item = item,
                            logPortion = validated.logPortion,
                        )
                        customFoodDao.insertPortions(customPortions)

                        val insertedLogId = foodLogDao.insertLog(
                            FoodLogEntity(
                                dateIso = dateIso,
                                mealSlot = mealSlot.name,
                                foodName = validated.foodName,
                                grams = item.estimatedGrams,
                                kcal = item.kcal,
                                proteinG = item.proteinG,
                                carbsG = item.carbsG,
                                fatG = item.fatG,
                                aiSource = item.originEngine.name,
                                notes = item.assumptions,
                                createdAt = timestamp,
                                updatedAt = timestamp,
                                deletedAt = null,
                            )
                        )
                        foodLogDao.insertCustomSource(
                            FoodLogCustomSourceEntity(
                                foodLogId = insertedLogId,
                                customFoodId = customFoodId,
                            )
                        )
                        insertedLogId
                    }

                    else -> {
                        foodLogDao.insertLog(
                            FoodLogEntity(
                                dateIso = dateIso,
                                mealSlot = mealSlot.name,
                                foodName = validated.foodName,
                                grams = item.estimatedGrams,
                                kcal = item.kcal,
                                proteinG = item.proteinG,
                                carbsG = item.carbsG,
                                fatG = item.fatG,
                                aiSource = item.originEngine.name,
                                notes = item.assumptions,
                                createdAt = timestamp,
                                updatedAt = timestamp,
                                deletedAt = null,
                            )
                        )
                    }
                }
                if (validated.logPortion != null) {
                    foodLogDao.insertPortion(
                        FoodLogPortionEntity(
                            foodLogId = logId,
                            quantity = validated.logPortion.quantity,
                            unitLabel = validated.logPortion.unitLabel,
                        )
                    )
                }
                insertedIds.add(logId)
            }
            insertedIds
        }
    }

    private fun buildCustomFoodPortions(
        customFoodId: Long,
        item: ReviewMealItem,
        logPortion: ValidatedLogPortion?,
    ): List<CustomFoodPortionEntity> {
        val portions = ArrayList<CustomFoodPortionEntity>()
        val seenUnits = HashSet<String>()

        val primaryPortion = if (logPortion != null) {
            val perUnit = item.estimatedGrams / logPortion.quantity
            if (perUnit.isFinite() &&
                perUnit >= ValidationGuards.MIN_SERVING_GRAMS &&
                perUnit <= ValidationGuards.MAX_DOMAIN_REAL
            ) {
                CustomFoodPortionEntity(
                    customFoodId = customFoodId,
                    unitLabel = logPortion.unitLabel,
                    gramsPerUnit = perUnit,
                    defaultQuantity = logPortion.quantity,
                    sortOrder = 0,
                )
            } else {
                CustomFoodPortionEntity(
                    customFoodId = customFoodId,
                    unitLabel = DEFAULT_SAVED_SERVING_UNIT,
                    gramsPerUnit = item.estimatedGrams,
                    defaultQuantity = 1.0,
                    sortOrder = 0,
                )
            }
        } else {
            CustomFoodPortionEntity(
                customFoodId = customFoodId,
                unitLabel = DEFAULT_SAVED_SERVING_UNIT,
                gramsPerUnit = item.estimatedGrams,
                defaultQuantity = 1.0,
                sortOrder = 0,
            )
        }
        portions.add(primaryPortion)
        seenUnits.add(primaryPortion.unitLabel.lowercase(Locale.ROOT))

        var nextSortOrder = 1
        item.catalogMatch?.portions.orEmpty()
            .sortedBy { it.sortOrder }
            .forEach { extra ->
                val normalized = PortionUnitNormalizer.normalizeUnitLabel(extra.unitLabel)
                if (normalized.isNotBlank() &&
                    '\u0000' !in normalized &&
                    !PortionUnitNormalizer.isGramUnit(normalized) &&
                    extra.gramsPerUnit.isFinite() &&
                    extra.gramsPerUnit >= ValidationGuards.MIN_SERVING_GRAMS &&
                    extra.gramsPerUnit <= ValidationGuards.MAX_DOMAIN_REAL &&
                    extra.defaultQuantity.isFinite() &&
                    extra.defaultQuantity > 0.0 &&
                    extra.defaultQuantity <= ValidationGuards.MAX_DOMAIN_REAL &&
                    seenUnits.add(normalized.lowercase(Locale.ROOT))
                ) {
                    portions.add(
                        CustomFoodPortionEntity(
                            customFoodId = customFoodId,
                            unitLabel = normalized,
                            gramsPerUnit = extra.gramsPerUnit,
                            defaultQuantity = extra.defaultQuantity,
                            sortOrder = nextSortOrder++,
                        )
                    )
                }
            }

        return portions
    }

    private fun validateItem(item: ReviewMealItem): ValidatedReviewItem {
        val foodName = ValidationGuards.requireNonBlankText(item.name, "foodName")
        ValidationGuards.requirePositiveGrams(item.estimatedGrams, "grams")
        ValidationGuards.requireNonNegativeNutrition(item.kcal, "kcal")
        ValidationGuards.requireNonNegativeNutrition(item.proteinG, "proteinG")
        ValidationGuards.requireNonNegativeNutrition(item.carbsG, "carbsG")
        ValidationGuards.requireNonNegativeNutrition(item.fatG, "fatG")
        ValidationGuards.requireOptionalText(item.assumptions, "assumptions")

        val logPortion = if (item.servingQuantity != null &&
            item.servingUnit != null &&
            !PortionUnitNormalizer.isGramUnit(item.servingUnit) &&
            item.servingQuantity > 0.0
        ) {
            val quantity = ValidationGuards.requirePositiveQuantity(
                item.servingQuantity,
                "servingQuantity",
            )
            val unitLabel = ValidationGuards.requireNonGramUnitLabel(
                item.servingUnit,
                "servingUnit",
            )
            ValidatedLogPortion(
                quantity = quantity,
                unitLabel = unitLabel,
            )
        } else {
            null
        }

        if (item.isUnmodifiedCatalogMatch) {
            val catalogMatch = requireNotNull(item.catalogMatch)
            ValidationGuards.requirePositiveId(catalogMatch.catalogFoodId, "catalogFoodId")
            return ValidatedReviewItem(
                item = item,
                foodName = foodName,
                per100g = null,
                logPortion = logPortion,
            )
        }

        require(item.originEngine == AiSource.CLOUD_BYOK || item.originEngine == AiSource.ON_DEVICE_NANO) {
            "AI meal item originEngine must be CLOUD_BYOK or ON_DEVICE_NANO, got ${item.originEngine}"
        }

        val per100g = if (item.saveToMyFoods) {
            ValidationGuards.requireServingGrams(item.estimatedGrams, "grams")
            val scaleTo100g = 100.0 / item.estimatedGrams
            Per100gNutrition(
                kcalPer100g = ValidationGuards.requireNonNegativeNutrition(
                    item.kcal * scaleTo100g,
                    "kcalPer100g",
                ),
                proteinPer100g = ValidationGuards.requireNonNegativeNutrition(
                    item.proteinG * scaleTo100g,
                    "proteinPer100g",
                ),
                carbsPer100g = ValidationGuards.requireNonNegativeNutrition(
                    item.carbsG * scaleTo100g,
                    "carbsPer100g",
                ),
                fatPer100g = ValidationGuards.requireNonNegativeNutrition(
                    item.fatG * scaleTo100g,
                    "fatPer100g",
                ),
            )
        } else {
            null
        }

        return ValidatedReviewItem(
            item = item,
            foodName = foodName,
            per100g = per100g,
            logPortion = logPortion,
        )
    }

    private data class ValidatedReviewItem(
        val item: ReviewMealItem,
        val foodName: String,
        val per100g: Per100gNutrition?,
        val logPortion: ValidatedLogPortion?,
    )

    private data class ValidatedLogPortion(
        val quantity: Double,
        val unitLabel: String,
    )

    private data class Per100gNutrition(
        val kcalPer100g: Double,
        val proteinPer100g: Double,
        val carbsPer100g: Double,
        val fatPer100g: Double,
    )

    private companion object {
        const val DEFAULT_SAVED_SERVING_UNIT = "serving"
    }
}
