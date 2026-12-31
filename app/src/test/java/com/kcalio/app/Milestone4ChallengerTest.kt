package com.kcalio.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteException
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.MultiProviderByokClient
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.ui.ai.AiEstimatorViewModelTest
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class Milestone4ChallengerTest {

    @get:Rule
    val mainDispatcherRule = AiEstimatorViewModelTest.MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun fts5IntegrityCheck_rank1CatchesExternalContentDriftThatRank0Misses() = runBlocking {
        val dbFile = File(tempFolder.newFolder(), "fts_drift.db")
        val db = UserDatabaseHolder.createFileUserDatabaseForTest(dbFile.absolutePath)
        try {
            val repo = RoomCustomFoodRepository(db, nowEpochMs = { 1_735_400_000_000L })
            val id = repo.createCustomFood(
                name = "Miso Ramen",
                brand = "Noodle Bar",
                kcalPer100g = 130.0,
                proteinPer100g = 5.0,
                carbsPer100g = 20.0,
                fatPer100g = 3.5,
            )

            // Introduce content drift between custom_foods and custom_foods_fts without corrupting FTS B-trees
            db.useWriterConnection { conn ->
                conn.usePrepared("DROP TRIGGER `room_fts_content_sync_custom_foods_fts_BEFORE_DELETE`") { it.step() }
                conn.usePrepared("DELETE FROM `custom_foods` WHERE `id` = ?") { stmt ->
                    stmt.bindLong(1, id)
                    stmt.step()
                }

                // rank = 0 passes (internal FTS pages alone are internally consistent)
                conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 0)") { stmt ->
                    stmt.step()
                }

                // rank = 1 MUST fail with SQLITE_CORRUPT_VTAB because it cross-checks external content table custom_foods
                try {
                    conn.usePrepared("INSERT INTO `custom_foods_fts`(`custom_foods_fts`, rank) VALUES('integrity-check', 1)") { stmt ->
                        stmt.step()
                    }
                    fail("Expected FTS5 integrity-check with rank = 1 to detect base-table drift")
                } catch (e: SQLiteException) {
                    val msg = e.message.orEmpty().lowercase()
                    assertTrue(
                        "Expected SQLITE_CORRUPT_VTAB malformed/corrupt message, got '${e.message}'",
                        "malformed" in msg || "corrupt" in msg,
                    )
                }
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun aiRoutingEngine_nanoOnlyClosesImageOnUnavailableOrThrow() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_400_000_000L })
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "edge_routing_prefs.preferences_pb") },
            ),
        )
        val networkMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val apiKeyStore = object : ApiKeyStore {
            override fun statusFor(provider: AiProviderPreset) = MutableStateFlow(ApiKeyStatus(true, "••••1234"))
            override suspend fun getApiKey(provider: AiProviderPreset): String = "AIzaBadKey1234"
            override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = true
            override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) = Unit
            override suspend fun clearApiKey(provider: AiProviderPreset) = Unit
        }
        val cloudClient = MultiProviderByokClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"code":401,"message":"Invalid API key"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val nanoImagesClosed = AtomicInteger(0)
        val nanoImagePreprocessor = object : NanoImagePreprocessor {
            override suspend fun prepareImageForNano(uriString: String): NanoMealImage =
                object : NanoMealImage {
                    override fun close() {
                        nanoImagesClosed.incrementAndGet()
                    }
                }
        }
        val gateway = object : NanoPromptGateway {
            var status = NanoFeatureStatus.UNAVAILABLE
            var throwOnGenerate = false
            override suspend fun checkStatus(): NanoFeatureStatus = status
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? {
                if (throwOnGenerate) throw RuntimeException("AICore crash")
                return null
            }
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val engine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage =
                    EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
            },
            nanoImagePreprocessor = nanoImagePreprocessor,
            byokAiClient = cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )

        try {
            prefsStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)

            // 1. NANO_ONLY + image when Unavailable -> NanoMealImage.close() still invoked
            gateway.status = NanoFeatureStatus.UNAVAILABLE
            val unavailable = engine.estimateMeal("Omelette", imageUri = "content://photo/1")
            assertTrue(unavailable is AiEstimateOutcome.Failure)
            assertEquals(1, nanoImagesClosed.get())

            // 2. NANO_ONLY + image when gateway throws -> NanoMealImage.close() still invoked
            gateway.status = NanoFeatureStatus.AVAILABLE
            gateway.throwOnGenerate = true
            val crashed = engine.estimateMeal("Omelette", imageUri = "content://photo/2")
            assertTrue(crashed is AiEstimateOutcome.Failure)
            assertEquals(2, nanoImagesClosed.get())
        } finally {
            nanoClient.close()
            cloudClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    @Test
    fun aiRoutingEngine_fossFlavor_normalizesNanoOnlyToDisabledAndAutoToByokOnlyWithoutTouchingNano() = runBlocking {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_400_000_000L })
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "foss_routing_prefs.preferences_pb") },
            ),
        )
        val networkMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val apiKeyStore = object : ApiKeyStore {
            override fun statusFor(provider: AiProviderPreset) = MutableStateFlow(ApiKeyStatus(true, "••••1234"))
            override suspend fun getApiKey(provider: AiProviderPreset): String = "AIzaValidKey1234"
            override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = true
            override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) = Unit
            override suspend fun clearApiKey(provider: AiProviderPreset) = Unit
        }
        val cloudClient = MultiProviderByokClient(
            engine = MockEngine {
                respond(
                    content = """{"error":{"code":429,"message":"Rate limited"}}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val nanoCalls = AtomicInteger(0)
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus {
                nanoCalls.incrementAndGet()
                return NanoFeatureStatus.AVAILABLE
            }
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() {
                nanoCalls.incrementAndGet()
            }
            override suspend fun supportsStructuredOutput(): Boolean = false
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? {
                nanoCalls.incrementAndGet()
                return null
            }
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String {
                nanoCalls.incrementAndGet()
                return "{}"
            }
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val fossEngine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage =
                    EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
            },
            nanoImagePreprocessor = object : NanoImagePreprocessor {
                override suspend fun prepareImageForNano(uriString: String): NanoMealImage {
                    nanoCalls.incrementAndGet()
                    return object : NanoMealImage {
                        override fun close() = Unit
                    }
                }
            },
            byokAiClient = cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
            onDeviceNanoSupported = false,
        )

        try {
            // Stored NANO_ONLY behaves as DISABLED in FOSS without touching Nano
            prefsStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            val nanoDisabled = fossEngine.estimateMeal("Omelette", imageUri = "content://photo/3")
            assertTrue(nanoDisabled is AiEstimateOutcome.Disabled)
            assertEquals(0, nanoCalls.get())

            // Stored AUTO behaves as BYOK_ONLY in FOSS: 429 does NOT fall back to Nano
            prefsStore.setAiRoutingMode(AiRoutingMode.AUTO)
            val auto429 = fossEngine.estimateMeal("Omelette")
            assertTrue(auto429 is AiEstimateOutcome.Failure)
            assertEquals(0, nanoCalls.get())

            // Explicit Nano fallback is also refused in FOSS
            val explicitFallback = fossEngine.estimateWithExplicitNanoFallback("Omelette")
            assertTrue(explicitFallback is AiEstimateOutcome.Failure)
            assertEquals(0, nanoCalls.get())
        } finally {
            nanoClient.close()
            cloudClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }
}
