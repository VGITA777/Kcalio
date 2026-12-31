package com.kcalio.app.data.local.backup

import android.content.ContentResolver
import android.net.Uri
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.local.user.dao.AiUsageLogDao
import com.kcalio.app.data.local.user.dao.BarcodeProductDao
import com.kcalio.app.data.local.user.dao.CatalogFavoriteDao
import com.kcalio.app.data.local.user.dao.CustomFoodDao
import com.kcalio.app.data.local.user.dao.FoodLogDao
import com.kcalio.app.data.local.user.dao.GoalDao
import com.kcalio.app.data.local.user.dao.WeightDao
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class JsonCsvExporter(
    private val customFoodDao: CustomFoodDao,
    private val catalogFavoriteDao: CatalogFavoriteDao,
    private val foodLogDao: FoodLogDao,
    private val goalDao: GoalDao,
    private val weightDao: WeightDao,
    private val aiUsageLogDao: AiUsageLogDao,
    private val userPreferencesStore: UserPreferencesStore,
    private val clock: Clock = Clock.systemUTC(),
    private val contentResolver: ContentResolver? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val barcodeProductDao: BarcodeProductDao? = null,
) {
    private val exportJson = Json {
        encodeDefaults = true
        prettyPrint = true
    }

    suspend fun exportJsonBackup(destinationUri: Uri): ExportResult {
        val resolver = contentResolver
            ?: return ExportResult.Failure("ContentResolver is unavailable.")
        return withContext(ioDispatcher) {
            try {
                val payloadJson = buildJsonExportString()
                val stream = resolver.openOutputStream(destinationUri, "wt")
                    ?: return@withContext ExportResult.Failure(
                        "Could not open JSON export destination for writing.",
                    )
                stream.use { output ->
                    output.write(payloadJson.toByteArray(Charsets.UTF_8))
                    output.flush()
                }
                ExportResult.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ExportResult.Failure(
                    "JSON export failed: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
    }

    suspend fun exportJsonBackupToStream(output: OutputStream): ExportResult {
        return withContext(ioDispatcher) {
            try {
                val payloadJson = buildJsonExportString()
                output.write(payloadJson.toByteArray(Charsets.UTF_8))
                output.flush()
                ExportResult.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ExportResult.Failure(
                    "JSON export failed: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
    }

    suspend fun exportDiaryCsv(destinationUri: Uri): ExportResult {
        val resolver = contentResolver
            ?: return ExportResult.Failure("ContentResolver is unavailable.")
        return withContext(ioDispatcher) {
            try {
                val rows = foodLogDao.getAllActiveLogsWithSources()
                val stream = resolver.openOutputStream(destinationUri, "wt")
                    ?: return@withContext ExportResult.Failure(
                        "Could not open diary CSV destination for writing.",
                    )
                stream.use { out ->
                    BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8)).use { writer ->
                        writeDiaryCsvRows(writer, rows)
                        writer.flush()
                    }
                }
                ExportResult.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ExportResult.Failure(
                    "Diary CSV export failed: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
    }

    suspend fun exportDiaryCsvToWriter(writer: Writer): ExportResult {
        return withContext(ioDispatcher) {
            try {
                val rows = foodLogDao.getAllActiveLogsWithSources()
                writeDiaryCsvRows(writer, rows)
                writer.flush()
                ExportResult.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ExportResult.Failure(
                    "Diary CSV export failed: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
    }

    suspend fun exportWeightCsv(destinationUri: Uri): ExportResult {
        val resolver = contentResolver
            ?: return ExportResult.Failure("ContentResolver is unavailable.")
        return withContext(ioDispatcher) {
            try {
                val rows = weightDao.getAllActiveWeights()
                val stream = resolver.openOutputStream(destinationUri, "wt")
                    ?: return@withContext ExportResult.Failure(
                        "Could not open weight CSV destination for writing.",
                    )
                stream.use { out ->
                    BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8)).use { writer ->
                        writeWeightCsvRows(writer, rows)
                        writer.flush()
                    }
                }
                ExportResult.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ExportResult.Failure(
                    "Weight CSV export failed: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
    }

    suspend fun exportWeightCsvToWriter(writer: Writer): ExportResult {
        return withContext(ioDispatcher) {
            try {
                val rows = weightDao.getAllActiveWeights()
                writeWeightCsvRows(writer, rows)
                writer.flush()
                ExportResult.Success
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ExportResult.Failure(
                    "Weight CSV export failed: ${t.message ?: t::class.simpleName}",
                    t,
                )
            }
        }
    }

    private suspend fun buildJsonExportString(): String {
        val profile = userPreferencesStore.getProfilePreferences()
        val aiPrefs = userPreferencesStore.getAiPreferences()
        val themePrefs = userPreferencesStore.getThemePreferences()
        val barcodeOnlineLookupEnabled = userPreferencesStore.getBarcodeOnlineLookupEnabled()
        val customFoods = customFoodDao.getAllActiveOrderedById()
        val portionsByFoodId = if (customFoods.isEmpty()) {
            emptyMap()
        } else {
            customFoods
                .map { it.id }
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> customFoodDao.getPortionsForFoods(chunk) }
                .groupBy { it.customFoodId }
        }
        val favorites = catalogFavoriteDao.getAllFavorites()
        val foodLogs = foodLogDao.getAllActiveLogsWithSources()
        val goals = goalDao.getAllGoalsWithTimeframePlans()
        val weights = weightDao.getAllActiveWeights()
        val usageLogs = aiUsageLogDao.getAllUsageLogs()
        val barcodeProducts = barcodeProductDao?.getAllOrderedByBarcode().orEmpty()
        val portionsByBarcode = if (barcodeProducts.isEmpty() || barcodeProductDao == null) {
            emptyMap()
        } else {
            barcodeProducts
                .map { it.barcode }
                .chunked(SQLITE_BIND_CHUNK_SIZE)
                .flatMap { chunk -> barcodeProductDao.getPortionsForBarcodes(chunk) }
                .groupBy { it.barcode }
        }

        val exportPayload = KcalioJsonExport(
            formatVersion = JSON_FORMAT_VERSION,
            exportedAtIso = clock.instant().toString(),
            databaseSchemaVersion = UserDatabaseHolder.USER_DB_SCHEMA_VERSION,
            settings = ExportedNonSecretSettings(
                sex = profile.sex?.name,
                ageYears = profile.ageYears,
                heightCm = profile.heightCm,
                activityLevel = profile.activityLevel?.name,
                aiRoutingMode = aiPrefs.routingMode.name,
                selectedModelPreset = aiPrefs.selectedPreset.name,
                useCustomModel = aiPrefs.useCustomModel,
                customModelId = aiPrefs.customModelId,
                googleSearchGroundingEnabled = aiPrefs.googleSearchGroundingEnabled,
                themeMode = themePrefs.mode.name,
                colorPalette = themePrefs.palette.name,
                aiProviderPreset = aiPrefs.providerPreset.name,
                aiProviderProtocol = aiPrefs.effectiveProtocol.name,
                aiProviderBaseUrl = aiPrefs.effectiveBaseUrl,
                aiAllowLocalHttp = aiPrefs.effectiveAllowLocalHttp,
                selectedModelId = aiPrefs.activeModelId,
                barcodeOnlineLookupEnabled = barcodeOnlineLookupEnabled,
            ),
            data = ExportedUserData(
                customFoods = customFoods.map { row ->
                    ExportedCustomFood(
                        id = row.id,
                        name = row.name,
                        brand = row.brand,
                        kcalPer100g = row.kcalPer100g,
                        proteinPer100g = row.proteinPer100g,
                        carbsPer100g = row.carbsPer100g,
                        fatPer100g = row.fatPer100g,
                        portions = portionsByFoodId[row.id].orEmpty().map { portion ->
                            ExportedFoodPortion(
                                unitLabel = portion.unitLabel,
                                gramsPerUnit = portion.gramsPerUnit,
                                defaultQuantity = portion.defaultQuantity,
                                sortOrder = portion.sortOrder,
                            )
                        },
                        isFavorite = row.isFavorite,
                        createdAt = row.createdAt,
                        updatedAt = row.updatedAt,
                    )
                },
                catalogFavorites = favorites.map { row ->
                    ExportedCatalogFavorite(
                        catalogFoodId = row.catalogFoodId,
                        createdAt = row.createdAt,
                    )
                },
                foodLogs = foodLogs.map { row ->
                    ExportedFoodLog(
                        id = row.id,
                        dateIso = row.dateIso,
                        mealSlot = row.mealSlot,
                        foodName = row.foodName,
                        grams = row.grams,
                        kcal = row.kcal,
                        proteinG = row.proteinG,
                        carbsG = row.carbsG,
                        fatG = row.fatG,
                        aiSource = row.aiSource,
                        notes = row.notes,
                        catalogFoodId = row.catalogFoodId,
                        customFoodId = row.customFoodId,
                        portionQuantity = row.portionQuantity,
                        portionUnit = row.portionUnit,
                        createdAt = row.createdAt,
                        updatedAt = row.updatedAt,
                    )
                },
                dailyGoals = goals.map { row ->
                    ExportedDailyGoal(
                        effectiveDateIso = row.effectiveDateIso,
                        goalMode = row.goalMode,
                        goalDirection = row.goalDirection,
                        kcalTarget = row.kcalTarget,
                        proteinTargetG = row.proteinTargetG,
                        carbsTargetG = row.carbsTargetG,
                        fatTargetG = row.fatTargetG,
                        targetWeightChangeKg = row.targetWeightChangeKg,
                        timeframeWeeks = row.timeframeWeeks,
                        updatedAt = row.updatedAt,
                    )
                },
                weightLogs = weights.map { row ->
                    ExportedWeightLog(
                        dateIso = row.dateIso,
                        weightKg = row.weightKg,
                        updatedAt = row.updatedAt,
                    )
                },
                aiUsageLogs = usageLogs.map { row ->
                    ExportedAiUsageLog(
                        id = row.id,
                        timestampEpochMs = row.timestampEpochMs,
                        engine = row.engine,
                        success = row.success,
                    )
                },
                barcodeProducts = barcodeProducts.map { row ->
                    ExportedBarcodeProduct(
                        barcode = row.barcode,
                        name = row.name,
                        brand = row.brand,
                        kcalPer100g = row.kcalPer100g,
                        proteinPer100g = row.proteinPer100g,
                        carbsPer100g = row.carbsPer100g,
                        fatPer100g = row.fatPer100g,
                        portions = portionsByBarcode[row.barcode].orEmpty().map { portion ->
                            ExportedFoodPortion(
                                unitLabel = portion.unitLabel,
                                gramsPerUnit = portion.gramsPerUnit,
                                defaultQuantity = portion.defaultQuantity,
                                sortOrder = portion.sortOrder,
                            )
                        },
                        source = row.source,
                        linkedCustomFoodId = row.customFoodId,
                        cachedAt = row.cachedAt,
                        lastScannedAt = row.lastScannedAt,
                    )
                },
            ),
        )
        return exportJson.encodeToString(exportPayload)
    }

    private fun writeDiaryCsvRows(
        writer: Writer,
        rows: List<com.kcalio.app.data.local.user.dao.FoodLogWithSourceRow>,
    ) {
        writeRfc4180Record(writer, DIARY_CSV_HEADER)
        for (row in rows) {
            writeRfc4180Record(
                writer = writer,
                fields = listOf(
                    row.dateIso,
                    row.mealSlot,
                    row.foodName,
                    row.grams.toString(),
                    row.kcal.toString(),
                    row.proteinG.toString(),
                    row.carbsG.toString(),
                    row.fatG.toString(),
                    row.aiSource,
                    row.catalogFoodId?.toString().orEmpty(),
                    row.customFoodId?.toString().orEmpty(),
                    row.notes,
                    row.createdAt.toString(),
                    row.updatedAt.toString(),
                    row.portionQuantity?.toString().orEmpty(),
                    row.portionUnit.orEmpty(),
                ),
                textFieldIndices = DIARY_TEXT_FIELD_INDICES,
            )
        }
    }

    private fun writeWeightCsvRows(
        writer: Writer,
        rows: List<com.kcalio.app.data.local.user.entity.WeightLogEntity>,
    ) {
        writeRfc4180Record(writer, WEIGHT_CSV_HEADER)
        for (row in rows) {
            writeRfc4180Record(
                writer,
                listOf(
                    row.dateIso,
                    row.weightKg.toString(),
                    row.updatedAt.toString(),
                ),
            )
        }
    }

    private fun writeRfc4180Record(
        writer: Writer,
        fields: List<String>,
        textFieldIndices: Set<Int> = emptySet(),
    ) {
        for (index in fields.indices) {
            if (index > 0) {
                writer.write(",")
            }
            writer.write(
                escapeRfc4180Field(
                    value = fields[index],
                    neutralizeFormulas = index in textFieldIndices,
                ),
            )
        }
        writer.write(CRLF)
    }

    private fun escapeRfc4180Field(
        value: String,
        neutralizeFormulas: Boolean = false,
    ): String {
        val safeValue = if (neutralizeFormulas) {
            neutralizeSpreadsheetFormula(value)
        } else {
            value
        }
        val requiresQuoting = safeValue.any { ch ->
            ch == ',' || ch == '"' || ch == '\r' || ch == '\n'
        }
        if (!requiresQuoting) return safeValue
        val sb = StringBuilder(safeValue.length + 4)
        sb.append('"')
        for (ch in safeValue) {
            if (ch == '"') {
                sb.append("\"\"")
            } else {
                sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun neutralizeSpreadsheetFormula(value: String): String {
        if (value.isEmpty()) return value
        val first = value[0]
        val firstNonWhitespace = value.firstOrNull { !it.isWhitespace() }
        val triggersFormula = first in FORMULA_TRIGGER_LEADING_CHARS ||
            (firstNonWhitespace != null && firstNonWhitespace in FORMULA_PREFIX_CHARS)
        return if (triggersFormula) "'$value" else value
    }

    companion object {
        const val JSON_FORMAT_VERSION = 2
        private const val SQLITE_BIND_CHUNK_SIZE = 900
        private const val CRLF = "\r\n"
        private val FORMULA_PREFIX_CHARS = charArrayOf('=', '+', '-', '@')
        private val FORMULA_TRIGGER_LEADING_CHARS = charArrayOf('=', '+', '-', '@', '\t', '\r')
        private val DIARY_TEXT_FIELD_INDICES = setOf(2, 11, 15)

        val DIARY_CSV_HEADER = listOf(
            "date_iso",
            "meal_slot",
            "food_name",
            "grams",
            "kcal",
            "protein_g",
            "carbs_g",
            "fat_g",
            "ai_source",
            "catalog_food_id",
            "custom_food_id",
            "notes",
            "created_at",
            "updated_at",
            "portion_quantity",
            "portion_unit",
        )

        val WEIGHT_CSV_HEADER = listOf(
            "date_iso",
            "weight_kg",
            "updated_at",
        )
    }
}
