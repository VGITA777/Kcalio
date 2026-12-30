package com.kcalio.app.data.ai

import com.google.mlkit.genai.common.GenAiException
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedMealResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

sealed interface NanoEstimateResult {
    data class Success(
        val result: ParsedMealResult,
        val usedStructuredOutput: Boolean,
    ) : NanoEstimateResult

    data class Unavailable(
        val status: NanoFeatureStatus,
        val message: String,
    ) : NanoEstimateResult

    data class Failure(
        val message: String,
        val isUnavailable: Boolean = false,
    ) : NanoEstimateResult
}

class GeminiNanoClient(
    private val gatewayFactory: () -> NanoPromptGateway = { MlKitNanoPromptGateway() },
    private val isAppInForeground: () -> Boolean = { true },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AutoCloseable {

    private val gatewayLock = Any()
    private val downloadLock = Any()

    @Volatile
    private var downloadScope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    @Volatile
    private var cachedGateway: NanoPromptGateway? = null

    @Volatile
    private var activeDownloadJob: Job? = null

    private var activeDownloadToken: Long = 0L

    private val _availabilityState = MutableStateFlow<NanoAvailabilityState>(NanoAvailabilityState.Checking)
    val availabilityState: StateFlow<NanoAvailabilityState> = _availabilityState.asStateFlow()

    private fun getOrCreateGateway(): NanoPromptGateway {
        cachedGateway?.let { return it }
        return synchronized(gatewayLock) {
            cachedGateway ?: gatewayFactory().also { cachedGateway = it }
        }
    }

    suspend fun refreshStatus(): NanoFeatureStatus {
        val status = try {
            withContext(ioDispatcher) {
                getOrCreateGateway().checkStatus()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: GenAiException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: IllegalStateException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: UnsupportedOperationException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: SecurityException) {
            NanoFeatureStatus.UNAVAILABLE
        } catch (_: RuntimeException) {
            NanoFeatureStatus.UNAVAILABLE
        }

        synchronized(downloadLock) {
            val currentDownloadActive = activeDownloadJob?.isActive == true
            if (currentDownloadActive && status != NanoFeatureStatus.AVAILABLE) {
                if (_availabilityState.value !is NanoAvailabilityState.Downloading) {
                    _availabilityState.value = NanoAvailabilityState.Downloading(null)
                }
                return NanoFeatureStatus.DOWNLOADING
            }

            if (status == NanoFeatureStatus.AVAILABLE) {
                activeDownloadToken++
                activeDownloadJob = null
            }

            _availabilityState.value = when (status) {
                NanoFeatureStatus.AVAILABLE -> NanoAvailabilityState.Available
                NanoFeatureStatus.DOWNLOADABLE -> NanoAvailabilityState.Downloadable
                NanoFeatureStatus.DOWNLOADING -> {
                    val existing = _availabilityState.value as? NanoAvailabilityState.Downloading
                    existing ?: NanoAvailabilityState.Downloading(null)
                }
                NanoFeatureStatus.UNAVAILABLE -> NanoAvailabilityState.Unavailable(
                    reason = "Gemini Nano is not supported on this device."
                )
            }
        }
        return status
    }

    fun startDownload() {
        synchronized(downloadLock) {
            val currentState = _availabilityState.value
            if (currentState is NanoAvailabilityState.Available ||
                currentState is NanoAvailabilityState.Downloading ||
                activeDownloadJob?.isActive == true
            ) {
                return
            }
            if (!downloadScope.isActive) {
                downloadScope = CoroutineScope(SupervisorJob() + ioDispatcher)
            }
            val token = ++activeDownloadToken
            _availabilityState.value = NanoAvailabilityState.Downloading(null)
            activeDownloadJob = downloadScope.launch {
                runDownloadCollection(token)
            }
        }
    }

    private fun updateDownloadStateIfActive(token: Long, state: NanoAvailabilityState) {
        synchronized(downloadLock) {
            if (activeDownloadToken == token) {
                _availabilityState.value = state
            }
        }
    }

    private suspend fun runDownloadCollection(token: Long) {
        try {
            val gateway = getOrCreateGateway()
            when (safeCheckStatus(gateway)) {
                NanoFeatureStatus.AVAILABLE -> {
                    updateDownloadStateIfActive(token, NanoAvailabilityState.Available)
                    return
                }
                NanoFeatureStatus.UNAVAILABLE -> {
                    updateDownloadStateIfActive(
                        token,
                        NanoAvailabilityState.Unavailable(
                            reason = "Gemini Nano is not supported on this device."
                        ),
                    )
                    return
                }
                NanoFeatureStatus.DOWNLOADABLE,
                NanoFeatureStatus.DOWNLOADING -> Unit
            }

            var receivedTerminalEvent = false
            gateway.download().collect { event ->
                when (event) {
                    is NanoDownloadEvent.Started -> {
                        updateDownloadStateIfActive(token, NanoAvailabilityState.Downloading(0L))
                    }
                    is NanoDownloadEvent.Progress -> {
                        updateDownloadStateIfActive(
                            token,
                            NanoAvailabilityState.Downloading(event.totalBytesDownloaded),
                        )
                    }
                    NanoDownloadEvent.Completed -> {
                        receivedTerminalEvent = true
                        updateDownloadStateIfActive(token, NanoAvailabilityState.Available)
                    }
                    is NanoDownloadEvent.Failed -> {
                        receivedTerminalEvent = true
                        updateDownloadStateIfActive(
                            token,
                            NanoAvailabilityState.DownloadFailed(event.message),
                        )
                    }
                }
            }

            if (!receivedTerminalEvent) {
                val postStatus = safeCheckStatus(gateway)
                val terminalState = if (postStatus == NanoFeatureStatus.AVAILABLE) {
                    NanoAvailabilityState.Available
                } else {
                    NanoAvailabilityState.DownloadFailed("Gemini Nano download ended unexpectedly.")
                }
                updateDownloadStateIfActive(token, terminalState)
            }
        } catch (e: CancellationException) {
            synchronized(downloadLock) {
                if (activeDownloadToken == token &&
                    _availabilityState.value is NanoAvailabilityState.Downloading
                ) {
                    _availabilityState.value = NanoAvailabilityState.Downloadable
                }
            }
            throw e
        } catch (e: GenAiException) {
            updateDownloadStateIfActive(
                token,
                NanoAvailabilityState.DownloadFailed(
                    e.message?.takeIf { it.isNotBlank() } ?: "Gemini Nano download failed."
                ),
            )
        } catch (e: Exception) {
            updateDownloadStateIfActive(
                token,
                NanoAvailabilityState.DownloadFailed(
                    e.message?.takeIf { it.isNotBlank() } ?: "Gemini Nano download failed."
                ),
            )
        } finally {
            synchronized(downloadLock) {
                if (activeDownloadToken == token) {
                    activeDownloadJob = null
                }
            }
        }
    }

    suspend fun warmupIfAvailable() {
        if (!isAppInForeground()) return
        val status = refreshStatus()
        if (status != NanoFeatureStatus.AVAILABLE || !isAppInForeground()) return
        try {
            withContext(ioDispatcher) {
                getOrCreateGateway().warmup()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: GenAiException) {
            // Warmup is a latency optimization; failures are non-fatal.
        } catch (_: IllegalStateException) {
            // Ignore non-fatal warmup failure.
        } catch (_: UnsupportedOperationException) {
            // Ignore non-fatal warmup failure.
        } catch (_: SecurityException) {
            // Ignore non-fatal warmup failure.
        } catch (_: RuntimeException) {
            // Ignore non-fatal warmup failure.
        }
    }

    suspend fun estimateMeal(
        prompt: String,
        image: NanoMealImage? = null,
    ): NanoEstimateResult {
        if (!isAppInForeground()) {
            return NanoEstimateResult.Failure(
                message = "On-device Gemini Nano only runs while the app is open.",
                isUnavailable = false,
            )
        }

        val trimmedPrompt = prompt.trim()
        if (trimmedPrompt.isEmpty() && image == null) {
            return NanoEstimateResult.Failure(
                message = "Enter a meal description or attach a photo.",
                isUnavailable = false,
            )
        }

        val status = refreshStatus()
        if (status != NanoFeatureStatus.AVAILABLE) {
            val message = when (status) {
                NanoFeatureStatus.DOWNLOADABLE ->
                    "On-device Gemini Nano model has not been downloaded yet."
                NanoFeatureStatus.DOWNLOADING ->
                    "On-device Gemini Nano model is still downloading."
                NanoFeatureStatus.UNAVAILABLE ->
                    "On-device Gemini Nano is unavailable on this device."
                NanoFeatureStatus.AVAILABLE -> ""
            }
            return NanoEstimateResult.Unavailable(
                status = status,
                message = message,
            )
        }

        return try {
            withContext(ioDispatcher) {
                val gateway = getOrCreateGateway()
                val structuredSupported = gateway.supportsStructuredOutput()

                if (structuredSupported) {
                    try {
                        val typed = gateway.generateStructuredMeal(trimmedPrompt, image)
                        if (typed != null) {
                            val domainResult = typed.toDomain()
                            val validationError = validateParsedMealResult(domainResult)
                            if (validationError == null) {
                                return@withContext NanoEstimateResult.Success(
                                    result = domainResult,
                                    usedStructuredOutput = true,
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: GenAiException) {
                        if (!isStructuredOutputFallbackCode(e.errorCode)) {
                            return@withContext mapGenAiException(e)
                        }
                    }
                }

                val rawText = gateway.generateTextMeal(trimmedPrompt, image)
                parseTextJsonResponse(rawText)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            mapGenAiException(e)
        } catch (e: IllegalStateException) {
            NanoEstimateResult.Failure(
                message = e.message?.takeIf { it.isNotBlank() }
                    ?: "On-device Gemini Nano could not process this meal.",
                isUnavailable = false,
            )
        } catch (e: UnsupportedOperationException) {
            NanoEstimateResult.Unavailable(
                status = NanoFeatureStatus.UNAVAILABLE,
                message = e.message?.takeIf { it.isNotBlank() }
                    ?: "On-device Gemini Nano is unavailable on this device.",
            )
        } catch (e: SecurityException) {
            NanoEstimateResult.Unavailable(
                status = NanoFeatureStatus.UNAVAILABLE,
                message = "On-device Gemini Nano is blocked on this device.",
            )
        } catch (e: RuntimeException) {
            NanoEstimateResult.Failure(
                message = e.message?.takeIf { it.isNotBlank() }
                    ?: "On-device Gemini Nano failed while estimating this meal.",
                isUnavailable = false,
            )
        }
    }

    private suspend fun safeCheckStatus(gateway: NanoPromptGateway): NanoFeatureStatus {
        return try {
            gateway.checkStatus()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            NanoFeatureStatus.UNAVAILABLE
        }
    }

    private fun isStructuredOutputFallbackCode(errorCode: Int): Boolean =
        errorCode == GenAiException.ErrorCode.STRUCTURED_OUTPUT_REQUEST_ERROR ||
            errorCode == GenAiException.ErrorCode.STRUCTURED_OUTPUT_RESPONSE_ERROR ||
            errorCode == GenAiException.ErrorCode.STRUCTURED_OUTPUT_MAX_TOKENS_ERROR ||
            errorCode == GenAiException.ErrorCode.FEATURE_NOT_FOUND ||
            errorCode == GenAiException.ErrorCode.NOT_SUPPORTED

    private fun mapGenAiException(exception: GenAiException): NanoEstimateResult {
        return when (exception.errorCode) {
            GenAiException.ErrorCode.NOT_AVAILABLE,
            GenAiException.ErrorCode.NOT_SUPPORTED,
            GenAiException.ErrorCode.FEATURE_NOT_FOUND,
            GenAiException.ErrorCode.AICORE_INCOMPATIBLE,
            GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE -> {
                _availabilityState.value = NanoAvailabilityState.Unavailable(
                    reason = exception.message?.takeIf { it.isNotBlank() }
                        ?: "Gemini Nano is unavailable on this device."
                )
                NanoEstimateResult.Unavailable(
                    status = NanoFeatureStatus.UNAVAILABLE,
                    message = exception.message?.takeIf { it.isNotBlank() }
                        ?: "On-device Gemini Nano is unavailable on this device.",
                )
            }
            GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED ->
                NanoEstimateResult.Failure(
                    message = "On-device Gemini Nano only runs while the app is open.",
                    isUnavailable = false,
                )
            GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED ->
                NanoEstimateResult.Failure(
                    message = "On-device Gemini Nano battery quota exceeded. Try again later or log manually.",
                    isUnavailable = false,
                )
            GenAiException.ErrorCode.BUSY ->
                NanoEstimateResult.Failure(
                    message = "On-device Gemini Nano is busy. Please try again in a moment.",
                    isUnavailable = false,
                )
            GenAiException.ErrorCode.REQUEST_TOO_LARGE ->
                NanoEstimateResult.Failure(
                    message = "Meal description or photo is too large for on-device Gemini Nano.",
                    isUnavailable = false,
                )
            GenAiException.ErrorCode.INVALID_INPUT_IMAGE ->
                NanoEstimateResult.Failure(
                    message = "The selected photo could not be processed by Gemini Nano.",
                    isUnavailable = false,
                )
            else ->
                NanoEstimateResult.Failure(
                    message = exception.message?.takeIf { it.isNotBlank() }
                        ?: "On-device Gemini Nano failed to estimate this meal.",
                    isUnavailable = false,
                )
        }
    }

    private fun parseTextJsonResponse(rawText: String): NanoEstimateResult {
        if (rawText.isBlank()) {
            return NanoEstimateResult.Failure(
                message = "On-device Gemini Nano returned an empty response.",
            )
        }
        if (rawText.length > MAX_NANO_TEXT_RESPONSE_CHARS) {
            return NanoEstimateResult.Failure(
                message = "On-device Gemini Nano response exceeded maximum allowed size.",
            )
        }
        val stripped = stripMarkdownCodeFences(rawText)
        val extractedJson = extractFirstBalancedJsonObject(stripped)
            ?: return NanoEstimateResult.Failure(
                message = "On-device Gemini Nano did not return valid meal JSON.",
            )

        val parsed = try {
            geminiJson.decodeFromString(ParsedMealResult.serializer(), extractedJson)
        } catch (_: SerializationException) {
            return NanoEstimateResult.Failure(
                message = "Could not parse meal JSON from on-device Gemini Nano.",
            )
        } catch (_: IllegalArgumentException) {
            return NanoEstimateResult.Failure(
                message = "Could not parse meal JSON from on-device Gemini Nano.",
            )
        }

        val validationError = validateParsedMealResult(parsed)
        if (validationError != null) {
            return NanoEstimateResult.Failure(message = validationError)
        }
        return NanoEstimateResult.Success(
            result = parsed,
            usedStructuredOutput = false,
        )
    }

    override fun close() {
        synchronized(downloadLock) {
            val currentJob = activeDownloadJob
            activeDownloadJob = null
            activeDownloadToken++
            if (_availabilityState.value is NanoAvailabilityState.Downloading) {
                _availabilityState.value = NanoAvailabilityState.Downloadable
            }
            currentJob?.cancel()
            downloadScope.cancel()
        }

        val gatewayToClose = synchronized(gatewayLock) {
            val current = cachedGateway
            cachedGateway = null
            current
        }
        try {
            gatewayToClose?.close()
        } catch (_: Exception) {
            // Best-effort cleanup.
        }
    }

    companion object {
        const val MODEL_ID = "gemini-nano"
        internal const val MAX_NANO_TEXT_RESPONSE_CHARS = 65_536
        internal const val MAX_AI_MEAL_ITEMS = 25
        internal const val MAX_AI_FOOD_NAME_LENGTH = 200
        internal const val MAX_AI_ASSUMPTIONS_LENGTH = 500
        internal const val MAX_AI_SERVING_UNIT_LENGTH = 40

        internal fun extractFirstBalancedJsonObject(text: String): String? {
            var depth = 0
            var startIndex = -1
            var inString = false
            var escapeNext = false

            for (index in text.indices) {
                val ch = text[index]
                if (escapeNext) {
                    escapeNext = false
                    continue
                }
                if (inString) {
                    when (ch) {
                        '\\' -> escapeNext = true
                        '"' -> inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '{' -> {
                        if (depth == 0) {
                            startIndex = index
                        }
                        depth++
                    }
                    '}' -> {
                        if (depth > 0) {
                            depth--
                            if (depth == 0 && startIndex != -1) {
                                return text.substring(startIndex, index + 1)
                            }
                        }
                    }
                }
            }
            return null
        }

        internal fun validateParsedMealResult(result: ParsedMealResult): String? {
            if (result.items.isEmpty()) {
                return "Gemini Nano returned no food items."
            }
            if (result.items.size > MAX_AI_MEAL_ITEMS) {
                return "Gemini Nano returned too many food items (max $MAX_AI_MEAL_ITEMS)."
            }
            for (item in result.items) {
                if (item.name.isBlank() || '\u0000' in item.name || item.name.length > MAX_AI_FOOD_NAME_LENGTH) {
                    return "Gemini Nano returned an item with an invalid name."
                }
                if ('\u0000' in item.assumptions || item.assumptions.length > MAX_AI_ASSUMPTIONS_LENGTH) {
                    return "Gemini Nano returned an item with invalid assumptions text."
                }
                if (!item.estimatedGrams.isFinite() ||
                    item.estimatedGrams <= 0.0 ||
                    item.estimatedGrams > ValidationGuards.MAX_DOMAIN_REAL
                ) {
                    return "Gemini Nano returned invalid portion grams for '${item.name}'."
                }
                if (!isValidMacro(item.kcal) ||
                    !isValidMacro(item.proteinG) ||
                    !isValidMacro(item.carbsG) ||
                    !isValidMacro(item.fatG)
                ) {
                    return "Gemini Nano returned invalid macro values for '${item.name}'."
                }
                val servingQty = item.servingQuantity
                if (servingQty != null &&
                    (!servingQty.isFinite() ||
                        servingQty <= 0.0 ||
                        servingQty > ValidationGuards.MAX_DOMAIN_REAL)
                ) {
                    return "Gemini Nano returned an invalid serving quantity for '${item.name}'."
                }
                val servingUnit = item.servingUnit
                if (servingUnit != null && ('\u0000' in servingUnit || servingUnit.length > MAX_AI_SERVING_UNIT_LENGTH)) {
                    return "Gemini Nano returned an invalid serving unit for '${item.name}'."
                }
            }
            return null
        }

        private fun isValidMacro(value: Double): Boolean =
            value.isFinite() && value >= 0.0 && value <= ValidationGuards.MAX_DOMAIN_REAL
    }
}
