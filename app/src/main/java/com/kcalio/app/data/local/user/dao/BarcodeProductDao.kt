package com.kcalio.app.data.local.user.dao

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import com.kcalio.app.data.local.user.entity.BarcodeProductPortionEntity
import kotlinx.coroutines.flow.Flow

data class BarcodeProductWithLinkRow(
    @ColumnInfo(name = "barcode")
    val barcode: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "brand")
    val brand: String,
    @ColumnInfo(name = "kcal_per_100g")
    val kcalPer100g: Double,
    @ColumnInfo(name = "protein_per_100g")
    val proteinPer100g: Double,
    @ColumnInfo(name = "carbs_per_100g")
    val carbsPer100g: Double,
    @ColumnInfo(name = "fat_per_100g")
    val fatPer100g: Double,
    @ColumnInfo(name = "source")
    val source: String,
    @ColumnInfo(name = "cached_at")
    val cachedAt: Long,
    @ColumnInfo(name = "last_scanned_at")
    val lastScannedAt: Long,
    @ColumnInfo(name = "custom_food_id")
    val customFoodId: Long?,
)

@Dao
interface BarcodeProductDao {

    @Query(
        """
        SELECT
            bp.barcode,
            bp.name,
            bp.brand,
            bp.kcal_per_100g,
            bp.protein_per_100g,
            bp.carbs_per_100g,
            bp.fat_per_100g,
            bp.source,
            bp.cached_at,
            bp.last_scanned_at,
            l.custom_food_id
        FROM barcode_products bp
        LEFT JOIN barcode_custom_food_links l ON l.barcode = bp.barcode
        WHERE bp.barcode IN (:candidates)
        ORDER BY bp.last_scanned_at DESC, bp.barcode ASC
        """
    )
    suspend fun getByBarcodes(candidates: List<String>): List<BarcodeProductWithLinkRow>

    @Query(
        """
        SELECT
            bp.barcode,
            bp.name,
            bp.brand,
            bp.kcal_per_100g,
            bp.protein_per_100g,
            bp.carbs_per_100g,
            bp.fat_per_100g,
            bp.source,
            bp.cached_at,
            bp.last_scanned_at,
            l.custom_food_id
        FROM barcode_products bp
        LEFT JOIN barcode_custom_food_links l ON l.barcode = bp.barcode
        ORDER BY bp.last_scanned_at DESC, bp.barcode ASC
        LIMIT :limit
        """
    )
    fun observeRecentScanned(limit: Int): Flow<List<BarcodeProductWithLinkRow>>

    @Query("SELECT COUNT(*) FROM barcode_products")
    fun observeCachedCount(): Flow<Int>

    @Query(
        """
        SELECT
            bp.barcode,
            bp.name,
            bp.brand,
            bp.kcal_per_100g,
            bp.protein_per_100g,
            bp.carbs_per_100g,
            bp.fat_per_100g,
            bp.source,
            bp.cached_at,
            bp.last_scanned_at,
            l.custom_food_id
        FROM barcode_products bp
        LEFT JOIN barcode_custom_food_links l ON l.barcode = bp.barcode
        ORDER BY bp.barcode ASC
        """
    )
    suspend fun getAllOrderedByBarcode(): List<BarcodeProductWithLinkRow>

    @Query(
        """
        SELECT * FROM barcode_product_portions
        WHERE barcode = :barcode
        ORDER BY sort_order ASC
        """
    )
    suspend fun getPortionsForBarcode(barcode: String): List<BarcodeProductPortionEntity>

    @Query(
        """
        SELECT * FROM barcode_product_portions
        WHERE barcode IN (:barcodes)
        ORDER BY barcode ASC, sort_order ASC
        """
    )
    suspend fun getPortionsForBarcodes(barcodes: List<String>): List<BarcodeProductPortionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPortions(portions: List<BarcodeProductPortionEntity>)

    @Query("DELETE FROM barcode_product_portions WHERE barcode = :barcode")
    suspend fun deletePortionsByBarcode(barcode: String)

    @Query(
        """
        SELECT barcode FROM barcode_custom_food_links
        WHERE custom_food_id = :customFoodId
        ORDER BY barcode ASC
        """
    )
    suspend fun getBarcodesForCustomFood(customFoodId: Long): List<String>

    @Query(
        """
        INSERT INTO barcode_products (
            barcode,
            name,
            brand,
            kcal_per_100g,
            protein_per_100g,
            carbs_per_100g,
            fat_per_100g,
            source,
            cached_at,
            last_scanned_at
        ) VALUES (
            :barcode,
            :name,
            :brand,
            :kcalPer100g,
            :proteinPer100g,
            :carbsPer100g,
            :fatPer100g,
            :source,
            :cachedAt,
            :lastScannedAt
        )
        ON CONFLICT(barcode) DO UPDATE SET
            name = excluded.name,
            brand = excluded.brand,
            kcal_per_100g = excluded.kcal_per_100g,
            protein_per_100g = excluded.protein_per_100g,
            carbs_per_100g = excluded.carbs_per_100g,
            fat_per_100g = excluded.fat_per_100g,
            source = excluded.source,
            cached_at = excluded.cached_at,
            last_scanned_at = excluded.last_scanned_at
        """
    )
    suspend fun upsertProduct(
        barcode: String,
        name: String,
        brand: String,
        kcalPer100g: Double,
        proteinPer100g: Double,
        carbsPer100g: Double,
        fatPer100g: Double,
        source: String,
        cachedAt: Long,
        lastScannedAt: Long,
    )

    @Query(
        """
        UPDATE barcode_products
        SET last_scanned_at = :lastScannedAt
        WHERE barcode = :barcode
        """
    )
    suspend fun touchLastScannedAt(barcode: String, lastScannedAt: Long): Int

    @Query(
        """
        INSERT INTO barcode_custom_food_links(barcode, custom_food_id)
        VALUES(:barcode, :customFoodId)
        ON CONFLICT(barcode) DO UPDATE SET custom_food_id = excluded.custom_food_id
        """
    )
    suspend fun upsertCustomFoodLink(barcode: String, customFoodId: Long)

    @Query("DELETE FROM barcode_custom_food_links WHERE barcode = :barcode")
    suspend fun deleteCustomFoodLink(barcode: String): Int

    @Query("DELETE FROM barcode_products WHERE barcode = :barcode")
    suspend fun deleteByBarcode(barcode: String): Int

    @Query(
        """
        DELETE FROM barcode_products
        WHERE barcode NOT IN (SELECT barcode FROM barcode_custom_food_links)
        """
    )
    suspend fun deleteAllUnlinked(): Int
}
