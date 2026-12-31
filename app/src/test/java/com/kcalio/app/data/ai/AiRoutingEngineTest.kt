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
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiProviderProtocol
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.AiUsageSummary
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.GeminiModelPreset
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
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
import kotlinx.coroutines.flow.map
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
            }
        } finally {
            cloudCancelHarness.close()
        }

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
            }
        } finally {
            nanoCancelHarness.close()
        }
    }

    @Test
    fun autoMode_offlineAndMissingKey_fallBackToNanoWithoutNetworkCalls() = runBlocking {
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
    fun autoMode_transientCloudErrors_429_5xx_529_andTimeoutOrIo_fallBackToNano() = runBlocking {
        data class CloudFailureCase(
            val label: String,
            val preset: AiProviderPreset,
            val expectedReason: AiFallbackReason,
            val responder: suspend io.ktor.client.engine.mock.MockRequestHandleScope.() -> io.ktor.client.request.HttpResponseData,
        )

        val cases = listOf(
            CloudFailureCase(
                label = "HTTP 429",
                preset = AiProviderPreset.GEMINI,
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
                preset = AiProviderPreset.GEMINI,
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
                label = "Anthropic HTTP 529",
                preset = AiProviderPreset.ANTHROPIC,
                expectedReason = AiFallbackReason.SERVER_ERROR_5XX,
                responder = {
                    respond(
                        content = """{"error":{"type":"overloaded_error","message":"Anthropic overloaded"}}""",
                        status = HttpStatusCode(529, "Overloaded"),
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                },
            ),
            CloudFailureCase(
                label = "ConnectTimeout",
                preset = AiProviderPreset.GEMINI,
                expectedReason = AiFallbackReason.TIMEOUT_OR_NETWORK,
                responder = {
                    throw ConnectTimeoutException("Timed out connecting to provider")
                },
            ),
            CloudFailureCase(
                label = "IOException",
                preset = AiProviderPreset.GEMINI,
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
                harness.preferencesStore.selectProviderPreset(case.preset)
                harness.apiKeyStore.saveApiKey(case.preset, "AIzaValidCloudKey123")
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
            failureHarness.gateway.structuredException = NanoGatewayException(
                NanoGatewayErrorReason.BUSY,
                "Nano busy",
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

                harness.gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
                val unauthUnavailable = harness.engine.estimateMeal("Oatmeal") as AiEstimateOutcome.UnauthorizedKeyError
                assertFalse(unauthUnavailable.canFallbackToNano)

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
            val emptyOutcome = harness.engine.estimateWithExplicitNanoFallback("  ", null)
            assertTrue(emptyOutcome is AiEstimateOutcome.Failure)
            assertEquals(0, harness.gateway.structuredCalls.get())

            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            val imageOutcome = harness.engine.estimateWithExplicitNanoFallback("   ", "content://photo/2")
            assertTrue(imageOutcome is AiEstimateOutcome.Success)
            val imageSuccess = imageOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.ON_DEVICE_NANO, imageSuccess.engineUsed)
            assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, imageSuccess.fallbackReason)
            assertEquals(1, harness.nanoImagesClosed.get())

            harness.gateway.structuredException = NanoGatewayException(
                NanoGatewayErrorReason.BUSY,
                "Busy",
            )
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

            val missingOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(missingOutcome is AiEstimateOutcome.Failure)
            assertTrue((missingOutcome as AiEstimateOutcome.Failure).requiresSettingsAction)
            assertEquals(0, harness.gateway.structuredCalls.get())

            harness.apiKeyStore.saveApiKey(AiProviderPreset.GEMINI, "AIzaKey12345")
            val offlineOutcome = harness.engine.estimateMeal("Toast")
            assertTrue(offlineOutcome is AiEstimateOutcome.Failure)
            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.cloudRequestCount.get())

            harness.networkMonitor.setOnline(true)
            val successOutcome = harness.engine.estimateMeal("Steak")
            assertTrue(successOutcome is AiEstimateOutcome.Success)
            val success = successOutcome as AiEstimateOutcome.Success
            assertEquals(AiSource.CLOUD_BYOK, success.engineUsed)
            assertEquals(GeminiModelPreset.GEMINI_3_5_FLASH_LITE.modelId, success.modelId)
            assertTrue(success.groundingUsed)
            assertNull(success.fallbackReason)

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

            responder = {
                respond(
                    content = """{"error":{"code":500,"message":"Internal error"}}""",
                    status = HttpStatusCode.InternalServerError,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            val serverError = harness.engine.estimateMeal("Steak")
            assertTrue(serverError is AiEstimateOutcome.Failure)

            responder = { throw IOException("Socket closed") }
            val networkError = harness.engine.estimateMeal("Steak")
            assertTrue(networkError is AiEstimateOutcome.Failure)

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

            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            val successOutcome = harness.engine.estimateMeal("Grilled salmon")
            assertTrue(successOutcome is AiEstimateOutcome.Success)
            assertEquals(AiSource.ON_DEVICE_NANO, (successOutcome as AiEstimateOutcome.Success).engineUsed)
            assertNull(successOutcome.fallbackReason)
            assertEquals(0, harness.cloudRequestCount.get())

            harness.gateway.statusToReturn = NanoFeatureStatus.UNAVAILABLE
            val unavailableOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertTrue(unavailableOutcome.suggestManualEntry)
            assertFalse(unavailableOutcome.requiresSettingsAction)

            harness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADABLE
            val downloadableOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertTrue(downloadableOutcome.requiresSettingsAction)
            assertTrue(downloadableOutcome.suggestManualEntry)

            harness.gateway.statusToReturn = NanoFeatureStatus.DOWNLOADING
            val downloadingOutcome = harness.engine.estimateMeal("Grilled salmon") as AiEstimateOutcome.Failure
            assertFalse(downloadingOutcome.requiresSettingsAction)
            assertTrue(downloadingOutcome.suggestManualEntry)

            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE
            harness.gateway.structuredException = NanoGatewayException(
                NanoGatewayErrorReason.BATTERY_QUOTA_EXCEEDED,
                "Quota hit",
            )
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

    @Test
    fun fossFlavor_normalizesAutoToByokOnly_andNanoOnlyToDisabled_withoutTouchingNano() = runBlocking {
        var nextStatus = HttpStatusCode.TooManyRequests
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = "AIzaFossKey123",
            onDeviceNanoSupported = false,
            cloudHandler = {
                respond(
                    content = """{"error":{"code":${nextStatus.value},"message":"Cloud error ${nextStatus.value}"}}""",
                    status = nextStatus,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            // 1. AUTO in FOSS normalizes to BYOK_ONLY: 429, 503, 401 never touch Nano
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.AUTO)
            harness.gateway.statusToReturn = NanoFeatureStatus.AVAILABLE

            nextStatus = HttpStatusCode.TooManyRequests
            val rateLimited = harness.engine.estimateMeal("Salad")
            assertTrue(rateLimited is AiEstimateOutcome.Failure)
            assertNull((rateLimited as AiEstimateOutcome.Failure).fallbackReason)

            nextStatus = HttpStatusCode.ServiceUnavailable
            val serverErr = harness.engine.estimateMeal("Salad")
            assertTrue(serverErr is AiEstimateOutcome.Failure)
            assertNull((serverErr as AiEstimateOutcome.Failure).fallbackReason)

            nextStatus = HttpStatusCode.Unauthorized
            val unauth = harness.engine.estimateMeal("Salad")
            assertTrue(unauth is AiEstimateOutcome.UnauthorizedKeyError)
            assertFalse((unauth as AiEstimateOutcome.UnauthorizedKeyError).canFallbackToNano)

            // 2. Explicit Nano fallback in FOSS returns Failure without calling gateway
            val explicit = harness.engine.estimateWithExplicitNanoFallback("Salad")
            assertTrue(explicit is AiEstimateOutcome.Failure)

            // 3. NANO_ONLY in FOSS normalizes to Disabled
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            val nanoOnlyInFoss = harness.engine.estimateMeal("Salad")
            assertTrue(nanoOnlyInFoss is AiEstimateOutcome.Disabled)

            assertEquals(0, harness.gateway.structuredCalls.get())
            assertEquals(0, harness.gateway.textCalls.get())
            assertEquals(0, withTimeout(5.seconds) { harness.usageRepository.observeUsage(AiSource.ON_DEVICE_NANO).first().totalCount })
        } finally {
            harness.close()
        }
    }

    @Test
    fun keylessLocalAndCustomEndpoints_succeedWithoutApiKeyAndBypassOfflineCheck() = runBlocking {
        var capturedUrl = ""
        val harness = createHarness(
            initialOnline = false, // Device reports offline
            initialApiKey = null, // No API key configured
            onDeviceNanoSupported = false,
            cloudHandler = { request ->
                capturedUrl = request.url.toString()
                respond(
                    content = """{"choices":[{"message":{"content":"{\"items\":[{\"name\":\"Local Tofu\",\"estimatedGrams\":150,\"kcal\":140,\"proteinG\":14,\"carbsG\":4,\"fatG\":8,\"assumptions\":\"local\",\"confidence\":\"HIGH\"}]}"}}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            // 1. OLLAMA_LOCAL bypasses offline check and succeeds without API key
            harness.preferencesStore.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            harness.preferencesStore.setAiRoutingMode(AiRoutingMode.AUTO)
            val ollamaRes = harness.engine.estimateMeal("Tofu")
            assertTrue("Expected Ollama success while offline & keyless, got $ollamaRes", ollamaRes is AiEstimateOutcome.Success)
            assertEquals("http://127.0.0.1:11434/v1/chat/completions", capturedUrl)
            assertEquals("Local Tofu", (ollamaRes as AiEstimateOutcome.Success).result.items.single().name)

            // 2. CUSTOM private LAN HTTPS endpoint also bypasses offline check & succeeds without API key
            harness.preferencesStore.selectProviderPreset(AiProviderPreset.CUSTOM)
            harness.preferencesStore.updateEndpointConfig(
                baseUrl = "https://192.168.1.50:8443/v1",
                allowLocalHttp = false,
                protocol = AiProviderProtocol.OPENAI_COMPATIBLE,
            )
            harness.preferencesStore.setCustomModel("llama3.2-vision:11b")
            val customRes = harness.engine.estimateMeal("Tofu")
            assertTrue("Expected Custom private-host success while offline, got $customRes", customRes is AiEstimateOutcome.Success)
            assertEquals("https://192.168.1.50:8443/v1/chat/completions", capturedUrl)

            // 3. Switching from another preset -> CUSTOM clears baseUrl and fails requiring Settings action without calling network
            harness.preferencesStore.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            harness.preferencesStore.selectProviderPreset(AiProviderPreset.CUSTOM)
            val invalidOutcome = harness.engine.estimateMeal("Tofu")
            assertTrue(invalidOutcome is AiEstimateOutcome.Failure)
            assertTrue((invalidOutcome as AiEstimateOutcome.Failure).requiresSettingsAction)

            // 4. Remote cloud preset (OPENAI) with offline=true still fails in BYOK_ONLY (does not bypass)
            harness.preferencesStore.selectProviderPreset(AiProviderPreset.OPENAI)
            harness.apiKeyStore.saveApiKey(AiProviderPreset.OPENAI, "sk-openai-123")
            val remoteOffline = harness.engine.estimateMeal("Tofu")
            assertTrue(remoteOffline is AiEstimateOutcome.Failure)
            assertEquals(2, harness.cloudRequestCount.get())
        } finally {
            harness.close()
        }
    }

    @Test
    fun nonGeminiPreset_disablesGroundingEvenWhenStoredEnabled() = runBlocking {
        val harness = createHarness(
            initialOnline = true,
            initialApiKey = null,
            cloudHandler = {
                respond(
                    content = """{"choices":[{"message":{"content":"{\"items\":[{\"name\":\"Toast\",\"estimatedGrams\":60,\"kcal\":160,\"proteinG\":5,\"carbsG\":30,\"fatG\":2,\"assumptions\":\"1 slice\",\"confidence\":\"HIGH\"}]}"}}]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        try {
            harness.preferencesStore.setGoogleSearchGroundingEnabled(true)
            harness.preferencesStore.selectProviderPreset(AiProviderPreset.OPENROUTER)
            harness.apiKeyStore.saveApiKey(AiProviderPreset.OPENROUTER, "sk-or-123")

            val outcome = harness.engine.estimateMeal("Toast")
            assertTrue(outcome is AiEstimateOutcome.Success)
            val success = outcome as AiEstimateOutcome.Success
            assertFalse(success.groundingUsed)
            assertEquals(AiProviderPreset.OPENROUTER.defaultModelId, success.modelId)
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

    private class FakeApiKeyStore(initialGeminiKey: String?) : ApiKeyStore {
        private val keys = MutableStateFlow(
            buildMap {
                initialGeminiKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put(AiProviderPreset.GEMINI, it)
                }
            },
        )

        override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
            keys.map { map ->
                val value = map[provider]
                if (value.isNullOrBlank()) {
                    ApiKeyStatus(isConfigured = false, maskedPreview = null)
                } else {
                    ApiKeyStatus(isConfigured = true, maskedPreview = "••••${value.takeLast(4)}")
                }
            }

        override suspend fun getApiKey(provider: AiProviderPreset): String? = keys.value[provider]

        override suspend fun hasApiKey(provider: AiProviderPreset): Boolean = !keys.value[provider].isNullOrBlank()

        override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {
            keys.value = keys.value + (provider to rawKey.trim())
        }

        override suspend fun clearApiKey(provider: AiProviderPreset) {
            keys.value = keys.value - provider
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
        ): ParsedMealResult {
            structuredCalls.incrementAndGet()
            structuredException?.let { throw it }
            return ParsedMealResult(
                items = listOf(
                    ParsedFoodItem(
                        name = "Nano Meal Estimate",
                        estimatedGrams = 175.0,
                        kcal = 280.0,
                        proteinG = 18.0,
                        carbsG = 28.0,
                        fatG = 9.0,
                        assumptions = "Estimated on-device",
                        confidence = ConfidenceLevel.MEDIUM,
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
        val cloudClient: MultiProviderByokClient,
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
        onDeviceNanoSupported: Boolean = true,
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
        val cloudClient = MultiProviderByokClient(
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
            byokAiClient = cloudClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
            onDeviceNanoSupported = onDeviceNanoSupported,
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
