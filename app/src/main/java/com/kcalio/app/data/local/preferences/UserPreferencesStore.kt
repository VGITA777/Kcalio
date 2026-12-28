package com.kcalio.app.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.kcalio.app.domain.model.ActivityLevel
import com.kcalio.app.domain.model.Sex
import com.kcalio.app.domain.model.UserProfilePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class UserPreferencesStore(
    private val dataStore: DataStore<Preferences>,
) {

    val profilePreferences: Flow<UserProfilePreferences> = dataStore.data.map { prefs ->
        UserProfilePreferences(
            sex = prefs[KEY_SEX]?.let { raw -> runCatching { Sex.valueOf(raw) }.getOrNull() },
            ageYears = prefs[KEY_AGE_YEARS]?.takeIf { it in 1..120 },
            heightCm = prefs[KEY_HEIGHT_CM]?.takeIf { it.isFinite() && it in 50.0..300.0 },
            activityLevel = prefs[KEY_ACTIVITY_LEVEL]?.let { raw ->
                runCatching { ActivityLevel.valueOf(raw) }.getOrNull()
            },
        )
    }

    suspend fun getProfilePreferences(): UserProfilePreferences = profilePreferences.first()

    suspend fun updateProfilePreferences(
        sex: Sex,
        ageYears: Int,
        heightCm: Double,
        activityLevel: ActivityLevel,
    ) {
        require(ageYears in 1..120) { "ageYears must be in 1..120, got $ageYears" }
        require(heightCm.isFinite() && heightCm in 50.0..300.0) {
            "heightCm must be finite and in 50.0..300.0, got $heightCm"
        }
        dataStore.edit { prefs ->
            prefs[KEY_SEX] = sex.name
            prefs[KEY_AGE_YEARS] = ageYears
            prefs[KEY_HEIGHT_CM] = heightCm
            prefs[KEY_ACTIVITY_LEVEL] = activityLevel.name
        }
    }

    suspend fun clearProfilePreferences() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_SEX)
            prefs.remove(KEY_AGE_YEARS)
            prefs.remove(KEY_HEIGHT_CM)
            prefs.remove(KEY_ACTIVITY_LEVEL)
        }
    }

    companion object {
        const val PREFERENCES_FILE_NAME = "kcalio_preferences"

        private val KEY_SEX = stringPreferencesKey("sex")
        private val KEY_AGE_YEARS = intPreferencesKey("age_years")
        private val KEY_HEIGHT_CM = doublePreferencesKey("height_cm")
        private val KEY_ACTIVITY_LEVEL = stringPreferencesKey("activity_level")

        @Volatile
        private var instance: UserPreferencesStore? = null

        fun create(context: Context): UserPreferencesStore {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: run {
                    val appContext = context.applicationContext
                    val dataStore = PreferenceDataStoreFactory.create(
                        produceFile = { appContext.preferencesDataStoreFile(PREFERENCES_FILE_NAME) },
                    )
                    UserPreferencesStore(dataStore).also { instance = it }
                }
            }
        }
    }
}
