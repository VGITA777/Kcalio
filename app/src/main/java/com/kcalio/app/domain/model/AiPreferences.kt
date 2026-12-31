package com.kcalio.app.domain.model

import java.net.InetAddress
import java.net.URI
import java.net.URISyntaxException

enum class AiRoutingMode {
    AUTO,
    BYOK_ONLY,
    NANO_ONLY,
    DISABLED,
}

enum class AiProviderProtocol {
    GEMINI,
    OPENAI_COMPATIBLE,
    ANTHROPIC,
}

data class AiModelOption(
    val modelId: String,
    val displayName: String,
)

enum class GeminiModelPreset(
    val modelId: String,
    val displayName: String,
) {
    GEMINI_HELIUM("gemini-helium", "Gemini Helium (Default)"),
    GEMINI_3_5_FLASH_LITE("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite"),
    GEMINI_3_6_FLASH("gemini-3.6-flash", "Gemini 3.6 Flash"),
}

enum class AiProviderPreset(
    val displayName: String,
    val defaultProtocol: AiProviderProtocol,
    val defaultBaseUrl: String,
    val modelOptions: List<AiModelOption>,
    val defaultModelId: String,
    val requiresApiKey: Boolean,
    val supportsBaseUrlEdit: Boolean,
    val supportsLocalHttp: Boolean,
) {
    GEMINI(
        displayName = "Google Gemini",
        defaultProtocol = AiProviderProtocol.GEMINI,
        defaultBaseUrl = "https://generativelanguage.googleapis.com",
        modelOptions = GeminiModelPreset.entries.map { AiModelOption(it.modelId, it.displayName) },
        defaultModelId = GeminiModelPreset.GEMINI_HELIUM.modelId,
        requiresApiKey = true,
        supportsBaseUrlEdit = false,
        supportsLocalHttp = false,
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.openai.com/v1",
        modelOptions = listOf(
            AiModelOption("gpt-4o-mini", "GPT-4o mini"),
            AiModelOption("gpt-4o", "GPT-4o"),
            AiModelOption("gpt-4.1-mini", "GPT-4.1 mini"),
            AiModelOption("gpt-4.1", "GPT-4.1"),
        ),
        defaultModelId = "gpt-4o-mini",
        requiresApiKey = true,
        supportsBaseUrlEdit = false,
        supportsLocalHttp = false,
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        defaultProtocol = AiProviderProtocol.ANTHROPIC,
        defaultBaseUrl = "https://api.anthropic.com",
        modelOptions = listOf(
            AiModelOption("claude-sonnet-4-5", "Claude Sonnet 4.5"),
            AiModelOption("claude-haiku-4-5", "Claude Haiku 4.5"),
            AiModelOption("claude-opus-4-1", "Claude Opus 4.1"),
        ),
        defaultModelId = "claude-sonnet-4-5",
        requiresApiKey = true,
        supportsBaseUrlEdit = false,
        supportsLocalHttp = false,
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        modelOptions = listOf(
            AiModelOption("google/gemini-2.5-flash", "Gemini 2.5 Flash"),
            AiModelOption("openai/gpt-4o-mini", "GPT-4o mini"),
            AiModelOption("anthropic/claude-sonnet-4.5", "Claude Sonnet 4.5"),
        ),
        defaultModelId = "google/gemini-2.5-flash",
        requiresApiKey = true,
        supportsBaseUrlEdit = false,
        supportsLocalHttp = false,
    ),
    GROQ(
        displayName = "Groq",
        defaultProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        modelOptions = listOf(
            AiModelOption("meta-llama/llama-4-scout-17b-16e-instruct", "Llama 4 Scout 17B"),
            AiModelOption("llama-3.3-70b-versatile", "Llama 3.3 70B"),
        ),
        defaultModelId = "meta-llama/llama-4-scout-17b-16e-instruct",
        requiresApiKey = true,
        supportsBaseUrlEdit = false,
        supportsLocalHttp = false,
    ),
    OLLAMA_LOCAL(
        displayName = "Ollama (Local)",
        defaultProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "http://127.0.0.1:11434/v1",
        modelOptions = listOf(
            AiModelOption("qwen2.5:7b", "Qwen 2.5 7B"),
            AiModelOption("llama3.2-vision:11b", "Llama 3.2 Vision 11B"),
            AiModelOption("gemma3:4b", "Gemma 3 4B"),
        ),
        defaultModelId = "qwen2.5:7b",
        requiresApiKey = false,
        supportsBaseUrlEdit = true,
        supportsLocalHttp = true,
    ),
    CUSTOM(
        displayName = "Custom Endpoint",
        defaultProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
        defaultBaseUrl = "",
        modelOptions = emptyList(),
        defaultModelId = "",
        requiresApiKey = false,
        supportsBaseUrlEdit = true,
        supportsLocalHttp = true,
    ),
}

