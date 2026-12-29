package com.kcalio.app.data.local.security

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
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

            // Initial empty state
            val initialStatus = store.status.first()
            assertFalse(initialStatus.isConfigured)
            assertNull(initialStatus.maskedPreview)
            assertNull(store.getApiKey())
            assertFalse(store.hasApiKey())

            // Save key with special URL/header-safe ASCII chars and surrounding whitespace [X-18]
            val rawKey = "AIzaSy+Special/Key=With_Chars-1234"
            store.saveApiKey(" \t $rawKey \n ")

            assertTrue(store.hasApiKey())
            assertEquals(rawKey, store.getApiKey())
            val savedStatus = store.status.first()
            assertTrue(savedStatus.isConfigured)
            assertEquals("••••1234", savedStatus.maskedPreview)
            assertFalse(store.toString().contains(rawKey))

            // Verify file on disk exists and does not contain plaintext key
            assertTrue(storeFile.exists())
            val diskBytes = storeFile.readBytes()
            assertTrue(diskBytes.isNotEmpty())
            val diskString = diskBytes.decodeToString()
            assertFalse("Plaintext API key must not appear on disk", diskString.contains(rawKey))
            assertFalse("Plaintext key prefix must not appear on disk", diskString.contains("AIzaSy+Special"))

            // Update key
            val updatedKey = "AIzaSyUpdatedSecretKey9999"
            store.saveApiKey(updatedKey)
            assertEquals(updatedKey, store.getApiKey())
            assertEquals("••••9999", store.status.first().maskedPreview)
            val updatedDiskString = storeFile.readBytes().decodeToString()
            assertFalse(updatedDiskString.contains(updatedKey))
            assertFalse(updatedDiskString.contains(rawKey))

            // Clear key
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

        val secretEnvelope = EncryptedApiKeyEnvelope(apiKey = "AIzaSySecretEnvelopeValue99")
        assertEquals("EncryptedApiKeyEnvelope(configured=true)", secretEnvelope.toString())
        assertFalse(secretEnvelope.toString().contains("AIzaSySecretEnvelopeValue99"))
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
    fun blankKeyIsRejectedWithoutModifyingExistingKey() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "blank_reject.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            val existing = "AIzaSyExistingValidKey0001"
            store.saveApiKey(existing)

            for (badInput in listOf("", "   ", "\n\t ")) {
                try {
                    store.saveApiKey(badInput)
                    fail("Expected IllegalArgumentException for blank input")
                } catch (e: IllegalArgumentException) {
                    assertNotNull(e.message)
                }
            }

            assertEquals(existing, store.getApiKey())
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
        }
    }

    @Test
    fun invalidCharactersInKeyAreRejectedWithoutLeakingKey() = runBlocking {
        val storeFile = File(tempFolder.newFolder(), "invalid_chars_reject.pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = EncryptedApiKeyStore.createForAead(storeFile, newAead(), scope)
            val existing = "AIzaSyExistingValidKey0001"
            store.saveApiKey(existing)

            val malformedInputs = listOf(
                "AIzaSecret\nNextLine",
                "AIzaSecret\rNextLine",
                "AIzaSecret\u0000Null",
                "AIzaSecret WithSpace",
                "AIzaSecret\tWithTab",
                "AIzaSecret\u007FDel",
                "AIzaSecretNonAsciié",
            )
            for (badInput in malformedInputs) {
                try {
                    store.saveApiKey(badInput)
                    fail("Expected IllegalArgumentException for malformed key")
                } catch (e: IllegalArgumentException) {
                    val msg = e.message.orEmpty()
                    assertEquals("Gemini API key contains invalid characters.", msg)
                    assertFalse("Exception message must not leak key", msg.contains("AIzaSecret"))
                    assertFalse("Exception message must not leak input", msg.contains(badInput))
                }
            }

            assertEquals(existing, store.getApiKey())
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

                // Write-after-recovery persists cleanly
                val newSecret = "AIzaSyRecoveredSecret5678"
                store.saveApiKey(newSecret)
                assertEquals("[$label]", newSecret, store.getApiKey())
                assertEquals("[$label]", "••••5678", store.status.first().maskedPreview)
            } finally {
                recoveryScope.coroutineContext.job.cancelAndJoin()
            }

            // Reopen and verify write-after-recovery persisted on disk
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
