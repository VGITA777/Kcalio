package com.kcalio.app.data.local.backup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomFoodCatalogRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.GoalDirection
import com.kcalio.app.domain.model.GoalMode
import com.kcalio.app.domain.model.GoalPlan
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringWriter
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class JsonCsvExporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun jsonExport_includesActiveEntitiesAndNonSecretSettings_excludesSoftDeletedAndSecrets() = runBlocking {
        val secretApiKey = "AIzaSecretNeverExportKey12345"
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val catalogFile = createSeededCatalogDb()
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "export_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(prefsDataStore)
        val fixedClock = Clock.fixed(Instant.parse("2026-12-28T10:15:30Z"), ZoneOffset.UTC)

        try {
            // Configure non-secret profile & AI settings
            prefsStore.updateProfilePreferences(
                sex = Sex.FEMALE,
                ageYears = 29,
                heightCm = 168.0,
                activityLevel = ActivityLevel.MODERATE,
            )
            prefsStore.selectPresetModel(GeminiModelPreset.GEMINI_3_6_FLASH)
            prefsStore.setCustomModel("gemini-custom-test")
            prefsStore.setGoogleSearchGroundingEnabled(true)
            prefsStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            prefsStore.setThemeMode(ThemeMode.DARK)
            prefsStore.setColorPalette(AppColorPalette.TERRACOTTA_HARVEST)

            var clockMs = 1_735_300_000_000L
            val nextClock = { ++clockMs }
            val customRepo = RoomCustomFoodRepository(userDb, nowEpochMs = nextClock)
            val catalogRepo = RoomFoodCatalogRepository(catalogDb, userDb, nowEpochMs = nextClock)
            val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock, catalogDatabase = catalogDb)
            val goalRepo = RoomGoalRepository(userDb, nowEpochMs = nextClock)
            val weightRepo = RoomWeightRepository(userDb, nowEpochMs = nextClock)
            val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = nextClock)

            val activeFoodId = customRepo.createCustomFood(
                name = "Overnight Oats",
                brand = "Home",
                kcalPer100g = 140.0,
                proteinPer100g = 6.0,
                carbsPer100g = 22.0,
                fatPer100g = 3.0,
                portions = listOf(
                    FoodPortion(unitLabel = "cup", gramsPerUnit = 200.0, defaultQuantity = 1.0, sortOrder = 0),
                    FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 2.0, sortOrder = 1),
                ),
                isFavorite = true,
            )
            val deletedFoodId = customRepo.createCustomFood(
                name = "Deleted Donut",
                brand = "Bakery",
                kcalPer100g = 400.0,
                proteinPer100g = 5.0,
                carbsPer100g = 50.0,
                fatPer100g = 20.0,
            )
            customRepo.softDeleteCustomFood(deletedFoodId)

            catalogRepo.setCatalogFavorite(173944L, true)

            val date1 = LocalDate.of(2026, 12, 27)
            val date2 = LocalDate.of(2026, 12, 28)
            diaryRepo.logCatalogFood(
                date1,
                MealSlot.BREAKFAST,
                173944L,
                120.0,
                notes = "Morning fruit",
                portionQuantity = 1.0,
                portionUnit = "piece",
            )
            diaryRepo.logCustomFood(
                date2,
                MealSlot.LUNCH,
                activeFoodId,
                200.0,
                notes = "With chia",
                portionQuantity = 1.0,
                portionUnit = "cup",
            )
            diaryRepo.logQuickAdd(
                date = date2,
                mealSlot = MealSlot.SNACKS,
                foodName = "Rice Cake",
                kcal = 70.0,
                proteinG = 1.5,
                carbsG = 15.0,
                fatG = 0.5,
                grams = 0.0,
                portionQuantity = 2.0,
                portionUnit = "pieces",
            )
            val deletedLogId = diaryRepo.logQuickAdd(date2, MealSlot.SNACKS, "Deleted Cookie", 210.0, 2.0, 28.0, 10.0)
            diaryRepo.softDeleteLog(deletedLogId)

            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-12-01",
                    goalMode = GoalMode.TIMEFRAME_PLAN,
                    goalDirection = GoalDirection.LOSE,
                    kcalTarget = 1850,
                    proteinTargetG = 140,
                    carbsTargetG = 180,
                    fatTargetG = 60,
                    targetWeightChangeKg = 4.5,
                    timeframeWeeks = 9,
                ),
            )
            goalRepo.saveGoalPlan(
                GoalPlan(
                    effectiveDateIso = "2026-12-28",
                    goalMode = GoalMode.MANUAL,
                    goalDirection = GoalDirection.MAINTAIN,
                    kcalTarget = 2100,
                    proteinTargetG = 150,
                    carbsTargetG = 230,
                    fatTargetG = 65,
                ),
            )

            weightRepo.upsertWeight(date1, 64.2)
            weightRepo.upsertWeight(date2, 63.9)
            weightRepo.softDeleteWeight(date1)

            usageRepo.recordUsage(AiSource.CLOUD_BYOK, success = true)
            usageRepo.recordUsage(AiSource.ON_DEVICE_NANO, success = false)

            val exporter = JsonCsvExporter(
                customFoodDao = userDb.customFoodDao(),
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
                clock = fixedClock,
            )

            val output = ByteArrayOutputStream()
            val result = exporter.exportJsonBackupToStream(output)
            assertEquals(ExportResult.Success, result)

            val jsonText = output.toString(Charsets.UTF_8.name())
            assertFalse(jsonText.contains(secretApiKey))
            assertFalse(jsonText.contains("AIza"))
            assertFalse(jsonText.contains("kcalio_tink_keyset"))
            assertFalse(jsonText.contains("encrypted_api_key"))
            assertFalse(jsonText.contains("Deleted Donut"))
            assertFalse(jsonText.contains("Deleted Cookie"))

            val decoded = Json.decodeFromString(KcalioJsonExport.serializer(), jsonText)
            assertEquals(2, decoded.formatVersion)
            assertEquals("2026-12-28T10:15:30Z", decoded.exportedAtIso)
            assertEquals(2, decoded.databaseSchemaVersion)

            assertEquals("FEMALE", decoded.settings.sex)
            assertEquals(29, decoded.settings.ageYears)
            assertEquals(168.0, decoded.settings.heightCm!!, 1e-6)
            assertEquals("MODERATE", decoded.settings.activityLevel)
            assertEquals("NANO_ONLY", decoded.settings.aiRoutingMode)
            assertEquals("GEMINI_3_6_FLASH", decoded.settings.selectedModelPreset)
            assertTrue(decoded.settings.useCustomModel)
            assertEquals("gemini-custom-test", decoded.settings.customModelId)
            assertTrue(decoded.settings.googleSearchGroundingEnabled)
            assertEquals("DARK", decoded.settings.themeMode)
            assertEquals("TERRACOTTA_HARVEST", decoded.settings.colorPalette)

            assertEquals(1, decoded.data.customFoods.size)
            val exportedCustom = decoded.data.customFoods.single()
            assertEquals("Overnight Oats", exportedCustom.name)
            assertEquals(
                listOf(
                    ExportedFoodPortion(unitLabel = "cup", gramsPerUnit = 200.0, defaultQuantity = 1.0, sortOrder = 0),
                    ExportedFoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 2.0, sortOrder = 1),
                ),
                exportedCustom.portions,
            )
            assertEquals(1, decoded.data.catalogFavorites.size)
            assertEquals(173944L, decoded.data.catalogFavorites.single().catalogFoodId)

            assertEquals(3, decoded.data.foodLogs.size)
            val catalogLog = decoded.data.foodLogs.first { it.aiSource == "CATALOG" }
            assertEquals(173944L, catalogLog.catalogFoodId)
            assertNull(catalogLog.customFoodId)
            assertEquals(1.0, catalogLog.portionQuantity!!, 1e-9)
            assertEquals("piece", catalogLog.portionUnit)
            val customLog = decoded.data.foodLogs.first { it.customFoodId != null }
            assertEquals(activeFoodId, customLog.customFoodId)
            assertNull(customLog.catalogFoodId)
            assertEquals(1.0, customLog.portionQuantity!!, 1e-9)
            assertEquals("cup", customLog.portionUnit)
            val quickLog = decoded.data.foodLogs.first { it.foodName == "Rice Cake" }
            assertEquals(0.0, quickLog.grams, 1e-9)
            assertEquals(2.0, quickLog.portionQuantity!!, 1e-9)
            assertEquals("piece", quickLog.portionUnit)

            assertEquals(2, decoded.data.dailyGoals.size)
            val planGoal = decoded.data.dailyGoals.first { it.effectiveDateIso == "2026-12-01" }
            assertEquals(4.5, planGoal.targetWeightChangeKg!!, 1e-6)
            assertEquals(9, planGoal.timeframeWeeks)
            val manualGoal = decoded.data.dailyGoals.first { it.effectiveDateIso == "2026-12-28" }
            assertNull(manualGoal.targetWeightChangeKg)
            assertNull(manualGoal.timeframeWeeks)

            assertEquals(1, decoded.data.weightLogs.size)
            assertEquals("2026-12-28", decoded.data.weightLogs.single().dateIso)
            assertEquals(63.9, decoded.data.weightLogs.single().weightKg, 1e-6)

            assertEquals(2, decoded.data.aiUsageLogs.size)
        } finally {
            prefsScope.cancel()
            catalogDb.close()
            userDb.close()
        }
    }

    @Test
    fun csvExports_followRfc4180EscapingAndCrlf_excludeSoftDeletedAndSecrets() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "csv_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(prefsDataStore)

        try {
            var clockMs = 1_735_350_000_000L
            val nextClock = { ++clockMs }
            val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock)
            val weightRepo = RoomWeightRepository(userDb, nowEpochMs = nextClock)

            val activeDate = LocalDate.of(2026, 12, 28)
            diaryRepo.logQuickAdd(
                date = activeDate,
                mealSlot = MealSlot.LUNCH,
                foodName = "Pasta, \"Al Dente\"",
                kcal = 420.0,
                proteinG = 15.0,
                carbsG = 72.0,
                fatG = 8.0,
                grams = 250.0,
                notes = "Line 1\nLine 2, with \"quotes\"",
                portionQuantity = 1.5,
                portionUnit = "bowls",
            )
            val deletedId = diaryRepo.logQuickAdd(
                date = activeDate,
                mealSlot = MealSlot.DINNER,
                foodName = "Soft Deleted Entry",
                kcal = 500.0,
                proteinG = 20.0,
                carbsG = 50.0,
                fatG = 20.0,
            )
            diaryRepo.softDeleteLog(deletedId)

            weightRepo.upsertWeight(LocalDate.of(2026, 12, 27), 75.5)
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 28), 75.1)
            weightRepo.softDeleteWeight(LocalDate.of(2026, 12, 27))

            val exporter = JsonCsvExporter(
                customFoodDao = userDb.customFoodDao(),
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
            )

            // 1. Diary CSV
            val diaryWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportDiaryCsvToWriter(diaryWriter))
            val diaryCsv = diaryWriter.toString()

            assertTrue(diaryCsv.startsWith(JsonCsvExporter.DIARY_CSV_HEADER.joinToString(",") + "\r\n"))
            assertTrue(diaryCsv.endsWith("\r\n"))
            assertFalse(diaryCsv.contains("Soft Deleted Entry"))
            assertFalse(diaryCsv.contains("AIza"))
            assertFalse(diaryCsv.contains("kcalio_tink_keyset"))
            assertTrue(diaryCsv.contains("\"Pasta, \"\"Al Dente\"\"\""))
            assertTrue(diaryCsv.contains("\"Line 1\nLine 2, with \"\"quotes\"\"\""))

            val parsedDiaryRecords = parseRfc4180Csv(diaryCsv)
            assertEquals(2, parsedDiaryRecords.size)
            assertEquals(JsonCsvExporter.DIARY_CSV_HEADER, parsedDiaryRecords[0])
            assertEquals(listOf("portion_quantity", "portion_unit"), parsedDiaryRecords[0].takeLast(2))
            assertEquals("Pasta, \"Al Dente\"", parsedDiaryRecords[1][2])
            assertEquals("Line 1\nLine 2, with \"quotes\"", parsedDiaryRecords[1][11])
            assertEquals("1.5", parsedDiaryRecords[1][14])
            assertEquals("bowl", parsedDiaryRecords[1][15])

            // 2. Weight CSV
            val weightWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportWeightCsvToWriter(weightWriter))
            val weightCsv = weightWriter.toString()

            assertTrue(weightCsv.startsWith(JsonCsvExporter.WEIGHT_CSV_HEADER.joinToString(",") + "\r\n"))
            assertTrue(weightCsv.endsWith("\r\n"))
            assertFalse(weightCsv.contains("2026-12-27"))
            assertFalse(weightCsv.contains("AIza"))
            assertFalse(weightCsv.contains("kcalio_tink_keyset"))

            val parsedWeightRecords = parseRfc4180Csv(weightCsv)
            assertEquals(2, parsedWeightRecords.size)
            assertEquals(JsonCsvExporter.WEIGHT_CSV_HEADER, parsedWeightRecords[0])
            assertEquals("2026-12-28", parsedWeightRecords[1][0])
            assertEquals("75.1", parsedWeightRecords[1][1])
        } finally {
            prefsScope.cancel()
            userDb.close()
        }
    }

    private fun parseRfc4180Csv(csv: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        var currentRecord = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < csv.length) {
            val ch = csv[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < csv.length && csv[i + 1] == '"') {
                        currentField.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else {
                    currentField.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        inQuotes = true
                        i++
                    }
                    ',' -> {
                        currentRecord.add(currentField.toString())
                        currentField.clear()
                        i++
                    }
                    '\r' -> {
                        assertTrue("Expected LF after CR in RFC 4180 CSV", i + 1 < csv.length && csv[i + 1] == '\n')
                        currentRecord.add(currentField.toString())
                        currentField.clear()
                        records.add(currentRecord)
                        currentRecord = mutableListOf()
                        i += 2
                    }
                    '\n' -> error("Unexpected bare LF outside quoted CSV field")
                    else -> {
                        currentField.append(ch)
                        i++
                    }
                }
            }
        }
        return records
    }

    private fun resolveCatalogV2IdentityHash(): String {
        val schemaFile = listOf(
            File("schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/2.json"),
            File("app/schemas/com.kcalio.app.data.local.catalog.CatalogDatabase/2.json"),
        ).firstOrNull { it.isFile }
        if (schemaFile != null) {
            val match = Regex("\"identityHash\"\\s*:\\s*\"([a-fA-F0-9]+)\"").find(schemaFile.readText())
            if (match != null) return match.groupValues[1]
        }
        return "62a03fa7535be933c2c1fdf5ecc17ded"
    }

    private fun createSeededCatalogDb(): File {
        val dbFile = File(tempFolder.newFolder(), "test_export_catalog.db")
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        val identityHash = resolveCatalogV2IdentityHash()
        try {
            listOf(
                "PRAGMA journal_mode = DELETE;",
                """
                CREATE TABLE IF NOT EXISTS `catalog_foods` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL COLLATE NOCASE,
                    `brand` TEXT NOT NULL DEFAULT '',
                    `kcal_per_100g` REAL NOT NULL,
                    `protein_per_100g` REAL NOT NULL,
                    `carbs_per_100g` REAL NOT NULL,
                    `fat_per_100g` REAL NOT NULL,
                    PRIMARY KEY(`id`)
                );
                """.trimIndent(),
                "CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name` ON `catalog_foods` (`name`);",
                """
                CREATE TABLE IF NOT EXISTS `catalog_food_portions` (
                    `id` INTEGER NOT NULL,
                    `catalog_food_id` INTEGER NOT NULL,
                    `unit_label` TEXT NOT NULL,
                    `grams_per_unit` REAL NOT NULL,
                    `default_quantity` REAL NOT NULL DEFAULT 1.0,
                    `sort_order` INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`catalog_food_id`) REFERENCES `catalog_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                );
                """.trimIndent(),
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_catalog_food_portions_food_sort` ON `catalog_food_portions` (`catalog_food_id`, `sort_order`);",
                "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`);",
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);",
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '$identityHash');",
                "PRAGMA user_version = 2;",
                """
                INSERT INTO catalog_foods(
                    id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g
                ) VALUES (173944, 'Bananas, raw', 'Fruits and Fruit Juices', 89.0, 1.09, 22.84, 0.33);
                """.trimIndent(),
                """
                INSERT INTO catalog_food_portions(
                    id, catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order
                ) VALUES (1, 173944, 'piece', 118.0, 1.0, 0);
                """.trimIndent(),
                "INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');",
            ).forEach { sql ->
                conn.prepare(sql).use { it.step() }
            }
        } finally {
            conn.close()
        }
        return dbFile
    }
}