object AiModelValidation {
    fun isValidModelId(
        modelId: String,
        protocol: AiProviderProtocol = AiProviderProtocol.GEMINI,
    ): Boolean {
        val trimmed = modelId.trim()
        val length = trimmed.length
        if (length == 0 || length > 128) return false

        val first = trimmed[0]
        if (!isAsciiAlphanumeric(first)) return false

        return when (protocol) {
            AiProviderProtocol.GEMINI -> {
                var prevDot = false
                for (i in 1 until length) {
                    val ch = trimmed[i]
                    val isDot = ch == '.'
                    if (isDot && prevDot) return false
                    if (!isAsciiAlphanumeric(ch) && !isDot && ch != '_' && ch != '-') {
                        return false
                    }
                    prevDot = isDot
                }
                true
            }
            AiProviderProtocol.OPENAI_COMPATIBLE,
            AiProviderProtocol.ANTHROPIC -> {
                val last = trimmed[length - 1]
                if (last == '/' || last == ':') return false
                var prev = first
                for (i in 1 until length) {
                    val ch = trimmed[i]
                    if (ch == '.' && prev == '.') return false
                    if (ch == '/' && prev == '/') return false
                    if (!isAsciiAlphanumeric(ch) &&
                        ch != '.' &&
                        ch != '_' &&
                        ch != ':' &&
                        ch != '/' &&
                        ch != '-'
                    ) {
                        return false
                    }
                    prev = ch
                }
                true
            }
        }
    }

    private fun isAsciiAlphanumeric(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'

    fun requireValidModelId(
        modelId: String,
        protocol: AiProviderProtocol = AiProviderProtocol.GEMINI,
    ): String {
        val trimmed = modelId.trim()
        require(isValidModelId(trimmed, protocol)) {
            when (protocol) {
                AiProviderProtocol.GEMINI ->
                    "Model ID must match ^[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}$"
                AiProviderProtocol.OPENAI_COMPATIBLE,
                AiProviderProtocol.ANTHROPIC ->
                    "Model ID must be 1–128 valid characters without spaces, '..', '//', '?', '&', or trailing '/' or ':'."
            }
        }
        return trimmed
    }
}

sealed interface EndpointValidationResult {
    data class Valid(
        val normalizedUrl: String,
        val isHttp: Boolean,
        val isPrivateOrLocalHost: Boolean,
    ) : EndpointValidationResult

    data class Invalid(
        val message: String,
    ) : EndpointValidationResult
}

object AiEndpointValidation {
    private val NUMERIC_OR_HEX_LABEL_REGEX = Regex("^(0[xX][0-9a-fA-F]+|[0-9]+)$")
    private val HEX_GROUP_REGEX = Regex("^[0-9a-fA-F]{1,4}$")
    private val DOT_LOCAL_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$")

    fun validate(rawUrl: String, allowLocalHttp: Boolean): EndpointValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return EndpointValidationResult.Invalid("Endpoint URL must not be blank.")
        }
        if (trimmed.any { it.isISOControl() || it.isWhitespace() }) {
            return EndpointValidationResult.Invalid("Endpoint URL must not contain spaces or control characters.")
        }

