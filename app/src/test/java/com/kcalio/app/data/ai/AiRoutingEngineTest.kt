package com.kcalio.app.data.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.domain.model.AiEstimateOutcome
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.google.mlkit.genai.common.GenAiException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

class AiRoutingEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun autoMode_onlineAndConfigured_usesCloudByokWithoutNano() = runBlocking {
        var capturedRequestBody = ""
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { request ->
                capturedRequestBody = readOutgoingBody(request.body)
                respond(
                    content = successCloudEnvelope("Avocado Toast", 320.0),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            harness.preferencesStore.selectPresetModel(GeminiModelPreset.GEMINI_3_6_FLASH)
            harness.preferencesStore.setGoogleSearchGroundingEnabled(true)

            val outcome = harness.engine.estimateMeal("Avocado toast")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.CLOUD_BYOK, success.engineUsed)
            assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH.modelId, success.modelId)
            assertTrue(success.groundingUsed)
            assertNull(success.fallbackReason)
            assertEquals("Avocado Toast", success.result.items.single().name)
            assertTrue(
                "Expected google_search tool in outbound cloud request body",
                capturedRequestBody.contains("google_search"),
            )

            assertEquals(1, harness.cloudRequestCount.get())
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.gateway.textCalls.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun estimateMeal_blankPromptAndNullImage_failsWithoutCallingCloudOrNano() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("Cloud must not be called for empty input") },
        )
        try {
            for (mode in listOf(AiRoutingMode.AUTO, AiRoutingMode.BYOK_ONLY, AiRoutingMode.NANO_ONLY)) {
                harness.preferencesStore.setAiRoutingMode(mode)
                val outcome = harness.engine.estimateMeal(prompt = "   ", imageUri = "   ")
                assertTrue("[$mode] Expected Failure, got $outcome", outcome is AiEstimateOutcome.Failure)
                val failure = outcome as AiEstimateOutcome.Failure
                assertFalse(failure.requiresSettingsAction)
                assertTrue(failure.suggestManualEntry)
            }
            assertEquals(0, harness.cloudRequestCount.get())
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.gateway.textCalls.get())
            assertEquals(0, withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first().totalCount })
            assertEquals(0, withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first().totalCount })
        } finally {
            harness.close()
        }
    }

    @Test
    fun autoMode_imageOnlyPrompt_sendsImageToCloudAndSucceeds() = runBlocking {
        var capturedBody = ""
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { request ->
                capturedBody = readOutgoingBody(request.body)
                respond(
                    content = successCloudEnvelope("Poke Bowl", 540.0),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val outcome = harness.engine.estimateMeal(prompt = "   ", imageUri = "content://photo/meal.jpg")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.CLOUD_BYOK, success.engineUsed)
            assertEquals("Poke Bowl", success.result.items.single().name)
            assertEquals(1, harness.cloudRequestCount.get())
            assertTrue(capturedBody.contains("inlineData"))
            assertEquals(0, harness.gateway.structuredCalls.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun imagePreprocessorErrorsAndCancellation_behaveProperlyAcrossCloudAndNanoPaths() = runBlocking {
        // 1. AUTO cloud imagePreprocessor error -> Failure without cloud/nano/usage calls
        val cloudErrorHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("Cloud must not be called when image prep fails") },
            cloudImageHandler = { throw ImagePreprocessingException("Corrupt JPEG") },
        )
        try {
            val outcome = cloudErrorHarness.engine.estimateMeal("Lunch", imageUri = "content://photo/bad")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            assertEquals("Corrupt JPEG", (outcome as AiEstimateOutcome.Failure).message)
            assertTrue(outcome.suggestManualEntry)
            assertEquals(0, cloudErrorHarness.cloudRequestCount.get())
            assertEquals(0, cloudErrorHarness.gateway.structuredCalls.get())
            assertEquals(0, withTimeout(5.seconds) { cloudErrorHarness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first().totalCount })
        } finally {
            cloudErrorHarness.close()
        }

        // 2. AUTO cloud imagePreprocessor CancellationException -> rethrows
        val cloudCancelHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("unreachable") },
            cloudImageHandler = { throw CancellationException("Cancelled prep") },
        )
        try {
            try {
                cloudCancelHarness.engine.estimateMeal("Lunch", imageUri = "content://photo/cancel")
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
                // Expected
            }
        } finally {
            cloudCancelHarness.close()
        }

        // 3. BYOK_ONLY cloud imagePreprocessor error -> Failure without cloud/usage calls
        val byokErrorHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("unreachable") },
            cloudImageHandler = { throw IOException("Disk read failed") },
        )
        try {
            byokErrorHarness.preferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            val outcome = byokErrorHarness.engine.estimateMeal("Lunch", imageUri = "content://photo/io")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            assertEquals("Disk read failed", (outcome as AiEstimateOutcome.Failure).message)
            assertEquals(0, byokErrorHarness.cloudRequestCount.get())
        } finally {
            byokErrorHarness.close()
        }

        // 4. Nano imagePreprocessor error in AUTO offline fallback -> preserves fallbackReason
        val nanoErrorHarness = createHarness(
            initialOnline = false,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("unreachable") },
            nanoImageHandler = { throw ImagePreprocessingException("Cannot decode photo") },
        )
        try {
            val outcome = nanoErrorHarness.engine.estimateMeal("Lunch", imageUri = "content://photo/bad")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            val failure = outcome as AiEstimateOutcome.Failure
            assertEquals("Cannot decode photo", failure.message)
            assertEquals(AiFallbackReason.OFFLINE, failure.fallbackReason)
            assertEquals(0, nanoErrorHarness.gateway.structuredCalls.get())
        } finally {
            nanoErrorHarness.close()
        }

        // 5. Nano imagePreprocessor CancellationException -> rethrows
        val nanoCancelHarness = createHarness(
            initialOnline = false,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("unreachable") },
            nanoImageHandler = { throw CancellationException("Cancelled nano prep") },
        )
        try {
            try {
                nanoCancelHarness.engine.estimateMeal("Lunch", imageUri = "content://photo/cancel")
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
                // Expected
            }
        } finally {
            nanoCancelHarness.close()
        }
    }

    @Test
    fun autoMode_offlineAndMissingKey_fallBackToNanoWithoutNetworkCalls() = runBlocking {
        // 1. Offline -> OFFLINE
        val offlineHarness = createHarness(
            initialOnline = false,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("Network must not be called while offline") },
        )
        try {
            val outcome = offlineHarness.engine.estimateMeal("Turkey wrap", imageUri = "content://photo/1")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, success.engineUsed)
            assertEquals(AiFallbackReason.OFFLINE, success.fallbackReason)
            assertEquals(GeminiNanoClient.MODEL_ID, success.modelId)
            assertFalse(success.groundingUsed)
            assertEquals(0, offlineHarness.cloudRequestCount.get())
            assertEquals(1, offlineHarness.nanoImagesClosed.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                withTimeout(5.seconds) { offlineHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            offlineHarness.close()
        }

        // 2. Online + missing key -> MISSING_API_KEY
        val missingKeyHarness = createHarness(
            initialOnline = true,
            initialApiKey = null,
            cloudHandler = { error("Network must not be called when API key is missing") },
        )
        try {
            val outcome = missingKeyHarness.engine.estimateMeal("Yogurt bowl")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, success.engineUsed)
            assertEquals(AiFallbackReason.MISSING_API_KEY, success.fallbackReason)
            assertEquals(0, missingKeyHarness.cloudRequestCount.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                withTimeout(5.seconds) { missingKeyHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            missingKeyHarness.close()
        }
    }

    @Test
    fun autoMode_transientCloudErrors_429_5xx_andTimeoutOrIo_fallBackToNano() = runBlocking {
        data class CloudFailureCase(
            val label: String,
            val expectedReason: AiFallbackReason,
            val responder: suspend io.ktor.client.engine.mock.MockRequestHandleScope.() -> io.ktor.client.request.HttpResponseData,
        )

        val cases = listOf(
            CloudFailureCase(
                label = "HTTP 429",
                expectedReason = AiFallbackReason.RATE_LIMITED_429,
                responder = {
                    respond(
                        content = """{"error":{"code":429,"message":"Rate limit exceeded"}}""",
                        status = HttpStatusCode.TooManyRequests,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
            CloudFailureCase(
                label = "HTTP 503",
                expectedReason = AiFallbackReason.SERVER_ERROR_5XX,
                responder = {
                    respond(
                        content = """{"error":{"code":503,"message":"Service unavailable"}}""",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
            CloudFailureCase(
                label = "ConnectTimeout",
                expectedReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                responder = {
                    throw ConnectTimeoutException("Timed out connecting to Gemini")
                },
            ),
            CloudFailureCase(
                label = "IOException",
                expectedReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                responder = {
                    throw IOException("Connection reset by peer")
                },
            ),
        )

        for (case in cases) {
            val harness = createHarness(
                initialOnline = true,
                initialApiKey = "AIzaValidCloudKey123",
                cloudHandler = { case.responder(this) },
            )
            try {
                val outcome = harness.engine.estimateMeal("Chicken salad")
                assertTrue("[${case.label}] Expected Success, got $outcome", outcome is AiEstimateOutcome.Success)
                val success = outcome as AiEstimateOutcome.Success
                assertEquals("[${case.label}]", AiSource.ON_DEVICE_NANO, success.engineUsed)
                assertEquals("[${case.label}]", case.expectedReason, success.fallbackReason)
                assertEquals(
                    "[${case.label}] CLOUD_BYOK failure logged",
                    AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                    withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
                )
                assertEquals(
                    "[${case.label}] ON_DEVICE_NANO success logged",
                    AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                    withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
                )
            } finally {
                harness.close()
            }
        }
    }

    @Test
    fun autoMode_nonFallbackCloudErrors_badRequestAndMalformedResponse_doNotCallNano() = runBlocking {
        // 1. HTTP 400 BadRequest
        val badReqHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = {
                respond(
                    content = """{"error":{"code":400,"message":"Bad request payload"}}""",
                    status = HttpStatusCode.BadRequest,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val outcome = badReqHarness.engine.estimateMeal("Soup")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            val failure = outcome as AiEstimateOutcome.Failure
            assertEquals("Bad request payload", failure.message)
            assertFalse(failure.requiresSettingsAction)
            assertTrue(failure.suggestManualEntry)
            assertNull(failure.fallbackReason)
            assertEquals(0, badReqHarness.gateway.structuredCalls.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                withTimeout(5.seconds) { badReqHarness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                withTimeout(5.seconds) { badReqHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            badReqHarness.close()
        }

        // 2. MalformedResponse
        val malformedHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = {
                respond(
                    content = """{"candidates":[{"content":{"parts":[{"text":"not-json"}]}}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            val outcome = malformedHarness.engine.estimateMeal("Soup")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            assertNull((outcome as AiEstimateOutcome.Failure).fallbackReason)
            assertEquals(0, malformedHarness.gateway.structuredCalls.get())
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                withTimeout(5.seconds) { malformedHarness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
        } finally {
            malformedHarness.close()
        }
    }

    @Test
    fun autoMode_failoverToNano_unavailableAndFailure_preserveFallbackReasonAndUsageCounts() = runBlocking {
        // 1. 429 -> Nano DOWNLOADABLE (Unavailable) => requiresSettingsAction=true, zero Nano usage recorded
        val unavailableHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = {
                respond(
                    content = """{"error":{"code":429,"message":"Rate limit reached"}}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            unavailableHarness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            val outcome = unavailableHarness.engine.estimateMeal("Rice bowl")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            val failure = outcome as AiEstimateOutcome.Failure
            assertEquals(AiFallbackReason.RATE_LIMITED_429, failure.fallbackReason)
            assertTrue(failure.requiresSettingsAction)
            assertTrue(failure.suggestManualEntry)
            assertTrue(failure.message.contains("Rate limit reached"))
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                withTimeout(5.seconds) { unavailableHarness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                withTimeout(5.seconds) { unavailableHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            unavailableHarness.close()
        }

        // 2. 503 -> Nano inference Failure => records Nano failure and combines error message
        val failureHarness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = {
                respond(
                    content = """{"error":{"code":503,"message":"Backend overloaded"}}""",
                    status = HttpStatusCode.ServiceUnavailable,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            failureHarness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            failureHarness.gateway.structuredException = GenAiException(
                "Nano busy",
                null,
                GenAiException.ErrorCode.BUSY,
            )
            val outcome = failureHarness.engine.estimateMeal("Rice bowl")
            assertTrue(outcome is AiEstimateOutcome.Failure)
            val failure = outcome as AiEstimateOutcome.Failure
            assertEquals(AiFallbackReason.SERVER_ERROR_5XX, failure.fallbackReason)
            assertFalse(failure.requiresSettingsAction)
            assertTrue(failure.suggestManualEntry)
            assertTrue(failure.message.contains("Backend overloaded"))
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                withTimeout(5.seconds) { failureHarness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
            assertEquals(
                AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                withTimeout(5.seconds) { failureHarness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            failureHarness.close()
        }
    }

    @Test
    fun autoMode_unauthorized401And403_doesNotAutoFallback_andExplicitFallbackLogsSeparately() = runBlocking {
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden)) {
            val harness = createHarness(
                initialOnline = true,
                initialApiKey = "AIzaBadKey999",
                cloudHandler = {
                    respond(
                        content = """{"error":{"code":${status.value},"message":"Invalid API key"}}""",
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            )
            try {
                harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
                val outcome = harness.engine.estimateMeal("Oatmeal")
                assertTrue(outcome is AiEstimateOutcome.UnauthorizedKeyError)
                val unauth = outcome as AiEstimateOutcome.UnauthorizedKeyError
                assertEquals(status.value, unauth.statusCode)
                assertTrue(unauth.canFallbackToNano)

                // Must NOT automatically invoke Nano inference on 401/403
                assertEquals(0, harness.gateway.structuredCalls.get())
                assertEquals(0, harness.gateway.textCalls.get())
                assertEquals(
                    AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                    withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
                )
                assertEquals(
                    AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                    withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
                )

                // Explicit user tap invokes Nano and logs ON_DEVICE_NANO separately
                val explicitOutcome = harness.engine.estimateWithExplicitNanoFallback("Oatmeal")
                assertTrue(explicitOutcome is AiEstimateOutcome.Success)
                val explicitSuccess = explicitOutcome as AiEstimateOutcome.Success
                assertEquals(AiSource.ON_DEVICE_NANO, explicitSuccess.engineUsed)
                assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, explicitSuccess.fallbackReason)
                assertEquals(
                    AiUsageSummary(totalCount = 1, successCount = 0, failureCount = 1),
                    withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
                )
                assertEquals(
                    AiUsageSummary(totalCount = 1, successCount = 1, failureCount = 0),
                    withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
                )

                // When Nano is UNAVAILABLE, canFallbackToNano == false
                harness.gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
                val unauthUnavailable = harness.engine.estimateMeal("Oatmeal") as AiEstimateOutcome.UnauthorizedKeyError
                assertFalse(unauthUnavailable.canFallbackToNano)

                // When Nano is DOWNLOADABLE, canFallbackToNano == false (not ready for immediate fallback)
                harness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
                val unauthDownloadable = harness.engine.estimateMeal("Oatmeal") as AiEstimateOutcome.UnauthorizedKeyError
                assertFalse(unauthDownloadable.canFallbackToNano)
            } finally {
                harness.close()
            }
        }
    }

    @Test
    fun estimateWithExplicitNanoFallback_coversEmptyInputImageAndNanoErrorPaths() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("Explicit Nano fallback must never call cloud") },
        )
        try {
            // 1. Blank prompt + null image -> Failure without invoking Nano
            val emptyOutcome = harness.engine.estimateWithExplicitNanoFallback("  ", null)
            assertTrue(emptyOutcome is AiEstimateOutcome.Failure)
            assertEquals(0, harness.gateway.structuredCalls.get())

            // 2. Non-null image -> passes NanoMealImage and closes it cleanly
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            val imageOutcome = harness.engine.estimateWithExplicitNanoFallback("   ", "content://photo/2")
            assertTrue(imageOutcome is AiEstimateOutcome.Success)
            val imageSuccess = imageOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, imageSuccess.engineUsed)
            assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, imageSuccess.fallbackReason)
            assertEquals(1, harness.nanoImagesClosed.get())

            // 3. Nano failure -> returns Failure with EXPLICIT_USER_AFTER_UNAUTHORIZED and records Nano failure
            harness.gateway.structuredException = GenAiException("Busy", null, GenAiException.ErrorCode.BUSY)
            val errorOutcome = harness.engine.estimateWithExplicitNanoFallback("Soup")
            assertTrue(errorOutcome is AiEstimateOutcome.Failure)
            assertEquals(
                AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED,
                (errorOutcome as AiEstimateOutcome.Failure).fallbackReason,
            )
            assertEquals(0, harness.cloudRequestCount.get())
            assertEquals(
                AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun byokOnlyMode_neverCallsNano_andHandlesSuccess429_5xx_networkAnd401() = runBlocking {
        var responder: suspend io.ktor.client.engine.mock.MockRequestHandleScope.() -> io.ktor.client.request.HttpResponseData = {
            respond(
                content = successCloudEnvelope("Steak", 450.0),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val harness = createHarness(
            initialOnline = false,
            initialApiKey = null,
            cloudHandler = { responder(this) },
        )
        try {
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            harness.preferencesStore.selectPresetModel(GeminiModelPreset.GEMINI_3_5_FLASH_LITE)
            harness.preferencesStore.setGoogleSearchGroundingEnabled(true)
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE

            // 1. Missing key -> Failure requiring Settings, zero Nano calls
            val missingOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(missingOutcome is AiEstimateOutcome.Failure)
            assertTrue((missingOutcome as AiEstimateOutcome.Failure).requiresSettingsAction)
            assertEquals(0, harness.gateway.structuredCalls.get())

            // 2. Offline with key -> Failure without Nano
            harness.apiKeyStore.saveApiKey("AIzaKey12345")
            val offlineOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(offlineOutcome is AiEstimateOutcome.Failure)
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.cloudRequestCount.get())

            // 3. Online + Success -> CLOUD_BYOK with modelId and groundingUsed
            harness.networkMonitor.setOnline(true)
            val successOutcome = harness.engine.estimateMeal("Steak")
            assertTrue(successOutcome is AiEstimateOutcome.Success)
            val success = successOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.CLOUD_BYOK, success.engineUsed)
            assertEquals(GeminiModelPreset.GEMINI_3_5_FLASH_LITE.modelId, success.modelId)
            assertTrue(success.groundingUsed)
            assertNull(success.fallbackReason)

            // 4. Online + 429 -> Failure (never falls back to Nano)
            responder = {
                respond(
                    content = """{"error":{"code":429,"message":"Too many requests"}}""",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val rateLimited = harness.engine.estimateMeal("Steak")
            assertTrue(rateLimited is AiEstimateOutcome.Failure)
            assertFalse((rateLimited as AiEstimateOutcome.Failure).requiresSettingsAction)
            assertTrue(rateLimited.suggestManualEntry)

            // 5. Online + 5xx -> Failure (never falls back to Nano)
            responder = {
                respond(
                    content = """{"error":{"code":500,"message":"Internal error"}}""",
                    status = HttpStatusCode.InternalServerError,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val serverError = harness.engine.estimateMeal("Steak")
            assertTrue(serverError is AiEstimateOutcome.Failure)

            // 6. Online + Network IOException -> Failure (never falls back to Nano)
            responder = { throw IOException("Socket closed") }
            val networkError = harness.engine.estimateMeal("Steak")
            assertTrue(networkError is AiEstimateOutcome.Failure)

            // 7. Online + 401 -> UnauthorizedKeyError with canFallbackToNano = false
            responder = {
                respond(
                    content = """{"error":{"code":401,"message":"Invalid API key"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val unauthOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(unauthOutcome is AiEstimateOutcome.UnauthorizedKeyError)
            assertFalse((unauthOutcome as AiEstimateOutcome.UnauthorizedKeyError).canFallbackToNano)

            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(
                AiUsageSummary(totalCount = 5, successCount = 1, failureCount = 4),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
            assertEquals(
                AiUsageSummary(totalCount = 0, successCount = 0, failureCount = 0),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun nanoOnlyMode_makesZeroNetworkCalls_andHandlesUnavailableDownloadingAndFailure() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("BYOK network must NEVER be called in NANO_ONLY mode") },
        )
        try {
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)

            // 1. AVAILABLE -> runs Nano cleanly
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            val successOutcome = harness.engine.estimateMeal("Grilled salmon")
            assertTrue(successOutcome is AiEstimateOutcome.Success)
            assertEquals(AiSource.ON_DEVICE_NANO, (successOutcome as AiEstimateOutcome.Success).engineUsed)
            assertNull(successOutcome.fallbackReason)
            assertEquals(0, harness.cloudRequestCount.get())

            // 2. UNAVAILABLE -> degrades to Failure(suggestManualEntry = true) without logging failed inference
            harness.gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
            val unavailableOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertTrue(unavailableOutcome.suggestManualEntry)
            assertFalse(unavailableOutcome.requiresSettingsAction)

            // 3. DOWNLOADABLE -> sets requiresSettingsAction = true without logging failed inference
            harness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            val downloadableOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertTrue(downloadableOutcome.requiresSettingsAction)
            assertTrue(downloadableOutcome.suggestManualEntry)

            // 4. DOWNLOADING -> requiresSettingsAction = false, suggestManualEntry = true, no failed usage log
            harness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADING
            val downloadingOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertFalse(downloadingOutcome.requiresSettingsAction)
            assertTrue(downloadingOutcome.suggestManualEntry)

            // 5. AVAILABLE + inference Failure -> logs ON_DEVICE_NANO failure
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            harness.gateway.structuredException = GenAiException("Quota hit", null, GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED)
            val failureOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertTrue(failureOutcome.suggestManualEntry)
            assertFalse(failureOutcome.requiresSettingsAction)

            assertEquals(0, harness.cloudRequestCount.get())
            assertEquals(
                AiUsageSummary(totalCount = 2, successCount = 1, failureCount = 1),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun disabledMode_makesZeroAiOrUsageLogCalls() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaValidCloudKey123",
            cloudHandler = { error("BYOK network must NEVER be called in DISABLED mode") },
        )
        try {
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.DISABLED)

            val outcome = harness.engine.estimateMeal("Pizza")
            assertTrue(outcome is AiEstimateOutcome.Disabled)

            val explicitOutcome = harness.engine.estimateWithExplicitNanoFallback("Pizza")
            assertTrue(explicitOutcome is AiEstimateOutcome.Disabled)

            assertEquals(0, harness.cloudRequestCount.get())
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.gateway.textCalls.get())
            assertEquals(
                AiUsageSummary(0, 0, 0),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.CLOUD_BYOK).first() },
            )
            assertEquals(
                AiUsageSummary(0, 0, 0),
                withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first() },
            )
        } finally {
            harness.close()
        }
    }

    private fun readOutgoingBody(content: OutgoingContent): String =
        when (content) {
            is TextContent -> content.text
            is OutgoingContent.ByteArrayContent -> content.bytes().decodeToString()
            else -> ""
        }

    private fun successCloudEnvelope(name: String, kcal: Double): String =
        """
        {
          "candidates": [{
            "content": {
              "parts": [{
                "text": "{\"items\":[{\"name\":\"$name\",\"estimatedGrams\":150.0,\"kcal\":$kcal,\"proteinG\":14.0,\"carbsG\":30.0,\"fatG\":14.0,\"assumptions\":\"1 serving\",\"confidence\":\"HIGH\"}]}"
              }]
            }
          }]
        }
        """.trimIndent()

    private class FakeNetworkMonitor(initialOnline: Boolean) : NetworkMonitor {
        private val _isOnline = MutableStateFlow(initialOnline)
        override val isOnline: StateFlow<Boolean> = _isOnline
        fun setOnline(online: Boolean) {
            _isOnline.value = online
        }
    }

    private class FakeApiKeyStore(initialKey: String?) : ApiKeyStore {
        private var key: String? = initialKey
        private val _status = MutableStateFlow(
            ApiKeyStatus(
                isConfigured = !initialKey.isNullOrBlank(),
                maskedPreview = initialKey?.let { "••••${it.takeLast(4)}" },
            ),
        )
        override val status: Flow<ApiKeyStatus> = _status
        override suspend fun getApiKey(): String? = key
        override suspend fun hasApiKey(): Boolean = !key.isNullOrBlank()
        override suspend fun saveApiKey(rawKey: String) {
            key = rawKey.trim()
            _status.value = ApiKeyStatus(isConfigured = true, maskedPreview = "••••${key!!.takeLast(4)}")
        }
        override suspend fun clearApiKey() {
            key = null
            _status.value = ApiKeyStatus()
        }
    }

    private class FakeNanoGateway : NanoPromptGateway {
        var statusToReturn: NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
        var structuredException: Throwable? = null
        val structuredCalls = AtomicInteger(0)
        val textCalls = AtomicInteger(0)

        override suspend fun checkStatus(): NanoFeatureStatus = statusToReturn
        override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
        override suspend fun warmup() = Unit
        override suspend fun supportsStructuredOutput(): Boolean = true
        override suspend fun generateStructuredMeal(
            prompt: String,
            image: NanoMealImage?,
        ): NanoParsedMealResult {
            structuredCalls.incrementAndGet()
            structuredException?.let { throw it }
            return NanoParsedMealResult(
                items = listOf(
                    NanoParsedFoodItem(
                        name = "Nano Meal Estimate",
                        estimatedGrams = 175.0,
                        kcal = 280.0,
                        proteinG = 18.0,
                        carbsG = 28.0,
                        fatG = 9.0,
                        assumptions = "Estimated on-device",
                        confidence = "MEDIUM",
                    ),
                ),
            )
        }

        override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String {
            textCalls.incrementAndGet()
            return "{}"
        }

        override fun close() = Unit
    }

    private inner class TestHarness(
        val userDatabase: UserDatabase,
        val usageRepository: RoomAiUsageRepository,
        val networkMonitor: FakeNetworkMonitor,
        val apiKeyStore: FakeApiKeyStore,
        val preferencesStore: UserPreferencesStore,
        val gateway: FakeNanoGateway,
        val nanoClient: GeminiNanoClient,
        val cloudClient: ByokGeminiRestClient,
        val engine: AiRoutingEngine,
        val prefsScope: CoroutineScope,
        val cloudRequestCount: AtomicInteger,
        val nanoImagesClosed: AtomicInteger,
    ) {
        suspend fun close() {
            nanoClient.close()
            cloudClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDatabase.close()
        }
    }

    private fun createHarness(
        initialOnline: Boolean,
        initialApiKey: String?,
        cloudHandler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData,
        cloudImageHandler: suspend (String) -> EncodedMealImage = {
            EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
        },
        nanoImageHandler: suspend (String) -> Unit = {},
    ): TestHarness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val usageRepo = RoomAiUsageRepository(userDb, nowEpochMs = { 1_735_400_000_000L })
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "routing_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val networkMonitor = FakeNetworkMonitor(initialOnline)
        val apiKeyStore = FakeApiKeyStore(initialApiKey)
        val gateway = FakeNanoGateway()
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val cloudRequestCount = AtomicInteger(0)
        val cloudClient = ByokGeminiRestClient(
            engine = MockEngine { request ->
                cloudRequestCount.incrementAndGet()
                cloudHandler(request)
            },
        )
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage =
                cloudImageHandler(uriString)
        }
        val nanoImagesClosed = AtomicInteger(0)
        val nanoImagePreprocessor = object : NanoImagePreprocessor {
            override suspend fun prepareImageForNano(uriString: String): NanoMealImage {
                nanoImageHandler(uriString)
                return object : NanoMealImage {
                    override fun close() {
                        nanoImagesClosed.incrementAndGet()
                    }
                }
            }
        }
        val engine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = imagePreprocessor,
            nanoImagePreprocessor = nanoImagePreprocessor,
            geminiCloudClient = cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )
        return TestHarness(
            userDatabase = userDb,
            usageRepository = usageRepo,
            networkMonitor = networkMonitor,
            apiKeyStore = apiKeyStore,
            preferencesStore = prefsStore,
            gateway = gateway,
            nanoClient = nanoClient,
            cloudClient = cloudClient,
            engine = engine,
            prefsScope = prefsScope,
            cloudRequestCount = cloudRequestCount,
            nanoImagesClosed = nanoImagesClosed,
        )
    }
}
