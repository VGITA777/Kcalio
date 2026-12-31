package com.kcalio.app.data.ai

import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiEndpointValidation
import com.kcalio.app.domain.model.EndpointValidationResult
import com.kcalio.app.domain.model.ParsedMealResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException as KtorSocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.charset
import io.ktor.http.contentLength
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException as JavaSocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException

internal const val CONNECT_TIMEOUT_MS = 15_000L
internal const val REQUEST_TIMEOUT_MS = 45_000L
internal const val SOCKET_TIMEOUT_MS = 45_000L
internal const val MAX_RESPONSE_BYTES = 1_048_576
internal const val RESPONSE_READ_BUFFER_BYTES = 8192

internal const val MAX_AI_MEAL_ITEMS = 25
internal const val MAX_AI_FOOD_NAME_LENGTH = 200
internal const val MAX_AI_ASSUMPTIONS_LENGTH = 500
internal const val MAX_AI_SERVING_UNIT_LENGTH = 40

internal const val ESTIMATE_TEMPERATURE = 0.2
internal const val ESTIMATE_MAX_OUTPUT_TOKENS = 4096
internal const val TEST_CONNECTION_MAX_OUTPUT_TOKENS = 8
internal const val TEST_CONNECTION_TEMPERATURE = 0.0

internal const val INTERNAL_ALLOW_LOCAL_HTTP_HEADER = "X-Kcalio-Allow-Local-Http"

internal const val PHOTO_DEFAULT_PROMPT =
    "Identify all foods in this meal photo and estimate portion grams, calories, and macros."

internal const val NUTRITION_SYSTEM_PROMPT =
    "You are a nutrition estimation assistant. Identify each distinct food item in the meal, " +
        "estimate portion weight in grams (estimatedGrams > 0), and estimate calories (kcal), " +
        "proteinG, carbsG, and fatG for that portion. When natural for the food, also provide " +
        "servingQuantity (> 0) and a singular servingUnit (e.g., \"piece\", \"slice\", \"cup\", " +
        "\"bowl\", \"tbsp\", \"stick\"). Provide concise assumptions and confidence " +
        "(HIGH, MEDIUM, or LOW). Output strictly valid JSON matching the schema: " +
        "{\"items\":[{\"name\":string,\"estimatedGrams\":number,\"kcal\":number," +
        "\"proteinG\":number,\"carbsG\":number,\"fatG\":number," +
        "\"servingQuantity\":number|null,\"servingUnit\":string|null," +
        "\"assumptions\":string,\"confidence\":\"HIGH\"|\"MEDIUM\"|\"LOW\"}]}"

internal val byokJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

// Preserved alias for GeminiNanoClient.kt in the same package.
internal val geminiJson: Json
    get() = byokJson

class ByokEndpointPolicyException(message: String) : IOException(message)

internal data class EndpointPolicyTag(
    val allowLocalHttp: Boolean,
    val allowQueryParameters: Boolean = false,
)

internal fun validateRequestEndpointPolicy(
    url: okhttp3.HttpUrl,
    allowLocalHttp: Boolean,
    allowQueryParameters: Boolean,
): EndpointValidationResult {
    val rawUrl = url.toString()
    if (!allowQueryParameters) {
        return AiEndpointValidation.validate(rawUrl, allowLocalHttp)
    }
    if (rawUrl.any { it.isISOControl() || it.isWhitespace() }) {
        return EndpointValidationResult.Invalid("Endpoint URL must not contain spaces or control characters.")
    }
    if (url.fragment != null || rawUrl.contains('#')) {
        return EndpointValidationResult.Invalid("Endpoint URL must not include fragments.")
    }
    val urlWithoutQuery = url.newBuilder().query(null).build().toString()
    return AiEndpointValidation.validate(urlWithoutQuery, allowLocalHttp)
}

