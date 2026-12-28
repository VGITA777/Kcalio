package com.kcalio.app.data.ai

import com.google.mlkit.genai.common.GenAiException
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.NanoFeatureStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class GeminiNanoClientTest {

    @Test
    fun refreshStatus_transitionsAcrossAvailableDownloadableDownloadingUnavailableAndExceptions() = runBlocking {
        val gateway = FakeNanoPromptGateway()
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            assertEquals(NanoAvailabilityState.Checking, client.availabilityState.value)

            gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            assertEquals(NanoFeatureStatus.AVAILABLE, client.refreshStatus())
            assertEquals(NanoAvailabilityState.Available, client.availabilityState.value)

            gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            assertEquals(NanoFeatureStatus.DOWNLOADABLE, client.refreshStatus())
            assertEquals(NanoAvailabilityState.Downloadable, client.availabilityState.value)

            gateway.statusToReturn = NanoFeatureStatus.DOWNLOADING
            assertEquals(NanoFeatureStatus.DOWNLOADING, client.refreshStatus())
            assertTrue(client.availabilityState.value is NanoAvailabilityState.Downloading)

            gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
            assertEquals(NanoFeatureStatus.UNAVAILABLE, client.refreshStatus())
            assertTrue(client.availabilityState.value is NanoAvailabilityState.Unavailable)

            // Exceptions during checkStatus() degrade cleanly to UNAVAILABLE without crashing
            val exceptions = listOf(
                GenAiException("AICore unavailable", null, GenAiException.ErrorCode.NOT_AVAILABLE),
                UnsupportedOperationException("Unsupported hardware"),
                IllegalStateException("Not initialized"),
                SecurityException("AICore denied"),
            )
            for (ex in exceptions) {
                gateway.checkStatusException = ex
                assertEquals(NanoFeatureStatus.UNAVAILABLE, client.refreshStatus())
                assertTrue(
                    "Expected Unavailable after ${ex::class.simpleName}",
                    client.availabilityState.value is NanoAvailabilityState.Unavailable,
                )
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun startDownload_emitsProgressTransitions_handlesFailure_andGuardsAgainstDuplicates() = runBlocking {
        val gateAfterStart = CompletableDeferred<Unit>()
        val gateAfterProgress = CompletableDeferred<Unit>()
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            downloadFlowFactory = {
                flow {
                    emit(NanoDownloadEvent.Started(bytesToDownload = 4_096_000L))
                    gateAfterStart.await()
                    emit(NanoDownloadEvent.Progress(totalBytesDownloaded = 2_048_000L))
                    gateAfterProgress.await()
                    emit(NanoDownloadEvent.Completed)
                }
            }
        }
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            client.startDownload()
            val startedState = client.awaitAvailability {
                it is NanoAvailabilityState.Downloading && it.totalBytesDownloaded == 0L
            }
            assertEquals(NanoAvailabilityState.Downloading(0L), startedState)
            assertEquals(1, gateway.downloadCalls.get())

            // Duplicate startDownload() while active is a no-op
            client.startDownload()
            assertEquals(1, gateway.downloadCalls.get())

            gateAfterStart.complete(Unit)
            val progressState = client.awaitAvailability {
                it is NanoAvailabilityState.Downloading && it.totalBytesDownloaded == 2_048_000L
            }
            assertEquals(NanoAvailabilityState.Downloading(2_048_000L), progressState)

            gateAfterProgress.complete(Unit)
            val availableState = client.awaitAvailability { it is NanoAvailabilityState.Available }
            assertEquals(NanoAvailabilityState.Available, availableState)

            // Duplicate startDownload() while already Available is also a no-op
            client.startDownload()
            assertEquals(1, gateway.downloadCalls.get())

            // Download failure transitions to DownloadFailed
            val failingGateway = FakeNanoPromptGateway().apply {
                statusToReturn = NanoFeatureStatus.DOWNLOADABLE
                downloadFlowFactory = {
                    flow {
                        emit(NanoDownloadEvent.Started(bytesToDownload = 1024L))
                        emit(NanoDownloadEvent.Failed("Insufficient storage", GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE))
                    }
                }
            }
            val failingClient = GeminiNanoClient(
                gatewayFactory = { failingGateway },
                isAppInForeground = { true },
                ioDispatcher = Dispatchers.IO,
            )
            try {
                failingClient.startDownload()
                val failedState = failingClient.awaitAvailability { it is NanoAvailabilityState.DownloadFailed }
                assertEquals("Insufficient storage", (failedState as NanoAvailabilityState.DownloadFailed).message)
            } finally {
                failingClient.close()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun warmupIfAvailable_gatedStrictlyToForegroundAndAvailable() = runBlocking {
        var inForeground = false
        val gateway = FakeNanoPromptGateway()
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { inForeground },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            // 1. Backgrounded + AVAILABLE -> never calls warmup()
            gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            inForeground = false
            client.warmupIfAvailable()
            assertEquals(0, gateway.warmupCalls.get())

            // 2. Foregrounded + UNAVAILABLE -> never calls warmup()
            inForeground = true
            gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
            client.warmupIfAvailable()
            assertEquals(0, gateway.warmupCalls.get())

            // 3. Foregrounded + DOWNLOADABLE -> never calls warmup()
            gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            client.warmupIfAvailable()
            assertEquals(0, gateway.warmupCalls.get())

            // 4. Foregrounded + AVAILABLE -> calls warmup()
            gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            client.warmupIfAvailable()
            assertEquals(1, gateway.warmupCalls.get())

            // 5. Non-fatal GenAiException during warmup() is swallowed cleanly
            gateway.warmupException = GenAiException("Busy", null, GenAiException.ErrorCode.BUSY)
            client.warmupIfAvailable()
            assertEquals(2, gateway.warmupCalls.get())
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_structuredOutputPath_andFallbackToTextJsonOnStructuredGenAiException() = runBlocking {
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.AVAILABLE
            structuredSupported = true
            structuredResult = NanoParsedMealResult(
                items = listOf(
                    NanoParsedFoodItem(
                        name = "  Grilled Chicken Breast  ",
                        estimatedGrams = 180.0,
                        kcal = 297.0,
                        proteinG = 55.8,
                        carbsG = 0.0,
                        fatG = 6.5,
                        assumptions = "Skinless, grilled",
                        confidence = "HIGH",
                        servingQuantity = 1.0,
                        servingUnit = "  piece  ",
                    ),
                ),
            )
        }
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            // 1. Primary @Generable structured output path
            val structuredOutcome = client.estimateMeal(prompt = "Grilled chicken breast")
            assertTrue(structuredOutcome is NanoEstimateResult.Success)
            val success = structuredOutcome as NanoEstimateResult.Success
            assertTrue(success.usedStructuredOutput)
            assertEquals(1, success.result.items.size)
            val structuredItem = success.result.items.single()
            assertEquals("Grilled Chicken Breast", structuredItem.name)
            assertEquals(ConfidenceLevel.HIGH, structuredItem.confidence)
            assertEquals(1.0, structuredItem.servingQuantity!!, 1e-6)
            assertEquals("piece", structuredItem.servingUnit)
            assertEquals(1, gateway.structuredCalls.get())
            assertEquals(0, gateway.textCalls.get())

            // 2. When STRUCTURED_OUTPUT throws GenAiException, falls back seamlessly to text JSON
            gateway.structuredException = GenAiException(
                "Structured schema unsupported",
                null,
                GenAiException.ErrorCode.STRUCTURED_OUTPUT_RESPONSE_ERROR,
            )
            gateway.textResponse = """
                Here is your nutrition estimate:
                ```json
                {"items":[{"name":"Oatmeal","estimatedGrams":240,"kcal":160,"proteinG":6,"carbsG":27,"fatG":3.2,"servingQuantity":1,"servingUnit":"bowl","assumptions":"Cooked with water","confidence":"MEDIUM"}]}
                ```
            """.trimIndent()
            val fallbackOutcome = client.estimateMeal(prompt = "Bowl of oatmeal")
            assertTrue(fallbackOutcome is NanoEstimateResult.Success)
            val fallbackSuccess = fallbackOutcome as NanoEstimateResult.Success
            assertFalse(fallbackSuccess.usedStructuredOutput)
            val fallbackItem = fallbackSuccess.result.items.single()
            assertEquals("Oatmeal", fallbackItem.name)
            assertEquals(1.0, fallbackItem.servingQuantity!!, 1e-6)
            assertEquals("bowl", fallbackItem.servingUnit)
            assertEquals(1, gateway.textCalls.get())

            // 3. Non-fallback GenAiException (e.g., REQUEST_TOO_LARGE) returns Failure without calling text fallback
            gateway.structuredException = GenAiException(
                "Too large",
                null,
                GenAiException.ErrorCode.REQUEST_TOO_LARGE,
            )
            val errorOutcome = client.estimateMeal(prompt = "Huge meal")
            assertTrue(errorOutcome is NanoEstimateResult.Failure)
            assertEquals(1, gateway.textCalls.get())
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_textJsonFallback_parsesFencesBalancedJson_andEnforcesValidationGuards() = runBlocking {
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.AVAILABLE
            structuredSupported = false
        }
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )

        try {
            // 1. Prose + balanced { ... } containing braces inside a string field
            gateway.textResponse = """
                Sure! Below is the JSON estimate:
                {"items":[{"name":"Tofu Bowl {Extra Firm}","estimatedGrams":300,"kcal":320,"proteinG":24,"carbsG":28,"fatG":12,"assumptions":"Includes {sesame} dressing","confidence":"LOW"}]}
                Hope that helps!
            """.trimIndent()
            val valid = client.estimateMeal(prompt = "Tofu bowl")
            assertTrue(valid is NanoEstimateResult.Success)
            val success = valid as NanoEstimateResult.Success
            assertFalse(success.usedStructuredOutput)
            assertEquals("Tofu Bowl {Extra Firm}", success.result.items.single().name)
            assertEquals(ConfidenceLevel.LOW, success.result.items.single().confidence)

            // 2. Rejects invalid grams (0.0), negative macro, blank name, huge > 1e9 values, and invalid servingQuantity/servingUnit
            val invalidPayloads = listOf(
                """{"items":[]}""",
                """{"items":[{"name":"   ","estimatedGrams":100,"kcal":100,"proteinG":5,"carbsG":10,"fatG":2}]}""",
                """{"items":[{"name":"Apple","estimatedGrams":0,"kcal":95,"proteinG":0.5,"carbsG":25,"fatG":0.3}]}""",
                """{"items":[{"name":"Apple","estimatedGrams":100,"kcal":-5,"proteinG":0.5,"carbsG":25,"fatG":0.3}]}""",
                """{"items":[{"name":"Apple","estimatedGrams":2e9,"kcal":95,"proteinG":0.5,"carbsG":25,"fatG":0.3}]}""",
                """{"items":[{"name":"Apple","estimatedGrams":150,"kcal":80,"proteinG":0.4,"carbsG":21,"fatG":0.2,"servingQuantity":0,"servingUnit":"piece"}]}""",
                """{"items":[{"name":"Apple","estimatedGrams":150,"kcal":80,"proteinG":0.4,"carbsG":21,"fatG":0.2,"servingQuantity":2e9,"servingUnit":"piece"}]}""",
                """{"items":[{"name":"Apple","estimatedGrams":150,"kcal":80,"proteinG":0.4,"carbsG":21,"fatG":0.2,"servingQuantity":1,"servingUnit":"piece\u0000"}]}""",
                "No JSON at all here",
            )
            for (payload in invalidPayloads) {
                gateway.textResponse = payload
                val res = client.estimateMeal(prompt = "Apple")
                assertTrue("Expected Failure for payload: $payload", res is NanoEstimateResult.Failure)
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun foregroundGuard_rejectsBackgroundedCalls_andCloseDisposesGatewayAndCancelsDownload() = runBlocking {
        var inForeground = false
        val downloadGate = CompletableDeferred<Unit>()
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            downloadFlowFactory = {
                flow {
                    emit(NanoDownloadEvent.Started(bytesToDownload = 5_000_000L))
                    downloadGate.await()
                    emit(NanoDownloadEvent.Completed)
                }
            }
        }
        val factoryCalls = AtomicInteger(0)
        val client = GeminiNanoClient(
            gatewayFactory = {
                factoryCalls.incrementAndGet()
                gateway
            },
            isAppInForeground = { inForeground },
            ioDispatcher = Dispatchers.IO,
        )

        // Backgrounded inference rejected before touching gateway
        val bgResult = client.estimateMeal(prompt = "Toast")
        assertTrue(bgResult is NanoEstimateResult.Failure)
        assertFalse((bgResult as NanoEstimateResult.Failure).isUnavailable)
        assertEquals(0, factoryCalls.get())

        // Start a download, then close() -> gateway closed & download cancelled without completing to Available
        inForeground = true
        client.startDownload()
        client.awaitAvailability { it is NanoAvailabilityState.Downloading }
        client.close()

        assertEquals(1, gateway.closeCalls.get())
        assertFalse(client.availabilityState.value is NanoAvailabilityState.Available)

        // Also verify image-only prompt succeeds when foregrounded & AVAILABLE
        val gateway2 = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.AVAILABLE
            structuredSupported = false
            textResponse = """{"items":[{"name":"Salad","estimatedGrams":200,"kcal":180,"proteinG":5,"carbsG":12,"fatG":11}]}"""
        }
        val client2 = GeminiNanoClient(
            gatewayFactory = { gateway2 },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        try {
            val fakeImage = object : NanoMealImage {
                override fun close() = Unit
            }
            val imgOutcome = client2.estimateMeal(prompt = "   ", image = fakeImage)
            assertTrue(imgOutcome is NanoEstimateResult.Success)
        } finally {
            client2.close()
        }
    }

    private suspend fun GeminiNanoClient.awaitAvailability(
        predicate: (NanoAvailabilityState) -> Boolean,
    ): NanoAvailabilityState = withTimeout(5_000.milliseconds) {
        availabilityState.first(predicate)
    }

    private class FakeNanoPromptGateway : NanoPromptGateway {
        var statusToReturn: NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
        var checkStatusException: Throwable? = null
        var downloadFlowFactory: () -> Flow<NanoDownloadEvent> = { emptyFlow() }
        var warmupException: Throwable? = null
        var structuredSupported: Boolean = true
        var structuredResult: NanoParsedMealResult? = null
        var structuredException: Throwable? = null
        var textResponse: String = ""

        val downloadCalls = AtomicInteger(0)
        val warmupCalls = AtomicInteger(0)
        val structuredCalls = AtomicInteger(0)
        val textCalls = AtomicInteger(0)
        val closeCalls = AtomicInteger(0)

        override suspend fun checkStatus(): NanoFeatureStatus {
            checkStatusException?.let { throw it }
            return statusToReturn
        }

        override fun download(): Flow<NanoDownloadEvent> {
            downloadCalls.incrementAndGet()
            return downloadFlowFactory()
        }

        override suspend fun warmup() {
            warmupCalls.incrementAndGet()
            warmupException?.let { throw it }
        }

        override suspend fun supportsStructuredOutput(): Boolean = structuredSupported

        override suspend fun generateStructuredMeal(
            prompt: String,
            image: NanoMealImage?,
        ): NanoParsedMealResult? {
            structuredCalls.incrementAndGet()
            structuredException?.let { throw it }
            return structuredResult
        }

        override suspend fun generateTextMeal(
            prompt: String,
            image: NanoMealImage?,
        ): String {
            textCalls.incrementAndGet()
            return textResponse
        }

        override fun close() {
            closeCalls.incrementAndGet()
        }
    }
}
