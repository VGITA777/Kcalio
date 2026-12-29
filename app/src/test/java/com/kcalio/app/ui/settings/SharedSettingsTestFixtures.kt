package com.kcalio.app.ui.settings

import com.kcalio.app.data.local.security.ApiKeyStatus
import com.kcalio.app.data.local.security.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

internal class FakeApiKeyStore(initialKey: String? = null) : ApiKeyStore {
    private var key: String? = initialKey?.trim()?.takeIf { it.isNotEmpty() }
    private val _status = MutableStateFlow(statusFor(key))
    override val status: StateFlow<ApiKeyStatus> = _status

    override suspend fun getApiKey(): String? = key

    override suspend fun hasApiKey(): Boolean = !key.isNullOrBlank()

    override suspend fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        key = trimmed
        _status.value = statusFor(trimmed)
    }

    override suspend fun clearApiKey() {
        key = null
        _status.value = ApiKeyStatus()
    }

    private fun statusFor(rawKey: String?): ApiKeyStatus {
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
