package com.kcalio.app.data.repository

import androidx.room3.deferredTransaction
import androidx.room3.useReaderConnection
import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.Fts5QuerySanitizer
import com.kcalio.app.data.local.isSqliteException
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.dao.CustomFoodWithDefaultPortionRow
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import com.kcalio.app.domain.model.CustomFoodItem
import com.kcalio.app.domain.model.FoodPortion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest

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
        portions: List<FoodPortion> = emptyList(),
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
        portions: List<FoodPortion> = emptyList(),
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

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeActiveCustomFoods(): Flow<List<CustomFoodItem>> {
        // Re-read both tables inside a single SQLite deferredTransaction so UI never observes
        // a torn snapshot between custom_foods and custom_food_portions.
        return combine(
            customFoodDao.observeActiveCustomFoods(),
            customFoodDao.observeAllActivePortions(),
        ) { _, _ -> Unit }
            .mapLatest {
                database.useReaderConnection { connection ->
                    connection.deferredTransaction {
                        hydrateActiveCustomFoodsSnapshot(customFoodDao.getActiveCustomFoods())
                    }
                }
            }
            .distinctUntilChanged()
    }

    override suspend fun searchCustomFoods(query: String): List<CustomFoodItem> {
        val sanitized = Fts5QuerySanitizer.sanitize(query)
        return database.useReaderConnection { connection ->
            connection.deferredTransaction {
                val rows = if (sanitized == null) {
                    customFoodDao.getActiveCustomFoods()
                } else {
                    try {
                        customFoodDao.searchFts(sanitized)
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        if (t.isSqliteException()) emptyList() else throw t
                    }
                }
                hydrateActiveCustomFoodsSnapshot(rows)
            }
        }
    }

    private suspend fun hydrateActiveCustomFoodsSnapshot(
        rows: List<CustomFoodWithDefaultPortionRow>,
    ): List<CustomFoodItem> {
        if (rows.isEmpty()) return emptyList()
        val portionsByFoodId = rows
            .map { it.id }
            .distinct()
            .chunked(SQLITE_BIND_CHUNK_SIZE)
            .flatMap { chunk -> customFoodDao.getPortionsForFoods(chunk) }
            .groupBy { it.customFoodId }
        return rows.map { row ->
            val portions = portionsByFoodId[row.id]
                ?.map { it.toDomain() }
                .orEmpty()
            row.toDomain(portions)
        }
    }

    override suspend fun getActiveCustomFoodById(id: Long): CustomFoodItem? {
        ValidationGuards.requirePositiveId(id)
        return database.useReaderConnection { connection ->
            connection.deferredTransaction {
                val row = customFoodDao.getActiveById(id) ?: return@deferredTransaction null
                val portions = customFoodDao.getPortionsForFood(id).map { it.toDomain() }
                row.toDomain(portions)
            }
        }
    }

    override suspend fun createCustomFood(
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        portions: List<FoodPortion>,
        isFavorite: Boolean,
    ): Long {
        ValidationGuards.requireNonBlankText(name, "name")
        ValidationGuards.requireOptionalText(brand, "brand")
        ValidationGuards.requireNonNegativeNutrition(kcalPer100g, "kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(proteinPer100g, "proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(carbsPer100g, "carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(fatPer100g, "fatPer100g")
        val normalizedPortions = normalizePortions(portions)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())

        return database.withWriteTransaction {
            val foodId = customFoodDao.insert(
                CustomFoodEntity(
                    name = name,
                    brand = brand,
                    kcalPer100g = kcalPer100g,
                    proteinPer100g = proteinPer100g,
                    carbsPer100g = carbsPer100g,
                    fatPer100g = fatPer100g,
                    isFavorite = isFavorite,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            )
            if (normalizedPortions.isNotEmpty()) {
                customFoodDao.insertPortions(
                    normalizedPortions.map { portion ->
                        CustomFoodPortionEntity(
                            customFoodId = foodId,
                            unitLabel = portion.unitLabel,
                            gramsPerUnit = portion.gramsPerUnit,
                            defaultQuantity = portion.defaultQuantity,
                            sortOrder = portion.sortOrder,
                        )
                    }
                )
            }
            foodId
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
        portions: List<FoodPortion>,
    ) {
        ValidationGuards.requirePositiveId(id)
        ValidationGuards.requireNonBlankText(name, "name")
        ValidationGuards.requireOptionalText(brand, "brand")
        ValidationGuards.requireNonNegativeNutrition(kcalPer100g, "kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(proteinPer100g, "proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(carbsPer100g, "carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(fatPer100g, "fatPer100g")
        val normalizedPortions = normalizePortions(portions)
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
                updatedAt = now,
            )
            if (updatedRows == 0) {
                throw NoSuchElementException("Active custom food $id not found")
            }
            customFoodDao.deletePortionsByFoodId(id)
            if (normalizedPortions.isNotEmpty()) {
                customFoodDao.insertPortions(
                    normalizedPortions.map { portion ->
                        CustomFoodPortionEntity(
                            customFoodId = id,
                            unitLabel = portion.unitLabel,
                            gramsPerUnit = portion.gramsPerUnit,
                            defaultQuantity = portion.defaultQuantity,
                            sortOrder = portion.sortOrder,
                        )
                    }
                )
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

    private fun normalizePortions(portions: List<FoodPortion>): List<FoodPortion> {
        if (portions.isEmpty()) return emptyList()
        return ValidationGuards.requirePortionList(portions)
            .sortedBy { it.sortOrder }
            .mapIndexed { index, portion ->
                portion.copy(sortOrder = index)
            }
    }

    private fun CustomFoodPortionEntity.toDomain(): FoodPortion = FoodPortion(
        id = id,
        unitLabel = unitLabel,
        gramsPerUnit = gramsPerUnit,
        defaultQuantity = defaultQuantity,
        sortOrder = sortOrder,
    )

    private fun CustomFoodWithDefaultPortionRow.toDomain(
        portions: List<FoodPortion>,
    ): CustomFoodItem = CustomFoodItem(
        id = id,
        name = name,
        brand = brand,
        kcalPer100g = kcalPer100g,
        proteinPer100g = proteinPer100g,
        carbsPer100g = carbsPer100g,
        fatPer100g = fatPer100g,
        portions = portions,
        isFavorite = isFavorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private companion object {
        const val SQLITE_BIND_CHUNK_SIZE = 900
    }
}
