package com.kcalio.app.data.local.security

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.kcalio.app.domain.model.AiProviderPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EncryptedApiKeyStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    companion object {
        @JvmStatic
        @BeforeClass
        fun registerTink() {
            AeadConfig.register()
        }
    }

    private fun newAead(): Aead {
        val handle = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM").toParameters())
        return handle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private val associatedData: ByteArray
        get() = EncryptedApiKeyStore.ENCRYPTED_API_KEY_FILE_NAME.encodeToByteArray()

    @Test
    fun roundTripUpdateClearSpecialCharsAndNoPlaintextOnDisk() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "encrypted_api_key.pb")
        val aead = newAead()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, aead, scope)

            val initialStatus = store.status.first()
            assertFalse(initialStatus.isConfigured)
            assertNull(initialStatus.maskedPreview)
            assertNull(store.getApiKey())
            assertFalse(store.hasApiKey())

            val rawKey = "AIzaSy+Special/Key=With_Chars-1234"
            store.saveApiKey(" \t $rawKey \n ")

            assertTrue(store.hasApiKey())
            assertEquals(rawKey, store.getApiKey())
            val savedStatus = store.status.first()
            assertTrue(savedStatus.isConfigured)
            assertEquals("••••1234", savedStatus.maskedPreview)
            assertFalse(store.toString().contains(rawKey))

            assertTrue(storeFile.exists())
            val diskBytes = storeFile.readBytes()
            assertTrue(diskBytes.isNotEmpty())
            val diskString = diskBytes.decodeToString()
            assertFalse("Plaintext API key must not appear on disk", diskString.contains(rawKey))
            assertFalse("Plaintext key prefix must not appear on disk", diskString.contains("AIzaSy+Special"))

            val updatedKey = "AIzaSyUpdatedSecretKey9999"
            store.saveApiKey(updatedKey)
            assertEquals(updatedKey, store.getApiKey())
            assertEquals("••••9999", store.status.first().maskedPreview)
            val updatedDiskString = storeFile.readBytes().decodeToString()
            assertFalse(updatedDiskString.contains(updatedKey))
            assertFalse(updatedDiskString.contains(rawKey))

            store.clearApiKey()
            assertFalse(store.hasApiKey())
            assertNull(store.getApiKey())
            val clearedStatus = store.status.first()
            assertFalse(clearedStatus.isConfigured)
            assertNull(clearedStatus.maskedPreview)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun perProviderStorage_isolatesAllSevenPresetsAcrossSaveUpdateAndClear() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "per_provider_keys.pb")
        val aead = newAead()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, aead, scope)
            val keysByPreset = mapOf(
                AiProviderPreset.GEMINI to "AIzaGeminiKey1111",
                AiProviderPreset.OPENAI to "sk-openai-Key2222",
                AiProviderPreset.ANTHROPIC to "sk-ant-Key3333",
                AiProviderPreset.OPENROUTER to "sk-or-Key4444",
                AiProviderPreset.GROQ to "gsk_GroqKey5555",
                AiProviderPreset.OLLAMA_LOCAL to "ollama-local-token-6666",
                AiProviderPreset.CUSTOM to "custom-proxy-token-7777",
            )

            for ((preset, key) in keysByPreset) {
                store.saveApiKey(preset, key)
            }

            // Every provider retains its own independent key and masked preview
            for ((preset, key) in keysByPreset) {
                assertTrue(store.hasApiKey(preset))
                assertEquals(key, store.getApiKey(preset))
                assertEquals(
                    ApiKeyStatus(isConfigured = true, maskedPreview = "••••${key.takeLast(4)}"),
                    store.statusFor(preset).first(),
                )
            }

            // Updating OPENAI and clearing ANTHROPIC leaves all other providers intact
            store.saveApiKey(AiProviderPreset.OPENAI, "sk-openai-Rotated8888")
            store.clearApiKey(AiProviderPreset.ANTHROPIC)

            assertEquals("sk-openai-Rotated8888", store.getApiKey(AiProviderPreset.OPENAI))
            assertEquals("••••8888", store.statusFor(AiProviderPreset.OPENAI).first().maskedPreview)

            assertFalse(store.hasApiKey(AiProviderPreset.ANTHROPIC))
            assertNull(store.getApiKey(AiProviderPreset.ANTHROPIC))
            assertEquals(ApiKeyStatus(false, null), store.statusFor(AiProviderPreset.ANTHROPIC).first())

            assertEquals("AIzaGeminiKey1111", store.getApiKey(AiProviderPreset.GEMINI))
            assertEquals("sk-or-Key4444", store.getApiKey(AiProviderPreset.OPENROUTER))
            assertEquals("gsk_GroqKey5555", store.getApiKey(AiProviderPreset.GROQ))
            assertEquals("ollama-local-token-6666", store.getApiKey(AiProviderPreset.OLLAMA_LOCAL))
            assertEquals("custom-proxy-token-7777", store.getApiKey(AiProviderPreset.CUSTOM))

            val diskText = storeFile.readBytes().decodeToString()
            for (secret in keysByPreset.values + "sk-openai-Rotated8888") {
                assertFalse(diskText.contains(secret))
            }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun legacyEnvelope_transparentlyMigratesToGeminiAndRewritesDisk() = runBlocking {
        // 1. Legacy envelope read via getApiKey(GEMINI) migrates to keysByProvider["GEMINI"] and clears legacy slot on disk
        run {
            val storeFile = File(tempFolder.newFolder(), "legacy_read_migration.pb")
            val aead = newAead()
            val legacyJson = """{"apiKey":"AIzaLegacySecretKey4321"}""".encodeToByteArray()
            storeFile.writeBytes(aead.encrypt(legacyJson, associatedData))

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val store = EncryptedApiKeyStore.createForAead(storeFile, aead, scope)

                // Status flow immediately reflects legacy key as configured for GEMINI and unconfigured for OPENAI
                assertEquals(
                    ApiKeyStatus(isConfigured = true, maskedPreview = "••••4321"),
                    store.statusFor(AiProviderPreset.GEMINI).first(),
                )
                assertEquals(
                    ApiKeyStatus(isConfigured = false, maskedPreview = null),
                    store.statusFor(AiProviderPreset.OPENAI).first(),
                )

                // Reading OPENAI does not lose GEMINI
                assertNull(store.getApiKey(AiProviderPreset.OPENAI))
                assertEquals("AIzaLegacySecretKey4321", store.getApiKey(AiProviderPreset.GEMINI))
                assertEquals("AIzaLegacySecretKey4321", store.getApiKey())

                // Verify on-disk encrypted payload now has apiKey="" and keysByProvider.GEMINI populated
                val decryptedDisk = aead.decrypt(storeFile.readBytes(), associatedData).decodeToString()
                assertTrue(decryptedDisk.contains("\"apiKey\":\"\""))
                assertTrue(decryptedDisk.contains("\"GEMINI\":\"AIzaLegacySecretKey4321\""))
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }

        // 2. Saving a different provider (OPENAI) against an un-migrated legacy envelope atomically preserves GEMINI
        run {
            val storeFile = File(tempFolder.newFolder(), "legacy_write_migration.pb")
            val aead = newAead()
            val legacyJson = """{"apiKey":"AIzaLegacyPreserved9999"}""".encodeToByteArray()
            storeFile.writeBytes(aead.encrypt(legacyJson, associatedData))

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val store = EncryptedApiKeyStore.createForAead(storeFile, aead, scope)
                store.saveApiKey(AiProviderPreset.OPENAI, "sk-openai-New1111")

                assertEquals("AIzaLegacyPreserved9999", store.getApiKey(AiProviderPreset.GEMINI))
                assertEquals("sk-openai-New1111", store.getApiKey(AiProviderPreset.OPENAI))

                val decryptedDisk = aead.decrypt(storeFile.readBytes(), associatedData).decodeToString()
                assertTrue(decryptedDisk.contains("\"apiKey\":\"\""))
                assertTrue(decryptedDisk.contains("\"GEMINI\":\"AIzaLegacyPreserved9999\""))
                assertTrue(decryptedDisk.contains("\"OPENAI\":\"sk-openai-New1111\""))
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
            }
        }
    }

    @Test
    fun reopenedStoreWithSameAeadDecryptsPersistedKey() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "persisted_key.pb")
        val aead = newAead()
        val secret = "AIzaSyPersistedAcrossRestarts4321"

        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store1 = EncryptedApiKeyStore.createForAead(storeFile, aead, scope1)
            store1.saveApiKey(secret)
            assertEquals(secret, store1.getApiKey())
        } finally {
            scope1.coroutineContext.job.cancelAndJoin()
        }

        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store2 = EncryptedApiKeyStore.createForAead(storeFile, aead, scope2)
            assertEquals(secret, store2.getApiKey())
            assertEquals("••••4321", store2.status.first().maskedPreview)
        } finally {
            scope2.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun maskApiKeyBoundariesAndEnvelopeToStringRedaction() = runBlocking {
        assertEquals("••••", EncryptedApiKeyStore.maskApiKey("a"))
        assertEquals("••••", EncryptedApiKeyStore.maskApiKey("1234567"))
        assertEquals("••••5678", EncryptedApiKeyStore.maskApiKey("12345678"))
        assertEquals("••••6789", EncryptedApiKeyStore.maskApiKey("123456789"))

        val secretEnvelope = EncryptedApiKeyEnvelope(
            apiKey = "AIzaSySecretEnvelopeValue99",
            keysByProvider = mapOf("OPENAI" to "sk-secret-value-88"),
        )
        assertEquals("EncryptedApiKeyEnvelope(configured=true)", secretEnvelope.toString())
        assertFalse(secretEnvelope.toString().contains("AIzaSySecretEnvelopeValue99"))
        assertFalse(secretEnvelope.toString().contains("sk-secret-value-88"))
        assertEquals("EncryptedApiKeyEnvelope(configured=false)", EncryptedApiKeyEnvelope().toString())

        val storeFile = File(tempFolder.newFolder(), "boundary_key.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            store.saveApiKey("1234567")
            assertEquals("••••", store.status.first().maskedPreview)
            store.saveApiKey("12345678")
            assertEquals("••••5678", store.status.first().maskedPreview)
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun blankKeyIsRejectedWithProviderNeutralMessageWithoutModifyingExistingKey() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "blank_reject.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            val existing = "sk-existing-ValidKey0001"
            store.saveApiKey(AiProviderPreset.OPENAI, existing)

            for (badInput in listOf("", "   ", "\n\t ")) {
                try {
                    store.saveApiKey(AiProviderPreset.OPENAI, badInput)
                    fail("Expected IllegalArgumentException for blank input")
                } catch (e: IllegalArgumentException) {
                    val msg = e.message.orEmpty()
                    assertEquals("API key must not be blank", msg)
                    assertFalse(msg.contains("Gemini", ignoreCase = true))
                }
            }

            assertEquals(existing, store.getApiKey(AiProviderPreset.OPENAI))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun invalidCharactersInKeyAreRejectedWithProviderNeutralMessageWithoutLeakingKey() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "invalid_chars_reject.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            val existing = "sk-ant-ExistingValidKey0001"
            store.saveApiKey(AiProviderPreset.ANTHROPIC, existing)

            val malformedInputs = listOf(
                "SecretProbe\nNextLine",
                "SecretProbe\rNextLine",
                "SecretProbe\u0000Null",
                "SecretProbe WithSpace",
                "SecretProbe\tWithTab",
                "SecretProbe\u007FDel",
                "SecretProbeNonAsciié",
            )
            for (badInput in malformedInputs) {
                try {
                    store.saveApiKey(AiProviderPreset.ANTHROPIC, badInput)
                    fail("Expected IllegalArgumentException for malformed key")
                } catch (e: IllegalArgumentException) {
                    val msg = e.message.orEmpty()
                    assertEquals("API key contains invalid characters.", msg)
                    assertFalse("Error must be provider-neutral", msg.contains("Gemini", ignoreCase = true))
                    assertFalse("Exception message must not leak key", msg.contains("SecretProbe"))
                    assertFalse("Exception message must not leak input", msg.contains(badInput))
                }
            }

            assertEquals(existing, store.getApiKey(AiProviderPreset.ANTHROPIC))
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun corruptedFileWrongKeyTamperedAadCorruptJsonAndZeroBytesRecoverAndAllowSubsequentWrites() = runBlocking {
        val aead = newAead()
        val otherAead = newAead()
        val validEnvelopeJson = """{"apiKey":"AIzaSyOriginalKey1234"}""".encodeToByteArray()

        val cases = listOf(
            "plain-ascii-junk" to "not-valid-tink-ciphertext".encodeToByteArray(),
            "wrong-key-aead" to otherAead.encrypt(validEnvelopeJson, associatedData),
            "tampered-aad" to aead.encrypt(validEnvelopeJson, "wrong_aad.pb".encodeToByteArray()),
            "corrupt-json-inside-valid-aead" to aead.encrypt("{not-valid-json".encodeToByteArray(), associatedData),
            "zero-byte-file" to ByteArray(0),
        )

        for ((label, bytes) in cases) {
            val storeFile = File(tempFolder.newFolder(), "$label.pb")
            storeFile.writeBytes(bytes)

            val recoveryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val store = EncryptedApiKeyStore.createForAead(storeFile, aead, recoveryScope)
                assertNull("[$label] Expected null apiKey after recovery", store.getApiKey())
                assertFalse("[$label] Expected hasApiKey=false after recovery", store.hasApiKey())
                assertEquals(
                    "[$label] Expected empty status after recovery",
                    ApiKeyStatus(isConfigured = false, maskedPreview = null),
                    store.status.first(),
                )

                val newSecret = "AIzaSyRecoveredSecret5678"
                store.saveApiKey(newSecret)
                assertEquals("[$label]", newSecret, store.getApiKey())
                assertEquals("[$label]", "••••5678", store.status.first().maskedPreview)
            } finally {
                recoveryScope.coroutineContext.job.cancelAndJoin()
            }

            val reopenScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val reopened = EncryptedApiKeyStore.createForAead(storeFile, aead, reopenScope)
                assertEquals("[$label] Reopened key mismatch", "AIzaSyRecoveredSecret5678", reopened.getApiKey())
            } finally {
                reopenScope.coroutineContext.job.cancelAndJoin()
            }
        }
    }
}
