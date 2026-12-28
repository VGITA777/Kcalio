package com.kcalio.app.data.repository

import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.domain.model.CustomFoodItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface CustomFoodRepository {
    fun observeActiveCustomFoods(): Flow<List<CustomFoodItem>>

    suspend fun searchCustomFoods(query: String): List<CustomFoodItem>

    suspend fun getActiveCustomFoodById(id: Long): CustomFoodItem?

    suspend fun createCustomFood(
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String = "100g",
        defaultServingGrams: Double = 100.0,
        isFavorite: Boolean = false,
    ): Long

    suspend fun updateCustomFood(
        id: Long,
        name: String,
        brand: String = "",
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String = "100g",
        defaultServingGrams: Double = 100.0,
    )

    suspend fun setFavorite(id: Long, isFavorite: Boolean)

    suspend fun softDeleteCustomFood(id: Long)

    suspend fun hardDeleteCustomFood(id: Long)
}

class RoomCustomFoodRepository(
    private val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : CustomFoodRepository {

    private val customFoodDao = database.customFoodDao()

    override fun observeActiveCustomFoods(): Flow<List<CustomFoodItem>> {
        return customFoodDao.observeActiveCustomFoods().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun searchCustomFoods(query: String): List<CustomFoodItem> {
        val sanitized = Fts5QuerySanitizer.sanitize(query)
        val entities = if (sanitized == null) {
            customFoodDao.getActiveCustomFoods()
        } else {
            customFoodDao.searchFts(sanitized)
        }
        return entities.map { it.toDomain() }
    }

    override suspend fun getActiveCustomFoodById(id: Long): CustomFoodItem? {
        ValidationGuards.requirePositiveId(id)
        return customFoodDao.getActiveById(id)?.toDomain()
    }

    override suspend fun createCustomFood(
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
        isFavorite: Boolean,
    ): Long {
        ValidationGuards.requireNonBlankText(name, "name")
        ValidationGuards.requireOptionalText(brand, "brand")
        ValidationGuards.requireNonNegativeNutrition(kcalPer100g, "kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(proteinPer100g, "proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(carbsPer100g, "carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(fatPer100g, "fatPer100g")
        ValidationGuards.requireNonBlankText(defaultServingLabel, "defaultServingLabel")
        ValidationGuards.requireServingGrams(defaultServingGrams, "defaultServingGrams")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            customFoodDao.insert(
                CustomFoodEntity(
                    name = name,
                    brand = brand,
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    defaultServingLabel = defaultServingLabel,
                    defaultServingGrams = defaultServingGrams,
                    isFavorite = isFavorite,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            )
        }
    }

    override suspend fun updateCustomFood(
        id: Long,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        defaultServingLabel: String,
        defaultServingGrams: Double,
    ) {
        ValidationGuards.requirePositiveId(id)
        ValidationGuards.requireNonBlankText(name, "name")
        ValidationGuards.requireOptionalText(brand, "brand")
        ValidationGuards.requireNonNegativeNutrition(kcalPer100g, "kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(proteinPer100g, "proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(carbsPer100g, "carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(fatPer100g, "fatPer100g")
        ValidationGuards.requireNonBlankText(defaultServingLabel, "defaultServingLabel")
        ValidationGuards.requireServingGrams(defaultServingGrams, "defaultServingGrams")
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        database.withWriteTransaction {
            val updatedRows = customFoodDao.updateActive(
                id = id,
                name = name,
                brand = brand,
                kcalPer100g = kcalPer100g,
                proteinPer100g = proteinPer100g,
                carbsPer100g = carbsPer100g,
                fatPer100g = fatPer100g,
                defaultServingLabel = defaultServingLabel,
                defaultServingGrams = defaultServingGrams,
                updatedAt = now,
            )
            if (updatedRows == 0) {
                throw NoSuchElementException("Active custom food $id not found")
            }
        }
    }

    override suspend fun setFavorite(id: Long, isFavorite: Boolean) {
        ValidationGuards.requirePositiveId(id)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        database.withWriteTransaction {
            customFoodDao.setFavorite(id = id, isFavorite = isFavorite, updatedAt = now)
        }
    }

    override suspend fun softDeleteCustomFood(id: Long) {
        ValidationGuards.requirePositiveId(id)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        database.withWriteTransaction {
            customFoodDao.softDelete(id = id, deletedAt = now)
        }
    }

    override suspend fun hardDeleteCustomFood(id: Long) {
        ValidationGuards.requirePositiveId(id)
        database.withWriteTransaction {
            customFoodDao.hardDelete(id = id)
        }
    }

    private fun CustomFoodEntity.toDomain(): CustomFoodItem = CustomFoodItem(
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        defaultServingLabel = defaultServingLabel,
        defaultServingGrams = defaultServingGrams,
        isFavorite = isFavorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
