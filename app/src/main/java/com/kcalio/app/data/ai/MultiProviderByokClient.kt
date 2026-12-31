package com.kcalio.app.data.ai

import com.kcalio.app.domain.model.AiProviderProtocol
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine

class MultiProviderByokClient(
    engine: HttpClientEngine = createNoRedirectOkHttpEngine(),
) : ByokAiClient, AutoCloseable {

    private val httpClient: HttpClient = createByokHttpClient(engine)
    private val geminiClient = ByokGeminiRestClient(httpClient = httpClient, ownsHttpClient = false)
    private val openAiCompatibleClient = OpenAiCompatibleRestClient(
        httpClient = httpClient,
        ownsHttpClient = false,
    )
    private val anthropicClient = AnthropicRestClient(httpClient = httpClient, ownsHttpClient = false)

    override suspend fun estimateMeal(
        config: ByokRequestConfig,
        prompt: String,
        image: EncodedMealImage?,
    ): ByokEstimateResult = clientFor(config.protocol).estimateMeal(
        config = config,
        prompt = prompt,
        image = image,
    )

    override suspend fun testConnection(
        config: ByokRequestConfig,
    ): ByokTestConnectionResult = clientFor(config.protocol).testConnection(config)

    private fun clientFor(protocol: AiProviderProtocol): ByokAiClient = when (protocol) {
        AiProviderProtocol.GEMINI -> geminiClient
        AiProviderProtocol.OPENAI_COMPATIBLE -> openAiCompatibleClient
        AiProviderProtocol.ANTHROPIC -> anthropicClient
    }

    override fun close() {
        httpClient.close()
    }

    override fun toString(): String = "MultiProviderByokClient"
}
