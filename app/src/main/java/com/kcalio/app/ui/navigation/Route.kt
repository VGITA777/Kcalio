package com.kcalio.app.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface Route : NavKey {
    @Serializable
    data object Diary : Route

    @Serializable
    data object Statistics : Route

    @Serializable
    data object Foods : Route

    @Serializable
    data class Catalog(
        val targetDateIso: String? = null,
        val initialMealSlotName: String? = null,
    ) : Route

    @Serializable
    data class AiEstimator(
        val targetDateIso: String? = null,
        val initialMealSlotName: String? = null,
    ) : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data object PrivacyPolicy : Route

    @Serializable
    data object TermsOfUse : Route
}
