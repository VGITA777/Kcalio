package com.kcalio.app.ui.settings

import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import com.kcalio.app.domain.model.AiProviderPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

internal class FakeApiKeyStore(initialKey: String? = null) : ApiKeyStore {
    private val keys = mutableMapOf<AiProviderPreset, String>()
    private val statusFlows = AiProviderPreset.entries.associateWith { preset ->
        MutableStateFlow(ApiKeyStatus())
    }

    init {
        val trimmed = initialKey?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmed != null) {
            keys[AiProviderPreset.GEMINI] = trimmed
            statusFlows.getValue(AiProviderPreset.GEMINI).value = statusForKey(trimmed)
        }
    }

    override fun statusFor(provider: AiProviderPreset): Flow<ApiKeyStatus> =
        statusFlows.getValue(provider)

    override suspend fun getApiKey(provider: AiProviderPreset): String? = keys[provider]

    override suspend fun hasApiKey(provider: AiProviderPreset): Boolean =
        !keys[provider].isNullOrBlank()

    override suspend fun saveApiKey(provider: AiProviderPreset, rawKey: String) {
        val trimmed = rawKey.trim()
        require(trimmed.isNotEmpty()) { "API key must not be blank" }
        keys[provider] = trimmed
        statusFlows.getValue(provider).value = statusForKey(trimmed)
    }

    override suspend fun clearApiKey(provider: AiProviderPreset) {
        keys.remove(provider)
        statusFlows.getValue(provider).value = ApiKeyStatus()
    }

    private fun statusForKey(rawKey: String?): ApiKeyStatus {
        val trimmed = rawKey?.trim().orEmpty()
        if (trimmed.isEmpty()) return ApiKeyStatus()
        return ApiKeyStatus(
            isConfigured = true,
            maskedPreview = if (trimmed.length >= 8) "••••${trimmed.takeLast(4)}" else "••••",
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsMainDispatcherRule : TestWatcher() {
    private val testDispatcher = UnconfinedTestDispatcher()

    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
