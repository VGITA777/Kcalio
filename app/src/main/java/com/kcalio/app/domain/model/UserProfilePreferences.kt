package com.kcalio.app.domain.model

data class UserProfilePreferences(
    val sex: Sex? = null,
    val ageYears: Int? = null,
    val heightCm: Double? = null,
    val activityLevel: ActivityLevel? = null,
)
