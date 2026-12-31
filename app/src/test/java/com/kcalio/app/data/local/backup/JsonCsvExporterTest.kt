package com.kcalio.app.data.local.backup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.withWriteTransaction
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.local.user.entity.CustomFoodEntity
import com.kcalio.app.data.local.user.entity.CustomFoodPortionEntity
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomFoodCatalogRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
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
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.StringWriter
import java.io.Writer
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class JsonCsvExporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    companion object {
        private const val SEEDED_SECRET_API_KEY = "AIzaSySeededSecretApiKey987654"

        @JvmStatic
        @BeforeClass
        fun registerTinkAead() {
            AeadConfig.register()
        }
    }

    @Test
    fun jsonExport_includesActiveEntitiesAndNonSecretSettings_excludesSoftDeletedAndSeededSecrets() = runBlocking {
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
            // Seed a real Tink AEAD EncryptedApiKeyStore on disk so non-leak assertions are meaningful.
            val keyFile = seedEncryptedApiKeyStore(prefsScope)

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

            val usage1ExpectedTs = clockMs + 1
            val usage1Id = usageRepo.recordUsage(AiSource.CLOUD_BYOK, success = true)
            val usage2ExpectedTs = clockMs + 1
            val usage2Id = usageRepo.recordUsage(AiSource.ON_DEVICE_NANO, success = false)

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
            assertTrue(keyFile.exists() && keyFile.length() > 0L)
            assertFalse(jsonText.contains(SEEDED_SECRET_API_KEY))
            assertFalse(jsonText.contains("AIza"))
            assertFalse(jsonText.contains("kcalio_tink_keyset"))
            assertFalse(jsonText.contains("encrypted_api_key"))
            assertFalse(jsonText.contains("Deleted Donut"))
            assertFalse(jsonText.contains("Deleted Cookie"))

            val decoded = Json.decodeFromString(KcalioJsonExport.serializer(), jsonText)
            assertEquals(2, decoded.formatVersion)
            assertEquals("2026-12-28T10:15:30Z", decoded.exportedAtIso)
            assertEquals(3, decoded.databaseSchemaVersion)
            assertTrue(decoded.settings.barcodeOnlineLookupEnabled)
            assertTrue(decoded.data.barcodeProducts.isEmpty())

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
            assertEquals("GEMINI", decoded.settings.aiProviderPreset)
            assertEquals("GEMINI", decoded.settings.aiProviderProtocol)
            assertEquals("https://generativelanguage.googleapis.com", decoded.settings.aiProviderBaseUrl)
            assertFalse(decoded.settings.aiAllowLocalHttp)
            assertEquals("gemini-custom-test", decoded.settings.selectedModelId)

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

            assertEquals(
                listOf(
                    ExportedAiUsageLog(
                        id = usage1Id,
                        timestampEpochMs = usage1ExpectedTs,
                        engine = AiSource.CLOUD_BYOK.name,
                        success = true,
                    ),
                    ExportedAiUsageLog(
                        id = usage2Id,
                        timestampEpochMs = usage2ExpectedTs,
                        engine = AiSource.ON_DEVICE_NANO.name,
                        success = false,
                    ),
                ),
                decoded.data.aiUsageLogs,
            )
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            catalogDb.close()
            userDb.close()
        }
    }

    @Test
    fun csvExports_assertAllColumnsOrderingRfc4180Escaping_andExcludeSoftDeletedAndSeededSecrets() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsDataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "csv_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(prefsDataStore)

        try {
            seedEncryptedApiKeyStore(prefsScope)

            var clockMs = 1_735_350_000_000L
            val nextClock = { ++clockMs }
            val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = nextClock)
            val weightRepo = RoomWeightRepository(userDb, nowEpochMs = nextClock)

            val activeDate = LocalDate.of(2026, 12, 28)
            diaryRepo.logQuickAdd(
                date = activeDate,
                mealSlot = MealSlot.LUNCH,
                foodName = "Pasta, \"Al Dente\" Phở 🍜",
                kcal = 420.0,
                proteinG = 15.0,
                carbsG = 72.0,
                fatG = 8.0,
                grams = 250.0,
                notes = "Line 1\rLine 2\r\nLine 3\nLine 4, with \"quotes\"",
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

            // Insert weights out of chronological order and soft-delete one to verify ascending order and filtering.
            val w29Ts = clockMs + 1
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 29), 74.8)
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 27), 75.5)
            val w26Ts = clockMs + 1
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 26), 75.9)
            val w28Ts = clockMs + 1
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 28), 75.1)
            weightRepo.softDeleteWeight(LocalDate.of(2026, 12, 27))

            val expectedDiaryRow = userDb.foodLogDao().getAllActiveLogsWithSources().single()

            val exporter = JsonCsvExporter(
                customFoodDao = userDb.customFoodDao(),
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
            )

            // 1. Diary CSV: all 16 columns + exact header + RFC 4180 escaping (\r, \r\n, \n, quotes, commas, Unicode)
            val diaryWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportDiaryCsvToWriter(diaryWriter))
            val diaryCsv = diaryWriter.toString()

            assertTrue(diaryCsv.startsWith(JsonCsvExporter.DIARY_CSV_HEADER.joinToString(",") + "\r\n"))
            assertTrue(diaryCsv.endsWith("\r\n"))
            assertFalse(diaryCsv.contains("Soft Deleted Entry"))
            assertFalse(diaryCsv.contains(SEEDED_SECRET_API_KEY))
            assertFalse(diaryCsv.contains("AIza"))
            assertFalse(diaryCsv.contains("kcalio_tink_keyset"))
            assertFalse(diaryCsv.contains("encrypted_api_key"))
            assertTrue(diaryCsv.contains("\"Pasta, \"\"Al Dente\"\" Phở 🍜\""))
            assertTrue(diaryCsv.contains("\"Line 1\rLine 2\r\nLine 3\nLine 4, with \"\"quotes\"\"\""))

            val parsedDiaryRecords = parseRfc4180Csv(diaryCsv)
            assertEquals(2, parsedDiaryRecords.size)
            assertEquals(16, parsedDiaryRecords[0].size)
            assertEquals(JsonCsvExporter.DIARY_CSV_HEADER, parsedDiaryRecords[0])
            assertEquals(
                listOf(
                    "2026-12-28",
                    "LUNCH",
                    "Pasta, \"Al Dente\" Phở 🍜",
                    "250.0",
                    "420.0",
                    "15.0",
                    "72.0",
                    "8.0",
                    "MANUAL",
                    "",
                    "",
                    "Line 1\rLine 2\r\nLine 3\nLine 4, with \"quotes\"",
                    expectedDiaryRow.createdAt.toString(),
                    expectedDiaryRow.updatedAt.toString(),
                    "1.5",
                    "bowl",
                ),
                parsedDiaryRecords[1],
            )

            // 2. Weight CSV: all 3 columns + ascending multi-row ordering
            val weightWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportWeightCsvToWriter(weightWriter))
            val weightCsv = weightWriter.toString()

            assertTrue(weightCsv.startsWith(JsonCsvExporter.WEIGHT_CSV_HEADER.joinToString(",") + "\r\n"))
            assertTrue(weightCsv.endsWith("\r\n"))
            assertFalse(weightCsv.contains("2026-12-27"))
            assertFalse(weightCsv.contains(SEEDED_SECRET_API_KEY))
            assertFalse(weightCsv.contains("AIza"))
            assertFalse(weightCsv.contains("kcalio_tink_keyset"))
            assertFalse(weightCsv.contains("encrypted_api_key"))

            val parsedWeightRecords = parseRfc4180Csv(weightCsv)
            assertEquals(4, parsedWeightRecords.size)
            assertEquals(listOf("date_iso", "weight_kg", "updated_at"), parsedWeightRecords[0])
            assertEquals(JsonCsvExporter.WEIGHT_CSV_HEADER, parsedWeightRecords[0])
            assertEquals(listOf("2026-12-26", "75.9", w26Ts.toString()), parsedWeightRecords[1])
            assertEquals(listOf("2026-12-28", "75.1", w28Ts.toString()), parsedWeightRecords[2])
            assertEquals(listOf("2026-12-29", "74.8", w29Ts.toString()), parsedWeightRecords[3])
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun emptyDatabaseExports_emitValidEmptyJsonAndHeaderOnlyCsvs() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "empty_prefs.preferences_pb") },
            ),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), ZoneOffset.UTC)

        try {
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

            val jsonOut = ByteArrayOutputStream()
            assertEquals(ExportResult.Success, exporter.exportJsonBackupToStream(jsonOut))
            val decoded = Json.decodeFromString(KcalioJsonExport.serializer(), jsonOut.toString(Charsets.UTF_8.name()))
            assertEquals(3, decoded.databaseSchemaVersion)
            assertTrue(decoded.settings.barcodeOnlineLookupEnabled)
            assertTrue(decoded.data.customFoods.isEmpty())
            assertTrue(decoded.data.catalogFavorites.isEmpty())
            assertTrue(decoded.data.foodLogs.isEmpty())
            assertTrue(decoded.data.dailyGoals.isEmpty())
            assertTrue(decoded.data.weightLogs.isEmpty())
            assertTrue(decoded.data.aiUsageLogs.isEmpty())
            assertTrue(decoded.data.barcodeProducts.isEmpty())

            val diaryWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportDiaryCsvToWriter(diaryWriter))
            assertEquals(
                JsonCsvExporter.DIARY_CSV_HEADER.joinToString(",") + "\r\n",
                diaryWriter.toString(),
            )

            val weightWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportWeightCsvToWriter(weightWriter))
            assertEquals(
                JsonCsvExporter.WEIGHT_CSV_HEADER.joinToString(",") + "\r\n",
                weightWriter.toString(),
            )
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun jsonExport_chunksMoreThan900CustomFoodsWithPortionsWithoutExceedingSqliteBindLimit() = runBlocking {
        val totalFoods = 905
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "chunk_prefs.preferences_pb") },
            ),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-28T06:00:00Z"), ZoneOffset.UTC)

        try {
            val customFoodDao = userDb.customFoodDao()
            userDb.withWriteTransaction {
                val baseTs = 1_735_300_000_000L
                val portions = ArrayList<CustomFoodPortionEntity>(totalFoods)
                for (i in 1..totalFoods) {
                    val foodId = customFoodDao.insert(
                        CustomFoodEntity(
                            name = "Chunk Food $i",
                            brand = "Batch",
                            kcalPer100g = 100.0 + (i % 50),
                            proteinPer100g = 10.0,
                            carbsPer100g = 10.0,
                            fatPer100g = 2.0,
                            isFavorite = false,
                            createdAt = baseTs + i,
                            updatedAt = baseTs + i,
                            deletedAt = null,
                        ),
                    )
                    portions.add(
                        CustomFoodPortionEntity(
                            customFoodId = foodId,
                            unitLabel = "serving",
                            gramsPerUnit = 50.0 + (i % 10),
                            defaultQuantity = 1.0,
                            sortOrder = 0,
                        ),
                    )
                }
                customFoodDao.insertPortions(portions)
            }

            val exporter = JsonCsvExporter(
                customFoodDao = customFoodDao,
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
                clock = fixedClock,
            )

            val output = ByteArrayOutputStream()
            assertEquals(ExportResult.Success, exporter.exportJsonBackupToStream(output))
            val decoded = Json.decodeFromString(KcalioJsonExport.serializer(), output.toString(Charsets.UTF_8.name()))

            assertEquals(totalFoods, decoded.data.customFoods.size)
            assertTrue(decoded.data.customFoods.all { it.portions.size == 1 })
            listOf(1, 900, 901, totalFoods).forEach { index ->
                val food = decoded.data.customFoods[index - 1]
                assertEquals("Chunk Food $index", food.name)
                assertEquals("serving", food.portions.single().unitLabel)
                assertEquals(50.0 + (index % 10), food.portions.single().gramsPerUnit, 1e-6)
            }
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun diaryCsvExport_neutralizesSpreadsheetFormulaPrefixesWithoutCorruptingNumericFields() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "formula_prefs.preferences_pb") },
            ),
        )

        try {
            var clockMs = 1_735_360_000_000L
            val diaryRepo = RoomDiaryRepository(userDb, nowEpochMs = { ++clockMs })
            val weightRepo = RoomWeightRepository(userDb, nowEpochMs = { ++clockMs })
            val formulaPayloads = listOf("=SUM(A1)", "+cmd", "-1+1", "@SUM")
            formulaPayloads.forEach { payload ->
                diaryRepo.logQuickAdd(
                    date = LocalDate.of(2026, 12, 28),
                    mealSlot = MealSlot.SNACKS,
                    foodName = payload,
                    kcal = 100.0,
                    proteinG = 1.0,
                    carbsG = 10.0,
                    fatG = 1.0,
                    grams = 50.0,
                    notes = payload,
                    portionQuantity = 1.5,
                    portionUnit = payload,
                )
            }
            weightRepo.upsertWeight(LocalDate.of(2026, 12, 28), 72.5)

            val exporter = JsonCsvExporter(
                customFoodDao = userDb.customFoodDao(),
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
            )

            val writer = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportDiaryCsvToWriter(writer))
            val parsed = parseRfc4180Csv(writer.toString())
            assertEquals(JsonCsvExporter.DIARY_CSV_HEADER, parsed[0])
            assertEquals(formulaPayloads.size + 1, parsed.size)
            formulaPayloads.forEachIndexed { idx, rawPayload ->
                val row = parsed[idx + 1]
                assertEquals("'$rawPayload", row[2])
                assertEquals("50.0", row[3])
                assertEquals("100.0", row[4])
                assertEquals("1.0", row[5])
                assertEquals("10.0", row[6])
                assertEquals("1.0", row[7])
                assertEquals("'$rawPayload", row[11])
                assertEquals("1.5", row[14])
                assertEquals("'${rawPayload.lowercase()}", row[15])
            }

            val weightWriter = StringWriter()
            assertEquals(ExportResult.Success, exporter.exportWeightCsvToWriter(weightWriter))
            val parsedWeights = parseRfc4180Csv(weightWriter.toString())
            assertEquals(2, parsedWeights.size)
            assertEquals("72.5", parsedWeights[1][1])
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun streamAndWriterExports_returnFailureOnIOException() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "io_err_prefs.preferences_pb") },
            ),
        )

        try {
            val exporter = JsonCsvExporter(
                customFoodDao = userDb.customFoodDao(),
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
            )

            val failingOutputStream = object : OutputStream() {
                override fun write(b: Int) {
                    throw IOException("Disk full")
                }

                override fun write(b: ByteArray, off: Int, len: Int) {
                    throw IOException("Disk full")
                }
            }
            val jsonFailure = exporter.exportJsonBackupToStream(failingOutputStream)
            assertTrue("Expected Failure, got $jsonFailure", jsonFailure is ExportResult.Failure)
            jsonFailure as ExportResult.Failure
            assertTrue(jsonFailure.message.contains("Disk full"))
            assertTrue(jsonFailure.cause is IOException)

            val failingDiaryWriter = object : Writer() {
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    throw IOException("Diary write error")
                }

                override fun flush() = Unit
                override fun close() = Unit
            }
            val diaryFailure = exporter.exportDiaryCsvToWriter(failingDiaryWriter)
            assertTrue("Expected Failure, got $diaryFailure", diaryFailure is ExportResult.Failure)
            diaryFailure as ExportResult.Failure
            assertTrue(diaryFailure.message.contains("Diary write error"))
            assertTrue(diaryFailure.cause is IOException)

            val failingWeightWriter = object : Writer() {
                override fun write(cbuf: CharArray, off: Int, len: Int) {
                    throw IOException("Weight write error")
                }

                override fun flush() = Unit
                override fun close() = Unit
            }
            val weightFailure = exporter.exportWeightCsvToWriter(failingWeightWriter)
            assertTrue("Expected Failure, got $weightFailure", weightFailure is ExportResult.Failure)
            weightFailure as ExportResult.Failure
            assertTrue(weightFailure.message.contains("Weight write error"))
            assertTrue(weightFailure.cause is IOException)
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun jsonExport_exportsMultiProviderNonSecretMetadata_andExcludesAllProviderSecretsAndTinkKeysets() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "multiprovider_export_prefs.preferences_pb") },
            ),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), ZoneOffset.UTC)

        try {
            val aead: Aead = KeysetHandle
                .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
            val keyFile = File(tempFolder.newFolder(), EncryptedApiKeyStore.ENCRYPTED_API_KEY_FILE_NAME)
            val apiKeyStore = EncryptedApiKeyStore.createForAead(keyFile, aead, prefsScope)
            val providerSecrets = mapOf(
                AiProviderPreset.GEMINI to "AIzaSecretGeminiExportKey111",
                AiProviderPreset.OPENAI to "sk-openai-ExportSecretKey222",
                AiProviderPreset.ANTHROPIC to "sk-ant-ExportSecretKey333",
                AiProviderPreset.OPENROUTER to "sk-or-ExportSecretKey444",
                AiProviderPreset.GROQ to "gsk_ExportSecretKey555",
                AiProviderPreset.CUSTOM to "custom-bearer-SecretKey666",
            )
            providerSecrets.forEach { (preset, key) -> apiKeyStore.saveApiKey(preset, key) }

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

            // 1. OLLAMA_LOCAL with LAN URL and allowLocalHttp = true
            prefsStore.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            prefsStore.setProviderBaseUrl("http://192.168.1.50:11434/v1/")
            prefsStore.selectModel("llama3.2-vision:11b")

            val ollamaOut = ByteArrayOutputStream()
            assertEquals(ExportResult.Success, exporter.exportJsonBackupToStream(ollamaOut))
            val ollamaJson = ollamaOut.toString(Charsets.UTF_8.name())
            for (secret in providerSecrets.values) {
                assertFalse("Provider key leaked in export JSON", ollamaJson.contains(secret))
            }
            assertFalse(ollamaJson.contains("kcalio_tink_keyset"))
            assertFalse(ollamaJson.contains("encrypted_api_key"))
            assertFalse(ollamaJson.contains("keysByProvider"))

            val ollamaDecoded = Json.decodeFromString(KcalioJsonExport.serializer(), ollamaJson)
            assertEquals("OLLAMA_LOCAL", ollamaDecoded.settings.aiProviderPreset)
            assertEquals("OPENAI_COMPATIBLE", ollamaDecoded.settings.aiProviderProtocol)
            assertEquals("http://192.168.1.50:11434/v1", ollamaDecoded.settings.aiProviderBaseUrl)
            assertTrue(ollamaDecoded.settings.aiAllowLocalHttp)
            assertEquals("llama3.2-vision:11b", ollamaDecoded.settings.selectedModelId)

            // 2. CUSTOM with ANTHROPIC protocol and custom model ID
            prefsStore.selectProviderPreset(AiProviderPreset.CUSTOM)
            prefsStore.updateEndpointConfig(
                baseUrl = "https://claude-proxy.example.com/",
                allowLocalHttp = false,
                protocol = AiProviderProtocol.ANTHROPIC,
            )
            prefsStore.setCustomModel("org/claude-sonnet-4-5:prod")

            val customOut = ByteArrayOutputStream()
            assertEquals(ExportResult.Success, exporter.exportJsonBackupToStream(customOut))
            val customJson = customOut.toString(Charsets.UTF_8.name())
            for (secret in providerSecrets.values) {
                assertFalse("Provider key leaked in custom export JSON", customJson.contains(secret))
            }
            val customDecoded = Json.decodeFromString(KcalioJsonExport.serializer(), customJson)
            assertEquals("CUSTOM", customDecoded.settings.aiProviderPreset)
            assertEquals("ANTHROPIC", customDecoded.settings.aiProviderProtocol)
            assertEquals("https://claude-proxy.example.com", customDecoded.settings.aiProviderBaseUrl)
            assertFalse(customDecoded.settings.aiAllowLocalHttp)
            assertEquals("org/claude-sonnet-4-5:prod", customDecoded.settings.selectedModelId)
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun jsonExport_exportsBarcodeOnlineLookupPreferenceAndCachedBarcodeProductsWithPortionsAndLinks() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "barcode_export_prefs.preferences_pb") },
            ),
        )
        val fixedClock = Clock.fixed(Instant.parse("2026-12-31T08:00:00Z"), ZoneOffset.UTC)

        try {
            prefsStore.setBarcodeOnlineLookupEnabled(false)

            var clockMs = 1_735_600_000_000L
            val barcodeRepo = RoomBarcodeRepository(userDb, nowEpochMs = { ++clockMs })

            val linkedCustomFoodId = barcodeRepo.saveAsCustomFoodAndLink(
                BarcodeProduct(
                    barcode = "4006381333931",
                    name = "Hazelnut Spread",
                    brand = "Ferrero",
                    kcalPer100g = 539.0,
                    proteinPer100g = 6.3,
                    carbsPer100g = 57.5,
                    fatPer100g = 30.9,
                    portions = listOf(
                        FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                    cachedAt = 1_735_599_000_000L,
                    lastScannedAt = 1_735_599_500_000L,
                ),
            )
            barcodeRepo.cacheProduct(
                BarcodeProduct(
                    barcode = "012345678905",
                    name = "Oat Milk",
                    brand = "Oatly",
                    kcalPer100g = 45.0,
                    proteinPer100g = 1.0,
                    carbsPer100g = 6.5,
                    fatPer100g = 1.5,
                    portions = listOf(
                        FoodPortion(unitLabel = "cup", gramsPerUnit = 240.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                    source = BarcodeProductSource.LABEL_OCR,
                    cachedAt = 1_735_599_100_000L,
                    lastScannedAt = 1_735_599_600_000L,
                ),
            )

            val exporter = JsonCsvExporter(
                customFoodDao = userDb.customFoodDao(),
                catalogFavoriteDao = userDb.catalogFavoriteDao(),
                foodLogDao = userDb.foodLogDao(),
                goalDao = userDb.goalDao(),
                weightDao = userDb.weightDao(),
                aiUsageLogDao = userDb.aiUsageLogDao(),
                userPreferencesStore = prefsStore,
                clock = fixedClock,
                barcodeProductDao = userDb.barcodeProductDao(),
            )

            val output = ByteArrayOutputStream()
            assertEquals(ExportResult.Success, exporter.exportJsonBackupToStream(output))
            val decoded = Json.decodeFromString(KcalioJsonExport.serializer(), output.toString(Charsets.UTF_8.name()))

            assertEquals(3, decoded.databaseSchemaVersion)
            assertFalse(decoded.settings.barcodeOnlineLookupEnabled)
            assertEquals(2, decoded.data.barcodeProducts.size)

            // Exported ordered by barcode ASC
            val unlinked = decoded.data.barcodeProducts[0]
            assertEquals("012345678905", unlinked.barcode)
            assertEquals("Oat Milk", unlinked.name)
            assertEquals("Oatly", unlinked.brand)
            assertEquals(45.0, unlinked.kcalPer100g, 1e-6)
            assertEquals(1.0, unlinked.proteinPer100g, 1e-6)
            assertEquals(6.5, unlinked.carbsPer100g, 1e-6)
            assertEquals(1.5, unlinked.fatPer100g, 1e-6)
            assertEquals("LABEL_OCR", unlinked.source)
            assertNull(unlinked.linkedCustomFoodId)
            assertEquals(1_735_599_100_000L, unlinked.cachedAt)
            assertEquals(1_735_599_600_000L, unlinked.lastScannedAt)
            assertEquals(
                listOf(ExportedFoodPortion(unitLabel = "cup", gramsPerUnit = 240.0, defaultQuantity = 1.0, sortOrder = 0)),
                unlinked.portions,
            )

            val linked = decoded.data.barcodeProducts[1]
            assertEquals("4006381333931", linked.barcode)
            assertEquals("Hazelnut Spread", linked.name)
            assertEquals("OPEN_FOOD_FACTS", linked.source)
            assertEquals(linkedCustomFoodId, linked.linkedCustomFoodId)
            assertEquals(1_735_599_000_000L, linked.cachedAt)
            assertEquals(1_735_599_500_000L, linked.lastScannedAt)
            assertEquals(
                listOf(ExportedFoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0)),
                linked.portions,
            )
        } finally {
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    private suspend fun seedEncryptedApiKeyStore(scope: CoroutineScope): File {
        val aead: Aead = KeysetHandle
            .generateNew(KeyTemplates.get("AES256_GCM").toParameters())
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        val keyFile = File(tempFolder.newFolder(), EncryptedApiKeyStore.ENCRYPTED_API_KEY_FILE_NAME)
        val apiKeyStore = EncryptedApiKeyStore.createForAead(keyFile, aead, scope)
        apiKeyStore.saveApiKey(SEEDED_SECRET_API_KEY)
        assertEquals(SEEDED_SECRET_API_KEY, apiKeyStore.getApiKey())
        assertFalse(keyFile.readBytes().decodeToString().contains(SEEDED_SECRET_API_KEY))
        return keyFile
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
        assertFalse("Unclosed CSV quote", inQuotes)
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
