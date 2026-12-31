package com.kcalio.app.data.barcode

import com.kcalio.app.BuildConfig
import com.kcalio.app.data.ai.createNoRedirectOkHttpEngine
import com.kcalio.app.domain.model.BarcodeProductSource
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFoodFactsClientAndParserTest {

    @Test
    fun fetchProduct_sendsExactV2UrlFieldsAndUserAgent_andParsesCompleteProduct() = runBlocking {
        var capturedUrl = ""
        var capturedMethod: HttpMethod? = null
        var capturedUserAgent: String? = null
        var capturedAccept: String? = null

        val payload = """
            {
              "code": "4006381333931",
              "status": 1,
              "product": {
                "code": "4006381333931",
                "product_name": "Haselnuss-Nougat-Creme",
                "product_name_en": "Hazelnut Spread",
                "brands": "Ferrero, ferrero , Kinder",
                "serving_size": "1 tbsp (15 g)",
                "serving_quantity": 15,
                "serving_quantity_unit": "g",
                "nutriments": {
                  "energy-kcal_100g": 539.0,
                  "proteins_100g": 6.3,
                  "carbohydrates_100g": 57.5,
                  "fat_100g": 30.9
                },
                "nutrition_data_per": "100g"
              }
            }
        """.trimIndent()

        val engine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedMethod = request.method
            capturedUserAgent = request.headers[HttpHeaders.UserAgent]
            capturedAccept = request.headers[HttpHeaders.Accept]
            respond(
                content = payload,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }

        val client = OpenFoodFactsClient(engine)
        val fetchResult = try {
            client.fetchProduct("400-6381-333931")
        } finally {
            client.close()
        }

        assertEquals(HttpMethod.Get, capturedMethod)
        assertEquals(
            "https://world.openfoodfacts.org/api/v2/product/4006381333931.json" +
                "?fields=code,product_name,product_name_en,generic_name,generic_name_en,brands,serving_size,serving_quantity,serving_quantity_unit,quantity,nutriments,nutrition_data_per,nutrition_data_prepared,nutrition_data_prepared_per",
            capturedUrl,
        )
        assertEquals("application/json", capturedAccept)
        assertNotNull(capturedUserAgent)
        assertTrue(
            "Expected User-Agent starting with 'Kcalio/', got '$capturedUserAgent'",
            capturedUserAgent!!.startsWith("Kcalio/${BuildConfig.VERSION_NAME}"),
        )
        assertTrue(capturedUserAgent!!.contains("https://github.com/VGITA777/Kcalio"))

        assertTrue("Expected Found, got $fetchResult", fetchResult is OpenFoodFactsFetchResult.Found)
        val rawJson = (fetchResult as OpenFoodFactsFetchResult.Found).rawJson

        val parsed = OpenFoodFactsParser.parse(
            rawJson = rawJson,
            queriedBarcode = "4006381333931",
            nowEpochMs = 1_750_000_000_000L,
        )
        assertTrue("Expected Complete, got $parsed", parsed is OpenFoodFactsParseResult.Complete)
        val product = (parsed as OpenFoodFactsParseResult.Complete).product
        assertEquals("4006381333931", product.barcode)
        assertEquals("Hazelnut Spread", product.name)
        assertEquals("Ferrero, Kinder", product.brand)
        assertEquals(539.0, product.kcalPer100g, 1e-6)
        assertEquals(6.3, product.proteinPer100g, 1e-6)
        assertEquals(57.5, product.carbsPer100g, 1e-6)
        assertEquals(30.9, product.fatPer100g, 1e-6)
        assertEquals(BarcodeProductSource.OPEN_FOOD_FACTS, product.source)
        assertEquals(1_750_000_000_000L, product.cachedAt)
        assertEquals(1_750_000_000_000L, product.lastScannedAt)
        assertEquals(1, product.portions.size)
        val portion = product.portions.single()
        assertEquals("tbsp", portion.unitLabel)
        assertEquals(15.0, portion.gramsPerUnit, 1e-6)
        assertEquals(1.0, portion.defaultQuantity, 1e-6)
    }

    @Test
    fun fetchProduct_mapsHttp404StatusZero429500RedirectsMalformedJsonOversizedAndBadBarcode() = runBlocking {
        // 1. HTTP 404 -> NotFound
        OpenFoodFactsClient(
            MockEngine {
                respond(content = "{}", status = HttpStatusCode.NotFound)
            },
        ).use { client ->
            assertEquals(OpenFoodFactsFetchResult.NotFound, client.fetchProduct("4006381333931"))
        }

        // 2. HTTP 200 with status == 0 -> NotFound
        OpenFoodFactsClient(
            MockEngine {
                respond(
                    content = """{"code":"4006381333931","status":0,"status_verbose":"product not found"}""",
                    status = HttpStatusCode.OK,
                )
            },
        ).use { client ->
            assertEquals(OpenFoodFactsFetchResult.NotFound, client.fetchProduct("4006381333931"))
        }

        // 3. HTTP 429 -> RateLimited
        OpenFoodFactsClient(
            MockEngine {
                respond(content = "Too Many Requests", status = HttpStatusCode.TooManyRequests)
            },
        ).use { client ->
            assertEquals(OpenFoodFactsFetchResult.RateLimited, client.fetchProduct("4006381333931"))
        }

        // 4. HTTP 500 -> NetworkError
        OpenFoodFactsClient(
            MockEngine {
                respond(content = "Internal Server Error", status = HttpStatusCode.InternalServerError)
            },
        ).use { client ->
            val result = client.fetchProduct("4006381333931")
            assertTrue("Expected NetworkError for 500, got $result", result is OpenFoodFactsFetchResult.NetworkError)
            assertTrue((result as OpenFoodFactsFetchResult.NetworkError).message.contains("500"))
        }

        // 5. HTTP 302 redirect is NOT followed and returns NetworkError
        val redirectEngine = MockEngine {
            respond(
                content = "",
                status = HttpStatusCode.Found,
                headers = headersOf(HttpHeaders.Location, "https://evil.example.com/product.json"),
            )
        }
        OpenFoodFactsClient(redirectEngine).use { client ->
            val result = client.fetchProduct("4006381333931")
            assertTrue("Expected NetworkError for 302 redirect, got $result", result is OpenFoodFactsFetchResult.NetworkError)
            assertEquals(1, redirectEngine.requestHistory.size)
            assertTrue((result as OpenFoodFactsFetchResult.NetworkError).message.contains("302"))
        }

        // 6. Malformed JSON on HTTP 200 -> NetworkError
        OpenFoodFactsClient(
            MockEngine {
                respond(content = "{not-valid-json", status = HttpStatusCode.OK)
            },
        ).use { client ->
            val result = client.fetchProduct("4006381333931")
            assertTrue("Expected NetworkError for malformed JSON, got $result", result is OpenFoodFactsFetchResult.NetworkError)
        }

        // 7a. Oversized body (> 1 MB) declared via Content-Length -> NetworkError
        OpenFoodFactsClient(
            MockEngine {
                respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(
                        HttpHeaders.ContentLength,
                        (OpenFoodFactsClient.MAX_RESPONSE_BYTES + 1).toString(),
                    ),
                )
            },
        ).use { client ->
            val result = client.fetchProduct("4006381333931")
            assertTrue("Expected NetworkError for oversized Content-Length, got $result", result is OpenFoodFactsFetchResult.NetworkError)
        }

        // 7b. Oversized streaming body (> 1 MB) without Content-Length header -> NetworkError
        val oversizedBytes = ByteArray(OpenFoodFactsClient.MAX_RESPONSE_BYTES + 64) { 'a'.code.toByte() }
        OpenFoodFactsClient(
            MockEngine {
                respond(
                    content = ByteReadChannel(oversizedBytes),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            },
        ).use { client ->
            val result = client.fetchProduct("4006381333931")
            assertTrue("Expected NetworkError for oversized streamed body, got $result", result is OpenFoodFactsFetchResult.NetworkError)
        }

        // 8. Malformed/short barcode does not issue network call
        val noCallEngine = MockEngine { error("Should not issue HTTP request for invalid barcode") }
        OpenFoodFactsClient(noCallEngine).use { client ->
            assertEquals(OpenFoodFactsFetchResult.NotFound, client.fetchProduct("1234"))
            assertTrue(noCallEngine.requestHistory.isEmpty())
        }
    }

    @Test
    fun parse_convertsKjOnlyToKcal_andNormalizesServingOnlyNutriments() {
        val kjOnlyJson = """
            {
              "status": 1,
              "product": {
                "code": "012345678905",
                "product_name": "Sparkling Oat Drink",
                "brands": "Oatly",
                "serving_size": "1 cup (240 ml)",
                "nutriments": {
                  "energy-kj_100g": 418.4,
                  "proteins_100g": 1.0,
                  "carbohydrates_100g": 6.5,
                  "fat_100g": 1.5
                }
              }
            }
        """.trimIndent()

        val kjResult = OpenFoodFactsParser.parse(kjOnlyJson, "012345678905", nowEpochMs = 5000L)
        assertTrue("Expected Complete for kJ-only payload, got $kjResult", kjResult is OpenFoodFactsParseResult.Complete)
        val kjProduct = (kjResult as OpenFoodFactsParseResult.Complete).product
        assertEquals(100.0, kjProduct.kcalPer100g, 1e-6)
        assertEquals(1.0, kjProduct.proteinPer100g, 1e-6)
        assertEquals(6.5, kjProduct.carbsPer100g, 1e-6)
        assertEquals(1.5, kjProduct.fatPer100g, 1e-6)
        assertEquals("cup", kjProduct.portions.single().unitLabel)
        assertEquals(240.0, kjProduct.portions.single().gramsPerUnit, 1e-6)

        // Serving-only fields normalized to per 100g (40g bar -> x2.5)
        val servingOnlyJson = """
            {
              "status": 1,
              "product": {
                "code": "036000291452",
                "product_name_en": "Peanut Protein Bar",
                "brands": "Trail Co",
                "serving_size": "1 bar (40 g)",
                "nutriments": {
                  "energy-kcal_serving": 160.0,
                  "proteins_serving": 10.0,
                  "carbohydrates_serving": 12.0,
                  "fat_serving": 6.0
                }
              }
            }
        """.trimIndent()

        val servingResult = OpenFoodFactsParser.parse(servingOnlyJson, "036000291452", nowEpochMs = 6000L)
        assertTrue("Expected Complete for serving-only payload, got $servingResult", servingResult is OpenFoodFactsParseResult.Complete)
        val servingProduct = (servingResult as OpenFoodFactsParseResult.Complete).product
        assertEquals(400.0, servingProduct.kcalPer100g, 1e-6)
        assertEquals(25.0, servingProduct.proteinPer100g, 1e-6)
        assertEquals(30.0, servingProduct.carbsPer100g, 1e-6)
        assertEquals(15.0, servingProduct.fatPer100g, 1e-6)
        assertEquals("bar", servingProduct.portions.single().unitLabel)
        assertEquals(40.0, servingProduct.portions.single().gramsPerUnit, 1e-6)

        // Unsuffixed nutriments with nutrition_data_per = "serving" and kJ-only serving
        val unsuffixedServingKjJson = """
            {
              "status": 1,
              "product": {
                "code": "96385074",
                "product_name": "Mini Crackers",
                "serving_quantity": 2,
                "serving_quantity_unit": "oz",
                "nutrition_data_per": "serving",
                "nutriments": {
                  "energy-kj": 836.8,
                  "proteins": 4.0,
                  "carbohydrates": 30.0,
                  "fat": 5.0
                }
              }
            }
        """.trimIndent()

        val expectedServingGrams = 2.0 * 28.3495
        val scale = 100.0 / expectedServingGrams
        val unsuffixedResult = OpenFoodFactsParser.parse(unsuffixedServingKjJson, "96385074")
        assertTrue(unsuffixedResult is OpenFoodFactsParseResult.Complete)
        val unsuffixedProduct = (unsuffixedResult as OpenFoodFactsParseResult.Complete).product
        assertEquals(200.0 * scale, unsuffixedProduct.kcalPer100g, 1e-4)
        assertEquals(4.0 * scale, unsuffixedProduct.proteinPer100g, 1e-4)
        assertEquals("oz", unsuffixedProduct.portions.single().unitLabel)
        assertEquals(28.3495, unsuffixedProduct.portions.single().gramsPerUnit, 1e-6)
        assertEquals(2.0, unsuffixedProduct.portions.single().defaultQuantity, 1e-6)
    }

    @Test
    fun parse_returnsPartialMetadataWhenNutritionIncomplete_andEmptyOnMissingNameOrStatusZero() {
        val noNutrimentsJson = """
            {
              "status": 1,
              "product": {
                "code": "4006381333931",
                "product_name": "Artisan Granola",
                "brands": "Valley Farm",
                "serving_size": "1 pouch (50 g)"
              }
            }
        """.trimIndent()
        val partialNoNutriments = OpenFoodFactsParser.parse(noNutrimentsJson, "4006381333931")
        assertTrue(partialNoNutriments is OpenFoodFactsParseResult.Partial)
        val meta1 = (partialNoNutriments as OpenFoodFactsParseResult.Partial).metadata
        assertEquals("4006381333931", meta1.barcode)
        assertEquals("Artisan Granola", meta1.name)
        assertEquals("Valley Farm", meta1.brand)
        assertEquals("pouch", meta1.suggestedPortion?.unitLabel)
        assertEquals(50.0, meta1.suggestedPortion?.gramsPerUnit ?: 0.0, 1e-6)

        // Non-zero kcal with no macros at all -> Partial
        val kcalWithoutMacrosJson = """
            {
              "status": 1,
              "product": {
                "code": "4006381333931",
                "product_name": "Mystery Snack",
                "nutriments": {
                  "energy-kcal_100g": 250.0
                }
              }
            }
        """.trimIndent()
        assertTrue(OpenFoodFactsParser.parse(kcalWithoutMacrosJson, "4006381333931") is OpenFoodFactsParseResult.Partial)

        // Zero-calorie water with kcal == 0.0 and no macros -> Complete
        val zeroKcalWaterJson = """
            {
              "status": 1,
              "product": {
                "code": "4006381333931",
                "product_name": "Spring Water",
                "nutriments": {
                  "energy-kcal_100g": 0.0
                }
              }
            }
        """.trimIndent()
        val waterResult = OpenFoodFactsParser.parse(zeroKcalWaterJson, "4006381333931")
        assertTrue(waterResult is OpenFoodFactsParseResult.Complete)
        assertEquals(0.0, (waterResult as OpenFoodFactsParseResult.Complete).product.kcalPer100g, 1e-9)

        // Empty cases
        assertEquals(OpenFoodFactsParseResult.Empty, OpenFoodFactsParser.parse("", "4006381333931"))
        assertEquals(OpenFoodFactsParseResult.Empty, OpenFoodFactsParser.parse("{bad", "4006381333931"))
        assertEquals(
            OpenFoodFactsParseResult.Empty,
            OpenFoodFactsParser.parse("""{"status":0,"product":{"product_name":"X"}}""", "4006381333931"),
        )
        assertEquals(
            OpenFoodFactsParseResult.Empty,
            OpenFoodFactsParser.parse("""{"status":1,"product":{"brands":"Only Brand"}}""", "4006381333931"),
        )
    }

    @Test
    fun okHttpEngine_allowsOpenFoodFactsQueryParametersWhileStrictByokEngineRejectsThem() = runBlocking {
        var strictDnsHost: String? = null
        OpenFoodFactsClient(
            engine = createNoRedirectOkHttpEngine(
                dnsLookup = { host ->
                    strictDnsHost = host
                    throw UnknownHostException("hermetic")
                },
                allowQueryParameters = false,
            ),
        ).use { strictClient ->
            val result = strictClient.fetchProduct("4807770270055")
            assertTrue("Expected NetworkError from strict BYOK policy, got $result", result is OpenFoodFactsFetchResult.NetworkError)
            assertTrue((result as OpenFoodFactsFetchResult.NetworkError).message.contains("query parameters"))
            assertNull("Strict BYOK interceptor should fail before DNS resolution", strictDnsHost)
        }

        var offDnsHost: String? = null
        OpenFoodFactsClient(
            engine = createNoRedirectOkHttpEngine(
                dnsLookup = { host ->
                    offDnsHost = host
                    throw UnknownHostException("hermetic")
                },
                allowQueryParameters = true,
            ),
        ).use { offClient ->
            val result = offClient.fetchProduct("4807770270055")
            assertTrue("Expected hermetic DNS NetworkError, got $result", result is OpenFoodFactsFetchResult.NetworkError)
            assertEquals("world.openfoodfacts.org", offDnsHost)
        }
    }

    @Test
    fun parse_supportsPreparedNutriments_energyFallback_andGenericNameFallback() {
        // Real Open Food Facts payload shape for 4807770270055 (Lucky Me! Instant Pancit Canton)
        val pancitCantonJson = """
            {
              "code": "4807770270055",
              "status": 1,
              "status_verbose": "product found",
              "product": {
                "code": "4807770270055",
                "product_name": "Instant Pancit Canton Original Flavour",
                "product_name_en": "Instant Pancit Canton Original Flavour",
                "brands": "Lucky Me!",
                "serving_size": "60 g",
                "serving_quantity": 60,
                "serving_quantity_unit": "g",
                "quantity": "60g",
                "nutrition_data_per": "serving",
                "nutrition_data_prepared": "on",
                "nutrition_data_prepared_per": "100g",
                "nutriments": {
                  "energy-kcal_prepared": 450,
                  "energy-kcal_prepared_100g": 450,
                  "energy-kcal_prepared_serving": 270,
                  "energy-kj_prepared_100g": 1956.66666666667,
                  "energy_prepared_100g": 1956.66666666667,
                  "proteins_prepared": 11.6666666666667,
                  "proteins_prepared_100g": 11.6666666666667,
                  "proteins_prepared_serving": 7,
                  "carbohydrates_prepared": 58.3333333333333,
                  "carbohydrates_prepared_100g": 58.3333333333333,
                  "carbohydrates_prepared_serving": 35,
                  "fat_prepared": 20,
                  "fat_prepared_100g": 20,
                  "fat_prepared_serving": 12
                }
              }
            }
        """.trimIndent()

        val parsed = OpenFoodFactsParser.parse(
            rawJson = pancitCantonJson,
            queriedBarcode = "4807770270055",
            nowEpochMs = 1_760_000_000_000L,
        )
        assertTrue("Expected Complete for prepared-only OFF product, got $parsed", parsed is OpenFoodFactsParseResult.Complete)
        val product = (parsed as OpenFoodFactsParseResult.Complete).product
        assertEquals("4807770270055", product.barcode)
        assertEquals("Instant Pancit Canton Original Flavour", product.name)
        assertEquals("Lucky Me!", product.brand)
        assertEquals(450.0, product.kcalPer100g, 1e-6)
        assertEquals(11.6666666666667, product.proteinPer100g, 1e-6)
        assertEquals(58.3333333333333, product.carbsPer100g, 1e-6)
        assertEquals(20.0, product.fatPer100g, 1e-6)
        assertEquals(1, product.portions.size)
        assertEquals("serving", product.portions.single().unitLabel)
        assertEquals(60.0, product.portions.single().gramsPerUnit, 1e-6)
        assertEquals(1.0, product.portions.single().defaultQuantity, 1e-6)

        // Prepared serving-only + legacy energy_prepared_serving (kJ) + generic_name_en fallback
        val preparedServingOnlyJson = """
            {
              "status": 1,
              "product": {
                "code": "4807770270055",
                "generic_name_en": "Instant Noodle Soup",
                "serving_size": "1 pack (50 g)",
                "nutrition_data_prepared_per": "serving",
                "nutriments": {
                  "energy_prepared_serving": 836.8,
                  "proteins_prepared_serving": 5.0,
                  "carbohydrates_prepared_serving": 30.0,
                  "fat_prepared_serving": 8.0
                }
              }
            }
        """.trimIndent()
        val servingPrepared = OpenFoodFactsParser.parse(preparedServingOnlyJson, "4807770270055")
        assertTrue("Expected Complete for prepared serving-only payload, got $servingPrepared", servingPrepared is OpenFoodFactsParseResult.Complete)
        val servingPreparedProduct = (servingPrepared as OpenFoodFactsParseResult.Complete).product
        assertEquals("Instant Noodle Soup", servingPreparedProduct.name)
        assertEquals(400.0, servingPreparedProduct.kcalPer100g, 1e-4)
        assertEquals(10.0, servingPreparedProduct.proteinPer100g, 1e-4)
        assertEquals(60.0, servingPreparedProduct.carbsPer100g, 1e-4)
        assertEquals(16.0, servingPreparedProduct.fatPer100g, 1e-4)

        // Standard as-sold nutriments take priority over prepared nutriments when both are complete
        val bothSetsJson = """
            {
              "status": 1,
              "product": {
                "code": "4807770270055",
                "product_name": "Oat Porridge Mix",
                "nutriments": {
                  "energy_100g": 1673.6,
                  "proteins_100g": 12.0,
                  "carbohydrates_100g": 65.0,
                  "fat_100g": 7.0,
                  "energy-kcal_prepared_100g": 95.0,
                  "proteins_prepared_100g": 3.0,
                  "carbohydrates_prepared_100g": 16.0,
                  "fat_prepared_100g": 2.0
                }
              }
            }
        """.trimIndent()
        val bothResult = OpenFoodFactsParser.parse(bothSetsJson, "4807770270055")
        assertTrue(bothResult is OpenFoodFactsParseResult.Complete)
        val bothProduct = (bothResult as OpenFoodFactsParseResult.Complete).product
        assertEquals(400.0, bothProduct.kcalPer100g, 1e-4)
        assertEquals(12.0, bothProduct.proteinPer100g, 1e-6)
        assertEquals(65.0, bothProduct.carbsPer100g, 1e-6)
        assertEquals(7.0, bothProduct.fatPer100g, 1e-6)
    }
}