internal class ByokEndpointNetworkInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val policyTag = request.tag(EndpointPolicyTag::class.java)
        val allowLocalHttp = policyTag?.allowLocalHttp ?: false
        val allowQueryParameters = policyTag?.allowQueryParameters ?: false
        val validation = when (
            val result = validateRequestEndpointPolicy(
                url = request.url,
                allowLocalHttp = allowLocalHttp,
                allowQueryParameters = allowQueryParameters,
            )
        ) {
            is EndpointValidationResult.Valid -> result
            is EndpointValidationResult.Invalid -> throw ByokEndpointPolicyException(result.message)
        }

        val socketAddress = chain.connection()?.route()?.socketAddress as? InetSocketAddress
        val connectedAddress = socketAddress?.address
            ?: throw ByokEndpointPolicyException("Could not verify connected socket address for endpoint.")

        if (validation.isHttp) {
            if (!AiEndpointValidation.isAllowedPrivateOrLocalAddress(connectedAddress)) {
                throw ByokEndpointPolicyException(
                    "Connected socket address is not an allowed local or private address for cleartext http://."
                )
            }
        } else {
            if (connectedAddress.isAnyLocalAddress ||
                connectedAddress.isLinkLocalAddress ||
                connectedAddress.isMulticastAddress
            ) {
                throw ByokEndpointPolicyException(
                    "Connected socket address is an unspecified, link-local, or multicast address and is not allowed."
                )
            }
        }

        return chain.proceed(request)
    }
}

fun createNoRedirectOkHttpEngine(
    dnsLookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    allowQueryParameters: Boolean = false,
): HttpClientEngine = OkHttp.create {
    config {
        followRedirects(false)
        followSslRedirects(false)
        dns(
            object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val resolved = dnsLookup(hostname)
                    if (resolved.isEmpty()) {
                        throw UnknownHostException("No addresses resolved for host: $hostname")
                    }
                    return resolved
                }
            },
        )
        addInterceptor { chain ->
            val original = chain.request()
            val allowLocalHttp = original.header(INTERNAL_ALLOW_LOCAL_HTTP_HEADER)
                ?.equals("true", ignoreCase = true)
                ?: false

            val sanitizedRequest = original.newBuilder()
                .removeHeader(INTERNAL_ALLOW_LOCAL_HTTP_HEADER)
                .tag(
                    EndpointPolicyTag::class.java,
                    EndpointPolicyTag(
                        allowLocalHttp = allowLocalHttp,
                        allowQueryParameters = allowQueryParameters,
                    ),
                )
                .build()

            val validation = when (
                val result = validateRequestEndpointPolicy(
                    url = sanitizedRequest.url,
                    allowLocalHttp = allowLocalHttp,
                    allowQueryParameters = allowQueryParameters,
                )
            ) {
                is EndpointValidationResult.Valid -> result
                is EndpointValidationResult.Invalid -> throw ByokEndpointPolicyException(result.message)
            }

            val host = sanitizedRequest.url.host
            val resolvedAddresses = dnsLookup(host)
            if (validation.isHttp) {
                if (resolvedAddresses.isEmpty() ||
                    resolvedAddresses.any { !AiEndpointValidation.isAllowedPrivateOrLocalAddress(it) }
                ) {
                    throw ByokEndpointPolicyException(
                        "Cleartext http:// host '$host' must resolve exclusively to allowed local or private addresses."
                    )
                }
            } else {
                if (resolvedAddresses.any {
                        it.isAnyLocalAddress || it.isLinkLocalAddress || it.isMulticastAddress
                    }
                ) {
                    throw ByokEndpointPolicyException(
                        "Endpoint host '$host' resolved to a disallowed unspecified, link-local, or multicast address."
                    )
                }
            }

            chain.proceed(sanitizedRequest)
        }
        addNetworkInterceptor(ByokEndpointNetworkInterceptor())
    }
}

internal fun createByokHttpClient(engine: HttpClientEngine): HttpClient = HttpClient(engine) {
    expectSuccess = false
    followRedirects = false
    install(ContentNegotiation) {
        json(byokJson)
    }
    install(HttpTimeout) {
        connectTimeoutMillis = CONNECT_TIMEOUT_MS
        requestTimeoutMillis = REQUEST_TIMEOUT_MS
        socketTimeoutMillis = SOCKET_TIMEOUT_MS
    }
    // Never install Ktor Logging at header/body level so API keys cannot leak to Logcat.
}

