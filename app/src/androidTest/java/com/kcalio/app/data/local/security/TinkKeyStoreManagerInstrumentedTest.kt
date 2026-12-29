package com.kcalio.app.data.local.security

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException

@RunWith(AndroidJUnit4::class)
class TinkKeyStoreManagerInstrumentedTest {

    @SuppressLint("ApplySharedPref")
    @Test
    fun getOrCreateAeadEncryptsReplacesCorruptedKeysetAndPersistsNewKeyset() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val plaintext = "secret-byok-key-123".toByteArray()
        val aad = "kcalio".toByteArray()

        val aead1 = TinkKeyStoreManager.getOrCreateAead(context)
        val ciphertext1 = aead1.encrypt(plaintext, aad)
        assertArrayEquals(plaintext, aead1.decrypt(ciphertext1, aad))

        // Corrupt the Tink keyset SharedPreferences and confirm synchronous clear + rebuild recovery
        context.getSharedPreferences("kcalio_tink_keyset_prefs", Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString("kcalio_byok_keyset", "NOT_VALID_HEX_OR_PROTOBUF!!!")
            }

        val aead2 = TinkKeyStoreManager.getOrCreateAead(context)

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
        val aead3 = TinkKeyStoreManager.getOrCreateAead(context)
        assertArrayEquals(plaintext, aead3.decrypt(ciphertext2, aad))
    }
}
