package com.kcalio.app.domain.model

enum class NanoFeatureStatus {
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE,
}

sealed interface NanoAvailabilityState {
    data object Checking : NanoAvailabilityState
    data object Available : NanoAvailabilityState
    data object Downloadable : NanoAvailabilityState
    data class Downloading(val totalBytesDownloaded: Long? = null) : NanoAvailabilityState
    data class Unavailable(val reason: String? = null) : NanoAvailabilityState
    data class DownloadFailed(val message: String) : NanoAvailabilityState
}

enum class AiFallbackReason {
    OFFLINE,
    MISSING_API_KEY,
    RATE_LIMITED_429,
    SERVER_ERROR_5XX,
    TIMEOUT_OR_NETWORK,
    EXPLICIT_USER_AFTER_UNAUTHORIZED,
}

sealed interface AiEstimateOutcome {
    data class Success(
        val result: ParsedMealResult,
        val engineUsed: AiSource,
        val modelId: String,
        val groundingUsed: Boolean,
        val fallbackReason: AiFallbackReason? = null,
    ) : AiEstimateOutcome

    data class UnauthorizedKeyError(
        val statusCode: Int,
        val message: String,
        val canFallbackToNano: Boolean,
    ) : AiEstimateOutcome

    data class Disabled(
        val message: String,
    ) : AiEstimateOutcome

    data class Failure(
        val message: String,
        val requiresSettingsAction: Boolean = false,
        val suggestManualEntry: Boolean = true,
        val fallbackReason: AiFallbackReason? = null,
    ) : AiEstimateOutcome
}
