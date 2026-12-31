package com.kcalio.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

class AiPreferencesTest {

    @Test
    fun aiEndpointValidation_acceptsHttpsAndNormalizesAuthorityPathAndCase() {
        val cases = listOf(
            "HTTPS://API.OPENAI.COM/v1/" to "https://api.openai.com/v1",
            "  https://generativelanguage.googleapis.com/  " to "https://generativelanguage.googleapis.com",
            "https://openrouter.ai/api/v1/" to "https://openrouter.ai/api/v1",
            "https://localhost:8443/v1/" to "https://localhost:8443/v1",
            "https://8.8.8.8/v1" to "https://8.8.8.8/v1",
            "https://[2001:4860:4860::8888]/v1/" to "https://[2001:4860:4860::8888]/v1",
            "https://[::1]:8443/v1" to "https://[::1]:8443/v1",
        )

        for ((raw, expected) in cases) {
            val resAllowed = AiEndpointValidation.validate(raw, allowLocalHttp = true)
            val resDisallowed = AiEndpointValidation.validate(raw, allowLocalHttp = false)
            assertTrue("Expected Valid for $raw with allowLocalHttp=true, got $resAllowed", resAllowed is EndpointValidationResult.Valid)
            assertTrue("Expected Valid for $raw with allowLocalHttp=false, got $resDisallowed", resDisallowed is EndpointValidationResult.Valid)
            val valid = resDisallowed as EndpointValidationResult.Valid
            assertEquals(expected, valid.normalizedUrl)
            assertFalse(valid.isHttp)
            assertEquals(expected, AiEndpointValidation.normalizeAndValidate(raw, allowLocalHttp = false))
            assertTrue(AiEndpointValidation.isValidEndpoint(raw, allowLocalHttp = false))
        }
    }

    @Test
    fun aiEndpointValidation_acceptsLocalAndPrivateHttpOnlyWhenAllowLocalHttpEnabled() {
        val localHttpCases = listOf(
            "http://127.0.0.1:11434/v1/" to "http://127.0.0.1:11434/v1",
            "http://127.255.0.1:8080/v1" to "http://127.255.0.1:8080/v1",
            "http://localhost:11434/v1/" to "http://localhost:11434/v1",
            "http://LOCALHOST:11434" to "http://localhost:11434",
            "http://[::1]:11434/v1/" to "http://[::1]:11434/v1",
            "http://[0:0:0:0:0:0:0:1]:11434/v1" to "http://[0:0:0:0:0:0:0:1]:11434/v1",
            "http://[::ffff:127.0.0.1]:11434/v1" to "http://[::ffff:127.0.0.1]:11434/v1",
            "http://10.0.0.5:8080/v1" to "http://10.0.0.5:8080/v1",
            "http://172.16.0.1:8080/v1" to "http://172.16.0.1:8080/v1",
            "http://172.31.255.254:8080/v1" to "http://172.31.255.254:8080/v1",
            "http://192.168.1.50:11434/v1" to "http://192.168.1.50:11434/v1",
            "http://[fd00::1]:11434/v1" to "http://[fd00::1]:11434/v1",
            "http://[fc00::1]:11434/v1" to "http://[fc00::1]:11434/v1",
            "http://ollama.local:11434/v1" to "http://ollama.local:11434/v1",
            "http://my-mac.lan.local:8080/v1" to "http://my-mac.lan.local:8080/v1",
        )

        for ((raw, expected) in localHttpCases) {
            val allowed = AiEndpointValidation.validate(raw, allowLocalHttp = true)
            assertTrue("Expected Valid when allowLocalHttp=true for $raw, got $allowed", allowed is EndpointValidationResult.Valid)
            val valid = allowed as EndpointValidationResult.Valid
            assertEquals(expected, valid.normalizedUrl)
            assertTrue(valid.isHttp)
            assertTrue(valid.isPrivateOrLocalHost)

            val disallowed = AiEndpointValidation.validate(raw, allowLocalHttp = false)
            assertTrue("Expected Invalid when allowLocalHttp=false for $raw, got $disallowed", disallowed is EndpointValidationResult.Invalid)
            assertFalse(AiEndpointValidation.isValidEndpoint(raw, allowLocalHttp = false))
        }
    }

