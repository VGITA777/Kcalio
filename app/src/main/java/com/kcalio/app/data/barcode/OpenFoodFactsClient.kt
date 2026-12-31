package com.kcalio.app.data.barcode

import com.kcalio.app.BuildConfig
import com.kcalio.app.data.ai.ByokEndpointPolicyException
import com.kcalio.app.data.ai.createNoRedirectOkHttpEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException as KtorSocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.charset
import io.ktor.http.contentLength
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException as JavaSocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException

sealed interface OpenFoodFactsFetchResult {
    data class Found(val rawJson: String) : OpenFoodFactsFetchResult
    data object NotFound : OpenFoodFactsFetchResult
    data object RateLimited : OpenFoodFactsFetchResult
    data class NetworkError(val message: String) : OpenFoodFactsFetchResult
}

class OpenFoodFactsClient internal constructor(
    private val httpClient: HttpClient,
    private val ownsHttpClient: Boolean,
) : AutoCloseable {

    constructor(
        engine: HttpClientEngine = createNoRedirectOkHttpEngine(allowQueryParameters = true),
    ) : this(
        httpClient = createOpenFoodFactsHttpClient(engine),
        ownsHttpClient = true,
    )

    suspend fun fetchProduct(rawBarcode: String): OpenFoodFactsFetchResult {
        val cleanBarcode = sanitizeBarcodeDigits(rawBarcode) ?: return OpenFoodFactsFetchResult.NotFound
        val requestUrl =
            "$BASE_PRODUCT_URL/$cleanBarcode.json?fields=$REQUESTED_FIELDS"

        val streamed = try {
            httpClient.prepareGet(requestUrl) {
                header(HttpHeaders.UserAgent, userAgent())
                header(HttpHeaders.Accept, ACCEPT_JSON)
            }.execute { response ->
                val body = try {
                    readBoundedBody(response)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    return@execute OffStreamedResponse.IoFailure(e)
                }
                when (body) {
                    is OffBoundedBody.Success -> OffStreamedResponse.Body(
                        statusCode = response.status.value,
                        text = body.text,
                    )
                    OffBoundedBody.TooLarge -> OffStreamedResponse.TooLarge
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ByokEndpointPolicyException) {
            return OpenFoodFactsFetchResult.NetworkError(
                e.message?.takeIf { it.isNotBlank() } ?: "Open Food Facts endpoint policy rejected request.",
            )
        } catch (_: HttpRequestTimeoutException) {
            return OpenFoodFactsFetchResult.NetworkError("Open Food Facts request timed out.")
        } catch (_: ConnectTimeoutException) {
            return OpenFoodFactsFetchResult.NetworkError("Connection to Open Food Facts timed out.")
        } catch (_: KtorSocketTimeoutException) {
            return OpenFoodFactsFetchResult.NetworkError("Socket timed out while contacting Open Food Facts.")
        } catch (_: JavaSocketTimeoutException) {
            return OpenFoodFactsFetchResult.NetworkError("Connection to Open Food Facts timed out.")
        } catch (_: UnresolvedAddressException) {
            return OpenFoodFactsFetchResult.NetworkError("Could not reach Open Food Facts.")
        } catch (_: UnknownHostException) {
            return OpenFoodFactsFetchResult.NetworkError("Could not reach Open Food Facts.")
        } catch (e: IOException) {
            return OpenFoodFactsFetchResult.NetworkError(
                e.message?.takeIf { it.isNotBlank() } ?: "Network error while contacting Open Food Facts.",
            )
        }

        return when (streamed) {
            is OffStreamedResponse.IoFailure -> OpenFoodFactsFetchResult.NetworkError(
                streamed.exception.message?.takeIf { it.isNotBlank() }
                    ?: "Failed to read Open Food Facts response.",
            )
            OffStreamedResponse.TooLarge -> OpenFoodFactsFetchResult.NetworkError(
                "Open Food Facts response exceeded maximum allowed size.",
            )
            is OffStreamedResponse.Body -> mapHttpResponse(streamed.statusCode, streamed.text)
        }
    }

    private fun mapHttpResponse(statusCode: Int, rawBody: String): OpenFoodFactsFetchResult {
        return when (statusCode) {
            404 -> OpenFoodFactsFetchResult.NotFound
            429 -> OpenFoodFactsFetchResult.RateLimited
            200 -> mapSuccessPayload(rawBody)
            else -> OpenFoodFactsFetchResult.NetworkError(
                "Open Food Facts returned HTTP $statusCode.",
            )
        }
    }

    private fun mapSuccessPayload(rawBody: String): OpenFoodFactsFetchResult {
        if (rawBody.isBlank()) {
            return OpenFoodFactsFetchResult.NetworkError("Open Food Facts returned an empty response.")
        }
        val root = try {
            offJson.parseToJsonElement(rawBody) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return OpenFoodFactsFetchResult.NetworkError(
            "Open Food Facts returned malformed JSON.",
        )

        val statusValue = (root["status"] as? JsonPrimitive)?.intOrNull
        if (statusValue == 0) {
            return OpenFoodFactsFetchResult.NotFound
        }
        if (statusValue == 1 || root["product"] is JsonObject) {
            return OpenFoodFactsFetchResult.Found(rawBody)
        }
        return OpenFoodFactsFetchResult.NetworkError(
            "Open Food Facts returned an unexpected response payload.",
        )
    }

    override fun close() {
        if (ownsHttpClient) {
            httpClient.close()
        }
    }

    private sealed interface OffStreamedResponse {
        data class Body(val statusCode: Int, val text: String) : OffStreamedResponse
        data object TooLarge : OffStreamedResponse
        data class IoFailure(val exception: IOException) : OffStreamedResponse
    }

    private sealed interface OffBoundedBody {
        data class Success(val text: String) : OffBoundedBody
        data object TooLarge : OffBoundedBody
    }

    private suspend fun readBoundedBody(response: HttpResponse): OffBoundedBody {
        val declaredLength = response.contentLength()
        if (declaredLength != null && declaredLength > MAX_RESPONSE_BYTES) {
            response.bodyAsChannel().cancel()
            return OffBoundedBody.TooLarge
        }
        val channel = response.bodyAsChannel()
        val output = ByteArrayOutputStream(
            declaredLength?.toInt()?.coerceIn(0, MAX_RESPONSE_BYTES) ?: READ_BUFFER_BYTES,
        )
        val buffer = ByteArray(READ_BUFFER_BYTES)
        var totalBytes = 0
        while (true) {
            val bytesRead = channel.readAvailable(buffer, 0, buffer.size)
            if (bytesRead == -1) break
            if (bytesRead == 0) continue
            if (totalBytes + bytesRead > MAX_RESPONSE_BYTES) {
                channel.cancel()
                return OffBoundedBody.TooLarge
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
        return OffBoundedBody.Success(String(output.toByteArray(), charset))
    }

    private fun sanitizeBarcodeDigits(raw: String): String? {
        val digits = buildString(raw.length) {
            for (ch in raw) {
                if (!ch.isWhitespace() && ch != '-') {
                    if (ch !in '0'..'9') return null
                    append(ch)
                }
            }
        }
        return digits.takeIf { it.length in 8..14 }
    }

    private fun userAgent(): String =
        "Kcalio/${BuildConfig.VERSION_NAME} (https://github.com/VGITA777/Kcalio)"

    companion object {
        internal const val CONNECT_TIMEOUT_MS = 8_000L
        internal const val REQUEST_TIMEOUT_MS = 12_000L
        internal const val SOCKET_TIMEOUT_MS = 12_000L
        internal const val MAX_RESPONSE_BYTES = 1_048_576
        private const val READ_BUFFER_BYTES = 8192

        private const val BASE_PRODUCT_URL = "https://world.openfoodfacts.org/api/v2/product"
        private const val REQUESTED_FIELDS =
            "code,product_name,product_name_en,generic_name,generic_name_en,brands,serving_size,serving_quantity,serving_quantity_unit,quantity,nutriments,nutrition_data_per,nutrition_data_prepared,nutrition_data_prepared_per"
        private const val ACCEPT_JSON = "application/json"

        private val offJson = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private fun createOpenFoodFactsHttpClient(engine: HttpClientEngine): HttpClient =
            HttpClient(engine) {
                expectSuccess = false
                followRedirects = false
                install(HttpTimeout) {
                    connectTimeoutMillis = CONNECT_TIMEOUT_MS
                    requestTimeoutMillis = REQUEST_TIMEOUT_MS
                    socketTimeoutMillis = SOCKET_TIMEOUT_MS
                }
            }
    }
}
