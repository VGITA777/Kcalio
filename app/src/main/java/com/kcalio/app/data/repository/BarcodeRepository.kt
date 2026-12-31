package com.kcalio.app.data.repository

import androidx.room3.deferredTransaction
import androidx.room3.useReaderConnection
import androidx.room3.withWriteTransaction
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.dao.BarcodeProductWithLinkRow
import com.kcalio.app.data.local.user.entity.BarcodeProductPortionEntity
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest

interface BarcodeRepository {
    suspend fun findCachedProduct(rawBarcode: String): BarcodeProduct?

    suspend fun cacheProduct(
        product: BarcodeProduct,
        linkCustomFoodId: Long? = null,
    ): String

    suspend fun saveAsCustomFoodAndLink(product: BarcodeProduct): Long

    fun observeRecentScanned(limit: Int = 10): Flow<List<BarcodeProduct>>

    fun observeCachedCount(): Flow<Int>

    suspend fun deleteCachedProduct(barcode: String)

    suspend fun clearUnlinkedCache(): Int
}

class RoomBarcodeRepository(
    private val database: UserDatabase,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
) : BarcodeRepository {

    private val barcodeProductDao = database.barcodeProductDao()
    private val customFoodDao = database.customFoodDao()

    override suspend fun findCachedProduct(rawBarcode: String): BarcodeProduct? {
        val normalized = BarcodeNormalizer.normalize(rawBarcode) ?: return null
        val candidates = BarcodeNormalizer.lookupCandidates(normalized)
        if (candidates.isEmpty()) return null

        val cached: BarcodeProduct? = database.useReaderConnection<BarcodeProduct?> { connection ->
            connection.deferredTransaction<BarcodeProduct?> {
                val rows = barcodeProductDao.getByBarcodes(candidates)
                val row = selectPreferredRow(rows, normalized)
                if (row == null) {
                    null
                } else {
                    hydrateProduct(row)
                }
            }
        }
        if (cached == null) return null

        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        database.withWriteTransaction {
            barcodeProductDao.touchLastScannedAt(cached.barcode, now)
        }
        return cached.copy(lastScannedAt = now)
    }

    override suspend fun cacheProduct(
        product: BarcodeProduct,
        linkCustomFoodId: Long?,
    ): String {
        val normalizedBarcode = BarcodeNormalizer.normalize(product.barcode)
            ?: throw IllegalArgumentException("Invalid barcode '${product.barcode}'")
        ValidationGuards.requireValidBarcode(normalizedBarcode, "product.barcode")
        ValidationGuards.requireNonBlankText(product.name, "product.name")
        ValidationGuards.requireOptionalText(product.brand, "product.brand")
        ValidationGuards.requireNonNegativeNutrition(product.kcalPer100g, "product.kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.proteinPer100g, "product.proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.carbsPer100g, "product.carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.fatPer100g, "product.fatPer100g")
        if (linkCustomFoodId != null) {
            ValidationGuards.requirePositiveId(linkCustomFoodId, "linkCustomFoodId")
        }
        val normalizedPortions = normalizePortions(product.portions)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        val cachedAt = if (product.cachedAt > 0L) {
            ValidationGuards.requireNonNegativeEpochMs(product.cachedAt, "product.cachedAt")
        } else {
            now
        }
        val lastScannedAt = if (product.lastScannedAt > 0L) {
            ValidationGuards.requireNonNegativeEpochMs(product.lastScannedAt, "product.lastScannedAt")
        } else {
            now
        }
        val candidates = BarcodeNormalizer.lookupCandidates(normalizedBarcode)

        return database.withWriteTransaction {
            val existingRows = barcodeProductDao.getByBarcodes(candidates)
            val targetBarcode = selectPreferredRow(existingRows, normalizedBarcode)?.barcode
                ?: normalizedBarcode

            barcodeProductDao.upsertProduct(
                barcode = targetBarcode,
                name = product.name,
                brand = product.brand,
                kcalPer100g = product.kcalPer100g,
                proteinPer100g = product.proteinPer100g,
                carbsPer100g = product.carbsPer100g,
                fatPer100g = product.fatPer100g,
                source = product.source.name,
                cachedAt = cachedAt,
                lastScannedAt = lastScannedAt,
            )

            barcodeProductDao.deletePortionsByBarcode(targetBarcode)
            if (normalizedPortions.isNotEmpty()) {
                barcodeProductDao.insertPortions(
                    normalizedPortions.map { portion ->
                        BarcodeProductPortionEntity(
                            barcode = targetBarcode,
                            unitLabel = portion.unitLabel,
                            gramsPerUnit = portion.gramsPerUnit,
                            defaultQuantity = portion.defaultQuantity,
                            sortOrder = portion.sortOrder,
                        )
                    }
                )
            }

            if (linkCustomFoodId != null) {
                barcodeProductDao.upsertCustomFoodLink(
                    barcode = targetBarcode,
                    customFoodId = linkCustomFoodId,
                )
            }

            targetBarcode
        }
    }

    override suspend fun saveAsCustomFoodAndLink(product: BarcodeProduct): Long {
        val normalizedBarcode = BarcodeNormalizer.normalize(product.barcode)
            ?: throw IllegalArgumentException("Invalid barcode '${product.barcode}'")
        ValidationGuards.requireValidBarcode(normalizedBarcode, "product.barcode")
        ValidationGuards.requireNonBlankText(product.name, "product.name")
        ValidationGuards.requireOptionalText(product.brand, "product.brand")
        ValidationGuards.requireNonNegativeNutrition(product.kcalPer100g, "product.kcalPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.proteinPer100g, "product.proteinPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.carbsPer100g, "product.carbsPer100g")
        ValidationGuards.requireNonNegativeNutrition(product.fatPer100g, "product.fatPer100g")
        val normalizedPortions = normalizePortions(product.portions)
        val now = ValidationGuards.requireNonNegativeEpochMs(nowEpochMs())
        val cachedAt = if (product.cachedAt > 0L) {
            ValidationGuards.requireNonNegativeEpochMs(product.cachedAt, "product.cachedAt")
        } else {
            now
        }
        val lastScannedAt = if (product.lastScannedAt > 0L) {
            ValidationGuards.requireNonNegativeEpochMs(product.lastScannedAt, "product.lastScannedAt")
        } else {
            now
        }
        val candidates = BarcodeNormalizer.lookupCandidates(normalizedBarcode)

        return database.withWriteTransaction {
            val existingRows = barcodeProductDao.getByBarcodes(candidates)
            val existingPeer = selectPreferredRow(existingRows, normalizedBarcode)
            val targetBarcode = existingPeer?.barcode ?: normalizedBarcode

            val existingActiveFoodId = existingRows
                .mapNotNull { it.customFoodId }
                .firstOrNull { linkedId -> customFoodDao.getActiveById(linkedId) != null }

            val resolvedCustomFoodId = existingActiveFoodId ?: run {
                val newId = customFoodDao.insert(
                    CustomFoodEntity(
                        name = product.name,
                        brand = product.brand,
                        kcalPer100g = product.kcalPer100g,
                        proteinPer100g = product.proteinPer100g,
                        carbsPer100g = product.carbsPer100g,
                        fatPer100g = product.fatPer100g,
                        isFavorite = false,
                        createdAt = now,
                        updatedAt = now,
                        deletedAt = null,
                    )
                )
                if (normalizedPortions.isNotEmpty()) {
                    customFoodDao.insertPortions(
                        normalizedPortions.map { portion ->
                            CustomFoodPortionEntity(
                                customFoodId = newId,
                                unitLabel = portion.unitLabel,
                                gramsPerUnit = portion.gramsPerUnit,
                                defaultQuantity = portion.defaultQuantity,
                                sortOrder = portion.sortOrder,
                            )
                        }
                    )
                }
                newId
            }

            barcodeProductDao.upsertProduct(
                barcode = targetBarcode,
                name = product.name,
                brand = product.brand,
                kcalPer100g = product.kcalPer100g,
                proteinPer100g = product.proteinPer100g,
                carbsPer100g = product.carbsPer100g,
                fatPer100g = product.fatPer100g,
                source = product.source.name,
                cachedAt = existingPeer?.cachedAt ?: cachedAt,
                lastScannedAt = maxOf(existingPeer?.lastScannedAt ?: 0L, lastScannedAt),
            )
            barcodeProductDao.deletePortionsByBarcode(targetBarcode)
            if (normalizedPortions.isNotEmpty()) {
                barcodeProductDao.insertPortions(
                    normalizedPortions.map { portion ->
                        BarcodeProductPortionEntity(
                            barcode = targetBarcode,
                            unitLabel = portion.unitLabel,
                            gramsPerUnit = portion.gramsPerUnit,
                            defaultQuantity = portion.defaultQuantity,
                            sortOrder = portion.sortOrder,
                        )
                    }
                )
            }
            barcodeProductDao.upsertCustomFoodLink(
                barcode = targetBarcode,
                customFoodId = resolvedCustomFoodId,
            )

            resolvedCustomFoodId
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeRecentScanned(limit: Int): Flow<List<BarcodeProduct>> {
        require(limit >= 1) { "limit must be >= 1, got $limit" }
        return combine(
            barcodeProductDao.observeRecentScanned(limit),
            customFoodDao.observeActiveCustomFoods(),
            customFoodDao.observeAllActivePortions(),
        ) { rows, _, _ -> rows }
            .mapLatest { rows ->
                if (rows.isEmpty()) {
                    emptyList()
                } else {
                    database.useReaderConnection { connection ->
                        connection.deferredTransaction {
                            hydrateSnapshot(rows)
                        }
                    }
                }
            }
            .distinctUntilChanged()
    }

    override fun observeCachedCount(): Flow<Int> {
        return barcodeProductDao.observeCachedCount().distinctUntilChanged()
    }

    override suspend fun deleteCachedProduct(barcode: String) {
        val normalized = BarcodeNormalizer.normalize(barcode)
        val candidates = if (normalized != null) {
            BarcodeNormalizer.lookupCandidates(normalized)
        } else {
            listOf(ValidationGuards.requireValidBarcode(barcode))
        }
        database.withWriteTransaction {
            val rows = barcodeProductDao.getByBarcodes(candidates)
            if (rows.isEmpty()) {
                barcodeProductDao.deleteByBarcode(normalized ?: barcode)
            } else {
                for (row in rows) {
                    barcodeProductDao.deleteByBarcode(row.barcode)
                }
            }
        }
    }

    override suspend fun clearUnlinkedCache(): Int {
        return database.withWriteTransaction {
            barcodeProductDao.deleteAllUnlinked()
        }
    }

    private suspend fun hydrateProduct(row: BarcodeProductWithLinkRow): BarcodeProduct {
        val linkedCustomFood = row.customFoodId?.let { customFoodId ->
            customFoodDao.getActiveById(customFoodId)
        }
        if (linkedCustomFood != null) {
            val portions = customFoodDao.getPortionsForFood(linkedCustomFood.id).map { it.toDomain() }
            return BarcodeProduct(
                barcode = row.barcode,
                name = linkedCustomFood.name,
                brand = linkedCustomFood.brand,
                kcalPer100g = linkedCustomFood.kcalPer100g,
                proteinPer100g = linkedCustomFood.proteinPer100g,
                carbsPer100g = linkedCustomFood.carbsPer100g,
                fatPer100g = linkedCustomFood.fatPer100g,
                portions = portions,
                source = parseSource(row.source),
                cachedAt = row.cachedAt,
                lastScannedAt = row.lastScannedAt,
                linkedCustomFoodId = linkedCustomFood.id,
                isLinkedCustomFoodFavorite = linkedCustomFood.isFavorite,
            )
        }

        val portions = barcodeProductDao.getPortionsForBarcode(row.barcode).map { it.toDomain() }
        return BarcodeProduct(
            barcode = row.barcode,
            name = row.name,
            brand = row.brand,
            kcalPer100g = row.kcalPer100g,
            proteinPer100g = row.proteinPer100g,
            carbsPer100g = row.carbsPer100g,
            fatPer100g = row.fatPer100g,
            portions = portions,
            source = parseSource(row.source),
            cachedAt = row.cachedAt,
            lastScannedAt = row.lastScannedAt,
            linkedCustomFoodId = null,
            isLinkedCustomFoodFavorite = false,
        )
    }

    private suspend fun hydrateSnapshot(rows: List<BarcodeProductWithLinkRow>): List<BarcodeProduct> {
        val linkedIds = rows.mapNotNull { it.customFoodId }.distinct()
        val activeCustomFoodsById = if (linkedIds.isEmpty()) {
            emptyMap()
        } else {
            linkedIds
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> customFoodDao.getActiveByIds(chunk) }
                .associateBy { it.id }
        }
        val activeCustomFoodIds = activeCustomFoodsById.keys.toList()
        val customPortionsByFoodId = if (activeCustomFoodIds.isEmpty()) {
            emptyMap()
        } else {
            activeCustomFoodIds
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> customFoodDao.getPortionsForFoods(chunk) }
                .groupBy { it.customFoodId }
        }

        val unlinkedBarcodes = rows
            .filter { row -> row.customFoodId == null || row.customFoodId !in activeCustomFoodsById }
            .map { it.barcode }
            .distinct()
        val barcodePortionsByBarcode = if (unlinkedBarcodes.isEmpty()) {
            emptyMap()
        } else {
            unlinkedBarcodes
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> barcodeProductDao.getPortionsForBarcodes(chunk) }
                .groupBy { it.barcode }
        }

        return rows.map { row ->
            val activeCustomFood = row.customFoodId?.let { activeCustomFoodsById[it] }
            if (activeCustomFood != null) {
                BarcodeProduct(
                    barcode = row.barcode,
                    name = activeCustomFood.name,
                    brand = activeCustomFood.brand,
                    kcalPer100g = activeCustomFood.kcalPer100g,
                    proteinPer100g = activeCustomFood.proteinPer100g,
                    carbsPer100g = activeCustomFood.carbsPer100g,
                    fatPer100g = activeCustomFood.fatPer100g,
                    portions = customPortionsByFoodId[activeCustomFood.id]?.map { it.toDomain() }.orEmpty(),
                    source = parseSource(row.source),
                    cachedAt = row.cachedAt,
                    lastScannedAt = row.lastScannedAt,
                    linkedCustomFoodId = activeCustomFood.id,
                    isLinkedCustomFoodFavorite = activeCustomFood.isFavorite,
                )
            } else {
                BarcodeProduct(
                    barcode = row.barcode,
                    name = row.name,
                    brand = row.brand,
                    kcalPer100g = row.kcalPer100g,
                    proteinPer100g = row.proteinPer100g,
                    carbsPer100g = row.carbsPer100g,
                    fatPer100g = row.fatPer100g,
                    portions = barcodePortionsByBarcode[row.barcode]?.map { it.toDomain() }.orEmpty(),
                    source = parseSource(row.source),
                    cachedAt = row.cachedAt,
                    lastScannedAt = row.lastScannedAt,
                    linkedCustomFoodId = null,
                    isLinkedCustomFoodFavorite = false,
                )
            }
        }
    }

    private fun selectPreferredRow(
        rows: List<BarcodeProductWithLinkRow>,
        preferredBarcode: String,
    ): BarcodeProductWithLinkRow? {
        return rows.firstOrNull { it.barcode == preferredBarcode } ?: rows.firstOrNull()
    }

    private fun normalizePortions(portions: List<FoodPortion>): List<FoodPortion> {
        if (portions.isEmpty()) return emptyList()
        return ValidationGuards.requirePortionList(portions)
            .sortedBy { it.sortOrder }
            .mapIndexed { index, portion ->
                portion.copy(sortOrder = index)
            }
    }

    private fun parseSource(raw: String): BarcodeProductSource {
        return try {
            BarcodeProductSource.valueOf(raw)
        } catch (_: IllegalArgumentException) {
            BarcodeProductSource.USER_MANUAL
        }
    }

    private fun BarcodeProductPortionEntity.toDomain(): FoodPortion = FoodPortion(
        id = id,
        unitLabel = unitLabel,
        gramsPerUnit = gramsPerUnit,
        defaultQuantity = defaultQuantity,
        sortOrder = sortOrder,
    )

    private fun CustomFoodPortionEntity.toDomain(): FoodPortion = FoodPortion(
        id = id,
        unitLabel = unitLabel,
        gramsPerUnit = gramsPerUnit,
        defaultQuantity = defaultQuantity,
        sortOrder = sortOrder,
    )

    private companion object {
        const val SQLITE_BIND_CHUNK_SIZE = 900
    }
}
