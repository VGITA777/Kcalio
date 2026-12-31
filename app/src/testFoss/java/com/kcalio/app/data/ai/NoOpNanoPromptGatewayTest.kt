package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.NanoFeatureStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class NoOpNanoPromptGatewayTest {

    @Test
    fun createDefaultNanoPromptGateway_returnsNoOpNanoPromptGateway() {
        val gateway = createDefaultNanoPromptGateway()
        try {
            assertTrue(gateway is NoOpNanoPromptGateway)
        } finally {
            gateway.close()
        }
    }

    @Test
    fun checkStatusAndCapabilities_reportUnavailableAndUnsupported() = runBlocking {
        val gateway = NoOpNanoPromptGateway()
        try {
            assertEquals(NanoFeatureStatus.UNAVAILABLE, gateway.checkStatus())
            assertFalse(gateway.supportsStructuredOutput())
            gateway.warmup()
        } finally {
            gateway.close()
        }
    }

    @Test
    fun download_emitsSingleFailedEventWithNullErrorCode() = runBlocking {
        val gateway = NoOpNanoPromptGateway()
        try {
            val events = gateway.download().toList()
            assertEquals(1, events.size)
            val failed = events.single() as NanoDownloadEvent.Failed
            assertTrue(failed.message.isNotBlank())
            assertNull(failed.errorCode)
        } finally {
            gateway.close()
        }
    }

    @Test
    fun generateStructuredMeal_returnsNullForTextAndImageInputs() = runBlocking {
        val gateway = NoOpNanoPromptGateway()
        val imageClosed = AtomicBoolean(false)
        val fakeImage = object : NanoMealImage {
            override fun close() {
                imageClosed.set(true)
            }
        }
        try {
            assertNull(gateway.generateStructuredMeal("oatmeal", null))
            assertNull(gateway.generateStructuredMeal("", fakeImage))
            assertFalse("NoOp gateway must not take ownership of closing caller image", imageClosed.get())
        } finally {
            fakeImage.close()
            gateway.close()
        }
    }

    @Test
    fun generateTextMeal_throwsUnavailableNanoGatewayException() = runBlocking {
        val gateway = NoOpNanoPromptGateway()
        try {
            gateway.generateTextMeal("grilled salmon and rice", null)
            fail("Expected NanoGatewayException from NoOpNanoPromptGateway.generateTextMeal")
        } catch (e: NanoGatewayException) {
            assertEquals(NanoGatewayErrorReason.UNAVAILABLE, e.reason)
            assertTrue(!e.message.isNullOrBlank())
        } finally {
            gateway.close()
        }
    }

    @Test
    fun close_isIdempotent() {
        val gateway = NoOpNanoPromptGateway()
        gateway.close()
        gateway.close()
    }

    @Test
    fun geminiNanoClient_withDefaultFossGateway_reportsUnavailableOnRefreshAndEstimate() = runBlocking {
        val client = GeminiNanoClient(
            gatewayFactory = ::createDefaultNanoPromptGateway,
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.Unconfined,
        )
        try {
            assertEquals(NanoFeatureStatus.UNAVAILABLE, client.refreshStatus())
            assertTrue(client.availabilityState.value is NanoAvailabilityState.Unavailable)

            client.warmupIfAvailable()

            val outcome = client.estimateMeal("2 eggs and toast")
            assertTrue(outcome is NanoEstimateResult.Unavailable)
            val unavailable = outcome as NanoEstimateResult.Unavailable
            assertEquals(NanoFeatureStatus.UNAVAILABLE, unavailable.status)
            assertTrue(unavailable.message.isNotBlank())
        } finally {
            client.close()
        }
    }
}
