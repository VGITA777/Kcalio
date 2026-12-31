package com.kcalio.app.domain.usecase

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.barcode.OpenFoodFactsClient
import com.kcalio.app.data.barcode.OpenFoodFactsParser
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.domain.model.BarcodeLookupResult
import com.kcalio.app.domain.model.BarcodeMissReason
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FoodPortion
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LookupBarcodeUseCaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cacheFirstShortCircuitsNetwork_andResolvesEquivalencePeerAndLinkedCustomFood() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            httpHandler = { error("Network must not be called on cache hit") },
        )
        try {
            // Pre-cache 12-digit UPC-A and also test linked custom food hydration
            val cachedProduct = BarcodeProduct(
                barcode = "049000042566",
                name = "Classic Cola",
                brand = "BrandCo",
                kcalPer100g = 42.0,
                proteinPer100g = 0.0,
                carbsPer100g = 10.6,
                fatPer100g = 0.0,
                portions = listOf(
                    FoodPortion(unitLabel = "can", gramsPerUnit = 355.0, defaultQuantity = 1.0, sortOrder = 0),
                ),
                source = BarcodeProductSource.OPEN_FOOD_FACTS,
                cachedAt = 1_000L,
                lastScannedAt = 1_000L,
            )
            harness.clockMs = 2_000L
            harness.barcodeRepository.cacheProduct(cachedProduct)

            // Look up via 13-digit EAN-13 equivalent ("0" + 12-digit UPC-A) even with online disabled
            harness.prefsStore.setBarcodeOnlineLookupEnabled(false)
            harness.clockMs = 5_000L
            val hit = harness.useCase("0049000042566")

            assertTrue("Expected LocalCacheHit, got $hit", hit is BarcodeLookupResult.LocalCacheHit)
            val cacheHit = hit as BarcodeLookupResult.LocalCacheHit
            assertFalse(cacheHit.isLinkedCustomFood)
            assertEquals("049000042566", cacheHit.product.barcode)
            assertEquals("Classic Cola", cacheHit.product.name)
            assertEquals(5_000L, cacheHit.product.lastScannedAt)
            assertEquals(0, harness.networkCallCount.get())

            // Link to My Foods and verify isLinkedCustomFood = true on next lookup
            val linkedFoodId = harness.barcodeRepository.saveAsCustomFoodAndLink(cacheHit.product)
            harness.clockMs = 9_000L
            val linkedHit = harness.useCase("049000042566") as BarcodeLookupResult.LocalCacheHit
            assertTrue(linkedHit.isLinkedCustomFood)
            assertEquals(linkedFoodId, linkedHit.product.linkedCustomFoodId)
            assertEquals(0, harness.networkCallCount.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun openFoodFactsHit_cachesIntoUserDbSoSubsequentLookupIsLocalCacheHit() = runBlocking {
        val offJson = """
            {
              "code": "4800016644801",
              "status": 1,
              "product": {
                "code": "4800016644801",
                "product_name_en": "Oat Milk Barista",
                "brands": "OatCo, OatCo",
                "serving_size": "1 cup (240 ml)",
                "nutriments": {
                  "energy-kj_100g": 251.04,
                  "proteins_100g": 1.0,
                  "carbohydrates_100g": 6.5,
                  "fat_100g": 3.0
                }
              }
            }
        """.trimIndent()

        val harness = createHarness(
            initialOnline = true,
            httpHandler = {
                respond(
                    content = offJson,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val firstResult = harness.useCase("4800016644801")
            assertTrue("Expected OpenFoodFactsHit, got $firstResult", firstResult is BarcodeLookupResult.OpenFoodFactsHit)
            val offHit = firstResult as BarcodeLookupResult.OpenFoodFactsHit
            assertEquals("4800016644801", offHit.product.barcode)
            assertEquals("Oat Milk Barista", offHit.product.name)
            assertEquals("OatCo", offHit.product.brand)
            assertEquals(60.0, offHit.product.kcalPer100g, 0.05)
            assertEquals(BarcodeProductSource.OPEN_FOOD_FACTS, offHit.product.source)
            assertEquals(1, offHit.product.portions.size)
            assertEquals("cup", offHit.product.portions.single().unitLabel)
            assertEquals(240.0, offHit.product.portions.single().gramsPerUnit, 1e-6)
            assertEquals(1, harness.networkCallCount.get())

            // Second lookup hits local DB cache without touching network
            val secondResult = harness.useCase("4800016644801")
            assertTrue(secondResult is BarcodeLookupResult.LocalCacheHit)
            val cached = (secondResult as BarcodeLookupResult.LocalCacheHit).product
            assertEquals("Oat Milk Barista", cached.name)
            assertEquals(1, harness.networkCallCount.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun openFoodFactsPreparedOnlyProduct_returnsHitAndCachesForOfflineReuse() = runBlocking {
        val offPreparedJson = """
            {
              "code": "4807770270055",
              "status": 1,
              "product": {
                "code": "4807770270055",
                "product_name": "Instant Pancit Canton Original Flavour",
                "product_name_en": "Instant Pancit Canton Original Flavour",
                "brands": "Lucky Me!",
                "serving_size": "60 g",
                "serving_quantity": 60,
                "serving_quantity_unit": "g",
                "nutrition_data_per": "serving",
                "nutrition_data_prepared": "on",
                "nutrition_data_prepared_per": "100g",
                "nutriments": {
                  "energy-kcal_prepared_100g": 450,
                  "proteins_prepared_100g": 11.6666666666667,
                  "carbohydrates_prepared_100g": 58.3333333333333,
                  "fat_prepared_100g": 20
                }
              }
            }
        """.trimIndent()

        val harness = createHarness(
            initialOnline = true,
            httpHandler = {
                respond(
                    content = offPreparedJson,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val first = harness.useCase("4807770270055")
            assertTrue("Expected OpenFoodFactsHit, got $first", first is BarcodeLookupResult.OpenFoodFactsHit)
            val hit = (first as BarcodeLookupResult.OpenFoodFactsHit).product
            assertEquals("Instant Pancit Canton Original Flavour", hit.name)
            assertEquals("Lucky Me!", hit.brand)
            assertEquals(450.0, hit.kcalPer100g, 1e-6)
            assertEquals(60.0, hit.defaultServingGrams, 1e-6)
            assertEquals(1, harness.networkCallCount.get())

            // Second lookup hits local cache without calling network again
            val second = harness.useCase("4807770270055")
            assertTrue(second is BarcodeLookupResult.LocalCacheHit)
            assertEquals(1, harness.networkCallCount.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun partialMetadataFromOpenFoodFacts_isNotCachedInDatabase() = runBlocking {
        val partialJson = """
            {
              "code": "5012345678900",
              "status": 1,
              "product": {
                "code": "5012345678900",
                "product_name": "Artisan Sourdough",
                "brands": "Local Bakery",
                "serving_size": "1 slice (45g)"
              }
            }
        """.trimIndent()

        val harness = createHarness(
            initialOnline = true,
            httpHandler = {
                respond(
                    content = partialJson,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val result = harness.useCase("5012345678900")
            assertTrue("Expected PartialMetadata, got $result", result is BarcodeLookupResult.PartialMetadata)
            val partial = result as BarcodeLookupResult.PartialMetadata
            assertEquals("5012345678900", partial.barcode)
            assertEquals("Artisan Sourdough", partial.name)
            assertEquals("Local Bakery", partial.brand)
            assertEquals("slice", partial.suggestedPortion?.unitLabel)
            assertEquals(45.0, partial.suggestedPortion?.gramsPerUnit ?: 0.0, 1e-6)

            // Verify nothing was cached in barcode_products
            assertNull(harness.barcodeRepository.findCachedProduct("5012345678900"))
            assertEquals(0, harness.userDb.barcodeProductDao().getAllOrderedByBarcode().size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun onlineLookupDisabledAndOffline_returnExpectedMissReasonsWithoutNetworkCalls() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            httpHandler = { error("Network must not be called when disabled or offline") },
        )
        try {
            // 1. Online lookup disabled in preferences
            harness.prefsStore.setBarcodeOnlineLookupEnabled(false)
            val disabledResult = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound(
                    barcode = "4800016644801",
                    onlineAttempted = false,
                    reason = BarcodeMissReason.ONLINE_LOOKUP_DISABLED,
                ),
                disabledResult,
            )

            // 2. Online lookup enabled, device offline
            harness.prefsStore.setBarcodeOnlineLookupEnabled(true)
            harness.networkMonitor.isOnline.value = false
            val offlineResult = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound(
                    barcode = "4800016644801",
                    onlineAttempted = false,
                    reason = BarcodeMissReason.OFFLINE,
                ),
                offlineResult,
            )
            assertEquals(0, harness.networkCallCount.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun rateLimitedNotFoundAndNetworkError_mapToExpectedNotFoundReasons() = runBlocking {
        var statusCode = HttpStatusCode.TooManyRequests
        var body = "{}"
        var throwIo = false

        val harness = createHarness(
            initialOnline = true,
            httpHandler = {
                if (throwIo) throw IOException("Socket closed")
                respond(
                    content = body,
                    status = statusCode,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            // 1. HTTP 429 -> RATE_LIMITED
            statusCode = HttpStatusCode.TooManyRequests
            val rateLimited = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound("4800016644801", true, BarcodeMissReason.RATE_LIMITED),
                rateLimited,
            )

            // 2. HTTP 404 -> NOT_IN_DATABASE
            statusCode = HttpStatusCode.NotFound
            val http404 = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound("4800016644801", true, BarcodeMissReason.NOT_IN_DATABASE),
                http404,
            )

            // 3. HTTP 200 with status: 0 -> NOT_IN_DATABASE
            statusCode = HttpStatusCode.OK
            body = """{"code":"4800016644801","status":0,"status_verbose":"product not found"}"""
            val statusZero = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound("4800016644801", true, BarcodeMissReason.NOT_IN_DATABASE),
                statusZero,
            )

            // 4. HTTP 200 missing product name -> Empty -> NOT_IN_DATABASE
            body = """{"code":"4800016644801","status":1,"product":{"code":"4800016644801"}}"""
            val emptyProduct = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound("4800016644801", true, BarcodeMissReason.NOT_IN_DATABASE),
                emptyProduct,
            )

            // 5. IOException -> NETWORK_ERROR
            throwIo = true
            val ioError = harness.useCase("4800016644801")
            assertEquals(
                BarcodeLookupResult.NotFound("4800016644801", true, BarcodeMissReason.NETWORK_ERROR),
                ioError,
            )

            assertEquals(5, harness.networkCallCount.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun invalidBarcode_shortCircuitsBeforeDatabaseAndNetwork() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            httpHandler = { error("Network must not be called for invalid barcodes") },
        )
        try {
            for (bad in listOf("", "1234", "049000042567", "abc123456789")) {
                val result = harness.useCase(bad)
                assertEquals(
                    BarcodeLookupResult.NotFound(
                        barcode = bad.trim(),
                        onlineAttempted = false,
                        reason = BarcodeMissReason.NOT_IN_DATABASE,
                    ),
                    result,
                )
            }
            assertEquals(0, harness.networkCallCount.get())
        } finally {
            harness.close()
        }
    }

    private class FakeNetworkMonitor(initialOnline: Boolean) : NetworkMonitor {
        override val isOnline = MutableStateFlow(initialOnline)
    }

    private inner class Harness(
        val userDb: UserDatabase,
        val barcodeRepository: RoomBarcodeRepository,
        val openFoodFactsClient: OpenFoodFactsClient,
        val prefsStore: UserPreferencesStore,
        val prefsScope: CoroutineScope,
        val networkMonitor: FakeNetworkMonitor,
        val networkCallCount: AtomicInteger,
        val useCase: LookupBarcodeUseCase,
    ) {
        var clockMs = 1_700_000_000_000L

        suspend fun close() {
            openFoodFactsClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDb.close()
        }
    }

    private fun createHarness(
        initialOnline: Boolean,
        httpHandler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData,
    ): Harness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefsStore = UserPreferencesStore(
            PreferenceDataStoreFactory.create(
                scope = prefsScope,
                produceFile = { File(tempFolder.newFolder(), "lookup_prefs.preferences_pb") },
            ),
        )
        val networkMonitor = FakeNetworkMonitor(initialOnline)
        val networkCallCount = AtomicInteger(0)
        val client = OpenFoodFactsClient(
            engine = MockEngine { request ->
                networkCallCount.incrementAndGet()
                httpHandler(request)
            },
        )
        lateinit var harnessRef: Harness
        val repo = RoomBarcodeRepository(userDb, nowEpochMs = { harnessRef.clockMs })
        val useCase = LookupBarcodeUseCase(
            barcodeRepository = repo,
            openFoodFactsClient = client,
            openFoodFactsParser = OpenFoodFactsParser,
            userPreferencesStore = prefsStore,
            networkMonitor = networkMonitor,
        )
        harnessRef = Harness(
            userDb = userDb,
            barcodeRepository = repo,
            openFoodFactsClient = client,
            prefsStore = prefsStore,
            prefsScope = prefsScope,
            networkMonitor = networkMonitor,
            networkCallCount = networkCallCount,
            useCase = useCase,
        )
        return harnessRef
    }
}
