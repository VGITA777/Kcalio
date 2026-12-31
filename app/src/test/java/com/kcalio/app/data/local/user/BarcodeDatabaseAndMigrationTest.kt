package com.kcalio.app.data.local.user

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.kcalio.app.data.local.TestCatalogAndUserDbFixtures
import com.kcalio.app.data.local.assertFtsIntegrityValid
import com.kcalio.app.data.local.countFoodLogProvenanceViolations
import com.kcalio.app.data.local.countForeignKeyViolations
import com.kcalio.app.data.local.countGoalSubtypeViolations
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.querySingleText
import com.kcalio.app.data.local.queryTextSet
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.MealSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

class BarcodeDatabaseAndMigrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun migration2To3_preservesExistingV2CustomFoodsLogsGoalsAndWeightsIntact() = runBlocking {
        val v2File = File(tempFolder.newFolder(), "user_v2.db")
        val rawConn = BusyTimeoutSQLiteDriver(BundledSQLiteDriver()).open(v2File.absolutePath)
        try {
            rawConn.execSQL("PRAGMA journal_mode = WAL;")
            applyV2SchemaFromJson(rawConn)

            rawConn.execSQL(
                """
                INSERT INTO `custom_foods`
                (`id`, `name`, `brand`, `kcal_per_100g`, `protein_per_100g`, `carbs_per_100g`, `fat_per_100g`, `is_favorite`, `created_at`, `updated_at`, `deleted_at`)
                VALUES (1, 'Greek Yogurt', 'Fage', 59.0, 10.3, 3.6, 0.0, 1, 1700000000000, 1700000000000, NULL)
                """.trimIndent(),
            )
            rawConn.execSQL(
                """
                INSERT INTO `custom_food_portions`
                (`id`, `custom_food_id`, `unit_label`, `grams_per_unit`, `default_quantity`, `sort_order`)
                VALUES (1, 1, 'cup', 170.0, 1.0, 0)
                """.trimIndent(),
            )
            rawConn.execSQL(
                """
                INSERT INTO `food_logs`
                (`id`, `date_iso`, `meal_slot`, `food_name`, `grams`, `kcal`, `protein_g`, `carbs_g`, `fat_g`, `ai_source`, `notes`, `created_at`, `updated_at`, `deleted_at`)
                VALUES (1, '2026-12-01', 'BREAKFAST', 'Greek Yogurt', 170.0, 100.3, 17.51, 6.12, 0.0, 'MANUAL', 'With honey', 1700000001000, 1700000001000, NULL)
                """.trimIndent(),
            )
            rawConn.execSQL(
                "INSERT INTO `food_log_custom_sources` (`food_log_id`, `custom_food_id`) VALUES (1, 1)",
            )
            rawConn.execSQL(
                "INSERT INTO `food_log_portions` (`food_log_id`, `quantity`, `unit_label`) VALUES (1, 1.0, 'cup')",
            )
            rawConn.execSQL(
                """
                INSERT INTO `daily_goals`
                (`effective_date_iso`, `goal_mode`, `goal_direction`, `kcal_target`, `protein_target_g`, `carbs_target_g`, `fat_target_g`, `updated_at`)
                VALUES ('2026-12-01', 'TIMEFRAME_PLAN', 'LOSE', 1950, 150, 190, 60, 1700000000000)
                """.trimIndent(),
            )
            rawConn.execSQL(
                """
                INSERT INTO `daily_goal_timeframe_plans`
                (`effective_date_iso`, `target_weight_change_kg`, `timeframe_weeks`)
                VALUES ('2026-12-01', 4.0, 8)
                """.trimIndent(),
            )
            rawConn.execSQL(
                """
                INSERT INTO `weight_logs`
                (`date_iso`, `weight_kg`, `updated_at`, `deleted_at`)
                VALUES ('2026-12-01', 72.4, 1700000002000, NULL)
                """.trimIndent(),
            )
            rawConn.execSQL("PRAGMA user_version = 2;")
        } finally {
            rawConn.close()
        }

