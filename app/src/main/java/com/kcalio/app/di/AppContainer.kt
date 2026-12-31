package com.kcalio.app.di

import android.content.Context
import com.kcalio.app.BuildConfig
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.AndroidImagePreprocessor
import com.kcalio.app.data.ai.AndroidNanoImagePreprocessor
import com.kcalio.app.data.ai.AndroidNetworkMonitor
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.MultiProviderByokClient
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.barcode.OpenFoodFactsClient
import com.kcalio.app.data.barcode.OpenFoodFactsParser
import com.kcalio.app.data.local.backup.JsonCsvExporter
import com.kcalio.app.data.local.backup.WalSafeSqliteBackupManager
import com.kcalio.app.data.local.catalog.CatalogDatabase
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.security.EncryptedApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.ocr.AndroidOcrModelManager
import com.kcalio.app.data.ocr.NutritionLabelOcrEngine
import com.kcalio.app.data.ocr.OcrModelManager
import com.kcalio.app.data.ocr.OnnxNutritionLabelOcrEngine
import com.kcalio.app.data.repository.AiUsageRepository
import com.kcalio.app.data.repository.BarcodeRepository
import com.kcalio.app.data.repository.CustomFoodRepository
import com.kcalio.app.data.repository.DiaryRepository
import com.kcalio.app.data.repository.FoodCatalogRepository
import com.kcalio.app.data.repository.GoalRepository
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.data.repository.RoomFoodCatalogRepository
import com.kcalio.app.data.repository.RoomGoalRepository
import com.kcalio.app.data.repository.RoomWeightRepository
import com.kcalio.app.data.repository.WeightRepository
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.ThemePreferences
import com.kcalio.app.domain.usecase.CalculateGoalPlanUseCase
import com.kcalio.app.domain.usecase.CalculateStatisticsSnapshotUseCase
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EnhanceNutritionLabelWithAiUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithRoutingUseCase
import com.kcalio.app.domain.usecase.LookupBarcodeUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.domain.usecase.SaveAndLogBarcodeFoodUseCase
import com.kcalio.app.domain.usecase.SaveGoalPlanUseCase
import com.kcalio.app.ui.catalog.CatalogViewModel
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppDependencies(
    val userDatabase: UserDatabase,
    val catalogDatabase: CatalogDatabase,
    val userPreferencesStore: UserPreferencesStore,
    val diaryRepository: DiaryRepository,
    val customFoodRepository: CustomFoodRepository,
    val foodCatalogRepository: FoodCatalogRepository,
    val goalRepository: GoalRepository,
    val weightRepository: WeightRepository,
    val calculateGoalPlanUseCase: CalculateGoalPlanUseCase,
    val calculateStatisticsSnapshotUseCase: CalculateStatisticsSnapshotUseCase,
    val saveGoalPlanUseCase: SaveGoalPlanUseCase,
    val apiKeyStore: ApiKeyStore,
    val aiUsageRepository: AiUsageRepository,
    val imagePreprocessor: ImagePreprocessor,
    val nanoImagePreprocessor: NanoImagePreprocessor,
    val byokAiClient: ByokAiClient,
    val geminiNanoClient: GeminiNanoClient,
    val networkMonitor: NetworkMonitor,
    val aiRoutingEngine: AiRoutingEngine,
    val estimateMealWithByokUseCase: EstimateMealWithByokUseCase,
    val estimateMealWithRoutingUseCase: EstimateMealWithRoutingUseCase,
    val reconcileAiItemsWithCatalogUseCase: ReconcileAiItemsWithCatalogUseCase,
    val confirmAiMealLogUseCase: ConfirmAiMealLogUseCase,
    val barcodeRepository: BarcodeRepository,
    val openFoodFactsClient: OpenFoodFactsClient,
    val ocrModelManager: OcrModelManager,
    val nutritionLabelOcrEngine: NutritionLabelOcrEngine,
    val lookupBarcodeUseCase: LookupBarcodeUseCase,
    val saveAndLogBarcodeFoodUseCase: SaveAndLogBarcodeFoodUseCase,
    val enhanceNutritionLabelWithAiUseCase: EnhanceNutritionLabelWithAiUseCase,
    val walSafeSqliteBackupManager: WalSafeSqliteBackupManager,
    val jsonCsvExporter: JsonCsvExporter,
)