    @Test
    fun aiEndpointValidation_rejectsPublicHttpAndNonPrivateIpRangesEvenWhenAllowLocalHttpEnabled() {
        val publicHttpUrls = listOf(
            "http://example.com/v1",
            "http://api.openai.com/v1",
            "http://8.8.8.8/v1",
            "http://172.15.255.254:8080/v1",
            "http://172.32.0.1:8080/v1",
            "http://192.169.1.1/v1",
            "http://11.0.0.1/v1",
            "http://[::ffff:8.8.8.8]/v1",
            "http://[2001:4860:4860::8888]/v1",
            "http://.local:11434/v1",
            "http://local:11434/v1",
            "http://not-local.com/v1",
        )

        for (url in publicHttpUrls) {
            val res = AiEndpointValidation.validate(url, allowLocalHttp = true)
            assertTrue("Expected Invalid for public http URL $url, got $res", res is EndpointValidationResult.Invalid)
            try {
                AiEndpointValidation.normalizeAndValidate(url, allowLocalHttp = true)
                fail("Expected IllegalArgumentException for $url")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun aiEndpointValidation_rejectsUnspecifiedLinkLocalMulticastAndZoneIdsForBothSchemes() {
        val disallowedHostUrls = listOf(
            "http://0.0.0.0:11434/v1",
            "https://0.0.0.0/v1",
            "http://[::0]:11434/v1",
            "https://[::0]/v1",
            "http://[::]:11434/v1",
            "http://[0:0:0:0:0:0:0:0]:11434/v1",
            "https://[0:0:0:0:0:0:0:0]/v1",
            "http://169.254.169.254/latest/meta-data",
            "https://169.254.169.254/v1",
            "http://[fe80::1]:8080/v1",
            "https://[fe80::1]/v1",
            "http://[fe80::1%eth0]:8080/v1",
            "https://[fe80::1%eth0]/v1",
            "http://[::1%25lo]:11434/v1",
            "http://[::ffff:169.254.169.254]/v1",
            "https://[::ffff:169.254.169.254]/v1",
            "http://[::ffff:0.0.0.0]/v1",
            "https://[::ffff:0.0.0.0]/v1",
            "http://224.0.0.1/v1",
            "https://224.0.0.1/v1",
            "http://[ff02::1]/v1",
            "https://[ff02::1]/v1",
        )

        for (url in disallowedHostUrls) {
            for (allowLocal in listOf(false, true)) {
                val res = AiEndpointValidation.validate(url, allowLocalHttp = allowLocal)
                assertTrue(
                    "Expected Invalid for $url (allowLocalHttp=$allowLocal), got $res",
                    res is EndpointValidationResult.Invalid,
                )
            }
        }
    }

    @Test
    fun aiEndpointValidation_rejectsNonCanonicalIpv4TrailingDotsUserinfoQueryFragmentTraversalAndBadSchemes() {
        val malformedUrls = listOf(
            "",
            "   ",
            "https://api.openai.com/v1 with space",
            "https://api.openai.com\n/v1",
            "http://2130706433:11434/v1",
            "https://2130706433/v1",
            "http://0177.0.0.1:11434/v1",
            "http://127.1:11434/v1",
            "http://0x7f.0.0.1:11434/v1",
            "http://localhost.:11434/v1",
            "http://ollama.local.:11434/v1",
            "https://api.openai.com./v1",
            "http://user:pass@localhost:11434/v1",
            "https://user@api.openai.com/v1",
            "https://api.openai.com/v1?key=secret",
            "http://localhost:11434/v1?foo=bar",
            "https://api.openai.com/v1#fragment",
            "http://localhost:11434/v1#fragment",
            "https://api.openai.com/v1/../v2",
            "http://localhost:11434/v1/./chat",
            "https://api.openai.com/v1/%2e%2e/secret",
            "https://api.openai.com/v1/.%2e/secret",
            "ftp://localhost:21/v1",
            "file:///etc/passwd",
            "ws://localhost:11434/v1",
            "javascript:alert(1)",
            "https://api.openai.com:0/v1",
            "https://api.openai.com:65536/v1",
            "https://api.openai.com:/v1",
            "http://::1:11434/v1",
            "https://[not-ipv6]/v1",
            "https://[1::2::3]/v1",
        )

        for (url in malformedUrls) {
            for (allowLocal in listOf(false, true)) {
                val res = AiEndpointValidation.validate(url, allowLocalHttp = allowLocal)
                assertTrue(
                    "Expected Invalid for malformed URL '$url' (allowLocalHttp=$allowLocal), got $res",
                    res is EndpointValidationResult.Invalid,
                )
            }
        }
    }

    @Test
    fun aiEndpointValidation_hostAndInetAddressClassificationMatchesPolicy() {
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("localhost"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("LOCALHOST"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("ollama.local"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("127.0.0.1"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("10.1.2.3"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("172.16.0.1"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("172.31.255.254"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("192.168.0.10"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("[::1]"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("fd12:3456:789a::1"))
        assertTrue(AiEndpointValidation.isPrivateOrLocalHost("[::ffff:192.168.1.10]"))

        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("localhost."))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("ollama.local."))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost(".local"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("0.0.0.0"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("[::0]"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("169.254.169.254"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("[fe80::1]"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("[fe80::1%eth0]"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("[::ffff:169.254.169.254]"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("[::ffff:8.8.8.8]"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("172.15.0.1"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("172.32.0.1"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("example.com"))
        assertFalse(AiEndpointValidation.isPrivateOrLocalHost("8.8.8.8"))

        // InetAddress classification
        assertTrue(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))))
        assertTrue(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(10, 0, 0, 1))))
        assertTrue(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(172.toByte(), 20, 0, 1))))
        assertTrue(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 10))))
        assertTrue(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByName("::1")))
        assertTrue(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByName("fd00::1")))

        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))))
        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByName("::")))
        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))))
        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByName("fe80::1")))
        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(224.toByte(), 0, 0, 1))))
        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))))
        assertFalse(AiEndpointValidation.isAllowedPrivateOrLocalAddress(InetAddress.getByName("2001:4860:4860::8888")))
    }

    @Test
    fun aiModelValidation_enforcesStrictGeminiRulesAndExtendedOpenAiAnthropicRules() {
        // GEMINI strict rules
        assertTrue(AiModelValidation.isValidModelId("gemini-helium", AiProviderProtocol.GEMINI))
        assertTrue(AiModelValidation.isValidModelId("gemini-3.6-flash_01", AiProviderProtocol.GEMINI))
        assertTrue(AiModelValidation.isValidModelId("a" + "b".repeat(127), AiProviderProtocol.GEMINI))
        assertFalse(AiModelValidation.isValidModelId("google/gemini-2.5-flash", AiProviderProtocol.GEMINI))
        assertFalse(AiModelValidation.isValidModelId("qwen2.5:7b", AiProviderProtocol.GEMINI))
        assertFalse(AiModelValidation.isValidModelId("a" + "b".repeat(128), AiProviderProtocol.GEMINI))

        // OPENAI_COMPATIBLE & ANTHROPIC allow '/' and ':'
        for (protocol in listOf(AiProviderProtocol.OPENAI_COMPATIBLE, AiProviderProtocol.ANTHROPIC)) {
            assertTrue(AiModelValidation.isValidModelId("google/gemini-2.5-flash", protocol))
            assertTrue(AiModelValidation.isValidModelId("meta-llama/llama-4-scout-17b-16e-instruct", protocol))
            assertTrue(AiModelValidation.isValidModelId("qwen2.5:7b", protocol))
            assertTrue(AiModelValidation.isValidModelId("llama3.2-vision:11b", protocol))
            assertTrue(AiModelValidation.isValidModelId("claude-sonnet-4-5", protocol))
            assertEquals(
                "org/model:v1",
                AiModelValidation.requireValidModelId("  org/model:v1  ", protocol),
            )
        }

        // Rejects traversal, double slashes, trailing '/' or ':', query/ampersand, whitespace, >128 chars
        val universalInvalid = listOf(
            "",
            "   ",
            "org..model",
            "org/../evil",
            "org//model",
            "org/model/",
            "qwen2.5:",
            "model?key=1",
            "model&foo=bar",
            "model with space",
            "model\tname",
            ".leading-dot",
            "-leading-dash",
            "/leading-slash",
            ":leading-colon",
            "a" + "b".repeat(128),
        )
        for (protocol in AiProviderProtocol.entries) {
            for (badId in universalInvalid) {
                assertFalse("[$protocol] Expected invalid model ID: $badId", AiModelValidation.isValidModelId(badId, protocol))
                try {
                    AiModelValidation.requireValidModelId(badId, protocol)
                    fail("[$protocol] Expected IllegalArgumentException for '$badId'")
                } catch (_: IllegalArgumentException) {
                    // Expected
                }
            }
        }
    }

    @Test
    fun aiPreferences_effectiveHelpersNormalizeProtocolUrlLocalHttpGroundingAndRoutingMode() {
        // 1. Cloud presets ignore customProtocol/customBaseUrl/allowLocalHttp and gate grounding to GEMINI
        val openRouterPrefs = AiPreferences(
            providerPreset = AiProviderPreset.OPENROUTER,
            customProtocol = AiProviderProtocol.GEMINI,
            customBaseUrl = "http://127.0.0.1:11434/v1/",
            allowLocalHttp = true,
            selectedModelId = "google/gemini-2.5-flash",
            googleSearchGroundingEnabled = true,
            routingMode = AiRoutingMode.AUTO,
        )
        assertEquals(AiProviderProtocol.OPENAI_COMPATIBLE, openRouterPrefs.effectiveProtocol)
        assertEquals("https://openrouter.ai/api/v1", openRouterPrefs.effectiveBaseUrl)
        assertFalse(openRouterPrefs.effectiveAllowLocalHttp)
        assertFalse(openRouterPrefs.effectiveGoogleSearchGroundingEnabled)
        assertTrue(openRouterPrefs.requiresApiKey)
        assertEquals("google/gemini-2.5-flash", openRouterPrefs.activeModelId)

        // 2. GEMINI grounding stays enabled
        val geminiPrefs = AiPreferences(
            providerPreset = AiProviderPreset.GEMINI,
            googleSearchGroundingEnabled = true,
            routingMode = AiRoutingMode.AUTO,
        )
        assertEquals(AiProviderProtocol.GEMINI, geminiPrefs.effectiveProtocol)
        assertEquals("https://generativelanguage.googleapis.com", geminiPrefs.effectiveBaseUrl)
        assertTrue(geminiPrefs.effectiveGoogleSearchGroundingEnabled)

        // 3. OLLAMA_LOCAL defaults baseUrl when customBaseUrl is blank, strips trailing slash, allows local HTTP
        val ollamaDefault = AiPreferences(
            providerPreset = AiProviderPreset.OLLAMA_LOCAL,
            customBaseUrl = "  ",
            allowLocalHttp = true,
            selectedModelId = "qwen2.5:7b",
        )
        assertEquals("http://127.0.0.1:11434/v1", ollamaDefault.effectiveBaseUrl)
        assertTrue(ollamaDefault.effectiveAllowLocalHttp)
        assertFalse(ollamaDefault.requiresApiKey)

        val ollamaCustom = ollamaDefault.copy(customBaseUrl = " http://192.168.1.50:11434/v1/ ")
        assertEquals("http://192.168.1.50:11434/v1", ollamaCustom.effectiveBaseUrl)

        // 4. CUSTOM + GEMINI enables grounding and honors customProtocol & customBaseUrl
        val customGemini = AiPreferences(
            providerPreset = AiProviderPreset.CUSTOM,
            customProtocol = AiProviderProtocol.GEMINI,
            customBaseUrl = " http://127.0.0.1:9000/proxy/ ",
            allowLocalHttp = true,
            googleSearchGroundingEnabled = true,
            selectedModelId = "gemini-2.5-flash",
        )
        assertEquals(AiProviderProtocol.GEMINI, customGemini.effectiveProtocol)
        assertEquals("http://127.0.0.1:9000/proxy", customGemini.effectiveBaseUrl)
        assertTrue(customGemini.effectiveAllowLocalHttp)
        assertTrue(customGemini.effectiveGoogleSearchGroundingEnabled)
        assertFalse(customGemini.requiresApiKey)

        // 5. effectiveRoutingMode(onDeviceNanoSupported)
        val cases = listOf(
            AiRoutingMode.AUTO to AiRoutingMode.BYOK_ONLY,
            AiRoutingMode.NANO_ONLY to AiRoutingMode.DISABLED,
            AiRoutingMode.BYOK_ONLY to AiRoutingMode.BYOK_ONLY,
            AiRoutingMode.DISABLED to AiRoutingMode.DISABLED,
        )
        for ((storedMode, expectedFossMode) in cases) {
            val p = AiPreferences(routingMode = storedMode)
            assertEquals(storedMode, p.effectiveRoutingMode(onDeviceNanoSupported = true))
            assertEquals(expectedFossMode, p.effectiveRoutingMode(onDeviceNanoSupported = false))
        }

        // 6. activeModelId falls back when stored selectedModelId is invalid for effectiveProtocol
        val fallbackPrefs = AiPreferences(
            providerPreset = AiProviderPreset.GEMINI,
            selectedModelId = "google/gemini-2.5-flash", // invalid for GEMINI
            selectedPreset = GeminiModelPreset.GEMINI_3_6_FLASH,
            useCustomModel = true,
            customModelId = "qwen2.5:7b", // invalid for GEMINI
        )
        assertEquals(GeminiModelPreset.GEMINI_3_6_FLASH.modelId, fallbackPrefs.activeModelId)

        // 7. All 7 presets have expected non-empty defaults except CUSTOM
        assertEquals(7, AiProviderPreset.entries.size)
        for (preset in AiProviderPreset.entries) {
            if (preset == AiProviderPreset.CUSTOM) {
                assertEquals("", preset.defaultBaseUrl)
                assertEquals("", preset.defaultModelId)
                assertTrue(preset.modelOptions.isEmpty())
                assertTrue(preset.supportsBaseUrlEdit)
                assertTrue(preset.supportsLocalHttp)
                assertFalse(preset.requiresApiKey)
            } else {
                assertTrue(preset.defaultBaseUrl.isNotBlank())
                assertTrue(preset.defaultModelId.isNotBlank())
                assertTrue(preset.modelOptions.isNotEmpty())
                assertTrue(AiModelValidation.isValidModelId(preset.defaultModelId, preset.defaultProtocol))
            }
        }
    }
}