internal sealed interface StreamedResponse {
    data class Body(val statusCode: Int, val isSuccess: Boolean, val text: String) : StreamedResponse
    data object TooLarge : StreamedResponse
    data class ReadIoFailure(val exception: IOException) : StreamedResponse
}

internal sealed interface BoundedBodyResult {
    data class Success(val text: String) : BoundedBodyResult
    data object TooLarge : BoundedBodyResult
}

internal suspend fun readBoundedResponseBody(response: HttpResponse): BoundedBodyResult {
    val declaredLength = response.contentLength()
    if (declaredLength != null && declaredLength > MAX_RESPONSE_BYTES) {
        response.bodyAsChannel().cancel()
        return BoundedBodyResult.TooLarge
    }
    val channel = response.bodyAsChannel()
    val output = ByteArrayOutputStream(
        declaredLength?.toInt()?.coerceIn(0, MAX_RESPONSE_BYTES) ?: RESPONSE_READ_BUFFER_BYTES,
    )
    val buffer = ByteArray(RESPONSE_READ_BUFFER_BYTES)
    var totalBytes = 0
    while (true) {
        val bytesRead = channel.readAvailable(buffer, 0, buffer.size)
        if (bytesRead == -1) break
        if (bytesRead == 0) continue
        if (totalBytes + bytesRead > MAX_RESPONSE_BYTES) {
            channel.cancel()
            return BoundedBodyResult.TooLarge
        }
        output.write(buffer, 0, bytesRead)
        totalBytes += bytesRead
    }
    channel.closedCause?.let { cause ->
        var unwrapped: Throwable = cause
        while (unwrapped is CancellationException) {
            unwrapped = unwrapped.cause ?: break
        }
        if (unwrapped is IOException) {
            throw unwrapped
        }
        throw cause
    }
    val charset = response.charset() ?: Charsets.UTF_8
    return BoundedBodyResult.Success(String(output.toByteArray(), charset))
}

internal fun stripMarkdownCodeFences(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("```")) {
        return trimmed
    }
    val firstNewline = trimmed.indexOf('\n')
    if (firstNewline == -1) {
        return trimmed.removePrefix("```").removeSuffix("```").trim()
    }
    val withoutOpening = trimmed.substring(firstNewline + 1)
    val closingFence = withoutOpening.lastIndexOf("```")
    return if (closingFence != -1) {
        withoutOpening.substring(0, closingFence).trim()
    } else {
        withoutOpening.trim()
    }
}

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

internal fun validateParsedMealResult(
    result: ParsedMealResult,
    providerLabel: String,
): String? {
    if (result.items.isEmpty()) {
        return "$providerLabel returned no food items."
    }
    if (result.items.size > MAX_AI_MEAL_ITEMS) {
        return "$providerLabel returned too many food items (max $MAX_AI_MEAL_ITEMS)."
    }
    for (item in result.items) {
        if (item.name.isBlank() || '\u0000' in item.name || item.name.length > MAX_AI_FOOD_NAME_LENGTH) {
            return "$providerLabel returned an item with an invalid name."
        }
        if ('\u0000' in item.assumptions || item.assumptions.length > MAX_AI_ASSUMPTIONS_LENGTH) {
            return "$providerLabel returned an item with invalid assumptions text."
        }
        if (!item.estimatedGrams.isFinite() ||
            item.estimatedGrams <= 0.0 ||
            item.estimatedGrams > ValidationGuards.MAX_DOMAIN_REAL
        ) {
            return "$providerLabel returned invalid portion grams for '${item.name}'."
        }
        if (!isValidMacro(item.kcal) ||
            !isValidMacro(item.proteinG) ||
            !isValidMacro(item.carbsG) ||
            !isValidMacro(item.fatG)
        ) {
            return "$providerLabel returned invalid macro values for '${item.name}'."
        }
        val servingQty = item.servingQuantity
        if (servingQty != null &&
            (!servingQty.isFinite() ||
                servingQty <= 0.0 ||
                servingQty > ValidationGuards.MAX_DOMAIN_REAL)
        ) {
            return "$providerLabel returned an invalid serving quantity for '${item.name}'."
        }
        val servingUnit = item.servingUnit
        if (servingUnit != null && ('\u0000' in servingUnit || servingUnit.length > MAX_AI_SERVING_UNIT_LENGTH)) {
            return "$providerLabel returned an invalid serving unit for '${item.name}'."
        }
    }
    return null
}