        val db = UserDatabaseHolder.createFileUserDatabaseForTest(v2File.absolutePath)
        try {
            assertEquals(3L, db.querySingleLong("PRAGMA user_version;"))
            assertEquals(
                UserDatabaseHolder.USER_DB_IDENTITY_HASH,
                db.querySingleText("SELECT identity_hash FROM room_master_table WHERE id = 42"),
            )
            assertEquals("ok", db.querySingleText("PRAGMA integrity_check;").lowercase())
            assertEquals(0L, db.countForeignKeyViolations())
            assertEquals(0L, db.countFoodLogProvenanceViolations())
            assertEquals(0L, db.countGoalSubtypeViolations())
            db.assertFtsIntegrityValid()

            val tables = db.queryTextSet("SELECT name FROM sqlite_master WHERE type = 'table'")
            assertTrue("barcode_products" in tables)
            assertTrue("barcode_product_portions" in tables)
            assertTrue("barcode_custom_food_links" in tables)

            // Pre-existing v2 data survives intact across non-destructive MIGRATION_2_3
            val customRepo = RoomCustomFoodRepository(db)
            val customFood = customRepo.getActiveCustomFoodById(1L)
            assertNotNull(customFood)
            assertEquals("Greek Yogurt", customFood!!.name)
            assertEquals("Fage", customFood.brand)
            assertEquals(170.0, customFood.portions.single().gramsPerUnit, 1e-6)
            assertEquals(listOf(1L), customRepo.searchCustomFoods("yogurt").map { it.id })

            val diaryRepo = RoomDiaryRepository(db)
            val logs = withTimeout(5.seconds) { diaryRepo.observeLogsForDate("2026-12-01").first() }
            assertEquals(1, logs.size)
            assertEquals("Greek Yogurt", logs.single().foodName)
            assertEquals(1L, logs.single().customFoodId)
            assertEquals("cup", logs.single().portionUnit)

            val goalRepo = RoomGoalRepository(db)
            val goal = goalRepo.getActiveGoal("2026-12-01")
            assertNotNull(goal)
            assertEquals(GoalMode.TIMEFRAME_PLAN, goal!!.goalMode)
            assertEquals(GoalDirection.LOSE, goal.goalDirection)
            assertEquals(1950, goal.kcalTarget)
            assertEquals(4.0, goal.targetWeightChangeKg!!, 1e-6)
            assertEquals(8, goal.timeframeWeeks)

            val weightRepo = RoomWeightRepository(db)
            val weight = weightRepo.getLatestWeightAsOf("2026-12-01")
            assertNotNull(weight)
            assertEquals(72.4, weight!!.weightKg, 1e-6)

            // Migrated database accepts new barcode cache writes immediately
            val barcodeRepo = RoomBarcodeRepository(db, nowEpochMs = { 1_750_000_000_000L })
            val savedId = barcodeRepo.saveAsCustomFoodAndLink(
                sampleProduct(barcode = "4006381333931", name = "Post-Migration Bar"),
            )
            assertTrue(savedId > 1L)
            assertNotNull(barcodeRepo.findCachedProduct("4006381333931"))
        } finally {
            db.close()
        }
    }

    @Test
    fun cacheProduct_updatesUpcAEan13PeerInPlacePreservingLinkFk_andFindsUpcEPeers() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_750_000_000_000L
        val barcodeRepo = RoomBarcodeRepository(db, nowEpochMs = { ++clockMs })
        try {
            // Seed 12-digit UPC-A and link it to a custom_foods row
            val upcA = "012345678905"
            val ean13Peer = "0012345678905"
            val linkedFoodId = barcodeRepo.saveAsCustomFoodAndLink(
                sampleProduct(
                    barcode = upcA,
                    name = "Original Oat Milk",
                    kcal = 45.0,
                    portions = listOf(FoodPortion(unitLabel = "cup", gramsPerUnit = 240.0)),
                ),
            )

            // Caching the equivalent 13-digit EAN-13 peer must update existing UPC-A row in place
            val returnedBarcode = barcodeRepo.cacheProduct(
                sampleProduct(
                    barcode = ean13Peer,
                    name = "Updated Oat Milk",
                    kcal = 48.0,
                    portions = listOf(FoodPortion(unitLabel = "carton", gramsPerUnit = 1000.0)),
                ),
            )
            assertEquals(upcA, returnedBarcode)
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
            assertEquals(
                linkedFoodId,
                db.querySingleLong(
                    "SELECT custom_food_id FROM barcode_custom_food_links WHERE barcode = '$upcA'",
                ),
            )
            assertEquals(
                "Updated Oat Milk",
                db.querySingleText("SELECT name FROM barcode_products WHERE barcode = '$upcA'"),
            )
            assertEquals(
                "carton",
                db.querySingleText("SELECT unit_label FROM barcode_product_portions WHERE barcode = '$upcA'"),
            )

            // Querying by EAN-13 peer finds the UPC-A row and touches last_scanned_at in a write tx
            val beforeTouchTs = db.querySingleLong(
                "SELECT last_scanned_at FROM barcode_products WHERE barcode = '$upcA'",
            )
            val hit = barcodeRepo.findCachedProduct(ean13Peer)
            assertNotNull(hit)
            assertEquals(upcA, hit!!.barcode)
            assertEquals(linkedFoodId, hit.linkedCustomFoodId)
            val afterTouchTs = db.querySingleLong(
                "SELECT last_scanned_at FROM barcode_products WHERE barcode = '$upcA'",
            )
            assertTrue("Expected last_scanned_at to advance", afterTouchTs > beforeTouchTs)
            assertEquals(afterTouchTs, hit.lastScannedAt)

            // UPC-E <-> expanded UPC-A equivalence lookup
            val upcE = "01234505"
            val expandedUpcA = "012000003455"
            barcodeRepo.cacheProduct(sampleProduct(barcode = upcE, name = "Mini Soda"))
            val expandedHit = barcodeRepo.findCachedProduct(expandedUpcA)
            assertNotNull(expandedHit)
            assertEquals(upcE, expandedHit!!.barcode)
            assertEquals("Mini Soda", expandedHit.name)
            assertEquals(0L, db.countForeignKeyViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun linkedCustomFood_overridesCacheWhenActive_fallsBackOnSoftDelete_andCascadeKeepsProductOnHardDelete() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_750_000_000_000L
        val nextClock = { ++clockMs }
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock)
        val barcodeRepo = RoomBarcodeRepository(db, nowEpochMs = nextClock)
        val barcode = "4006381333931"
        try {
            val linkedId = barcodeRepo.saveAsCustomFoodAndLink(
                sampleProduct(
                    barcode = barcode,
                    name = "Cache Baseline Name",
                    brand = "Cache Brand",
                    kcal = 500.0,
                    protein = 6.0,
                    carbs = 55.0,
                    fat = 28.0,
                    portions = listOf(FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0)),
                ),
            )

            // Edit the linked CustomFood -> lookup and recent-scanned flow reflect CustomFood overrides
            customFoodRepo.updateCustomFood(
                id = linkedId,
                name = "Edited Custom Spread",
                brand = "My Pantry",
                kcalPer100g = 520.0,
                proteinPer100g = 8.0,
                carbsPer100g = 50.0,
                fatPer100g = 31.0,
                portions = listOf(
                    FoodPortion(unitLabel = "jar", gramsPerUnit = 400.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
            )
            customFoodRepo.setFavorite(linkedId, true)

            val overriddenHit = barcodeRepo.findCachedProduct(barcode)!!
            assertEquals("Edited Custom Spread", overriddenHit.name)
            assertEquals("My Pantry", overriddenHit.brand)
            assertEquals(520.0, overriddenHit.kcalPer100g, 1e-6)
            assertEquals("jar", overriddenHit.portions.single().unitLabel)
            assertEquals(linkedId, overriddenHit.linkedCustomFoodId)
            assertTrue(overriddenHit.isLinkedCustomFoodFavorite)

            val observedActive = withTimeout(5.seconds) { barcodeRepo.observeRecentScanned(10).first() }
            assertEquals("Edited Custom Spread", observedActive.single().name)
            assertEquals(linkedId, observedActive.single().linkedCustomFoodId)

            // Soft-deleting CustomFood -> falls back to cached barcode_products + barcode_product_portions
            customFoodRepo.softDeleteCustomFood(linkedId)
            val fallbackHit = barcodeRepo.findCachedProduct(barcode)!!
            assertEquals("Cache Baseline Name", fallbackHit.name)
            assertEquals("Cache Brand", fallbackHit.brand)
            assertEquals(500.0, fallbackHit.kcalPer100g, 1e-6)
            assertEquals("tbsp", fallbackHit.portions.single().unitLabel)
            assertNull(fallbackHit.linkedCustomFoodId)
            assertEquals(false, fallbackHit.isLinkedCustomFoodFavorite)

            val observedSoftDeleted = withTimeout(5.seconds) { barcodeRepo.observeRecentScanned(10).first() }
            assertEquals("Cache Baseline Name", observedSoftDeleted.single().name)
            assertNull(observedSoftDeleted.single().linkedCustomFoodId)

            // Hard-deleting CustomFood -> ON DELETE CASCADE removes link row, leaves barcode_products intact
            customFoodRepo.hardDeleteCustomFood(linkedId)
            assertEquals(0L, db.querySingleLong("SELECT COUNT(*) FROM barcode_custom_food_links"))
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM barcode_products"))
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM barcode_product_portions"))

            val afterHardDeleteHit = barcodeRepo.findCachedProduct(barcode)!!
            assertEquals("Cache Baseline Name", afterHardDeleteHit.name)
            assertNull(afterHardDeleteHit.linkedCustomFoodId)
            assertEquals(0L, db.countForeignKeyViolations())
        } finally {
            db.close()
        }
    }

    @Test
    fun clearUnlinkedCache_deletesUnlinkedProductsAndPortionsWhilePreservingLinkedBarcodes() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_750_000_000_000L
        val barcodeRepo = RoomBarcodeRepository(db, nowEpochMs = { ++clockMs })
        try {
            val linkedBarcode = "4006381333931"
            val unlinkedBarcode1 = "012345678905"
            val unlinkedBarcode2 = "96385074"

            val linkedFoodId = barcodeRepo.saveAsCustomFoodAndLink(
                sampleProduct(
                    barcode = linkedBarcode,
                    name = "Linked Granola",
                    portions = listOf(FoodPortion(unitLabel = "cup", gramsPerUnit = 60.0)),
                ),
            )
            barcodeRepo.cacheProduct(
                sampleProduct(
                    barcode = unlinkedBarcode1,
                    name = "Unlinked Chips",
                    portions = listOf(FoodPortion(unitLabel = "bag", gramsPerUnit = 28.0)),
                ),
            )
            barcodeRepo.cacheProduct(
                sampleProduct(
                    barcode = unlinkedBarcode2,
                    name = "Unlinked Crackers",
                    portions = listOf(FoodPortion(unitLabel = "pack", gramsPerUnit = 30.0)),
                ),
            )
            assertEquals(3, withTimeout(5.seconds) { barcodeRepo.observeCachedCount().first() })

            val deletedCount = barcodeRepo.clearUnlinkedCache()
            assertEquals(2, deletedCount)
            assertEquals(1, withTimeout(5.seconds) { barcodeRepo.observeCachedCount().first() })
            assertEquals(1L, db.querySingleLong("SELECT COUNT(*) FROM barcode_product_portions"))

            val remaining = barcodeRepo.findCachedProduct(linkedBarcode)
            assertNotNull(remaining)
            assertEquals(linkedFoodId, remaining!!.linkedCustomFoodId)
            assertNull(barcodeRepo.findCachedProduct(unlinkedBarcode1))
            assertNull(barcodeRepo.findCachedProduct(unlinkedBarcode2))
        } finally {
            db.close()
        }
    }

    @Test
    fun diaryRepository_logScannedFood_persistsBarcodeAndLabelOcrProvenanceAndRejectsOtherSources() = runBlocking {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_750_000_000_000L
        val nextClock = { ++clockMs }
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = nextClock)
        val date = LocalDate.of(2026, 12, 30)
        try {
            val customFoodId = customFoodRepo.createCustomFood(
                name = "OCR Protein Shake",
                brand = "LabelBrand",
                kcalPer100g = 80.0,
                proteinPer100g = 12.0,
                carbsPer100g = 4.0,
                fatPer100g = 1.5,
            )

            // 1. BARCODE without customFoodId + portion
            val barcodeLogId = diaryRepo.logScannedFood(
                date = date,
                mealSlot = MealSlot.SNACKS,
                foodName = "Scanned Trail Bar",
                grams = 80.0,
                kcal = 320.0,
                proteinG = 16.0,
                carbsG = 32.0,
                fatG = 12.0,
                aiSource = AiSource.BARCODE,
                customFoodId = null,
                notes = "Post-workout",
                portionQuantity = 2.0,
                portionUnit = "bars",
            )

            // 2. LABEL_OCR linked to customFoodId + portion
            val ocrLogId = diaryRepo.logScannedFood(
                date = date,
                mealSlot = MealSlot.BREAKFAST,
                foodName = "OCR Protein Shake",
                grams = 250.0,
                kcal = 200.0,
                proteinG = 30.0,
                carbsG = 10.0,
                fatG = 3.75,
                aiSource = AiSource.LABEL_OCR,
                customFoodId = customFoodId,
                portionQuantity = 1.0,
                portionUnit = "bottle",
            )

            val entries = withTimeout(5.seconds) { diaryRepo.observeLogsForDate(date.toString()).first() }
            assertEquals(2, entries.size)

            val barcodeEntry = entries.first { it.id == barcodeLogId }
            assertEquals(AiSource.BARCODE, barcodeEntry.aiSource)
            assertNull(barcodeEntry.customFoodId)
            assertNull(barcodeEntry.catalogFoodId)
            assertEquals(2.0, barcodeEntry.portionQuantity!!, 1e-6)
            assertEquals("bar", barcodeEntry.portionUnit)

            val ocrEntry = entries.first { it.id == ocrLogId }
            assertEquals(AiSource.LABEL_OCR, ocrEntry.aiSource)
            assertEquals(customFoodId, ocrEntry.customFoodId)
            assertNull(ocrEntry.catalogFoodId)
            assertEquals(1.0, ocrEntry.portionQuantity!!, 1e-6)
            assertEquals("bottle", ocrEntry.portionUnit)

            assertEquals(0L, db.countFoodLogProvenanceViolations())
            assertEquals(0L, db.countForeignKeyViolations())

            // Non-scanner AiSource values are rejected
            for (badSource in listOf(AiSource.MANUAL, AiSource.CATALOG, AiSource.CLOUD_BYOK, AiSource.ON_DEVICE_NANO)) {
                try {
                    diaryRepo.logScannedFood(
                        date = date,
                        mealSlot = MealSlot.LUNCH,
                        foodName = "Invalid Source Food",
                        grams = 100.0,
                        kcal = 100.0,
                        proteinG = 5.0,
                        carbsG = 10.0,
                        fatG = 2.0,
                        aiSource = badSource,
                    )
                    fail("Expected IllegalArgumentException for aiSource=$badSource")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
        } finally {
            db.close()
        }
    }

    private fun sampleProduct(
        barcode: String,
        name: String,
        brand: String = "TestBrand",
        kcal: Double = 250.0,
        protein: Double = 10.0,
        carbs: Double = 30.0,
        fat: Double = 8.0,
        portions: List<FoodPortion> = emptyList(),
        source: BarcodeProductSource = BarcodeProductSource.OPEN_FOOD_FACTS,
    ): BarcodeProduct = BarcodeProduct(
        barcode = barcode,
        name = name,
        brand = brand,
        kcalPer100g = kcal,
        proteinPer100g = protein,
        carbsPer100g = carbs,
        fatPer100g = fat,
        portions = portions,
        source = source,
    )

    private fun applyV2SchemaFromJson(conn: SQLiteConnection) {
        val v2SchemaFile = TestCatalogAndUserDbFixtures.resolveUserSchemaFile(version = 2)
        val database = schemaJson.parseToJsonElement(v2SchemaFile.readText())
            .jsonObject["database"]!!.jsonObject
        val entities = database["entities"]!!.jsonArray
        for (entityElement in entities) {
            val entity = entityElement.jsonObject
            val tableName = entity["tableName"]!!.jsonPrimitive.content
            val createSql = entity["createSql"]!!.jsonPrimitive.content
                .replace("\${TABLE_NAME}", tableName)
            conn.execSQL(createSql)
            entity["indices"]?.jsonArray?.forEach { idxElement ->
                val idxSql = idxElement.jsonObject["createSql"]!!.jsonPrimitive.content
                    .replace("\${TABLE_NAME}", tableName)
                conn.execSQL(idxSql)
            }
            entity["contentSyncTriggers"]?.jsonArray?.forEach { triggerElement ->
                conn.execSQL(triggerElement.jsonPrimitive.content)
            }
        }
        database["setupQueries"]?.jsonArray?.forEach { queryElement ->
            conn.execSQL(queryElement.jsonPrimitive.content)
        }
    }

    private companion object {
        val schemaJson = Json { ignoreUnknownKeys = true }
    }
}