        val uri = try {
            URI(trimmed)
        } catch (_: URISyntaxException) {
            return EndpointValidationResult.Invalid("Enter a valid http:// or https:// endpoint URL.")
        }

        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return EndpointValidationResult.Invalid("Endpoint URL must use https:// or http://.")
        }

        val rawAuthority = uri.rawAuthority
        if (uri.rawUserInfo != null || rawAuthority?.contains('@') == true) {
            return EndpointValidationResult.Invalid("Endpoint URL must not include embedded credentials.")
        }
        if (uri.rawQuery != null || uri.rawFragment != null || trimmed.contains('?') || trimmed.contains('#')) {
            return EndpointValidationResult.Invalid("Endpoint URL must not include query parameters or fragments.")
        }
        if (rawAuthority?.contains('%') == true) {
            return EndpointValidationResult.Invalid("Endpoint URL host must not contain percent-encoding or zone IDs.")
        }

        val rawHost = uri.host
        if (rawHost.isNullOrBlank()) {
            return EndpointValidationResult.Invalid("Endpoint URL must include a valid host.")
        }
        if (rawHost.contains('%')) {
            return EndpointValidationResult.Invalid("Endpoint URL host must not contain zone IDs.")
        }

        val lowerHost = rawHost.lowercase()
        if (lowerHost.endsWith('.')) {
            return EndpointValidationResult.Invalid("Endpoint host must not end with a trailing dot.")
        }

        val port = uri.port
        if (port == 0 || port > 65535 || port < -1) {
            return EndpointValidationResult.Invalid("Endpoint port must be between 1 and 65535.")
        }
        if (port == -1 && rawAuthority != null && !rawAuthority.endsWith(']') && rawAuthority.endsWith(':')) {
            return EndpointValidationResult.Invalid("Endpoint URL has an empty port.")
        }

        val rawPath = uri.rawPath.orEmpty()
        val pathSegments = rawPath.split('/')
        if (pathSegments.any { seg ->
                seg == "." ||
                    seg == ".." ||
                    seg.equals("%2e", ignoreCase = true) ||
                    seg.equals("%2e%2e", ignoreCase = true) ||
                    seg.equals(".%2e", ignoreCase = true) ||
                    seg.equals("%2e.", ignoreCase = true)
            }
        ) {
            return EndpointValidationResult.Invalid("Endpoint URL path must not contain '.' or '..' segments.")
        }

        val hasBracketStart = lowerHost.startsWith('[')
        val hasBracketEnd = lowerHost.endsWith(']')
        if (hasBracketStart != hasBracketEnd) {
            return EndpointValidationResult.Invalid("Invalid IPv6 host brackets in endpoint URL.")
        }

        if (hasBracketStart) {
            val innerIpv6 = lowerHost.substring(1, lowerHost.length - 1)
            val ipv6Bytes = parseIpv6Bytes(innerIpv6)
                ?: return EndpointValidationResult.Invalid("Invalid IPv6 address in endpoint URL.")
            if (isDisallowedIpAddressBytes(ipv6Bytes)) {
                return EndpointValidationResult.Invalid("Endpoint address is unspecified, link-local, or multicast and is not allowed.")
            }
        } else {
            if (lowerHost.contains(':')) {
                return EndpointValidationResult.Invalid("IPv6 hosts in endpoint URLs must be enclosed in brackets.")
            }
            val ipv4Bytes = parseCanonicalIpv4Bytes(lowerHost)
            if (ipv4Bytes != null) {
                if (isDisallowedIpAddressBytes(ipv4Bytes)) {
                    return EndpointValidationResult.Invalid("Endpoint address is unspecified, link-local, or multicast and is not allowed.")
                }
            } else if (looksLikeNonCanonicalIpv4(lowerHost)) {
                return EndpointValidationResult.Invalid("Numeric IPv4 hosts must use canonical dotted-quad notation (a.b.c.d).")
            }
        }

        val isHttp = scheme == "http"
        val isPrivateOrLocal = isPrivateOrLocalHost(lowerHost)
        if (isHttp) {
            if (!allowLocalHttp) {
                return EndpointValidationResult.Invalid("Cleartext http:// endpoints require enabling Allow local HTTP.")
            }
            if (!isPrivateOrLocal) {
                return EndpointValidationResult.Invalid("Cleartext http:// is only permitted for local or private network hosts; remote hosts must use https://.")
            }
        }

        val normalizedPath = rawPath.trimEnd('/')
        val portSuffix = if (port != -1) ":$port" else ""
        val normalizedAuthority = "$lowerHost$portSuffix"
        val normalizedUrl = "$scheme://$normalizedAuthority$normalizedPath"

        return EndpointValidationResult.Valid(
            normalizedUrl = normalizedUrl,
            isHttp = isHttp,
            isPrivateOrLocalHost = isPrivateOrLocal,
        )
    }

    fun normalizeAndValidate(rawUrl: String, allowLocalHttp: Boolean): String =
        when (val result = validate(rawUrl, allowLocalHttp)) {
            is EndpointValidationResult.Valid -> result.normalizedUrl
            is EndpointValidationResult.Invalid -> throw IllegalArgumentException(result.message)
        }

    fun isValidEndpoint(rawUrl: String, allowLocalHttp: Boolean): Boolean =
        validate(rawUrl, allowLocalHttp) is EndpointValidationResult.Valid

    fun isPrivateOrLocalHost(host: String): Boolean {
        val trimmed = host.trim().lowercase()
        if (trimmed.isEmpty() ||
            trimmed.any { it.isISOControl() || it.isWhitespace() } ||
            trimmed.contains('%') ||
            trimmed.contains('/') ||
            trimmed.contains('@') ||
            trimmed.endsWith('.')
        ) {
            return false
        }

        val hasBracketStart = trimmed.startsWith('[')
        val hasBracketEnd = trimmed.endsWith(']')
        if (hasBracketStart != hasBracketEnd) {
            return false
        }

        if (hasBracketStart) {
            val inner = trimmed.substring(1, trimmed.length - 1)
            val ipv6Bytes = parseIpv6Bytes(inner) ?: return false
            return isAllowedPrivateOrLocalIpBytes(ipv6Bytes)
        }

        if (trimmed.contains(':')) {
            val ipv6Bytes = parseIpv6Bytes(trimmed) ?: return false
            return isAllowedPrivateOrLocalIpBytes(ipv6Bytes)
        }

        if (trimmed == "localhost" || isValidDotLocalHostname(trimmed)) {
            return true
        }

        val ipv4Bytes = parseCanonicalIpv4Bytes(trimmed) ?: return false
        return isAllowedPrivateOrLocalIpBytes(ipv4Bytes)
    }

    fun isAllowedPrivateOrLocalAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLinkLocalAddress || address.isMulticastAddress) {
            return false
        }
        val bytes = address.address ?: return false
        if (!isAllowedPrivateOrLocalIpBytes(bytes)) {
            return false
        }
        return address.isLoopbackAddress ||
            address.isSiteLocalAddress ||
            isAllowedPrivateOrLocalIpBytes(bytes)
    }

    private fun isValidDotLocalHostname(host: String): Boolean {
        if (!host.endsWith(".local") || host.length <= ".local".length) {
            return false
        }
        val prefix = host.removeSuffix(".local")
        val labels = prefix.split('.')
        if (labels.isEmpty()) return false
        return labels.all { label -> DOT_LOCAL_LABEL_REGEX.matches(label) }
    }

    private fun looksLikeNonCanonicalIpv4(host: String): Boolean {
        val labels = host.split('.')
        if (labels.isEmpty() || labels.any { it.isEmpty() }) return true
        return labels.all { NUMERIC_OR_HEX_LABEL_REGEX.matches(it) }
    }

    private fun parseCanonicalIpv4Bytes(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            if (!part.all { it in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    private fun parseIpv6Bytes(raw: String): ByteArray? {
        if (raw.isEmpty() || raw.contains('%')) return null
        val doubleColonParts = raw.split("::", limit = 3)
        if (doubleColonParts.size > 2) return null

        val hasCompression = doubleColonParts.size == 2
        val leftGroups: List<String>
        val rightGroups: List<String>

        if (hasCompression) {
            leftGroups = if (doubleColonParts[0].isEmpty()) {
                emptyList()
            } else {
                val split = doubleColonParts[0].split(':')
                if (split.any { it.isEmpty() }) return null
                split
            }
            rightGroups = if (doubleColonParts[1].isEmpty()) {
                emptyList()
            } else {
                val split = doubleColonParts[1].split(':')
                if (split.any { it.isEmpty() }) return null
                split
            }
        } else {
            val split = raw.split(':')
            if (split.any { it.isEmpty() }) return null
            leftGroups = split
            rightGroups = emptyList()
        }

        // Embedded IPv4 is only permitted in the trailing group
        if (hasCompression && rightGroups.isEmpty() && leftGroups.any { it.contains('.') }) {
            return null
        }
        if (hasCompression && leftGroups.any { it.contains('.') }) {
            return null
        }
        val tailGroups = if (hasCompression) rightGroups else leftGroups
        for (i in 0 until (tailGroups.size - 1).coerceAtLeast(0)) {
            if (tailGroups[i].contains('.')) return null
        }

        var embeddedIpv4Bytes: ByteArray? = null
        val effectiveLeftHex: List<String>
        val effectiveRightHex: List<String>

        val lastTail = tailGroups.lastOrNull()
        if (lastTail != null && lastTail.contains('.')) {
            embeddedIpv4Bytes = parseCanonicalIpv4Bytes(lastTail) ?: return null
            if (hasCompression) {
                effectiveLeftHex = leftGroups
                effectiveRightHex = rightGroups.dropLast(1)
            } else {
                effectiveLeftHex = leftGroups.dropLast(1)
                effectiveRightHex = emptyList()
            }
        } else {
            effectiveLeftHex = leftGroups
            effectiveRightHex = rightGroups
        }

        val leftValues = parseHexGroups(effectiveLeftHex) ?: return null
        val rightValues = parseHexGroups(effectiveRightHex) ?: return null
        val ipv4HextetCount = if (embeddedIpv4Bytes != null) 2 else 0
        val explicitHextets = leftValues.size + rightValues.size + ipv4HextetCount

        if (hasCompression) {
            if (explicitHextets >= 8) return null
        } else {
            if (explicitHextets != 8) return null
        }

        val zeroFillCount = 8 - explicitHextets
        val out = ByteArray(16)
        var offset = 0

        for (value in leftValues) {
            out[offset++] = ((value ushr 8) and 0xFF).toByte()
            out[offset++] = (value and 0xFF).toByte()
        }
        repeat(zeroFillCount) {
            out[offset++] = 0
            out[offset++] = 0
        }
        for (value in rightValues) {
            out[offset++] = ((value ushr 8) and 0xFF).toByte()
            out[offset++] = (value and 0xFF).toByte()
        }
        if (embeddedIpv4Bytes != null) {
            for (b in embeddedIpv4Bytes) {
                out[offset++] = b
            }
        }
        return if (offset == 16) out else null
    }

    private fun parseHexGroups(groups: List<String>): IntArray? {
        val values = IntArray(groups.size)
        for (i in groups.indices) {
            val g = groups[i]
            if (!HEX_GROUP_REGEX.matches(g)) return null
            values[i] = g.toInt(16)
        }
        return values
    }

    private fun unwrapIpv4MappedIfPresent(bytes: ByteArray): ByteArray {
        if (bytes.size != 16) return bytes
        for (i in 0 until 10) {
            if (bytes[i].toInt() != 0) return bytes
        }
        if ((bytes[10].toInt() and 0xFF) == 0xFF && (bytes[11].toInt() and 0xFF) == 0xFF) {
            return bytes.copyOfRange(12, 16)
        }
        return bytes
    }

    private fun isDisallowedIpAddressBytes(rawBytes: ByteArray): Boolean {
        val bytes = unwrapIpv4MappedIfPresent(rawBytes)
        return when (bytes.size) {
            4 -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                val isUnspecified = b0 == 0 && b1 == 0 && (bytes[2].toInt() and 0xFF) == 0 && (bytes[3].toInt() and 0xFF) == 0
                val isLinkLocal = b0 == 169 && b1 == 254
                val isMulticast = b0 in 224..239
                isUnspecified || isLinkLocal || isMulticast
            }
            16 -> {
                val isUnspecified = bytes.all { it.toInt() == 0 }
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                val isLinkLocal = b0 == 0xFE && (b1 and 0xC0) == 0x80 // fe80::/10
                val isMulticast = b0 == 0xFF // ff00::/8
                isUnspecified || isLinkLocal || isMulticast
            }
            else -> true
        }
    }

    private fun isAllowedPrivateOrLocalIpBytes(rawBytes: ByteArray): Boolean {
        val bytes = unwrapIpv4MappedIfPresent(rawBytes)
        if (isDisallowedIpAddressBytes(bytes)) return false
        return when (bytes.size) {
            4 -> {
                val b0 = bytes[0].toInt() and 0xFF
                val b1 = bytes[1].toInt() and 0xFF
                b0 == 127 || // 127.0.0.0/8 loopback
                    b0 == 10 || // 10.0.0.0/8 RFC-1918
                    (b0 == 172 && b1 in 16..31) || // 172.16.0.0/12 RFC-1918
                    (b0 == 192 && b1 == 168) // 192.168.0.0/16 RFC-1918
            }
            16 -> {
                val isLoopback = (0 until 15).all { bytes[it].toInt() == 0 } && (bytes[15].toInt() and 0xFF) == 1
                val isUla = (bytes[0].toInt() and 0xFE) == 0xFC // fc00::/7
                isLoopback || isUla
            }
            else -> false
        }
    }
}

data class AiPreferences(
    val providerPreset: AiProviderPreset = AiProviderPreset.GEMINI,
    val customProtocol: AiProviderProtocol = AiProviderProtocol.OPENAI_COMPATIBLE,
    val customBaseUrl: String = "",
    val allowLocalHttp: Boolean = false,
    val selectedModelId: String = GeminiModelPreset.GEMINI_HELIUM.modelId,
    val selectedPreset: GeminiModelPreset = GeminiModelPreset.GEMINI_HELIUM,
    val useCustomModel: Boolean = false,
    val customModelId: String = "",
    val googleSearchGroundingEnabled: Boolean = false,
    val routingMode: AiRoutingMode = AiRoutingMode.AUTO,
) {
    val effectiveProtocol: AiProviderProtocol
        get() = if (providerPreset == AiProviderPreset.CUSTOM) customProtocol else providerPreset.defaultProtocol

    val effectiveBaseUrl: String
        get() = when (providerPreset) {
            AiProviderPreset.CUSTOM -> customBaseUrl.trim().trimEnd('/')
            AiProviderPreset.OLLAMA_LOCAL -> customBaseUrl.trim().trimEnd('/').ifEmpty { providerPreset.defaultBaseUrl }
            else -> providerPreset.defaultBaseUrl
        }

    val effectiveAllowLocalHttp: Boolean
        get() = providerPreset.supportsLocalHttp && allowLocalHttp

    val effectiveGoogleSearchGroundingEnabled: Boolean
        get() = googleSearchGroundingEnabled && effectiveProtocol == AiProviderProtocol.GEMINI

    val requiresApiKey: Boolean
        get() = providerPreset.requiresApiKey

    fun effectiveRoutingMode(onDeviceNanoSupported: Boolean): AiRoutingMode =
        if (onDeviceNanoSupported) {
            routingMode
        } else {
            when (routingMode) {
                AiRoutingMode.AUTO -> AiRoutingMode.BYOK_ONLY
                AiRoutingMode.NANO_ONLY -> AiRoutingMode.DISABLED
                AiRoutingMode.BYOK_ONLY -> AiRoutingMode.BYOK_ONLY
                AiRoutingMode.DISABLED -> AiRoutingMode.DISABLED
            }
        }

    val activeModelId: String
        get() {
            val protocol = effectiveProtocol
            if (useCustomModel && customModelId.isNotBlank() && AiModelValidation.isValidModelId(customModelId, protocol)) {
                return customModelId.trim()
            }
            if (selectedModelId.isNotBlank() && AiModelValidation.isValidModelId(selectedModelId, protocol)) {
                return selectedModelId.trim()
            }
            return if (providerPreset == AiProviderPreset.GEMINI) {
                selectedPreset.modelId
            } else {
                providerPreset.defaultModelId
            }
        }
}