sealed interface AppContainerState {
    data object Loading : AppContainerState
    data class Ready(
        val dependencies: AppDependencies,
        val databaseGeneration: Long = 0L,
    ) : AppContainerState

    data class Failed(val error: Throwable) : AppContainerState
}

class AppContainer(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val dependenciesDeferred = CompletableDeferred<AppDependencies>()
    private val rebuildLock = Any()

    private val isAppInForeground = AtomicBoolean(false)
    private val pendingRestoreMessage = AtomicReference<String?>(null)

    private val _databaseGeneration = MutableStateFlow(0L)
    val databaseGeneration: StateFlow<Long> = _databaseGeneration.asStateFlow()

    private val _state = MutableStateFlow<AppContainerState>(AppContainerState.Loading)
    val state: StateFlow<AppContainerState> = _state.asStateFlow()

    val userPreferencesStore: UserPreferencesStore by lazy {
        UserPreferencesStore.create(appContext)
    }

    val themePreferences: StateFlow<ThemePreferences> by lazy {
        userPreferencesStore.themePreferences.stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = ThemePreferences(),
        )
    }

    val calculateGoalPlanUseCase: CalculateGoalPlanUseCase by lazy {
        CalculateGoalPlanUseCase()
    }

    val calculateStatisticsSnapshotUseCase: CalculateStatisticsSnapshotUseCase by lazy {
        CalculateStatisticsSnapshotUseCase()
    }

    val imagePreprocessor: ImagePreprocessor by lazy {
        AndroidImagePreprocessor(appContext)
    }

    val nanoImagePreprocessor: NanoImagePreprocessor by lazy {
        AndroidNanoImagePreprocessor(appContext)
    }

    @Volatile
    private var networkMonitorCloseable: AutoCloseable? = null

    val networkMonitor: NetworkMonitor by lazy {
        AndroidNetworkMonitor(appContext).also { monitor ->
            networkMonitorCloseable = monitor
        }
    }

    @Volatile
    private var geminiNanoCloseable: AutoCloseable? = null

    val geminiNanoClient: GeminiNanoClient by lazy {
        GeminiNanoClient(
            isAppInForeground = { isAppInForeground.get() },
            ioDispatcher = ioDispatcher,
        ).also { client ->
            geminiNanoCloseable = client
        }
    }

    @Volatile
    private var openFoodFactsClientCloseable: AutoCloseable? = null

    val openFoodFactsClient: OpenFoodFactsClient by lazy {
        OpenFoodFactsClient().also { client ->
            openFoodFactsClientCloseable = client
        }
    }

    @Volatile
    private var ocrModelManagerCloseable: AutoCloseable? = null

    @Volatile
    private var ocrEngineCloseable: AutoCloseable? = null

    @Volatile
    private var ocrEngineInstance: OnnxNutritionLabelOcrEngine? = null

    val ocrModelManager: OcrModelManager by lazy {
        AndroidOcrModelManager(
            filesDir = appContext.filesDir,
            ioDispatcher = ioDispatcher,
            onModelsChanged = { ocrEngineInstance?.invalidateSessions() },
        ).also { manager ->
            ocrModelManagerCloseable = manager
        }
    }

    val nutritionLabelOcrEngine: NutritionLabelOcrEngine by lazy {
        OnnxNutritionLabelOcrEngine(
            modelManager = ocrModelManager,
        ).also { engine ->
            ocrEngineInstance = engine
            ocrEngineCloseable = engine
        }
    }

    @Volatile
    private var initializationStarted = false

    @Volatile
    private var byokClientCloseable: AutoCloseable? = null

    @Volatile
    private var catalogDatabaseSingleton: CatalogDatabase? = null

    @Volatile
    private var apiKeyStoreSingleton: ApiKeyStore? = null

    @Volatile
    private var byokAiClientSingleton: ByokAiClient? = null

    @Volatile
    private var reconcileUseCaseSingleton: ReconcileAiItemsWithCatalogUseCase? = null

    fun setAppInForeground(inForeground: Boolean) {
        isAppInForeground.set(inForeground)
    }

    fun consumePendingRestoreMessage(): String? = pendingRestoreMessage.getAndSet(null)

    fun initializeAsync() {
        if (initializationStarted) return
        synchronized(this) {
            if (initializationStarted) return
            initializationStarted = true
        }
        scope.launch {
            try {
                // Parallelize independent cold-start IO initializers so Diary renders sooner.
                val (database, catalogDb, apiKeyStore) = coroutineScope {
                    val userDbDeferred = async { UserDatabaseHolder.getDatabase(appContext) }
                    val catalogDbDeferred = async { CatalogDatabaseHolder.getDatabase(appContext) }
                    val apiKeyStoreDeferred = async<ApiKeyStore> { EncryptedApiKeyStore.create(appContext) }
                    val themeWarmupDeferred = async {
                        userPreferencesStore
                        themePreferences
                        userPreferencesStore.getThemePreferences()
                    }
                    calculateGoalPlanUseCase
                    calculateStatisticsSnapshotUseCase
                    imagePreprocessor
                    nanoImagePreprocessor
                    networkMonitor
                    geminiNanoClient
                    openFoodFactsClient
                    ocrModelManager
                    nutritionLabelOcrEngine

                    themeWarmupDeferred.await()
                    Triple(
                        userDbDeferred.await(),
                        catalogDbDeferred.await(),
                        apiKeyStoreDeferred.await(),
                    )
                }
                catalogDatabaseSingleton = catalogDb
                apiKeyStoreSingleton = apiKeyStore

                val byokClient = MultiProviderByokClient()
                byokClientCloseable = byokClient
                byokAiClientSingleton = byokClient

                val reconcileUseCase = ReconcileAiItemsWithCatalogUseCase(
                    catalogDao = catalogDb.catalogDao(),
                )
                reconcileUseCaseSingleton = reconcileUseCase

                val deps = buildUserDbBoundDependencies(
                    userDatabase = database,
                    catalogDatabase = catalogDb,
                    apiKeyStore = apiKeyStore,
                    byokAiClient = byokClient,
                    reconcileAiItemsWithCatalogUseCase = reconcileUseCase,
                )

                dependenciesDeferred.complete(deps)
                _state.value = AppContainerState.Ready(
                    dependencies = deps,
                    databaseGeneration = _databaseGeneration.value,
                )

                // Pre-warm Tink AEAD DataStore and on-device Nano status off the UI thread
                // so opening Settings renders with settled state and zero layout shift.
                scope.launch {
                    try {
                        val preset = userPreferencesStore.getAiPreferences().providerPreset
                        apiKeyStore.hasApiKey(preset)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Best-effort cache warm-up.
                    }
                }
                if (BuildConfig.ENABLE_ON_DEVICE_NANO) {
                    scope.launch {
                        try {
                            val routingMode = userPreferencesStore.getAiPreferences()
                                .effectiveRoutingMode(onDeviceNanoSupported = true)
                            if (routingMode == AiRoutingMode.AUTO || routingMode == AiRoutingMode.NANO_ONLY) {
                                geminiNanoClient.refreshStatus()
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Best-effort Nano status warm-up.
                        }
                    }
                }
                scope.launch {
                    try {
                        deps.foodCatalogRepository.warmUpDefaultBrowse()
                        CatalogViewModel.prewarmDefaultBrowsePayload(
                            deps.foodCatalogRepository.getCachedDefaultBrowse(),
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // Best-effort catalog warm-up so opening Food Catalog renders immediately.
                    }
                }
            } catch (t: Throwable) {
                dependenciesDeferred.completeExceptionally(t)
                _state.value = AppContainerState.Failed(t)
            }
        }
    }

    private fun buildUserDbBoundDependencies(
        userDatabase: UserDatabase,
        catalogDatabase: CatalogDatabase,
        apiKeyStore: ApiKeyStore,
        byokAiClient: ByokAiClient,
        reconcileAiItemsWithCatalogUseCase: ReconcileAiItemsWithCatalogUseCase,
    ): AppDependencies {
        val prefsStore = userPreferencesStore
        val diaryRepo: DiaryRepository = RoomDiaryRepository(
            database = userDatabase,
            catalogDatabase = catalogDatabase,
        )
        val customFoodRepo: CustomFoodRepository = RoomCustomFoodRepository(userDatabase)
        val foodCatalogRepo: FoodCatalogRepository = RoomFoodCatalogRepository(
            catalogDatabase = catalogDatabase,
            userDatabase = userDatabase,
        )
        val goalRepo: GoalRepository = RoomGoalRepository(userDatabase)
        val weightRepo: WeightRepository = RoomWeightRepository(userDatabase)
        val calculateUseCase = calculateGoalPlanUseCase
        val saveUseCase = SaveGoalPlanUseCase(
            calculateGoalPlanUseCase = calculateUseCase,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            userPreferencesStore = prefsStore,
            userDatabase = userDatabase,
        )
        val aiUsageRepository: AiUsageRepository = RoomAiUsageRepository(userDatabase)
        val estimateMealWithByokUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = apiKeyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = imagePreprocessor,
            byokAiClient = byokAiClient,
            aiUsageRepository = aiUsageRepository,
        )
        val aiRoutingEngine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = imagePreprocessor,
            nanoImagePreprocessor = nanoImagePreprocessor,
            byokAiClient = byokAiClient,
            geminiNanoClient = geminiNanoClient,
            aiUsageRepository = aiUsageRepository,
            onDeviceNanoSupported = BuildConfig.ENABLE_ON_DEVICE_NANO,
        )
        val estimateMealWithRoutingUseCase = EstimateMealWithRoutingUseCase(
            aiRoutingEngine = aiRoutingEngine,
        )
        val confirmAiMealLogUseCase = ConfirmAiMealLogUseCase(
            userDatabase = userDatabase,
        )
        val barcodeRepo: BarcodeRepository = RoomBarcodeRepository(userDatabase)
        val lookupBarcodeUseCase = LookupBarcodeUseCase(
            barcodeRepository = barcodeRepo,
            openFoodFactsClient = openFoodFactsClient,
            openFoodFactsParser = OpenFoodFactsParser,
            userPreferencesStore = prefsStore,
            networkMonitor = networkMonitor,
        )
        val saveAndLogBarcodeFoodUseCase = SaveAndLogBarcodeFoodUseCase(
            userDatabase = userDatabase,
            barcodeRepository = barcodeRepo,
            diaryRepository = diaryRepo,
            customFoodRepository = customFoodRepo,
        )
        val enhanceNutritionLabelWithAiUseCase = EnhanceNutritionLabelWithAiUseCase(
            context = appContext,
            aiRoutingEngine = aiRoutingEngine,
            ioDispatcher = ioDispatcher,
        )
        val walSafeSqliteBackupManager = WalSafeSqliteBackupManager(
            liveDbFileProvider = { appContext.getDatabasePath(UserDatabaseHolder.DATABASE_NAME) },
            cacheDirProvider = { appContext.cacheDir },
            databaseProvider = { UserDatabaseHolder.getDatabase(appContext) },
            swapLockRunner = { block ->
                UserDatabaseHolder.withDatabaseSwapLock(appContext) { _, currentDb, closeCurrent, reopen ->
                    block(currentDb, closeCurrent, reopen)
                }
            },
            onDatabaseRestored = { onDatabaseRestored() },
            contentResolver = appContext.contentResolver,
            ioDispatcher = ioDispatcher,
        )
        val jsonCsvExporter = JsonCsvExporter(
            customFoodDao = userDatabase.customFoodDao(),
            catalogFavoriteDao = userDatabase.catalogFavoriteDao(),
            foodLogDao = userDatabase.foodLogDao(),
            goalDao = userDatabase.goalDao(),
            weightDao = userDatabase.weightDao(),
            aiUsageLogDao = userDatabase.aiUsageLogDao(),
            userPreferencesStore = prefsStore,
            contentResolver = appContext.contentResolver,
            ioDispatcher = ioDispatcher,
            barcodeProductDao = userDatabase.barcodeProductDao(),
        )

        return AppDependencies(
            userDatabase = userDatabase,
            catalogDatabase = catalogDatabase,
            userPreferencesStore = prefsStore,
            diaryRepository = diaryRepo,
            customFoodRepository = customFoodRepo,
            foodCatalogRepository = foodCatalogRepo,
            goalRepository = goalRepo,
            weightRepository = weightRepo,
            calculateGoalPlanUseCase = calculateUseCase,
            calculateStatisticsSnapshotUseCase = calculateStatisticsSnapshotUseCase,
            saveGoalPlanUseCase = saveUseCase,
            apiKeyStore = apiKeyStore,
            aiUsageRepository = aiUsageRepository,
            imagePreprocessor = imagePreprocessor,
            nanoImagePreprocessor = nanoImagePreprocessor,
            byokAiClient = byokAiClient,
            geminiNanoClient = geminiNanoClient,
            networkMonitor = networkMonitor,
            aiRoutingEngine = aiRoutingEngine,
            estimateMealWithByokUseCase = estimateMealWithByokUseCase,
            estimateMealWithRoutingUseCase = estimateMealWithRoutingUseCase,
            reconcileAiItemsWithCatalogUseCase = reconcileAiItemsWithCatalogUseCase,
            confirmAiMealLogUseCase = confirmAiMealLogUseCase,
            barcodeRepository = barcodeRepo,
            openFoodFactsClient = openFoodFactsClient,
            ocrModelManager = ocrModelManager,
            nutritionLabelOcrEngine = nutritionLabelOcrEngine,
            lookupBarcodeUseCase = lookupBarcodeUseCase,
            saveAndLogBarcodeFoodUseCase = saveAndLogBarcodeFoodUseCase,
            enhanceNutritionLabelWithAiUseCase = enhanceNutritionLabelWithAiUseCase,
            walSafeSqliteBackupManager = walSafeSqliteBackupManager,
            jsonCsvExporter = jsonCsvExporter,
        )
    }

    private suspend fun onDatabaseRestored() {
        val refreshedDatabase = UserDatabaseHolder.getDatabase(appContext)
        synchronized(rebuildLock) {
            val catalogDb = checkNotNull(catalogDatabaseSingleton) {
                "CatalogDatabase is not initialized."
            }
            val apiKeyStore = checkNotNull(apiKeyStoreSingleton) {
                "ApiKeyStore is not initialized."
            }
            val byokAiClient = checkNotNull(byokAiClientSingleton) {
                "ByokAiClient is not initialized."
            }
            val reconcileUseCase = checkNotNull(reconcileUseCaseSingleton) {
                "ReconcileAiItemsWithCatalogUseCase is not initialized."
            }

            val rebuiltDeps = buildUserDbBoundDependencies(
                userDatabase = refreshedDatabase,
                catalogDatabase = catalogDb,
                apiKeyStore = apiKeyStore,
                byokAiClient = byokAiClient,
                reconcileAiItemsWithCatalogUseCase = reconcileUseCase,
            )
            pendingRestoreMessage.set(RESTORE_SUCCESS_MESSAGE)
            val nextGeneration = _databaseGeneration.value + 1L
            _databaseGeneration.value = nextGeneration
            _state.value = AppContainerState.Ready(
                dependencies = rebuiltDeps,
                databaseGeneration = nextGeneration,
            )
        }
    }

    suspend fun awaitDependencies(): AppDependencies {
        initializeAsync()
        return dependenciesDeferred.await()
    }

    fun close() {
        runCatching { byokClientCloseable?.close() }
        byokClientCloseable = null
        runCatching { openFoodFactsClientCloseable?.close() }
        openFoodFactsClientCloseable = null
        runCatching { ocrEngineCloseable?.close() }
        ocrEngineCloseable = null
        ocrEngineInstance = null
        runCatching { ocrModelManagerCloseable?.close() }
        ocrModelManagerCloseable = null
        runCatching { networkMonitorCloseable?.close() }
        networkMonitorCloseable = null
        runCatching { geminiNanoCloseable?.close() }
        geminiNanoCloseable = null
        scope.cancel()
    }

    companion object {
        const val RESTORE_SUCCESS_MESSAGE =
            "Database restored successfully. BYOK API key was preserved locally."
    }
}