private fun isValidMacro(value: Double): Boolean =
    value.isFinite() && value >= 0.0 && value <= ValidationGuards.MAX_DOMAIN_REAL

internal fun validateApiKeyOrError(
    rawKey: String,
    requiresApiKey: Boolean,
    providerLabel: String,
): ByokClientError.Unauthorized? {
    val trimmedKey = rawKey.trim()
    if (trimmedKey.isEmpty()) {
        return if (requiresApiKey) {
            ByokClientError.Unauthorized(
                statusCode = 401,
                message = "$providerLabel API key is missing.",
            )
        } else {
            null
        }
    }
    if (trimmedKey.any { it.isISOControl() || it.code !in 0x21..0x7E }) {
        return ByokClientError.Unauthorized(
            statusCode = 401,
            message = "$providerLabel API key contains invalid characters.",
        )
    }
    return null
}

internal fun redactApiKey(text: String?, apiKey: String): String? {
    if (text == null) return null
    val trimmed = apiKey.trim()
    var result: String = text
    if (apiKey.isNotEmpty()) {
        result = result.replace(apiKey, "[REDACTED]")
    }
    if (trimmed.isNotEmpty() && trimmed != apiKey) {
        result = result.replace(trimmed, "[REDACTED]")
    }
    return result
}

internal fun mapTransportException(
    e: Throwable,
    apiKey: String,
    providerLabel: String,
): ByokClientError = when (e) {
    is CancellationException -> throw e
    is ByokEndpointPolicyException -> ByokClientError.BadRequest(
        statusCode = 400,
        message = redactApiKey(e.message, apiKey)?.takeIf { it.isNotBlank() }
            ?: "Endpoint URL rejected by local HTTP security policy.",
    )
    is HttpRequestTimeoutException -> ByokClientError.NetworkError(
        "Request timed out while contacting $providerLabel."
    )
    is KtorSocketTimeoutException -> ByokClientError.NetworkError(
        "Socket timed out while contacting $providerLabel."
    )
    is ConnectTimeoutException -> ByokClientError.NetworkError(
        "Connection timed out while contacting $providerLabel."
    )
    is JavaSocketTimeoutException -> ByokClientError.NetworkError(
        "Connection timed out while contacting $providerLabel."
    )
    is UnresolvedAddressException,
    is UnknownHostException -> ByokClientError.NetworkError(
        "Could not reach $providerLabel API host."
    )
    is IllegalArgumentException -> mapPostIllegalArgument(e, providerLabel)
    is IOException -> ByokClientError.NetworkError(
        redactApiKey(e.message, apiKey)?.takeIf { it.isNotBlank() }
            ?: "Network error while contacting $providerLabel."
    )
    else -> throw e
}

private fun mapPostIllegalArgument(
    error: IllegalArgumentException,
    providerLabel: String,
): ByokClientError {
    val isHeaderError = error::class.simpleName?.contains("Header", ignoreCase = true) == true ||
        error.message?.contains("header", ignoreCase = true) == true
    return if (isHeaderError) {
        ByokClientError.Unauthorized(
            statusCode = 401,
            message = "$providerLabel API key contains invalid header characters.",
        )
    } else {
        ByokClientError.BadRequest(
            statusCode = 400,
            message = "Invalid $providerLabel request configuration.",
        )
    }
}
