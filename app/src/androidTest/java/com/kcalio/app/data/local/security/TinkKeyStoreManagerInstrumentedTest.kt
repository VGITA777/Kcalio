package com.kcalio.app.data.local.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class TinkKeyStoreManagerInstrumentedTest {

    private lateinit var targetContext: Context
    private lateinit var isolatedContext: Context
    private var hadMasterKeyBeforeTest: Boolean = false

    @SuppressLint("ApplySharedPref")
    @Before
    fun setUp() {
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        hadMasterKeyBeforeTest = hasMasterKeyAlias()
        clearTestKeysetPrefs()
        isolatedContext = object : ContextWrapper(targetContext) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val mappedName = if (name == REAL_KEYSET_PREF_FILE_NAME) {
                    TEST_KEYSET_PREF_FILE_NAME
                } else {
                    name
                }
                return super.getSharedPreferences(mappedName, mode)
            }
        }
    }

    @SuppressLint("ApplySharedPref")
    @After
    fun tearDown() {
        clearTestKeysetPrefs()
        if (!hadMasterKeyBeforeTest) {
            deleteMasterKeyAliasIfPresent()
        }
    }

    @SuppressLint("ApplySharedPref")
    @Test
    fun getOrCreateAeadEncryptsReplacesCorruptedKeysetAndPersistsNewKeyset() {
        val plaintext = "secret-byok-key-123".toByteArray()
        val aad = "kcalio".toByteArray()

        val aead1 = TinkKeyStoreManager.getOrCreateAead(isolatedContext)
        val ciphertext1 = aead1.encrypt(plaintext, aad)
        assertArrayEquals(plaintext, aead1.decrypt(ciphertext1, aad))

        // Corrupt the Tink keyset SharedPreferences and confirm synchronous clear + rebuild recovery
        isolatedContext.getSharedPreferences(REAL_KEYSET_PREF_FILE_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString(KEYSET_NAME, "NOT_VALID_HEX_OR_PROTOBUF!!!")
            }

        val aead2 = TinkKeyStoreManager.getOrCreateAead(isolatedContext)

        // Freshly rebuilt keyset must NOT decrypt ciphertext encrypted under the replaced keyset.
        try {
            aead2.decrypt(ciphertext1, aad)
            fail("Expected GeneralSecurityException when decrypting ciphertext from replaced keyset")
        } catch (_: GeneralSecurityException) {
            // Expected
        }

        val ciphertext2 = aead2.encrypt(plaintext, aad)
        assertArrayEquals(plaintext, aead2.decrypt(ciphertext2, aad))

        // Calling getOrCreateAead() again without corruption must reuse the persisted keyset.
        val aead3 = TinkKeyStoreManager.getOrCreateAead(isolatedContext)
        assertArrayEquals(plaintext, aead3.decrypt(ciphertext2, aad))
    }

    @SuppressLint("ApplySharedPref")
    private fun clearTestKeysetPrefs() {
        targetContext.getSharedPreferences(TEST_KEYSET_PREF_FILE_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) {
                clear()
            }
        targetContext.deleteSharedPreferences(TEST_KEYSET_PREF_FILE_NAME)
    }

    private fun hasMasterKeyAlias(): Boolean {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.containsAlias(MASTER_KEY_ALIAS)
    }

    private fun deleteMasterKeyAliasIfPresent() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
            keyStore.deleteEntry(MASTER_KEY_ALIAS)
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEYSET_NAME = "kcalio_byok_keyset"
        const val REAL_KEYSET_PREF_FILE_NAME = "kcalio_tink_keyset_prefs"
        const val TEST_KEYSET_PREF_FILE_NAME = "kcalio_tink_keyset_prefs_instrumented_test"
        const val MASTER_KEY_ALIAS = "kcalio_byok_master_key"
    }
}
