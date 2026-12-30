package com.kcalio.app.data.ai

import com.google.mlkit.genai.common.GenAiException
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.NanoFeatureStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class GeminiNanoClientTest {

    @Test
    fun refreshStatus_transitionsAcrossStates_exceptions_andActiveDownloadGuard() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val downloadGate = CompletableDeferred<Unit>()
        val gateway = FakeNanoPromptGateway()
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = dispatcher,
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
                RuntimeException("Unexpected runtime failure"),
            )
            for (ex in exceptions) {
                gateway.checkStatusException = ex
                assertEquals(NanoFeatureStatus.UNAVAILABLE, client.refreshStatus())
                assertTrue(
                    "Expected Unavailable after ${ex::class.simpleName}",
                    client.availabilityState.value is NanoAvailabilityState.Unavailable,
                )
            }
            gateway.checkStatusException = null

            // refreshStatus() during active download keeps DOWNLOADING when status != AVAILABLE
            gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            gateway.downloadFlowFactory = {
                flow {
                    emit(NanoDownloadEvent.Started(bytesToDownload = 1024L))
                    downloadGate.await()
                    emit(NanoDownloadEvent.Completed)
                }
            }
            client.startDownload()
            runCurrent()
            assertEquals(NanoAvailabilityState.Downloading(0L), client.availabilityState.value)

            gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            assertEquals(NanoFeatureStatus.DOWNLOADING, client.refreshStatus())
            assertEquals(NanoAvailabilityState.Downloading(0L), client.availabilityState.value)

            downloadGate.complete(Unit)
            advanceUntilIdle()
            assertEquals(NanoAvailabilityState.Available, client.availabilityState.value)
        } finally {
            downloadGate.cancel()
            client.close()
        }
    }

    @Test
    fun startDownload_emitsProgressTransitions_handlesFailureAndNonTerminalStream_andGuardsDuplicates() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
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
            ioDispatcher = dispatcher,
        )

        try {
            client.startDownload()
            runCurrent()
            assertEquals(NanoAvailabilityState.Downloading(0L), client.availabilityState.value)
            assertEquals(1, gateway.downloadCalls.get())

            // Duplicate startDownload() while active is a no-op
            client.startDownload()
            runCurrent()
            assertEquals(1, gateway.downloadCalls.get())

            gateAfterStart.complete(Unit)
            runCurrent()
            assertEquals(NanoAvailabilityState.Downloading(2_048_000L), client.availabilityState.value)

            gateAfterProgress.complete(Unit)
            advanceUntilIdle()
            assertEquals(NanoAvailabilityState.Available, client.availabilityState.value)

            // Duplicate startDownload() while already Available is also a no-op
            client.startDownload()
            runCurrent()
            assertEquals(1, gateway.downloadCalls.get())
        } finally {
            gateAfterStart.cancel()
            gateAfterProgress.cancel()
            client.close()
        }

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
            ioDispatcher = dispatcher,
        )
        try {
            failingClient.startDownload()
            advanceUntilIdle()
            val failedState = failingClient.availabilityState.value
            assertTrue(failedState is NanoAvailabilityState.DownloadFailed)
            assertEquals("Insufficient storage", (failedState as NanoAvailabilityState.DownloadFailed).message)
        } finally {
            failingClient.close()
        }

        // Non-terminal download stream ending while status is still DOWNLOADABLE -> DownloadFailed
        val nonTerminalGateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            downloadFlowFactory = {
                flow {
                    emit(NanoDownloadEvent.Started(bytesToDownload = 2048L))
                    emit(NanoDownloadEvent.Progress(totalBytesDownloaded = 1024L))
                }
            }
        }
        val nonTerminalClient = GeminiNanoClient(
            gatewayFactory = { nonTerminalGateway },
            isAppInForeground = { true },
            ioDispatcher = dispatcher,
        )
        try {
            nonTerminalClient.startDownload()
            advanceUntilIdle()
            val state = nonTerminalClient.availabilityState.value
            assertTrue("Expected DownloadFailed for non-terminal stream, got $state", state is NanoAvailabilityState.DownloadFailed)
        } finally {
            nonTerminalClient.close()
        }
    }

    @Test
    fun warmupIfAvailable_gatedStrictlyToForegroundAndAvailable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var inForeground = false
        val gateway = FakeNanoPromptGateway()
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { inForeground },
            ioDispatcher = dispatcher,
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
    fun estimateMeal_structuredOutputNullOrInvalidOrFallbackCodes_andAllGenAiErrorCodes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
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
            ioDispatcher = dispatcher,
        )

        try {
            // 1. Blank prompt + null image -> Failure without touching gateway
            val blankOutcome = client.estimateMeal(prompt = "   ", image = null)
            assertTrue(blankOutcome is NanoEstimateResult.Failure)
            assertEquals(0, gateway.structuredCalls.get())

            // 2. Non-AVAILABLE status -> Unavailable
            for (nonAvail in listOf(
                NanoFeatureStatus.DOWNLOADABLE,
                NanoFeatureStatus.DOWNLOADING,
                NanoFeatureStatus.UNAVAILABLE,
            )) {
                gateway.statusToReturn = nonAvail
                val res = client.estimateMeal(prompt = "Eggs")
                assertTrue("Expected Unavailable for $nonAvail, got $res", res is NanoEstimateResult.Unavailable)
                assertEquals(nonAvail, (res as NanoEstimateResult.Unavailable).status)
            }
            gateway.statusToReturn = NanoFeatureStatus.AVAILABLE

            // 3. Primary @Generable structured output path
            val structuredOutcome = client.estimateMeal(prompt = "Grilled chicken breast")
            assertTrue(structuredOutcome is NanoEstimateResult.Success)
            val success = structuredOutcome as NanoEstimateResult.Success
            assertTrue(success.usedStructuredOutput)
            val structuredItem = success.result.items.single()
            assertEquals("Grilled Chicken Breast", structuredItem.name)
            assertEquals(ConfidenceLevel.HIGH, structuredItem.confidence)
            assertEquals(1.0, structuredItem.servingQuantity!!, 1e-6)
            assertEquals("piece", structuredItem.servingUnit)
            assertEquals(1, gateway.structuredCalls.get())
            assertEquals(0, gateway.textCalls.get())

            // 4. Structured output returning null falls back to text JSON
            gateway.structuredResult = null
            gateway.textResponse = """
                {"items":[{"name":"Yogurt","estimatedGrams":170,"kcal":100,"proteinG":17,"carbsG":6,"fatG":0,"assumptions":"Plain Greek","confidence":"HIGH"}]}
            """.trimIndent()
            val nullFallback = client.estimateMeal(prompt = "Greek yogurt") as NanoEstimateResult.Success
            assertFalse(nullFallback.usedStructuredOutput)
            assertEquals("Yogurt", nullFallback.result.items.single().name)

            // 5. Structured output returning invalid item falls back to text JSON
            gateway.structuredResult = NanoParsedMealResult(
                items = listOf(
                    NanoParsedFoodItem(
                        name = "   ",
                        estimatedGrams = 0.0,
                        kcal = -1.0,
                        proteinG = 0.0,
                        carbsG = 0.0,
                        fatG = 0.0,
                        assumptions = "",
                        confidence = "LOW",
                    ),
                ),
            )
            val invalidFallback = client.estimateMeal(prompt = "Greek yogurt") as NanoEstimateResult.Success
            assertFalse(invalidFallback.usedStructuredOutput)
            assertEquals("Yogurt", invalidFallback.result.items.single().name)

            // 6. Structured GenAiException fallback code -> falls back to text JSON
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
            val fallbackOutcome = client.estimateMeal(prompt = "Bowl of oatmeal") as NanoEstimateResult.Success
            assertFalse(fallbackOutcome.usedStructuredOutput)
            assertEquals("Oatmeal", fallbackOutcome.result.items.single().name)

            // 7. All remaining mapGenAiException codes (GeminiNanoClient.kt:363)
            val unavailableCodes = listOf(
                GenAiException.ErrorCode.NOT_AVAILABLE,
                GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
                GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE,
            )
            for (code in unavailableCodes) {
                gateway.structuredException = GenAiException("Unavailable $code", null, code)
                val res = client.estimateMeal(prompt = "Meal")
                assertTrue("Expected Unavailable for code $code, got $res", res is NanoEstimateResult.Unavailable)
                assertTrue(client.availabilityState.value is NanoAvailabilityState.Unavailable)
            }

            val failureCodes = listOf(
                GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED,
                GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED,
                GenAiException.ErrorCode.BUSY,
                GenAiException.ErrorCode.REQUEST_TOO_LARGE,
                GenAiException.ErrorCode.INVALID_INPUT_IMAGE,
                99999,
            )
            val textCallsBefore = gateway.textCalls.get()
            for (code in failureCodes) {
                gateway.structuredException = GenAiException("Error $code", null, code)
                val res = client.estimateMeal(prompt = "Meal")
                assertTrue("Expected Failure for code $code, got $res", res is NanoEstimateResult.Failure)
                assertFalse((res as NanoEstimateResult.Failure).isUnavailable)
            }
            assertEquals("Non-fallback codes must not trigger text fallback", textCallsBefore, gateway.textCalls.get())
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_enforcesItemCountStringLengthAndTextResponseCapsOnStructuredAndTextPaths() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.AVAILABLE
        }
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = dispatcher,
        )

        fun validNanoItem(index: Int = 1) = NanoParsedFoodItem(
            name = "Food $index",
            estimatedGrams = 100.0,
            kcal = 120.0,
            proteinG = 5.0,
            carbsG = 15.0,
            fatG = 4.0,
            assumptions = "Standard serving",
            confidence = "HIGH",
            servingQuantity = 1.0,
            servingUnit = "serving",
        )

        try {
            // 1. Boundary valid values (25 items, 200-char name, 500-char assumptions, 40-char servingUnit)
            // succeed on both structured and text JSON paths
            gateway.structuredSupported = true
            gateway.structuredResult = NanoParsedMealResult(
                items = List(25) { idx ->
                    if (idx == 0) {
                        validNanoItem(idx).copy(
                            name = "N".repeat(200),
                            assumptions = "A".repeat(500),
                            servingUnit = "U".repeat(40),
                        )
                    } else {
                        validNanoItem(idx)
                    }
                },
            )
            val boundaryStructured = client.estimateMeal(prompt = "Large banquet")
            assertTrue(boundaryStructured is NanoEstimateResult.Success)
            assertTrue((boundaryStructured as NanoEstimateResult.Success).usedStructuredOutput)
            assertEquals(25, boundaryStructured.result.items.size)

            gateway.structuredSupported = false
            val boundaryTextItems = (1..25).joinToString(",") { idx ->
                val name = if (idx == 1) "N".repeat(200) else "Item $idx"
                val assumptions = if (idx == 1) "A".repeat(500) else "ok"
                val unit = if (idx == 1) "U".repeat(40) else "serving"
                """{"name":"$name","estimatedGrams":100,"kcal":120,"proteinG":5,"carbsG":15,"fatG":4,"servingQuantity":1,"servingUnit":"$unit","assumptions":"$assumptions","confidence":"HIGH"}"""
            }
            gateway.textResponse = """{"items":[$boundaryTextItems]}"""
            val boundaryText = client.estimateMeal(prompt = "Large banquet")
            assertTrue("Expected boundary text payload to succeed, got $boundaryText", boundaryText is NanoEstimateResult.Success)
            assertFalse((boundaryText as NanoEstimateResult.Success).usedStructuredOutput)
            assertEquals(25, boundaryText.result.items.size)

            // 2. Isolated MAX_NANO_TEXT_RESPONSE_CHARS (65,536) boundary using otherwise-valid JSON + padding
            val validShortJson =
                """{"items":[{"name":"Toast","estimatedGrams":60,"kcal":160,"proteinG":5,"carbsG":30,"fatG":2,"assumptions":"ok","confidence":"HIGH"}]}"""
            val exactMaxText = " ".repeat(GeminiNanoClient.MAX_NANO_TEXT_RESPONSE_CHARS - validShortJson.length) + validShortJson
            assertEquals(GeminiNanoClient.MAX_NANO_TEXT_RESPONSE_CHARS, exactMaxText.length)
            gateway.textResponse = exactMaxText
            val exactMaxRes = client.estimateMeal(prompt = "Meal")
            assertTrue("Expected exact 65,536-char text response to succeed, got $exactMaxRes", exactMaxRes is NanoEstimateResult.Success)
            assertEquals("Toast", (exactMaxRes as NanoEstimateResult.Success).result.items.single().name)

            val overMaxText = " ".repeat(GeminiNanoClient.MAX_NANO_TEXT_RESPONSE_CHARS + 1 - validShortJson.length) + validShortJson
            assertEquals(GeminiNanoClient.MAX_NANO_TEXT_RESPONSE_CHARS + 1, overMaxText.length)
            gateway.textResponse = overMaxText
            val overMaxRes = client.estimateMeal(prompt = "Meal")
            assertTrue("Expected 65,537-char text response to fail", overMaxRes is NanoEstimateResult.Failure)
            assertTrue(
                "Expected size cap failure message, got '${(overMaxRes as NanoEstimateResult.Failure).message}'",
                overMaxRes.message.contains("maximum allowed size", ignoreCase = true),
            )

            // 3. Oversized text JSON payloads fail validation with specific reason messages
            val oversizedTextCases = listOf(
                // 26 items (> 25)
                """{"items":[${(1..26).joinToString(",") { """{"name":"Item $it","estimatedGrams":50,"kcal":60,"proteinG":2,"carbsG":8,"fatG":2,"assumptions":"ok","confidence":"HIGH"}""" }}]}""" to "too many food items",
                // 201-char name (> 200)
                """{"items":[{"name":"${"N".repeat(201)}","estimatedGrams":100,"kcal":100,"proteinG":5,"carbsG":10,"fatG":2,"assumptions":"ok","confidence":"HIGH"}]}""" to "invalid name",
                // 501-char assumptions (> 500)
                """{"items":[{"name":"Toast","estimatedGrams":60,"kcal":160,"proteinG":5,"carbsG":30,"fatG":2,"assumptions":"${"A".repeat(501)}","confidence":"HIGH"}]}""" to "invalid assumptions",
                // 41-char servingUnit (> 40)
                """{"items":[{"name":"Toast","estimatedGrams":60,"kcal":160,"proteinG":5,"carbsG":30,"fatG":2,"servingQuantity":1,"servingUnit":"${"U".repeat(41)}","assumptions":"ok","confidence":"HIGH"}]}""" to "invalid serving unit",
            )
            for ((payload, expectedFragment) in oversizedTextCases) {
                gateway.textResponse = payload
                val res = client.estimateMeal(prompt = "Meal")
                assertTrue("Expected Failure for oversized text payload ($expectedFragment)", res is NanoEstimateResult.Failure)
                assertTrue(
                    "Expected '$expectedFragment' in '${(res as NanoEstimateResult.Failure).message}'",
                    res.message.contains(expectedFragment, ignoreCase = true),
                )
            }

            // 4. Structured path rejecting oversized item count/strings falls back to text
            gateway.structuredSupported = true
            gateway.textResponse = ""
            val oversizedStructured = listOf(
                NanoParsedMealResult(items = List(26) { validNanoItem(it) }),
                NanoParsedMealResult(items = listOf(validNanoItem().copy(name = "N".repeat(201)))),
                NanoParsedMealResult(items = listOf(validNanoItem().copy(assumptions = "A".repeat(501)))),
                NanoParsedMealResult(items = listOf(validNanoItem().copy(servingUnit = "U".repeat(41)))),
            )
            for (badStructured in oversizedStructured) {
                val textCallsBefore = gateway.textCalls.get()
                gateway.structuredResult = badStructured
                val res = client.estimateMeal(prompt = "Meal")
                assertTrue("Expected Failure for oversized structured result with empty text fallback", res is NanoEstimateResult.Failure)
                assertEquals(
                    "Oversized structured result must fall back to text generation",
                    textCallsBefore + 1,
                    gateway.textCalls.get(),
                )
            }

            // Valid text fallback recovers cleanly after an oversized structured result is rejected
            val recoveryTextCallsBefore = gateway.textCalls.get()
            gateway.structuredResult = NanoParsedMealResult(items = List(26) { validNanoItem(it) })
            gateway.textResponse = validShortJson
            val recovered = client.estimateMeal(prompt = "Meal")
            assertTrue("Expected valid text fallback to succeed, got $recovered", recovered is NanoEstimateResult.Success)
            assertFalse((recovered as NanoEstimateResult.Success).usedStructuredOutput)
            assertEquals("Toast", recovered.result.items.single().name)
            assertEquals(recoveryTextCallsBefore + 1, gateway.textCalls.get())
        } finally {
            client.close()
        }
    }

    @Test
    fun estimateMeal_textJsonFallback_parsesFencesBalancedJson_andEnforcesValidationGuards() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.AVAILABLE
            structuredSupported = false
        }
        val client = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = dispatcher,
        )

        try {
            // extractFirstBalancedJsonObject edge cases
            assertNull(GeminiNanoClient.extractFirstBalancedJsonObject("no braces here"))
            assertNull(GeminiNanoClient.extractFirstBalancedJsonObject("{\"unclosed\": 1"))
            assertNull(GeminiNanoClient.extractFirstBalancedJsonObject("} {\"a\":1")) // starts closing before opening, wait check below
            assertEquals(
                "{\"a\":\"{escaped \\\"quote\\\"}\"}",
                GeminiNanoClient.extractFirstBalancedJsonObject("prefix {\"a\":\"{escaped \\\"quote\\\"}\"} {\"b\":2}"),
            )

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

            // 2. Rejects empty, invalid grams, negative macro, blank name, huge > 1e9 values, and invalid servingQuantity/servingUnit
            val invalidPayloads = listOf(
                "   ",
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
    fun foregroundGuard_rejectsBackgroundedCalls_andCloseResetsToDownloadableAndAllowsRestart() = runBlocking {
        var inForeground = false
        val downloadGate = CompletableDeferred<Unit>()
        val downloadAttempt = AtomicInteger(0)
        val gateway = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            downloadFlowFactory = {
                flow {
                    val attempt = downloadAttempt.incrementAndGet()
                    emit(NanoDownloadEvent.Started(bytesToDownload = 5_000_000L))
                    if (attempt == 1) {
                        downloadGate.await()
                    }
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
            ioDispatcher = kotlinx.coroutines.Dispatchers.IO,
        )

        try {
            // Backgrounded inference rejected before touching gateway
            val bgResult = client.estimateMeal(prompt = "Toast")
            assertTrue(bgResult is NanoEstimateResult.Failure)
            assertFalse((bgResult as NanoEstimateResult.Failure).isUnavailable)
            assertEquals(0, factoryCalls.get())

            // Start a download, then close() -> gateway closed, downloadScope cancelled, state reset to Downloadable
            inForeground = true
            val downloadScopeField = GeminiNanoClient::class.java.getDeclaredField("downloadScope")
            downloadScopeField.isAccessible = true
            client.startDownload()
            client.awaitAvailability { it is NanoAvailabilityState.Downloading }
            val firstDownloadScope = downloadScopeField.get(client) as CoroutineScope
            assertTrue(firstDownloadScope.isActive)
            client.close()

            assertEquals(1, gateway.closeCalls.get())
            assertEquals(NanoAvailabilityState.Downloadable, client.availabilityState.value)
            assertFalse(
                "Expected internal downloadScope to be cancelled after close()",
                firstDownloadScope.isActive,
            )

            // Subsequent download after close() restarts cleanly on a fresh scope and completes to Available
            client.startDownload()
            val restarted = client.awaitAvailability { it is NanoAvailabilityState.Available }
            assertEquals(NanoAvailabilityState.Available, restarted)
            assertEquals(2, downloadAttempt.get())

            // Closing again cancels the newly created internal downloadScope as well
            val secondDownloadScope = downloadScopeField.get(client) as CoroutineScope
            assertTrue(secondDownloadScope.isActive)
            client.close()
            assertFalse(
                "Expected internal downloadScope to be cancelled after close()",
                secondDownloadScope.isActive,
            )
        } finally {
            downloadGate.cancel()
            client.close()
        }

        // Also verify image-only prompt succeeds when foregrounded & AVAILABLE
        val gateway2 = FakeNanoPromptGateway().apply {
            statusToReturn = NanoFeatureStatus.AVAILABLE
            structuredSupported = false
            textResponse = """{"items":[{"name":"Salad","estimatedGrams":200,"kcal":180,"proteinG":5,"carbsG":12,"fatG":11}]}"""
        }
        val client2 = GeminiNanoClient(
            gatewayFactory = { gateway2 },
            isAppInForeground = { true },
            ioDispatcher = kotlinx.coroutines.Dispatchers.IO,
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
