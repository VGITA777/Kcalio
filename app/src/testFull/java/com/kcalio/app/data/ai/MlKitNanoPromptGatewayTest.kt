package com.kcalio.app.data.ai

import com.google.mlkit.genai.common.GenAiException
import com.kcalio.app.domain.model.NanoFeatureStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * JVM unit tests for [MlKitNanoPromptGateway] factory-error, degradation, error-mapping,
 * cancellation, default factory, and close-idempotency paths.
 *
 * SDK boundary note: ML Kit's `com.google.mlkit.genai.prompt.GenerativeModel` depends on Android
 * runtime / Play services / AICore and is not safely subclassable/fakeable on pure JVM with
 * `isReturnDefaultValues = false` and no mocking framework. Happy-path `generateContent`,
 * `download()` status mapping, and `AndroidNanoMealImage` / unsupported-`NanoMealImage` request
 * building require an instrumented/device environment or a test seam wrapping `GenerativeModel`.
 */
class MlKitNanoPromptGatewayTest {

    @Test
    fun createDefaultNanoPromptGateway_returnsMlKitNanoPromptGateway() {
        val gateway = createDefaultNanoPromptGateway()
        try {
            assertTrue(gateway is MlKitNanoPromptGateway)
        } finally {
            gateway.close()
        }
    }

    @Test
    fun checkStatus_mapsFactoryErrorsToUnavailable_andRethrowsCancellation() = runBlocking {
        val degradingExceptions = listOf(
            GenAiException("AICore unavailable", null, GenAiException.ErrorCode.NOT_AVAILABLE),
            IllegalStateException("Not initialized"),
            UnsupportedOperationException("Unsupported device"),
            SecurityException("Permission denied"),
            RuntimeException("Unexpected factory error"),
        )
        for (ex in degradingExceptions) {
            val gateway = MlKitNanoPromptGateway(modelFactory = { throw ex })
            try {
                assertEquals(
                    "Expected UNAVAILABLE for ${ex::class.simpleName}",
                    NanoFeatureStatus.UNAVAILABLE,
                    gateway.checkStatus(),
                )
            } finally {
                gateway.close()
            }
        }

        val cancellingGateway = MlKitNanoPromptGateway(
            modelFactory = { throw CancellationException("Cancelled status check") },
        )
        try {
            cancellingGateway.checkStatus()
            fail("Expected CancellationException to propagate from checkStatus()")
        } catch (_: CancellationException) {
            // Expected
        } finally {
            cancellingGateway.close()
        }
    }

    @Test
    fun supportsStructuredOutput_returnsFalseOnFactoryErrors_andRethrowsCancellation() = runBlocking {
        val degradingExceptions = listOf(
            GenAiException("Feature error", null, GenAiException.ErrorCode.FEATURE_NOT_FOUND),
            IllegalStateException("Not initialized"),
            UnsupportedOperationException("Unsupported"),
            SecurityException("Denied"),
            RuntimeException("Boom"),
        )
        for (ex in degradingExceptions) {
            val gateway = MlKitNanoPromptGateway(modelFactory = { throw ex })
            try {
                assertFalse(
                    "Expected false for ${ex::class.simpleName}",
                    gateway.supportsStructuredOutput(),
                )
            } finally {
                gateway.close()
            }
        }

        val cancellingGateway = MlKitNanoPromptGateway(
            modelFactory = { throw CancellationException("Cancelled capability check") },
        )
        try {
            cancellingGateway.supportsStructuredOutput()
            fail("Expected CancellationException to propagate from supportsStructuredOutput()")
        } catch (_: CancellationException) {
            // Expected
        } finally {
            cancellingGateway.close()
        }
    }

    @Test
    fun download_emitsFailedWhenModelFactoryThrows_andRethrowsCancellation() = runBlocking {
        val withMessageGateway = MlKitNanoPromptGateway(
            modelFactory = { throw IllegalStateException("AICore missing") },
        )
        try {
            val events = withMessageGateway.download().toList()
            assertEquals(1, events.size)
            val failed = events.single() as NanoDownloadEvent.Failed
            assertEquals("AICore missing", failed.message)
            assertNull(failed.errorCode)
        } finally {
            withMessageGateway.close()
        }

        val blankMessageGateway = MlKitNanoPromptGateway(
            modelFactory = { throw RuntimeException("   ") },
        )
        try {
            val events = blankMessageGateway.download().toList()
            assertEquals(1, events.size)
            val failed = events.single() as NanoDownloadEvent.Failed
            assertEquals("Gemini Nano is unavailable on this device.", failed.message)
            assertNull(failed.errorCode)
        } finally {
            blankMessageGateway.close()
        }

        val genAiErrorGateway = MlKitNanoPromptGateway(
            modelFactory = {
                throw GenAiException(
                    "AICore unavailable",
                    null,
                    GenAiException.ErrorCode.NOT_AVAILABLE,
                )
            },
        )
        try {
            val events = genAiErrorGateway.download().toList()
            assertEquals(1, events.size)
            val failed = events.single() as NanoDownloadEvent.Failed
            assertEquals("AICore unavailable", failed.message)
            assertEquals(GenAiException.ErrorCode.NOT_AVAILABLE, failed.errorCode)
        } finally {
            genAiErrorGateway.close()
        }

        val cancellingGateway = MlKitNanoPromptGateway(
            modelFactory = { throw CancellationException("Cancelled download init") },
        )
        try {
            cancellingGateway.download()
            fail("Expected CancellationException to propagate from download()")
        } catch (_: CancellationException) {
            // Expected
        } finally {
            cancellingGateway.close()
        }
    }

