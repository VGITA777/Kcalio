package com.kcalio.app.ui.barcode

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.barcode.OpenFoodFactsClient
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.querySingleLong
import com.kcalio.app.data.local.user.UserDatabase
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.ocr.NutritionLabelOcrEngine
import com.kcalio.app.data.ocr.OcrModelFiles
import com.kcalio.app.data.ocr.OcrModelManager
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomBarcodeRepository
import com.kcalio.app.data.repository.RoomCustomFoodRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.BarcodeMissReason
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.OcrModelState
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ParsedNutritionField
import com.kcalio.app.domain.model.ParsedNutritionLabel
import com.kcalio.app.domain.model.ScannerLaunchMode
import com.kcalio.app.domain.model.ScannerMode
import com.kcalio.app.domain.usecase.EnhanceNutritionLabelWithAiUseCase
import com.kcalio.app.domain.usecase.LookupBarcodeUseCase
import com.kcalio.app.domain.usecase.SaveAndLogBarcodeFoodUseCase
import com.kcalio.app.ui.settings.FakeApiKeyStore
import com.kcalio.app.ui.settings.SettingsMainDispatcherRule
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import sun.misc.Unsafe
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.lang.invoke.MethodHandles
import java.time.LocalDate
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class BarcodeScannerViewModelTest {

    @get:Rule
    val mainDispatcherRule = SettingsMainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fixedToday: LocalDate = LocalDate.of(2026, 12, 28)

    @Test
    fun cameraDetection_cacheHitAndOpenFoodFactsHit_transitionThroughLookingUpAndUpdateRecentScans() = runBlocking {
        val offGate = CompletableDeferred<Unit>()
        val offBarcode = "3017620422003"
        val cachedBarcode = "4006381333931"
        val linkedBarcode = "5901234123457"

        val harness = createHarness(
            offHandler = { request ->
                if (request.url.encodedPath.contains(offBarcode)) {
                    offGate.await()
                    respond(
                        content = """
                            {
                              "status": 1,
                              "code": "$offBarcode",
                              "product": {
                                "code": "$offBarcode",
                                "product_name_en": "Hazelnut Spread",
                                "brands": "Ferrero",
                                "serving_size": "1 tbsp (15 g)",
                                "serving_quantity": 15,
                                "serving_quantity_unit": "g",
                                "nutriments": {
                                  "energy-kcal_100g": 539,
                                  "proteins_100g": 6.3,
                                  "carbohydrates_100g": 57.5,
                                  "fat_100g": 30.9
                                }
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """{"status":0}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        var vm: BarcodeScannerViewModel? = null
        try {
            // Seed an unlinked cached product and a custom-food-linked cached product
            harness.barcodeRepository.cacheProduct(
                BarcodeProduct(
                    barcode = cachedBarcode,
                    name = "Cached Granola",
                    brand = "Kcalio Kitchen",
                    kcalPer100g = 420.0,
                    proteinPer100g = 11.0,
                    carbsPer100g = 62.0,
                    fatPer100g = 13.0,
                    portions = listOf(FoodPortion(unitLabel = "bowl", gramsPerUnit = 60.0, sortOrder = 0)),
                    source = BarcodeProductSource.USER_MANUAL,
                ),
            )
            harness.barcodeRepository.saveAsCustomFoodAndLink(
                BarcodeProduct(
                    barcode = linkedBarcode,
                    name = "Linked Greek Yogurt",
                    brand = "Dairy Farm",
                    kcalPer100g = 60.0,
                    proteinPer100g = 10.0,
                    carbsPer100g = 3.5,
                    fatPer100g = 0.4,
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                ),
            )

            vm = harness.createViewModel()
            vm.awaitState { it.recentScans.size == 2 }

            // 1. Unlinked local cache hit -> ProductFound(fromOpenFoodFacts = false, isLinkedCustomFood = false)
            vm.onBarcodeDetected(cachedBarcode)
            val cacheHitState = vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }
            val cacheFound = cacheHitState.stage as BarcodeScannerStage.ProductFound
            assertEquals("Cached Granola", cacheFound.product.name)
            assertFalse(cacheFound.fromOpenFoodFacts)
            assertFalse(cacheFound.isLinkedCustomFood)

            // Detections while NOT in Scanning stage are ignored
            vm.onBarcodeDetected(offBarcode)
            assertEquals(cacheFound, vm.uiState.value.stage)

            // 2. Linked local cache hit -> isLinkedCustomFood == true
            vm.resumeScanning()
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            vm.onBarcodeDetected(linkedBarcode)
            val linkedState = vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }
            val linkedFound = linkedState.stage as BarcodeScannerStage.ProductFound
            assertEquals("Linked Greek Yogurt", linkedFound.product.name)
            assertTrue(linkedFound.isLinkedCustomFood)
            assertFalse(linkedFound.fromOpenFoodFacts)

            // 3. Detections while in NUTRITION_LABEL mode are ignored
            vm.setScannerMode(ScannerMode.NUTRITION_LABEL)
            vm.awaitState { it.scannerMode == ScannerMode.NUTRITION_LABEL && it.stage is BarcodeScannerStage.Scanning }
            vm.onBarcodeDetected(offBarcode)
            assertTrue(vm.uiState.value.stage is BarcodeScannerStage.Scanning)

            // 4. Switch back to BARCODE -> OFF hit transitions through LookingUp -> ProductFound and updates recentScans
            vm.setScannerMode(ScannerMode.BARCODE)
            vm.awaitState { it.scannerMode == ScannerMode.BARCODE }
            vm.onBarcodeDetected(offBarcode)
            val lookingUpState = vm.awaitState { it.stage is BarcodeScannerStage.LookingUp }
            assertEquals(offBarcode, (lookingUpState.stage as BarcodeScannerStage.LookingUp).barcode)

            offGate.complete(Unit)
            val offHitState = vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }
            val offFound = offHitState.stage as BarcodeScannerStage.ProductFound
            assertTrue(offFound.fromOpenFoodFacts)
            assertFalse(offFound.isLinkedCustomFood)
            assertEquals("Hazelnut Spread", offFound.product.name)
            assertEquals("Ferrero", offFound.product.brand)
            val withRecentState = vm.awaitState { state ->
                state.recentScans.any { it.barcode == offBarcode }
            }
            assertTrue(withRecentState.recentScans.any { it.barcode == offBarcode })
        } finally {
            offGate.complete(Unit)
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun notFoundFallback_handlesNotInDatabaseOfflineDisabledAndPartialMetadataCarryOver() = runBlocking {
        val partialBarcode = "012345678905"
        val missingBarcode = "3017620422003"
        val harness = createHarness(
            offHandler = { request ->
                if (request.url.encodedPath.contains(partialBarcode)) {
                    respond(
                        content = """
                            {
                              "status": 1,
                              "code": "$partialBarcode",
                              "product": {
                                "code": "$partialBarcode",
                                "product_name": "Artisan Protein Bar",
                                "brands": "Peak Fuel"
                              }
                            }
                        """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """{"status":0}""",
                        status = HttpStatusCode.NotFound,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        var vm: BarcodeScannerViewModel? = null
        try {
            vm = harness.createViewModel()
            vm.awaitState { it.scannerMode == ScannerMode.BARCODE }

            // 1. Offline -> NotFoundFallback(OFFLINE)
            harness.isOnlineFlow.value = false
            vm.onBarcodeDetected(missingBarcode)
            val offlineFallback = vm.awaitState { it.stage is BarcodeScannerStage.NotFoundFallback }
                .stage as BarcodeScannerStage.NotFoundFallback
            assertEquals(missingBarcode, offlineFallback.barcode)
            assertEquals(BarcodeMissReason.OFFLINE, offlineFallback.reason)
            assertNull(offlineFallback.partialMetadata)

            // 2. Online lookup disabled -> NotFoundFallback(ONLINE_LOOKUP_DISABLED)
            harness.isOnlineFlow.value = true
            harness.userPreferencesStore.setBarcodeOnlineLookupEnabled(false)
            vm.resumeScanning()
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            vm.onBarcodeDetected(missingBarcode)
            val disabledFallback = vm.awaitState {
                (it.stage as? BarcodeScannerStage.NotFoundFallback)?.reason == BarcodeMissReason.ONLINE_LOOKUP_DISABLED
            }.stage as BarcodeScannerStage.NotFoundFallback
            assertEquals(BarcodeMissReason.ONLINE_LOOKUP_DISABLED, disabledFallback.reason)

            // 3. Online 404 -> NotFoundFallback(NOT_IN_DATABASE)
            harness.userPreferencesStore.setBarcodeOnlineLookupEnabled(true)
            vm.resumeScanning()
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            vm.onBarcodeDetected(missingBarcode)
            val notFoundStage = vm.awaitState {
                (it.stage as? BarcodeScannerStage.NotFoundFallback)?.reason == BarcodeMissReason.NOT_IN_DATABASE
            }.stage as BarcodeScannerStage.NotFoundFallback
            assertEquals(BarcodeMissReason.NOT_IN_DATABASE, notFoundStage.reason)
            assertNull(notFoundStage.partialMetadata)

            // 4. PartialMetadata carries barcode, name & brand into OCR fallback and manual nutrition entry
            vm.resumeScanning()
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            vm.onBarcodeDetected(partialBarcode)
            val partialStage = vm.awaitState {
                (it.stage as? BarcodeScannerStage.NotFoundFallback)?.barcode == partialBarcode
            }.stage as BarcodeScannerStage.NotFoundFallback
            assertEquals(BarcodeMissReason.NOT_IN_DATABASE, partialStage.reason)
            assertEquals("Artisan Protein Bar", partialStage.partialMetadata?.name)
            assertEquals("Peak Fuel", partialStage.partialMetadata?.brand)

            vm.switchToNutritionLabelFallback(
                barcode = partialStage.barcode,
                prefillName = partialStage.partialMetadata?.name,
                prefillBrand = partialStage.partialMetadata?.brand,
            )
            val ocrReadyState = vm.awaitState {
                it.scannerMode == ScannerMode.NUTRITION_LABEL && it.stage is BarcodeScannerStage.Scanning
            }
            assertEquals(ScannerMode.NUTRITION_LABEL, ocrReadyState.scannerMode)

            // Running OCR preserves carried-over name, brand, and barcode
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_SERVING,
                    servingQuantity = 1.0,
                    servingUnit = "bar",
                    servingGrams = 55.0,
                    kcal = ParsedNutritionField(210.0, FieldParseConfidence.HIGH),
                    proteinG = ParsedNutritionField(20.0, FieldParseConfidence.HIGH),
                    carbsG = ParsedNutritionField(18.0, FieldParseConfidence.MEDIUM),
                    fatG = ParsedNutritionField(7.0, FieldParseConfidence.HIGH),
                    rawOcrText = "Calories 210",
                ),
            )
            val bmp = allocateStubBitmap()
            vm.processLabelBitmap(bmp)
            val reviewState = vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
            val draft = (reviewState.stage as BarcodeScannerStage.LabelReview).draft
            assertEquals("Artisan Protein Bar", draft.name)
            assertEquals("Peak Fuel", draft.brand)
            assertEquals(partialBarcode, draft.barcode)
            assertEquals("210", draft.kcalText)
            assertEquals("bar", draft.servingUnit)
            assertEquals("55", draft.servingGramsText)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun manualBarcode_validationAndValidLookup_plusTorchMealSlotRecentScanAndLaunchModeLock() = runBlocking {
        val validBarcode = "4006381333931"
        val harness = createHarness(
            offHandler = {
                respond(
                    content = """
                        {
                          "status": 1,
                          "code": "$validBarcode",
                          "product": {
                            "code": "$validBarcode",
                            "product_name": "Sparkling Water",
                            "brands": "Pure Spring",
                            "nutriments": {
                              "energy-kcal_100g": 0
                            }
                          }
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        var vm: BarcodeScannerViewModel? = null
        var lockedVm: BarcodeScannerViewModel? = null
        try {
            vm = harness.createViewModel(initialMealSlotName = MealSlot.LUNCH.name)
            vm.awaitState { it.mealSlot == MealSlot.LUNCH }

            // Invalid manual barcode -> sets manualBarcodeError without leaving Scanning
            vm.submitManualBarcode("12345")
            val invalidErr = vm.awaitState { it.manualBarcodeError != null }
            assertTrue(invalidErr.stage is BarcodeScannerStage.Scanning)
            vm.clearManualBarcodeError()
            assertNull(vm.awaitState { it.manualBarcodeError == null }.manualBarcodeError)

            // Valid manual barcode with hyphens/spaces -> normalizes and succeeds
            vm.submitManualBarcode(" 4006-3813-3393-1 ")
            val foundState = vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }
            val found = foundState.stage as BarcodeScannerStage.ProductFound
            assertEquals(validBarcode, found.product.barcode)
            assertEquals("Sparkling Water", found.product.name)
            assertTrue(found.fromOpenFoodFacts)

            // Torch & meal slot controls
            vm.toggleTorch()
            assertTrue(vm.awaitState { it.torchEnabled }.torchEnabled)
            vm.setTorchEnabled(false)
            assertFalse(vm.awaitState { !it.torchEnabled }.torchEnabled)
            vm.selectMealSlot(MealSlot.DINNER)
            assertEquals(MealSlot.DINNER, vm.awaitState { it.mealSlot == MealSlot.DINNER }.mealSlot)

            // Selecting from recentScans opens ProductFound with fromOpenFoodFacts = false
            vm.resumeScanning()
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            val recentProduct = vm.uiState.value.recentScans.first { it.barcode == validBarcode }
            vm.selectRecentScan(recentProduct)
            val fromRecent = vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }
                .stage as BarcodeScannerStage.ProductFound
            assertFalse(fromRecent.fromOpenFoodFacts)
            assertEquals(validBarcode, fromRecent.product.barcode)

            // RETURN_NUTRITION_LABEL forces NUTRITION_LABEL mode and ignores setScannerMode(BARCODE)
            lockedVm = harness.createViewModel(
                initialModeName = ScannerMode.BARCODE.name,
                launchModeName = ScannerLaunchMode.RETURN_NUTRITION_LABEL.name,
            )
            val lockedState = lockedVm.awaitState { it.launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL }
            assertEquals(ScannerMode.NUTRITION_LABEL, lockedState.scannerMode)
            lockedVm.setScannerMode(ScannerMode.BARCODE)
            assertEquals(ScannerMode.NUTRITION_LABEL, lockedVm.uiState.value.scannerMode)
        } finally {
            vm?.cancelAndJoinScope()
            lockedVm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun ocrModelDownloadAndCancel_reflectManagerStateInUiState() = runBlocking {
        val harness = createHarness()
        var vm: BarcodeScannerViewModel? = null
        try {
            vm = harness.createViewModel()
            vm.awaitState { it.ocrModelState == OcrModelState.NotDownloaded }

            val gate1 = CompletableDeferred<Unit>()
            harness.modelManager.downloadGate = gate1
            vm.downloadOcrModel()
            val downloading = vm.awaitState { it.ocrModelState is OcrModelState.Downloading }
            assertEquals(0.4f, (downloading.ocrModelState as OcrModelState.Downloading).progressFraction, 1e-4f)

            gate1.complete(Unit)
            val ready = vm.awaitState { it.ocrModelState is OcrModelState.Ready }
            assertEquals(12_724_089L, (ready.ocrModelState as OcrModelState.Ready).fileSizeBytes)

            // Trigger a gated download and cancel via ViewModel
            harness.modelManager.resetToNotDownloaded()
            val gate2 = CompletableDeferred<Unit>()
            harness.modelManager.downloadGate = gate2
            vm.downloadOcrModel()
            vm.awaitState { it.ocrModelState is OcrModelState.Downloading }
            vm.cancelOcrModelDownload()
            val cancelled = vm.awaitState { it.ocrModelState == OcrModelState.NotDownloaded }
            assertEquals(OcrModelState.NotDownloaded, cancelled.ocrModelState)
            assertEquals(1, harness.modelManager.cancelCalls.get())
        } finally {
            harness.modelManager.downloadGate?.complete(Unit)
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun labelOcr_aiEnhancement_andConfirmOrApply_coverLogFoodAndReturnModes() = runBlocking {
        val harness = createHarness(
            initialApiKey = "AIzaTestBarcodeKey123",
            aiHandler = {
                respond(
                    content = """
                        {
                          "candidates": [{
                            "content": {
                              "parts": [{
                                "text": "{\"items\":[{\"name\":\"Crunchy Protein Bar\",\"estimatedGrams\":60,\"kcal\":240,\"proteinG\":20,\"carbsG\":22,\"fatG\":8,\"servingQuantity\":1,\"servingUnit\":\"bars\",\"assumptions\":\"Brand: NutriPeak; 1 bar (60g)\",\"confidence\":\"HIGH\"}]}"
                              }]
                            }
                          }]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        var logVm: BarcodeScannerViewModel? = null
        var returnVm: BarcodeScannerViewModel? = null
        try {
            // 1. Photo URI returning null surfaces scannerError cleanly
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.DISABLED)
            logVm = harness.createViewModel(
                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                launchModeName = ScannerLaunchMode.LOG_FOOD.name,
                labelBitmapDecoder = { null },
            )
            logVm.awaitState { !it.isAiEnabled }
            val fakeUri = allocateStubUri()
            logVm.processLabelPhotoUri(fakeUri)
            val decodeErr = logVm.awaitState { it.scannerError != null && it.stage is BarcodeScannerStage.Scanning }
            assertTrue(decodeErr.scannerError!!.contains("image", ignoreCase = true))
            logVm.clearScannerError()
            assertNull(logVm.awaitState { it.scannerError == null }.scannerError)

            // 2. OCR failure with NotDownloaded model and disabled AI returns to Scanning with scannerError & recycles bitmap
            val rawBmp1 = allocateStubBitmap()
            val croppedBmp1 = allocateStubBitmap()
            harness.ocrEngine.nextResult = Result.failure(IllegalStateException("English OCR model is not downloaded."))
            val logVmWithCrop = harness.createViewModel(
                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                cropLabelBitmap = { _, _ -> croppedBmp1 },
            )
            try {
                logVmWithCrop.awaitState { !it.isAiEnabled }
                logVmWithCrop.processLabelBitmap(rawBmp1, normalizedRoi = allocateStubRectF())
                val ocrErrState = logVmWithCrop.awaitState {
                    it.scannerError != null && it.stage is BarcodeScannerStage.Scanning
                }
                assertTrue(ocrErrState.scannerError!!.contains("not downloaded", ignoreCase = true))
                assertTrue(harness.recycledBitmaps.contains(rawBmp1))
                assertTrue(harness.recycledBitmaps.contains(croppedBmp1))
            } finally {
                logVmWithCrop.cancelAndJoinScope()
            }

            // 3. OCR failure when OCR model is Ready falls back to manual LabelReview keeping aiEnhanceError & previewBitmap
            harness.modelManager.setReady()
            val rawBmp2 = allocateStubBitmap()
            logVm.processLabelBitmap(rawBmp2)
            val fallbackReview = logVm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertEquals("English OCR model is not downloaded.", fallbackReview.draft.aiEnhanceError)
            assertTrue(fallbackReview.draft.previewBitmap === rawBmp2)

            // retakeLabel clears draft & resets to Scanning in NUTRITION_LABEL mode
            logVm.retakeLabel()
            val retaken = logVm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            assertEquals(ScannerMode.NUTRITION_LABEL, retaken.scannerMode)
            assertTrue(harness.recycledBitmaps.contains(rawBmp2))

            // 4. Successful OCR -> LabelReview -> enhanceWithAi() -> confirmOrApplyNutritionLabel (LOG_FOOD)
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            logVm.awaitState { it.isAiEnabled }
            val ocrBmp = allocateStubBitmap()
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_SERVING,
                    servingQuantity = 1.0,
                    servingUnit = "bar",
                    servingGrams = 60.0,
                    kcal = ParsedNutritionField(400.0, FieldParseConfidence.LOW),
                    proteinG = ParsedNutritionField(18.0, FieldParseConfidence.MEDIUM),
                    carbsG = ParsedNutritionField(20.0, FieldParseConfidence.MEDIUM),
                    fatG = ParsedNutritionField(7.0, FieldParseConfidence.MEDIUM),
                    atwaterMismatchWarning = "Calories differ from macros",
                    rawOcrText = "Calories 400",
                ),
            )
            logVm.processLabelBitmap(ocrBmp)
            val staged = logVm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertEquals("400", staged.draft.kcalText)
            assertEquals("Calories differ from macros", staged.draft.atwaterMismatchWarning)

            // Enhance with AI updates macros, marks isAiEnhanced = true, adopts suggested name/brand
            logVm.enhanceWithAi()
            val enhanced = logVm.awaitState {
                val st = it.stage as? BarcodeScannerStage.LabelReview
                st != null && st.draft.isAiEnhanced && !st.draft.isAiEnhancing
            }.stage as BarcodeScannerStage.LabelReview
            assertEquals("Crunchy Protein Bar", enhanced.draft.name)
            assertEquals("NutriPeak", enhanced.draft.brand)
            assertEquals("240", enhanced.draft.kcalText)
            assertEquals("20", enhanced.draft.proteinText)
            assertEquals("22", enhanced.draft.carbsText)
            assertEquals("8", enhanced.draft.fatText)
            assertEquals("bar", enhanced.draft.servingUnit)
            assertEquals("60", enhanced.draft.servingGramsText)
            assertNull(enhanced.draft.aiEnhanceError)

            // Validation guards before saving
            logVm.confirmOrApplyNutritionLabel(
                name = "   ",
                brand = "",
                basis = NutritionLabelBasis.PER_SERVING,
                kcal = 240.0,
                proteinG = 20.0,
                carbsG = 22.0,
                fatG = 8.0,
                servingQuantity = 1.0,
                servingUnit = "bar",
                servingGrams = 60.0,
                mealSlot = MealSlot.SNACKS,
            )
            assertTrue(logVm.awaitState { it.confirmError != null }.confirmError!!.contains("name", ignoreCase = true))

            logVm.confirmOrApplyNutritionLabel(
                name = "Crunchy Protein Bar",
                brand = "NutriPeak",
                basis = NutritionLabelBasis.PER_SERVING,
                kcal = 240.0,
                proteinG = 20.0,
                carbsG = 22.0,
                fatG = 8.0,
                servingQuantity = 1.0,
                servingUnit = "bar",
                servingGrams = 0.0,
                mealSlot = MealSlot.SNACKS,
            )
            assertTrue(
                logVm.awaitState {
                    it.confirmError?.contains("0.1 g", ignoreCase = true) == true
                }.confirmError!!.contains("0.1 g", ignoreCase = true),
            )

            // Valid confirm in LOG_FOOD mode -> LoggedToDiary event + custom food + LABEL_OCR diary log
            val labelBarcode = "012345678905"
            logVm.confirmOrApplyNutritionLabel(
                name = "Crunchy Protein Bar",
                brand = "NutriPeak",
                basis = NutritionLabelBasis.PER_SERVING,
                kcal = 240.0,
                proteinG = 20.0,
                carbsG = 22.0,
                fatG = 8.0,
                servingQuantity = 1.0,
                servingUnit = "bars",
                servingGrams = 60.0,
                mealSlot = MealSlot.SNACKS,
                notes = "Post-workout",
                barcode = labelBarcode,
            )
            val loggedEvent = withTimeout(5_000.milliseconds) { logVm.events.first() }
            assertTrue(loggedEvent is BarcodeScannerEvent.LoggedToDiary)
            val diaryEvent = loggedEvent as BarcodeScannerEvent.LoggedToDiary
            assertEquals("Crunchy Protein Bar", diaryEvent.foodName)
            assertEquals(240.0, diaryEvent.kcal, 1e-6)

            val logs = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first()
            assertEquals(1, logs.size)
            val ocrLog = logs.single()
            assertEquals(AiSource.LABEL_OCR, ocrLog.aiSource)
            assertEquals(MealSlot.SNACKS, ocrLog.mealSlot)
            assertEquals("Crunchy Protein Bar", ocrLog.foodName)
            assertEquals(60.0, ocrLog.grams, 1e-6)
            assertEquals(1.0, ocrLog.portionQuantity!!, 1e-6)
            assertEquals("bar", ocrLog.portionUnit)
            assertNotNull(ocrLog.customFoodId)

            val cachedLinked = harness.barcodeRepository.findCachedProduct(labelBarcode)
            assertNotNull(cachedLinked)
            assertEquals(BarcodeProductSource.LABEL_OCR, cachedLinked!!.source)
            assertEquals(ocrLog.customFoodId, cachedLinked.linkedCustomFoodId)

            // 5. RETURN_NUTRITION_LABEL mode emits ApplyToCustomFood without writing DB logs or custom foods
            returnVm = harness.createViewModel(
                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                launchModeName = ScannerLaunchMode.RETURN_NUTRITION_LABEL.name,
            )
            returnVm.awaitState { it.launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL }
            returnVm.openManualNutritionEntry(prefillName = "Almond Milk", prefillBrand = "Silk")
            returnVm.awaitState { it.stage is BarcodeScannerStage.LabelReview }

            returnVm.confirmOrApplyNutritionLabel(
                name = "Almond Milk",
                brand = "Silk",
                basis = NutritionLabelBasis.PER_100G,
                kcal = 24.0,
                proteinG = 0.8,
                carbsG = 0.3,
                fatG = 2.0,
                servingQuantity = 1.0,
                servingUnit = "cups",
                servingGrams = 240.0,
                mealSlot = MealSlot.BREAKFAST,
            )
            val applyEvent = withTimeout(5_000.milliseconds) { returnVm.events.first() }
            assertTrue(applyEvent is BarcodeScannerEvent.ApplyToCustomFood)
            val resultDraft = (applyEvent as BarcodeScannerEvent.ApplyToCustomFood).draft
            assertEquals("Almond Milk", resultDraft.name)
            assertEquals("Silk", resultDraft.brand)
            assertEquals(NutritionLabelBasis.PER_100G, resultDraft.basis)
            assertEquals(24.0, resultDraft.kcal!!, 1e-6)
            assertEquals("cup", resultDraft.servingUnit)
            assertEquals(240.0, resultDraft.servingGrams!!, 1e-6)
            // Still only 1 log in DB (from step 4)
            assertEquals(1, harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first().size)
        } finally {
            logVm?.cancelAndJoinScope()
            returnVm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun enhanceWithAi_failureMapsRequiresSettingsWithoutClobberingDraft() = runBlocking {
        val harness = createHarness(
            initialApiKey = "bad-key-1234",
            aiStatusCode = HttpStatusCode.Unauthorized,
            aiHandler = {
                respond(
                    content = """{"error":{"code":401,"message":"Invalid API key"}}""",
                    status = HttpStatusCode.Unauthorized,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        var vm: BarcodeScannerViewModel? = null
        try {
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            harness.modelManager.setReady()
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_100G,
                    kcal = ParsedNutritionField(150.0, FieldParseConfidence.MEDIUM),
                    proteinG = ParsedNutritionField(5.0, FieldParseConfidence.MEDIUM),
                    carbsG = ParsedNutritionField(20.0, FieldParseConfidence.MEDIUM),
                    fatG = ParsedNutritionField(4.0, FieldParseConfidence.MEDIUM),
                    rawOcrText = "150 kcal",
                ),
            )
            vm = harness.createViewModel(initialModeName = ScannerMode.NUTRITION_LABEL.name)
            vm.awaitState { it.isAiEnabled }
            vm.processLabelBitmap(allocateStubBitmap())
            vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
            vm.updateLabelDraft { it.copy(name = "Existing Draft Name") }

            vm.enhanceWithAi()
            val afterError = vm.awaitState {
                val st = it.stage as? BarcodeScannerStage.LabelReview
                st != null && !st.draft.isAiEnhancing && st.draft.aiEnhanceError != null
            }.stage as BarcodeScannerStage.LabelReview

            assertFalse(afterError.draft.isAiEnhanced)
            assertTrue(afterError.draft.aiEnhanceRequiresSettings)
            assertEquals("Existing Draft Name", afterError.draft.name)
            assertEquals("150", afterError.draft.kcalText)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun confirmBarcodeLog_andEditProductNutrition_persistBarcodeLogsAndOptionalCustomFood() = runBlocking {
        val barcode = "3017620422003"
        val harness = createHarness()
        var vm: BarcodeScannerViewModel? = null
        try {
            harness.barcodeRepository.cacheProduct(
                BarcodeProduct(
                    barcode = barcode,
                    name = "Hazelnut Spread",
                    brand = "Ferrero",
                    kcalPer100g = 540.0,
                    proteinPer100g = 6.0,
                    carbsPer100g = 58.0,
                    fatPer100g = 31.0,
                    portions = listOf(FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 2.0, sortOrder = 0)),
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                ),
            )
            vm = harness.createViewModel(initialMealSlotName = MealSlot.BREAKFAST.name)
            vm.onBarcodeDetected(barcode)
            vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }

            // 1. editProductNutrition on product with non-gram default portion opens PER_SERVING LabelReview
            vm.editProductNutrition()
            val editStage = vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertEquals(NutritionLabelBasis.PER_SERVING, editStage.draft.basis)
            assertEquals("tbsp", editStage.draft.servingUnit)
            assertEquals("2", editStage.draft.servingQuantityText)
            assertEquals("15", editStage.draft.servingGramsText)
            // 540 * (30 / 100) = 162
            assertEquals("162", editStage.draft.kcalText)

            // 2. Resume, select product, confirmBarcodeLog with gram portion (normalized to null) and saveToMyFoods = false
            vm.resumeScanning()
            vm.onBarcodeDetected(barcode)
            vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }

            vm.confirmBarcodeLog(
                mealSlot = MealSlot.BREAKFAST,
                grams = 50.0,
                editedNutrition = false,
                saveToMyFoods = false,
                portionQuantity = 50.0,
                portionUnit = "g",
                notes = "On toast",
            )
            val event1 = withTimeout(5_000.milliseconds) { vm.events.first() }
            assertEquals(BarcodeScannerEvent.LoggedToDiary("Hazelnut Spread", 270.0), event1)

            val firstLog = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first().single()
            assertEquals(AiSource.BARCODE, firstLog.aiSource)
            assertNull(firstLog.customFoodId)
            assertNull(firstLog.portionQuantity)
            assertNull(firstLog.portionUnit)
            assertEquals(270.0, firstLog.kcal, 1e-6)

            // 3. confirmBarcodeLog with saveToMyFoods = true and editedNutrition = true creates custom food & links it
            vm.confirmBarcodeLog(
                mealSlot = MealSlot.SNACKS,
                grams = 30.0,
                editedNutrition = true,
                saveToMyFoods = true,
                portionQuantity = 2.0,
                portionUnit = "tbsp",
                notes = "Afternoon snack",
            )
            val event2 = withTimeout(5_000.milliseconds) { vm.events.first() }
            assertEquals(BarcodeScannerEvent.LoggedToDiary("Hazelnut Spread", 162.0), event2)

            val logs = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first()
            assertEquals(2, logs.size)
            val secondLog = logs.first { it.mealSlot == MealSlot.SNACKS }
            assertEquals(AiSource.BARCODE, secondLog.aiSource)
            assertNotNull(secondLog.customFoodId)
            assertEquals(2.0, secondLog.portionQuantity!!, 1e-6)
            assertEquals("tbsp", secondLog.portionUnit)

            val cachedAfterSave = harness.barcodeRepository.findCachedProduct(barcode)!!
            assertEquals(BarcodeProductSource.USER_MANUAL, cachedAfterSave.source)
            assertEquals(secondLog.customFoodId, cachedAfterSave.linkedCustomFoodId)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun savedStateHandle_restoresModeMealSlotAndLabelReviewDraft_andOnClearedRecyclesBitmaps() = runBlocking {
        val harness = createHarness()
        val savedStateHandle = SavedStateHandle()
        var vm1: BarcodeScannerViewModel? = null
        var vm2: BarcodeScannerViewModel? = null
        try {
            harness.modelManager.setReady()
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_SERVING,
                    servingQuantity = 1.0,
                    servingUnit = "cup",
                    servingGrams = 240.0,
                    kcal = ParsedNutritionField(130.0, FieldParseConfidence.HIGH),
                    proteinG = ParsedNutritionField(8.0, FieldParseConfidence.HIGH),
                    carbsG = ParsedNutritionField(12.0, FieldParseConfidence.HIGH),
                    fatG = ParsedNutritionField(5.0, FieldParseConfidence.HIGH),
                    rawOcrText = "Calories 130",
                ),
            )

            vm1 = harness.createViewModel(savedStateHandle = savedStateHandle)
            vm1.selectMealSlot(MealSlot.DINNER)
            vm1.setScannerMode(ScannerMode.NUTRITION_LABEL)

            val previewBmp = allocateStubBitmap()
            vm1.processLabelBitmap(previewBmp)
            vm1.awaitState { it.stage is BarcodeScannerStage.LabelReview }
            vm1.updateLabelDraft {
                it.copy(
                    name = "Whole Milk",
                    brand = "Valley Dairy",
                    barcode = "4006381333931",
                    isAiEnhanced = true,
                )
            }
            vm1.awaitState {
                val draft = (it.stage as? BarcodeScannerStage.LabelReview)?.draft
                draft?.name == "Whole Milk" && draft.isAiEnhanced
            }

            // Clearing ViewModelStore triggers onCleared() and recycles owned previewBitmap
            val store = ViewModelStore()
            store.put("scanner_vm", vm1)
            store.clear()
            assertTrue(harness.recycledBitmaps.contains(previewBmp))
            vm1.cancelAndJoinScope()
            vm1 = null

            // Recreate ViewModel from same SavedStateHandle
            vm2 = harness.createViewModel(savedStateHandle = savedStateHandle)
            val restored = vm2.awaitState {
                it.stage is BarcodeScannerStage.LabelReview &&
                    it.mealSlot == MealSlot.DINNER &&
                    it.scannerMode == ScannerMode.NUTRITION_LABEL
            }
            assertEquals(MealSlot.DINNER, restored.mealSlot)
            assertEquals(ScannerMode.NUTRITION_LABEL, restored.scannerMode)
            val restoredDraft = (restored.stage as BarcodeScannerStage.LabelReview).draft
            assertEquals("Whole Milk", restoredDraft.name)
            assertEquals("Valley Dairy", restoredDraft.brand)
            assertEquals("4006381333931", restoredDraft.barcode)
            assertEquals(NutritionLabelBasis.PER_SERVING, restoredDraft.basis)
            assertEquals("130", restoredDraft.kcalText)
            assertEquals("8", restoredDraft.proteinText)
            assertEquals("12", restoredDraft.carbsText)
            assertEquals("5", restoredDraft.fatText)
            assertEquals("cup", restoredDraft.servingUnit)
            assertEquals("240", restoredDraft.servingGramsText)
            assertTrue(restoredDraft.isAiEnhanced)
            assertNull(restoredDraft.previewBitmap)
        } finally {
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun editProductNutritionAndConfirm_preservesBarcodeSourceUpdatesLinkedFoodInPlace_andExitsLabelReviewBeforeRecycle() = runBlocking {
        val barcode = "3017620422003"
        val harness = createHarness()
        var vm: BarcodeScannerViewModel? = null
        val stagesObservedAtRecycle = Collections.synchronizedMap(IdentityHashMap<Bitmap, BarcodeScannerStage>())
        var stageFlowRef: StateFlow<BarcodeScannerStage>? = null
        try {
            val existingCustomFoodId = harness.barcodeRepository.saveAsCustomFoodAndLink(
                BarcodeProduct(
                    barcode = barcode,
                    name = "Original Spread",
                    brand = "BrandA",
                    kcalPer100g = 500.0,
                    proteinPer100g = 5.0,
                    carbsPer100g = 55.0,
                    fatPer100g = 28.0,
                    portions = listOf(
                        FoodPortion(unitLabel = "tbsp", gramsPerUnit = 15.0, defaultQuantity = 1.0, sortOrder = 0),
                    ),
                    source = BarcodeProductSource.OPEN_FOOD_FACTS,
                ),
            )
            assertEquals(1L, harness.userDatabase.querySingleLong("SELECT COUNT(*) FROM custom_foods"))

            vm = harness.createViewModel(
                initialMealSlotName = MealSlot.BREAKFAST.name,
                onRecycleBitmap = { bmp ->
                    stagesObservedAtRecycle[bmp] = stageFlowRef?.value ?: vm!!.uiState.value.stage
                },
            )
            @Suppress("UNCHECKED_CAST")
            stageFlowRef = BarcodeScannerViewModel::class.java
                .getDeclaredField("stageFlow")
                .apply { isAccessible = true }
                .get(vm) as StateFlow<BarcodeScannerStage>
            vm.onBarcodeDetected(barcode)
            val foundStage = vm.awaitState { it.stage is BarcodeScannerStage.ProductFound }
                .stage as BarcodeScannerStage.ProductFound
            assertTrue(foundStage.isLinkedCustomFood)

            vm.editProductNutrition()
            val editStage = vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertTrue(editStage.draft.isEditingBarcodeProduct)
            assertTrue(editStage.draft.preserveLinkedCustomFood)

            vm.confirmOrApplyNutritionLabel(
                name = "Edited Hazelnut Spread",
                brand = "BrandB",
                basis = NutritionLabelBasis.PER_SERVING,
                kcal = 120.0,
                proteinG = 2.0,
                carbsG = 12.0,
                fatG = 7.0,
                servingQuantity = 1.0,
                servingUnit = "tbsp",
                servingGrams = 20.0,
                mealSlot = MealSlot.SNACKS,
                notes = "Updated via editProductNutrition",
            )

            val event = withTimeout(5_000.milliseconds) { vm.events.first() }
            assertEquals(BarcodeScannerEvent.LoggedToDiary("Edited Hazelnut Spread", 120.0), event)
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }

            // Preserves AiSource.BARCODE & BarcodeProductSource.USER_MANUAL and updates linked custom food in place
            assertEquals(1L, harness.userDatabase.querySingleLong("SELECT COUNT(*) FROM custom_foods"))
            val log = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first().single()
            assertEquals(AiSource.BARCODE, log.aiSource)
            assertEquals(existingCustomFoodId, log.customFoodId)
            assertEquals("Edited Hazelnut Spread", log.foodName)
            assertEquals(20.0, log.grams, 1e-6)
            assertEquals(120.0, log.kcal, 1e-6)

            val updatedFood = harness.customFoodRepository.getActiveCustomFoodById(existingCustomFoodId)!!
            assertEquals("Edited Hazelnut Spread", updatedFood.name)
            assertEquals("BrandB", updatedFood.brand)
            assertEquals(600.0, updatedFood.kcalPer100g, 1e-6)
            assertEquals("tbsp", updatedFood.portions.single().unitLabel)
            assertEquals(20.0, updatedFood.portions.single().gramsPerUnit, 1e-6)

            val cachedProduct = harness.barcodeRepository.findCachedProduct(barcode)!!
            assertEquals(BarcodeProductSource.USER_MANUAL, cachedProduct.source)
            assertEquals(existingCustomFoodId, cachedProduct.linkedCustomFoodId)

            // Also verify confirming a LabelReview with an owned UI bitmap transitions stage out of LabelReview BEFORE recycling bitmap
            harness.modelManager.setReady()
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_100G,
                    kcal = ParsedNutritionField(200.0, FieldParseConfidence.HIGH),
                    proteinG = ParsedNutritionField(10.0, FieldParseConfidence.HIGH),
                    carbsG = ParsedNutritionField(25.0, FieldParseConfidence.HIGH),
                    fatG = ParsedNutritionField(6.0, FieldParseConfidence.HIGH),
                    rawOcrText = "Calories 200",
                ),
            )
            vm.setScannerMode(ScannerMode.NUTRITION_LABEL)
            val labelBmp = allocateStubBitmap()
            vm.processLabelBitmap(labelBmp)
            vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }

            stagesObservedAtRecycle.clear()
            vm.confirmOrApplyNutritionLabel(
                name = "Rolled Oats",
                brand = "MillCo",
                basis = NutritionLabelBasis.PER_100G,
                kcal = 200.0,
                proteinG = 10.0,
                carbsG = 25.0,
                fatG = 6.0,
                servingQuantity = null,
                servingUnit = null,
                servingGrams = null,
                mealSlot = MealSlot.BREAKFAST,
            )
            withTimeout(5_000.milliseconds) { vm.events.first() }
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }
            assertTrue(harness.recycledBitmaps.contains(labelBmp))
            val stageAtRecycle = stagesObservedAtRecycle[labelBmp]
            assertTrue(
                "Expected stageFlow to have exited LabelReview before recycling bitmap, was $stageAtRecycle",
                stageAtRecycle is BarcodeScannerStage.Scanning,
            )
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun retakeAndOnCleared_deferBitmapRecycleWhileOcrOrAiInFlight_andAiRevisionIncrementsAndRestores() = runBlocking {
        val harness = createHarness(
            initialApiKey = "AIzaTestBarcodeKey123",
            aiHandler = {
                respond(
                    content = """
                        {
                          "candidates": [{
                            "content": {
                              "parts": [{
                                "text": "{\"items\":[{\"name\":\"Enhanced Granola\",\"estimatedGrams\":50,\"kcal\":220,\"proteinG\":6,\"carbsG\":30,\"fatG\":8,\"servingQuantity\":1,\"servingUnit\":\"cup\",\"assumptions\":\"Brand: GrainCo; 1 cup (50g)\",\"confidence\":\"HIGH\"}]}"
                              }]
                            }
                          }]
                        }
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        var vm1: BarcodeScannerViewModel? = null
        var vm2: BarcodeScannerViewModel? = null
        var vm3: BarcodeScannerViewModel? = null
        try {
            harness.modelManager.setReady()
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)

            // 1. retakeLabel() while OCR is suspended must NOT recycle bitmap until recognizeLabel finally finishes
            val ocrStarted = CompletableDeferred<Unit>()
            val ocrRelease = CompletableDeferred<Unit>()
            val ocrFinished = CompletableDeferred<Unit>()
            harness.ocrEngine.onRecognize = {
                ocrStarted.complete(Unit)
                try {
                    withContext(NonCancellable) {
                        ocrRelease.await()
                    }
                } finally {
                    ocrFinished.complete(Unit)
                }
                Result.success(
                    ParsedNutritionLabel(
                        basis = NutritionLabelBasis.PER_100G,
                        kcal = ParsedNutritionField(100.0, FieldParseConfidence.HIGH),
                        proteinG = ParsedNutritionField(5.0, FieldParseConfidence.HIGH),
                        carbsG = ParsedNutritionField(15.0, FieldParseConfidence.HIGH),
                        fatG = ParsedNutritionField(2.0, FieldParseConfidence.HIGH),
                        rawOcrText = "100 kcal",
                    ),
                )
            }

            val savedStateHandle = SavedStateHandle()
            vm1 = harness.createViewModel(
                savedStateHandle = savedStateHandle,
                initialModeName = ScannerMode.NUTRITION_LABEL.name,
            )
            vm1.awaitState { it.isAiEnabled }

            val ocrBmp = allocateStubBitmap()
            vm1.processLabelBitmap(ocrBmp)
            ocrStarted.await()

            vm1.retakeLabel()
            vm1.awaitState { it.stage is BarcodeScannerStage.Scanning }
            assertFalse(
                "Bitmap must not be recycled while OCR consumer is still in flight",
                harness.recycledBitmaps.contains(ocrBmp),
            )

            ocrRelease.complete(Unit)
            ocrFinished.await()
            withTimeout(5_000.milliseconds) {
                while (!harness.recycledBitmaps.contains(ocrBmp)) {
                    yield()
                }
            }
            assertTrue(harness.recycledBitmaps.contains(ocrBmp))

            // 2. Normal OCR -> enhanceWithAi() twice increments aiAppliedRevision (0 -> 1 -> 2), then restore via SavedStateHandle
            harness.ocrEngine.onRecognize = null
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_SERVING,
                    servingQuantity = 1.0,
                    servingUnit = "cup",
                    servingGrams = 50.0,
                    kcal = ParsedNutritionField(200.0, FieldParseConfidence.LOW),
                    proteinG = ParsedNutritionField(5.0, FieldParseConfidence.MEDIUM),
                    carbsG = ParsedNutritionField(28.0, FieldParseConfidence.MEDIUM),
                    fatG = ParsedNutritionField(7.0, FieldParseConfidence.MEDIUM),
                    rawOcrText = "200 kcal",
                ),
            )

            val aiBmp1 = allocateStubBitmap()
            vm1.processLabelBitmap(aiBmp1)
            val initialDraft = (vm1.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview).draft
            assertEquals(0, initialDraft.aiAppliedRevision)

            vm1.enhanceWithAi()
            val afterFirstEnhance = vm1.awaitState {
                val draft = (it.stage as? BarcodeScannerStage.LabelReview)?.draft
                draft != null && !draft.isAiEnhancing && draft.aiAppliedRevision == 1
            }.stage as BarcodeScannerStage.LabelReview
            assertEquals(1, afterFirstEnhance.draft.aiAppliedRevision)
            assertTrue(afterFirstEnhance.draft.isAiEnhanced)

            vm1.enhanceWithAi()
            val afterSecondEnhance = vm1.awaitState {
                val draft = (it.stage as? BarcodeScannerStage.LabelReview)?.draft
                draft != null && !draft.isAiEnhancing && draft.aiAppliedRevision == 2
            }.stage as BarcodeScannerStage.LabelReview
            assertEquals(2, afterSecondEnhance.draft.aiAppliedRevision)

            // 3. retakeLabel() while enhanceWithAi() bitmap consumer (writeBitmapJpeg) is in flight defers recycle until it finishes
            val aiStarted1 = CountDownLatch(1)
            val aiRelease1 = CountDownLatch(1)
            val aiFinished1 = CountDownLatch(1)
            harness.onWriteBitmapJpeg = { _, _ ->
                aiStarted1.countDown()
                try {
                    assertTrue(aiRelease1.await(5, TimeUnit.SECONDS))
                } finally {
                    aiFinished1.countDown()
                }
            }

            vm1.enhanceWithAi()
            withContext(Dispatchers.IO) {
                assertTrue(aiStarted1.await(5, TimeUnit.SECONDS))
            }
            vm1.retakeLabel()
            vm1.awaitState { it.stage is BarcodeScannerStage.Scanning }
            assertFalse(
                "Bitmap must not be recycled while AI enhance consumer is still in flight on retakeLabel()",
                harness.recycledBitmaps.contains(aiBmp1),
            )

            aiRelease1.countDown()
            withContext(Dispatchers.IO) {
                assertTrue(aiFinished1.await(5, TimeUnit.SECONDS))
            }
            withTimeout(5_000.milliseconds) {
                while (!harness.recycledBitmaps.contains(aiBmp1)) {
                    yield()
                }
            }
            assertTrue(harness.recycledBitmaps.contains(aiBmp1))

            // Recreate ViewModel from SavedStateHandle after 2 enhancements -> verify aiAppliedRevision restores as 2
            harness.onWriteBitmapJpeg = null
            vm1.processLabelBitmap(allocateStubBitmap())
            vm1.awaitState { it.stage is BarcodeScannerStage.LabelReview }
            vm1.enhanceWithAi()
            vm1.awaitState {
                val draft = (it.stage as? BarcodeScannerStage.LabelReview)?.draft
                draft != null && !draft.isAiEnhancing && draft.aiAppliedRevision == 1
            }
            vm1.enhanceWithAi()
            vm1.awaitState {
                val draft = (it.stage as? BarcodeScannerStage.LabelReview)?.draft
                draft != null && !draft.isAiEnhancing && draft.aiAppliedRevision == 2
            }

            val store1 = ViewModelStore()
            store1.put("vm1", vm1)
            store1.clear()
            vm1.cancelAndJoinScope()
            vm1 = null

            vm2 = harness.createViewModel(savedStateHandle = savedStateHandle)
            val restored = vm2.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertEquals(2, restored.draft.aiAppliedRevision)
            assertTrue(restored.draft.isAiEnhanced)
            vm2.cancelAndJoinScope()
            vm2 = null

            // 4. onCleared() while enhanceWithAi() bitmap consumer is in flight defers recycle until it finishes
            val aiStarted2 = CountDownLatch(1)
            val aiRelease2 = CountDownLatch(1)
            val aiFinished2 = CountDownLatch(1)
            harness.onWriteBitmapJpeg = { _, _ ->
                aiStarted2.countDown()
                try {
                    assertTrue(aiRelease2.await(5, TimeUnit.SECONDS))
                } finally {
                    aiFinished2.countDown()
                }
            }
            vm3 = harness.createViewModel(initialModeName = ScannerMode.NUTRITION_LABEL.name)
            vm3.awaitState { it.isAiEnabled }
            val aiBmp2 = allocateStubBitmap()
            vm3.processLabelBitmap(aiBmp2)
            vm3.awaitState { it.stage is BarcodeScannerStage.LabelReview }

            vm3.enhanceWithAi()
            withContext(Dispatchers.IO) {
                assertTrue(aiStarted2.await(5, TimeUnit.SECONDS))
            }

            val store3 = ViewModelStore()
            store3.put("vm3", vm3)
            store3.clear()

            assertFalse(
                "Bitmap must not be recycled while AI enhance consumer is still in flight on onCleared()",
                harness.recycledBitmaps.contains(aiBmp2),
            )

            aiRelease2.countDown()
            withContext(Dispatchers.IO) {
                assertTrue(aiFinished2.await(5, TimeUnit.SECONDS))
            }
            withTimeout(5_000.milliseconds) {
                while (!harness.recycledBitmaps.contains(aiBmp2)) {
                    yield()
                }
            }
            assertTrue(harness.recycledBitmaps.contains(aiBmp2))
            vm3.cancelAndJoinScope()
            vm3 = null
        } finally {
            harness.onWriteBitmapJpeg = null
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            vm3?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun galleryPick_opensLabelCropStage_confirmCropRunsOcrAndAdjustCropSupportsCancelAndRescan() = runBlocking {
        val harness = createHarness()
        val sourceBmp = allocateStubBitmap()
        val cropped1 = allocateStubBitmap()
        val cropped2 = allocateStubBitmap()
        var cropCalls = 0
        var vm: BarcodeScannerViewModel? = null
        try {
            harness.modelManager.setReady()
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_SERVING,
                    servingQuantity = 1.0,
                    servingUnit = "pack",
                    servingGrams = 75.0,
                    kcal = ParsedNutritionField(305.0, FieldParseConfidence.HIGH),
                    proteinG = ParsedNutritionField(8.0, FieldParseConfidence.HIGH),
                    carbsG = ParsedNutritionField(49.0, FieldParseConfidence.HIGH),
                    fatG = ParsedNutritionField(9.0, FieldParseConfidence.HIGH),
                    rawOcrText = "Calories (kcal) 305",
                ),
            )
            vm = harness.createViewModel(
                initialModeName = ScannerMode.NUTRITION_LABEL.name,
                labelBitmapDecoder = { sourceBmp },
                cropLabelBitmap = { _, _ ->
                    if (++cropCalls == 1) cropped1 else cropped2
                },
            )
            vm.awaitState { it.stage is BarcodeScannerStage.Scanning }

            // 1. Gallery pick opens interactive LabelCrop stage instead of immediately running OCR
            vm.processLabelPhotoUri(allocateStubUri())
            val cropStage = vm.awaitState { it.stage is BarcodeScannerStage.LabelCrop }
                .stage as BarcodeScannerStage.LabelCrop
            assertEquals(sourceBmp, cropStage.sourceBitmap)
            assertFalse(cropStage.returnToReviewOnCancel)

            // 2. Confirming crop runs OCR and transitions to LabelReview retaining sourceBitmap
            vm.confirmLabelCrop(allocateStubRectF(), rotationQuarterTurns = 0)
            val review1 = vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertEquals("305", review1.draft.kcalText)
            assertEquals("49", review1.draft.carbsText)
            assertEquals(sourceBmp, review1.draft.sourceBitmap)
            assertEquals(cropped1, review1.draft.previewBitmap)

            // 3. Adjust crop -> Cancel returns cleanly to previous LabelReview
            vm.openAdjustCrop()
            val adjustStage = vm.awaitState { it.stage is BarcodeScannerStage.LabelCrop }
                .stage as BarcodeScannerStage.LabelCrop
            assertTrue(adjustStage.returnToReviewOnCancel)
            vm.cancelLabelCrop()
            val backToReview = vm.awaitState { it.stage is BarcodeScannerStage.LabelReview }
                .stage as BarcodeScannerStage.LabelReview
            assertEquals("305", backToReview.draft.kcalText)

            // 4. Adjust crop -> Confirm re-runs OCR with updated values and increments revision
            harness.ocrEngine.nextResult = Result.success(
                ParsedNutritionLabel(
                    basis = NutritionLabelBasis.PER_SERVING,
                    servingQuantity = 1.0,
                    servingUnit = "can",
                    servingGrams = 55.0,
                    kcal = ParsedNutritionField(180.0, FieldParseConfidence.HIGH),
                    proteinG = ParsedNutritionField(7.0, FieldParseConfidence.HIGH),
                    carbsG = ParsedNutritionField(1.0, FieldParseConfidence.HIGH),
                    fatG = ParsedNutritionField(16.0, FieldParseConfidence.HIGH),
                    rawOcrText = "Calories 180",
                ),
            )
            vm.openAdjustCrop()
            vm.awaitState { it.stage is BarcodeScannerStage.LabelCrop }
            vm.confirmLabelCrop(allocateStubRectF(), rotationQuarterTurns = 0)
            val review2 = vm.awaitState {
                (it.stage as? BarcodeScannerStage.LabelReview)?.draft?.kcalText == "180"
            }.stage as BarcodeScannerStage.LabelReview
            assertEquals("180", review2.draft.kcalText)
            assertEquals(1, review2.draft.aiAppliedRevision)
            assertEquals(cropped2, review2.draft.previewBitmap)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    private suspend fun BarcodeScannerViewModel.awaitState(
        predicate: (BarcodeScannerUiState) -> Boolean,
    ): BarcodeScannerUiState = withTimeout(5_000.milliseconds) {
        uiState.first(predicate)
    }

    private inner class TestHarness(
        val userDatabase: UserDatabase,
        val barcodeRepository: RoomBarcodeRepository,
        val diaryRepository: RoomDiaryRepository,
        val customFoodRepository: RoomCustomFoodRepository,
        val userPreferencesStore: UserPreferencesStore,
        val openFoodFactsClient: OpenFoodFactsClient,
        val restClient: ByokGeminiRestClient,
        val nanoClient: GeminiNanoClient,
        val modelManager: FakeOcrModelManager,
        val ocrEngine: FakeNutritionLabelOcrEngine,
        val lookupBarcodeUseCase: LookupBarcodeUseCase,
        val saveAndLogBarcodeFoodUseCase: SaveAndLogBarcodeFoodUseCase,
        val enhanceNutritionLabelWithAiUseCase: EnhanceNutritionLabelWithAiUseCase,
        val isOnlineFlow: MutableStateFlow<Boolean>,
        val recycledBitmaps: MutableSet<Bitmap>,
        val prefsScope: CoroutineScope,
    ) {
        var onWriteBitmapJpeg: ((Bitmap, File) -> Unit)? = null
        fun createViewModel(
            savedStateHandle: SavedStateHandle = SavedStateHandle(),
            targetDateIso: String? = fixedToday.toString(),
            initialMealSlotName: String? = MealSlot.BREAKFAST.name,
            initialModeName: String = ScannerMode.BARCODE.name,
            launchModeName: String = ScannerLaunchMode.LOG_FOOD.name,
            onDeviceNanoSupported: Boolean = false,
            labelBitmapDecoder: suspend (Uri) -> Bitmap? = { null },
            cropLabelBitmap: (Bitmap, RectF?) -> Bitmap = { bmp, _ -> bmp },
            onRecycleBitmap: ((Bitmap) -> Unit)? = null,
        ): BarcodeScannerViewModel {
            return BarcodeScannerViewModel(
                savedStateHandle = savedStateHandle,
                lookupBarcodeUseCase = lookupBarcodeUseCase,
                saveAndLogBarcodeFoodUseCase = saveAndLogBarcodeFoodUseCase,
                enhanceNutritionLabelWithAiUseCase = enhanceNutritionLabelWithAiUseCase,
                ocrModelManager = modelManager,
                nutritionLabelOcrEngine = ocrEngine,
                barcodeRepository = barcodeRepository,
                userPreferencesStore = userPreferencesStore,
                targetDateIso = targetDateIso,
                initialMealSlotName = initialMealSlotName,
                initialModeName = initialModeName,
                launchModeName = launchModeName,
                todayProvider = { fixedToday },
                onDeviceNanoSupported = onDeviceNanoSupported,
                ioDispatcher = Dispatchers.IO,
                defaultDispatcher = Dispatchers.Default,
                labelBitmapDecoder = labelBitmapDecoder,
                cropLabelBitmap = cropLabelBitmap,
                recycleBitmap = { bmp ->
                    onRecycleBitmap?.invoke(bmp)
                    recycledBitmaps.add(bmp)
                },
            )
        }

        suspend fun close() {
            openFoodFactsClient.close()
            restClient.close()
            nanoClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            userDatabase.close()
        }
    }

    private fun createHarness(
        initialApiKey: String? = null,
        aiStatusCode: HttpStatusCode = HttpStatusCode.OK,
        offHandler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = {
            respond(
                content = """{"status":0}""",
                status = HttpStatusCode.NotFound,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        },
        aiHandler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = {
            respond(
                content = """{"candidates":[]}""",
                status = aiStatusCode,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        },
    ): TestHarness {
        val db = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        var clockMs = 1_735_500_000_000L
        val nextClock: () -> Long = { ++clockMs }
        val barcodeRepo = RoomBarcodeRepository(db, nowEpochMs = nextClock)
        val diaryRepo = RoomDiaryRepository(db, nowEpochMs = nextClock)
        val customFoodRepo = RoomCustomFoodRepository(db, nowEpochMs = nextClock)
        val usageRepo = RoomAiUsageRepository(db, nowEpochMs = nextClock)

        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "barcode_vm_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val keyStore = FakeApiKeyStore(initialApiKey)
        val isOnlineFlow = MutableStateFlow(true)
        val networkMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = isOnlineFlow
        }

        val offClient = OpenFoodFactsClient(engine = MockEngine(offHandler))
        val restClient = ByokGeminiRestClient(engine = MockEngine(aiHandler))
        val unavailableGateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.UNAVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() = Unit
            override suspend fun supportsStructuredOutput(): Boolean = false
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { unavailableGateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val routingEngine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = object : ImagePreprocessor {
                override suspend fun prepareImage(uriString: String): EncodedMealImage =
                    EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
            },
            nanoImagePreprocessor = object : NanoImagePreprocessor {
                override suspend fun prepareImageForNano(uriString: String): NanoMealImage =
                    object : NanoMealImage {
                        override fun close() = Unit
                    }
            },
            byokAiClient = restClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
            onDeviceNanoSupported = false,
        )

        val cacheDir = tempFolder.newFolder("barcode_test_cache")
        val testContext = createStubContext(cacheDir)
        lateinit var harnessRef: TestHarness
        val enhanceUseCase = EnhanceNutritionLabelWithAiUseCase(
            context = testContext,
            aiRoutingEngine = routingEngine,
            ioDispatcher = Dispatchers.IO,
            writeBitmapJpeg = { bmp, destination ->
                harnessRef.onWriteBitmapJpeg?.invoke(bmp, destination)
                destination.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
                true
            },
        )
        val modelManager = FakeOcrModelManager(tempFolder.newFolder("ocr_models_dir"))
        val ocrEngine = FakeNutritionLabelOcrEngine()
        val lookupUseCase = LookupBarcodeUseCase(
            barcodeRepository = barcodeRepo,
            openFoodFactsClient = offClient,
            userPreferencesStore = prefsStore,
            networkMonitor = networkMonitor,
        )
        val saveAndLogUseCase = SaveAndLogBarcodeFoodUseCase(
            userDatabase = db,
            barcodeRepository = barcodeRepo,
            diaryRepository = diaryRepo,
            customFoodRepository = customFoodRepo,
            nowEpochMs = nextClock,
        )

        return TestHarness(
            userDatabase = db,
            barcodeRepository = barcodeRepo,
            diaryRepository = diaryRepo,
            customFoodRepository = customFoodRepo,
            userPreferencesStore = prefsStore,
            openFoodFactsClient = offClient,
            restClient = restClient,
            nanoClient = nanoClient,
            modelManager = modelManager,
            ocrEngine = ocrEngine,
            lookupBarcodeUseCase = lookupUseCase,
            saveAndLogBarcodeFoodUseCase = saveAndLogUseCase,
            enhanceNutritionLabelWithAiUseCase = enhanceUseCase,
            isOnlineFlow = isOnlineFlow,
            recycledBitmaps = Collections.newSetFromMap(IdentityHashMap()),
            prefsScope = prefsScope,
        ).also { harnessRef = it }
    }

    private class FakeOcrModelManager(
        private val parentDir: File,
    ) : OcrModelManager {
        private val _state = MutableStateFlow<OcrModelState>(OcrModelState.NotDownloaded)
        override val state: StateFlow<OcrModelState> = _state

        var downloadGate: CompletableDeferred<Unit>? = null
        val cancelCalls = AtomicInteger(0)

        fun setReady(sizeBytes: Long = 12_724_089L) {
            _state.value = OcrModelState.Ready(sizeBytes)
        }

        fun resetToNotDownloaded() {
            _state.value = OcrModelState.NotDownloaded
        }

        override suspend fun downloadModelPack() {
            _state.value = OcrModelState.Downloading(
                progressFraction = 0.4f,
                bytesRead = 5_089_635L,
                totalBytes = 12_724_089L,
            )
            downloadGate?.await()
            if (_state.value is OcrModelState.Downloading) {
                _state.value = OcrModelState.Ready(12_724_089L)
            }
        }

        override fun cancelDownload() {
            cancelCalls.incrementAndGet()
            _state.value = OcrModelState.NotDownloaded
            downloadGate?.complete(Unit)
        }

        override suspend fun deleteModelPack() {
            _state.value = OcrModelState.NotDownloaded
        }

        override fun getInstalledModelFiles(): OcrModelFiles? =
            if (_state.value is OcrModelState.Ready) {
                OcrModelFiles(
                    detModelFile = File(parentDir, "det.onnx"),
                    recModelFile = File(parentDir, "rec.onnx"),
                )
            } else {
                null
            }

        override fun refreshState() = Unit
    }

    private class FakeNutritionLabelOcrEngine : NutritionLabelOcrEngine {
        var nextResult: Result<ParsedNutritionLabel> =
            Result.failure(IllegalStateException("No stub OCR result configured"))
        var onRecognize: (suspend (Bitmap) -> Result<ParsedNutritionLabel>)? = null

        override suspend fun recognizeLabel(bitmap: Bitmap): Result<ParsedNutritionLabel> =
            onRecognize?.invoke(bitmap) ?: nextResult
    }

    private class TestContextWrapper : ContextWrapper(null) {
        lateinit var testCacheDir: File
        override fun getApplicationContext(): Context = this
        override fun getCacheDir(): File = testCacheDir
    }

    private companion object {
        val unsafe: Unsafe by lazy {
            val field = Unsafe::class.java.getDeclaredField("theUnsafe")
            field.isAccessible = true
            field.get(null) as Unsafe
        }

        val jvmUriClass: Class<*> by lazy {
            val bytes = buildMinimalConcreteSubclassBytes(
                internalClassName = "android/net/TestJvmUri",
                internalSuperName = "android/net/Uri",
            )
            val lookup = MethodHandles.privateLookupIn(Uri::class.java, MethodHandles.lookup())
            val defineMethod = MethodHandles.Lookup::class.java.getMethod("defineClass", ByteArray::class.java)
            defineMethod.invoke(lookup, bytes) as Class<*>
        }

        fun createStubContext(cacheDir: File): Context {
            val ctx = unsafe.allocateInstance(TestContextWrapper::class.java) as TestContextWrapper
            ctx.testCacheDir = cacheDir
            return ctx
        }

        fun allocateStubBitmap(): Bitmap =
            unsafe.allocateInstance(Bitmap::class.java) as Bitmap

        fun allocateStubRectF(): RectF =
            unsafe.allocateInstance(RectF::class.java) as RectF

        fun allocateStubUri(): Uri =
            unsafe.allocateInstance(jvmUriClass) as Uri

        private fun buildMinimalConcreteSubclassBytes(
            internalClassName: String,
            internalSuperName: String,
        ): ByteArray {
            val out = ByteArrayOutputStream()
            val data = DataOutputStream(out)
            data.writeInt(0xCAFEBABE.toInt())
            data.writeShort(0)
            data.writeShort(52) // Java 8 classfile version
            data.writeShort(5) // constant_pool_count = 5 (indices 1..4)
            // #1: Utf8 internalClassName
            data.writeByte(1)
            data.writeUTF(internalClassName)
            // #2: Class #1
            data.writeByte(7)
            data.writeShort(1)
            // #3: Utf8 internalSuperName
            data.writeByte(1)
            data.writeUTF(internalSuperName)
            // #4: Class #3
            data.writeByte(7)
            data.writeShort(3)
            data.writeShort(0x0021) // ACC_PUBLIC | ACC_SUPER
            data.writeShort(2) // this_class
            data.writeShort(4) // super_class
            data.writeShort(0) // interfaces_count
            data.writeShort(0) // fields_count
            data.writeShort(0) // methods_count
            data.writeShort(0) // attributes_count
            data.flush()
            return out.toByteArray()
        }
    }
}
