package com.kcalio.app.data.local.security

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.io.IOException
import java.security.GeneralSecurityException

object TinkKeyStoreManager {
    private const val KEYSET_NAME = "kcalio_byok_keyset"
    private const val KEYSET_PREF_FILE_NAME = "kcalio_tink_keyset_prefs"
    private const val MASTER_KEY_URI = "android-keystore://kcalio_byok_master_key"
    private const val KEY_TEMPLATE_NAME = "AES256_GCM"

    @Volatile
    private var registered = false

    @Synchronized
    fun getOrCreateAead(context: Context): Aead {
        val appContext = context.applicationContext
        ensureRegistered()
        return try {
            buildAead(appContext)
        } catch (_: GeneralSecurityException) {
            recoverCorruptedKeyset(appContext)
        } catch (_: IOException) {
            recoverCorruptedKeyset(appContext)
        }
    }

    private fun ensureRegistered() {
        if (!registered) {
            AeadConfig.register()
            registered = true
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun recoverCorruptedKeyset(appContext: Context): Aead {
        // commit = true is required so buildAead() immediately below reads the cleared prefs synchronously.
        appContext
            .getSharedPreferences(KEYSET_PREF_FILE_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) {
                clear()
            }
        return buildAead(appContext)
    }

    private fun buildAead(appContext: Context): Aead {
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(appContext, KEYSET_NAME, KEYSET_PREF_FILE_NAME)
            .withKeyTemplate(KeyTemplates.get(KEY_TEMPLATE_NAME))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        return keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
}