    @Test
    fun generateAndWarmup_mapGenAiExceptionToNanoGatewayException_andRethrowCancellation() = runBlocking {
        val structuredMappings = listOf(
            GenAiException.ErrorCode.STRUCTURED_OUTPUT_REQUEST_ERROR to NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK,
            GenAiException.ErrorCode.STRUCTURED_OUTPUT_RESPONSE_ERROR to NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK,
            GenAiException.ErrorCode.STRUCTURED_OUTPUT_MAX_TOKENS_ERROR to NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK,
            GenAiException.ErrorCode.FEATURE_NOT_FOUND to NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK,
            GenAiException.ErrorCode.NOT_SUPPORTED to NanoGatewayErrorReason.STRUCTURED_OUTPUT_FALLBACK,
            GenAiException.ErrorCode.NOT_AVAILABLE to NanoGatewayErrorReason.UNAVAILABLE,
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED to NanoGatewayErrorReason.BACKGROUND_USE_BLOCKED,
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED to NanoGatewayErrorReason.BATTERY_QUOTA_EXCEEDED,
            GenAiException.ErrorCode.BUSY to NanoGatewayErrorReason.BUSY,
            GenAiException.ErrorCode.REQUEST_TOO_LARGE to NanoGatewayErrorReason.REQUEST_TOO_LARGE,
            GenAiException.ErrorCode.INVALID_INPUT_IMAGE to NanoGatewayErrorReason.INVALID_INPUT_IMAGE,
            GenAiException.ErrorCode.UNKNOWN to NanoGatewayErrorReason.OTHER,
        )

        for ((errorCode, expectedReason) in structuredMappings) {
            val cause = GenAiException("err-$errorCode", null, errorCode)
            val gateway = MlKitNanoPromptGateway(modelFactory = { throw cause })
            try {
                gateway.generateStructuredMeal("oatmeal", null)
                fail("Expected NanoGatewayException for structured errorCode=$errorCode")
            } catch (e: NanoGatewayException) {
                assertEquals(expectedReason, e.reason)
                assertEquals("err-$errorCode", e.message)
                assertSame(cause, e.cause)
            } finally {
                gateway.close()
            }
        }

        val nonStructuredMappings = listOf(
            GenAiException.ErrorCode.FEATURE_NOT_FOUND to NanoGatewayErrorReason.UNAVAILABLE,
            GenAiException.ErrorCode.NOT_SUPPORTED to NanoGatewayErrorReason.UNAVAILABLE,
            GenAiException.ErrorCode.AICORE_INCOMPATIBLE to NanoGatewayErrorReason.UNAVAILABLE,
            GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE to NanoGatewayErrorReason.UNAVAILABLE,
            GenAiException.ErrorCode.BUSY to NanoGatewayErrorReason.BUSY,
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED to NanoGatewayErrorReason.BACKGROUND_USE_BLOCKED,
        )

        for ((errorCode, expectedReason) in nonStructuredMappings) {
            val cause = GenAiException("text-$errorCode", null, errorCode)
            val gateway = MlKitNanoPromptGateway(modelFactory = { throw cause })
            try {
                gateway.generateTextMeal("oatmeal", null)
                fail("Expected NanoGatewayException for text errorCode=$errorCode")
            } catch (e: NanoGatewayException) {
                assertEquals(expectedReason, e.reason)
                assertSame(cause, e.cause)
            }

            try {
                gateway.warmup()
                fail("Expected NanoGatewayException for warmup errorCode=$errorCode")
            } catch (e: NanoGatewayException) {
                assertEquals(expectedReason, e.reason)
                assertSame(cause, e.cause)
            } finally {
                gateway.close()
            }
        }

        val cancellingGateway = MlKitNanoPromptGateway(
            modelFactory = { throw CancellationException("Cancelled call") },
        )
        try {
            try {
                cancellingGateway.generateStructuredMeal("oatmeal", null)
                fail("Expected CancellationException from generateStructuredMeal")
            } catch (_: CancellationException) {
                // Expected
            }
            try {
                cancellingGateway.generateTextMeal("oatmeal", null)
                fail("Expected CancellationException from generateTextMeal")
            } catch (_: CancellationException) {
                // Expected
            }
            try {
                cancellingGateway.warmup()
                fail("Expected CancellationException from warmup")
            } catch (_: CancellationException) {
                // Expected
            }
        } finally {
            cancellingGateway.close()
        }
    }

    @Test
    fun close_isIdempotentWhenNeverInitialized_andDoesNotInvokeModelFactory() {
        val factoryCalls = AtomicInteger(0)
        val gateway = MlKitNanoPromptGateway(
            modelFactory = {
                factoryCalls.incrementAndGet()
                throw AssertionError("modelFactory must not be invoked by close()")
            },
        )
        gateway.close()
        gateway.close()
        assertEquals(0, factoryCalls.get())
    }
}
