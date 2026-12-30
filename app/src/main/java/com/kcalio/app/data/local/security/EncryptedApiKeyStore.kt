package com.kcalio.app.data.local.security

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import androidx.datastore.tink.AeadSerializer
import com.google.crypto.tink.Aead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream

data class ApiKeyStatus(
    val isConfigured: Boolean = false,
    val maskedPreview: String? = null,
)

interface ApiKeyStore {
    val status: Flow<ApiKeyStatus>
    suspend fun getApiKey(): String?
    suspend fun hasApiKey(): Boolean
    suspend fun saveApiKey(rawKey: String)
    suspend fun clearApiKey()
}

@Serializable
internal data class EncryptedApiKeyEnvelope(
    val apiKey: String = "",
) {
    override fun toString(): String = "EncryptedApiKeyEnvelope(configured=${apiKey.isNotBlank()})"
}

internal object EncryptedApiKeyEnvelopeSerializer : Serializer<EncryptedApiKeyEnvelope> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: EncryptedApiKeyEnvelope = EncryptedApiKeyEnvelope()

    override suspend fun readFrom(input: InputStream): EncryptedApiKeyEnvelope {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        return try {
            json.decodeFromString(
                deserializer = EncryptedApiKeyEnvelope.serializer(),
                string = bytes.decodeToString(),
            )
        } catch (e: SerializationException) {
            throw CorruptionException("Failed to deserialize encrypted API key envelope", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Invalid encrypted API key envelope", e)
        }
    }

    override suspend fun writeTo(t: EncryptedApiKeyEnvelope, output: OutputStream) {
        val encoded = json.encodeToString(EncryptedApiKeyEnvelope.serializer(), t)
        output.write(encoded.encodeToByteArray())
    }
}

class EncryptedApiKeyStore internal constructor(
    private val dataStore: DataStore<EncryptedApiKeyEnvelope>,
) : ApiKeyStore {

    override val status: Flow<ApiKeyStatus> = dataStore.data.map { envelope ->
        val trimmed = envelope.apiKey.trim()
        if (trimmed.isEmpty()) {
            ApiKeyStatus(isConfigured = false, maskedPreview = null)
        } else {
            ApiKeyStatus(isConfigured = true, maskedPreview = maskApiKey(trimmed))
        }
    }.distinctUntilChanged()

    override suspend fun getApiKey(): String? =
        dataStore.data.first().apiKey.trim().takeIf { it.isNotEmpty() }

    override suspend fun hasApiKey(): Boolean = getApiKey() != null

    override suspend fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        require(trimmed.isNotEmpty()) { "API key must not be blank" }
        require(trimmed.none { it.isISOControl() || it.code !in 0x21..0x7E }) {
            "Gemini API key contains invalid characters."
        }
        dataStore.updateData { EncryptedApiKeyEnvelope(apiKey = trimmed) }
    }

    override suspend fun clearApiKey() {
        dataStore.updateData { EncryptedApiKeyEnvelope() }
    }

    override fun toString(): String = "EncryptedApiKeyStore"

    companion object {
        const val ENCRYPTED_API_KEY_FILE_NAME = "encrypted_api_key.pb"
        private val ASSOCIATED_DATA = ENCRYPTED_API_KEY_FILE_NAME.encodeToByteArray()

        @Volatile
        private var instance: EncryptedApiKeyStore? = null

        fun create(context: Context): EncryptedApiKeyStore {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    val aead = TinkKeyStoreManager.getOrCreateAead(appContext)
                    val dataStore = DataStoreFactory.create(
                        serializer = AeadSerializer(
                            aead = aead,
                            wrappedSerializer = EncryptedApiKeyEnvelopeSerializer,
                            associatedData = ASSOCIATED_DATA,
                        ),
                        corruptionHandler = ReplaceFileCorruptionHandler { EncryptedApiKeyEnvelope() },
                        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                        produceFile = { appContext.dataStoreFile(ENCRYPTED_API_KEY_FILE_NAME) },
                    )
                    EncryptedApiKeyStore(dataStore).also { instance = it }
                }
            }
        }

        @VisibleForTesting(otherwise = VisibleForTesting.NONE)
        internal fun createForAead(
            file: File,
            aead: Aead,
            scope: CoroutineScope,
        ): EncryptedApiKeyStore {
            val dataStore = DataStoreFactory.create(
                serializer = AeadSerializer(
                    aead = aead,
                    wrappedSerializer = EncryptedApiKeyEnvelopeSerializer,
                    associatedData = ASSOCIATED_DATA,
                ),
                corruptionHandler = ReplaceFileCorruptionHandler { EncryptedApiKeyEnvelope() },
                scope = scope,
                produceFile = { file },
            )
            return EncryptedApiKeyStore(dataStore)
        }

        internal fun maskApiKey(trimmedKey: String): String =
            if (trimmedKey.length >= 8) {
                "••••${trimmedKey.takeLast(4)}"
            } else {
                "••••"
            }
    }
}
