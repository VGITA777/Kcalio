package com.kcalio.app.ui.ai

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.kcalio.app.cancelAndJoinScope
import com.kcalio.app.data.ai.AiRoutingEngine
import com.kcalio.app.data.ai.ByokAiClient
import com.kcalio.app.data.ai.ByokEstimateResult
import com.kcalio.app.data.ai.ByokGeminiRestClient
import com.kcalio.app.data.ai.ByokRequestConfig
import com.kcalio.app.data.ai.ByokTestConnectionResult
import com.kcalio.app.data.ai.EncodedMealImage
import com.kcalio.app.data.ai.GeminiNanoClient
import com.kcalio.app.data.ai.ImagePreprocessor
import com.kcalio.app.data.ai.NanoDownloadEvent
import com.kcalio.app.data.ai.NanoImagePreprocessor
import com.kcalio.app.data.ai.NanoMealImage
import com.kcalio.app.data.ai.NanoPromptGateway
import com.kcalio.app.data.ai.NetworkMonitor
import com.kcalio.app.data.local.catalog.CatalogDatabaseHolder
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.local.user.UserDatabaseHolder
import com.kcalio.app.data.repository.RoomAiUsageRepository
import com.kcalio.app.data.repository.RoomDiaryRepository
import com.kcalio.app.domain.model.AiFallbackReason
import com.kcalio.app.domain.model.AiProviderPreset
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.AiSource
import com.kcalio.app.domain.model.ConfidenceLevel
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NanoFeatureStatus
import com.kcalio.app.domain.model.ParsedFoodItem
import com.kcalio.app.domain.model.ParsedMealResult
import com.kcalio.app.domain.model.ReviewMealItem
import com.kcalio.app.domain.usecase.ConfirmAiMealLogUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithByokUseCase
import com.kcalio.app.domain.usecase.EstimateMealWithRoutingUseCase
import com.kcalio.app.domain.usecase.ReconcileAiItemsWithCatalogUseCase
import com.kcalio.app.ui.settings.FakeApiKeyStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

class AiEstimatorViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val fixedToday: LocalDate = LocalDate.of(2026, 12, 28)

    @Test
    fun estimateThenReconcile_opensMandatoryReviewSheet_withoutAutoInsertingFoodLogs() = runBlocking {
        val harness = createHarness(
            mockResponseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":120,\"kcal\":105,\"proteinG\":1.3,\"carbsG\":27,\"fatG\":0.4,\"assumptions\":\"1 medium banana\",\"confidence\":\"HIGH\"},{\"name\":\"Protein oat latte\",\"estimatedGrams\":300,\"kcal\":210,\"proteinG\":16,\"carbsG\":18,\"fatG\":7,\"assumptions\":\"12 oz oat milk + whey\",\"confidence\":\"MEDIUM\"}]}"
                      }]
                    }
                  }]
                }
            """.trimIndent(),
        )
        var vm: AiEstimatorViewModel? = null
        try {
            vm = harness.createViewModel(initialMealSlotName = MealSlot.LUNCH.name)
            vm.awaitState { it.apiKeyStatus.isConfigured }

            vm.updatePromptText("1 banana and a protein oat latte")
            vm.estimateMeal()

            val reviewedState = vm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            assertEquals(2, reviewedState.reviewItems.size)

            val banana = reviewedState.reviewItems[0]
            assertTrue(banana.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CATALOG, banana.effectiveAiSource)
            assertEquals(173944L, banana.catalogMatch?.catalogFoodId)
            assertFalse(banana.canSaveToMyFoods)

            val latte = reviewedState.reviewItems[1]
            assertFalse(latte.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CLOUD_BYOK, latte.effectiveAiSource)
            assertTrue(latte.canSaveToMyFoods)

            // Raw AI estimates MUST NOT be auto-inserted into food_logs before user confirmation
            val logsBeforeConfirm = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first()
            assertTrue(logsBeforeConfirm.isEmpty())
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun savedStateHandle_preservesDraftsPendingCaptureAndReviewItemsAcrossRecreation() = runBlocking {
        val harness = createHarness(
            mockResponseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":100,\"kcal\":89,\"proteinG\":1.1,\"carbsG\":22.8,\"fatG\":0.3,\"assumptions\":\"1 small banana\",\"confidence\":\"HIGH\"}]}"
                      }]
                    }
                  }]
                }
            """.trimIndent(),
        )
        val savedState = SavedStateHandle()
        var vm1: AiEstimatorViewModel? = null
        var vm2: AiEstimatorViewModel? = null
        try {
            vm1 = harness.createViewModel(savedStateHandle = savedState)
            vm1.awaitState { it.apiKeyStatus.isConfigured }

            vm1.updatePromptText("Morning banana")
            vm1.selectMealSlot(MealSlot.SNACKS)
            vm1.onPhotoPicked("content://media/picker/101")
            vm1.prepareCameraCapture("content://com.kcalio.app.fileprovider/ai_capture_images/temp_1.jpg")
            vm1.estimateMeal()

            vm1.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            vm1.cancelAndJoinScope()
            vm1 = null

            // Simulate process death / ViewModel recreation with same SavedStateHandle
            vm2 = harness.createViewModel(savedStateHandle = savedState)
            val restored = vm2.awaitState { it.reviewItems.isNotEmpty() }

            assertEquals("Morning banana", restored.promptText)
            assertEquals(MealSlot.SNACKS, restored.mealSlot)
            assertEquals("content://media/picker/101", restored.attachedImageUri)
            assertEquals(
                "content://com.kcalio.app.fileprovider/ai_capture_images/temp_1.jpg",
                restored.pendingCaptureUri,
            )
            assertTrue(restored.isReviewSheetOpen)
            assertEquals(1, restored.reviewItems.size)

            // Canceled capture cleans up pending URI without clobbering attached image
            vm2.onCameraCaptureResult(success = false)
            val afterCancel = vm2.awaitState { it.pendingCaptureUri == null }
            assertEquals("content://media/picker/101", afterCancel.attachedImageUri)
            assertTrue(
                harness.cleanedUris.contains(
                    "content://com.kcalio.app.fileprovider/ai_capture_images/temp_1.jpg",
                ),
            )

            // Successful capture replaces previous attached image and cleans it up
            vm2.prepareCameraCapture("content://com.kcalio.app.fileprovider/ai_capture_images/temp_2.jpg")
            vm2.onCameraCaptureResult(success = true)
            val afterSuccess = vm2.awaitState {
                it.attachedImageUri == "content://com.kcalio.app.fileprovider/ai_capture_images/temp_2.jpg"
            }
            assertNull(afterSuccess.pendingCaptureUri)
            assertTrue(harness.cleanedUris.contains("content://media/picker/101"))

            vm2.removeAttachedImage()
            vm2.awaitState { it.attachedImageUri == null }
            assertTrue(
                harness.cleanedUris.contains(
                    "content://com.kcalio.app.fileprovider/ai_capture_images/temp_2.jpg",
                ),
            )
        } finally {
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun catalogProvenanceRules_portionRescaleAndConfidenceAssumptionsPreserveCatalog_nutritionOrNameEditFlipsToCloudByok() =
        runBlocking {
            val harness = createHarness(
                mockResponseJson = """
                    {
                      "candidates": [{
                        "content": {
                          "parts": [{
                            "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":100,\"kcal\":90,\"proteinG\":1,\"carbsG\":23,\"fatG\":0.3,\"assumptions\":\"raw\",\"confidence\":\"MEDIUM\"}]}"
                          }]
                        }
                      }]
                    }
                """.trimIndent(),
            )
            var vm: AiEstimatorViewModel? = null
            try {
                vm = harness.createViewModel()
                vm.awaitState { it.apiKeyStatus.isConfigured }
                vm.updatePromptText("Banana")
                vm.estimateMeal()

                val staged = vm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
                val itemId = staged.reviewItems.single().localId

                // 1. Portion rescale preserves CATALOG provenance and rescales macros from catalog per-100g
                vm.updateItemGrams(itemId, 200.0)
                val rescaled = vm.awaitState { it.reviewItems.single().estimatedGrams == 200.0 }.reviewItems.single()
                assertTrue(rescaled.isUnmodifiedCatalogMatch)
                assertEquals(AiSource.CATALOG, rescaled.effectiveAiSource)
                assertEquals(178.0, rescaled.kcal, 0.01)
                assertFalse(rescaled.canSaveToMyFoods)

                // 2. Editing confidence or assumptions preserves CATALOG provenance
                vm.updateItemConfidence(itemId, ConfidenceLevel.HIGH)
                vm.updateItemAssumptions(itemId, "weighed on scale")
                val annotated = vm.awaitState {
                    it.reviewItems.single().confidence == ConfidenceLevel.HIGH &&
                        it.reviewItems.single().assumptions == "weighed on scale"
                }.reviewItems.single()
                assertTrue(annotated.isUnmodifiedCatalogMatch)
                assertEquals(AiSource.CATALOG, annotated.effectiveAiSource)

                // 3. Editing nutrition flips provenance to CLOUD_BYOK and unlocks Save to My Foods
                vm.updateItemNutrition(
                    localId = itemId,
                    kcal = 195.0,
                    proteinG = 2.5,
                    carbsG = 45.0,
                    fatG = 1.0,
                )
                val edited = vm.awaitState { it.reviewItems.single().isModifiedFromCatalog }.reviewItems.single()
                assertFalse(edited.isUnmodifiedCatalogMatch)
                assertEquals(AiSource.CLOUD_BYOK, edited.effectiveAiSource)
                assertTrue(edited.canSaveToMyFoods)

                // 4. Setting grams < 0.1 disables Save to My Foods
                vm.toggleSaveToMyFoods(itemId, true)
                vm.awaitState { it.reviewItems.single().saveToMyFoods }
                vm.updateItemGrams(itemId, 0.05)
                val tiny = vm.awaitState { it.reviewItems.single().estimatedGrams == 0.05 }.reviewItems.single()
                assertFalse(tiny.canSaveToMyFoods)
                assertFalse(tiny.saveToMyFoods)

                // 5. Re-estimate a fresh unmodified CATALOG item and verify updateItemName flips provenance to CLOUD_BYOK
                vm.estimateMeal()
                val reStaged = vm.awaitState {
                    !it.isEstimating &&
                        it.isReviewSheetOpen &&
                        it.reviewItems.single().isUnmodifiedCatalogMatch &&
                        !it.reviewItems.single().isModifiedFromCatalog
                }
                val freshItemId = reStaged.reviewItems.single().localId
                assertEquals(AiSource.CATALOG, reStaged.reviewItems.single().effectiveAiSource)

                vm.updateItemName(freshItemId, "Organic Banana")
                val nameEdited = vm.awaitState {
                    it.reviewItems.single().name == "Organic Banana" &&
                        it.reviewItems.single().isModifiedFromCatalog
                }.reviewItems.single()
                assertFalse(nameEdited.isUnmodifiedCatalogMatch)
                assertEquals(AiSource.CLOUD_BYOK, nameEdited.effectiveAiSource)
                assertTrue(nameEdited.canSaveToMyFoods)
            } finally {
                vm?.cancelAndJoinScope()
                harness.close()
            }
        }

    @Test
    fun updateItemPortion_switchesUnitsPreservesCatalogProvenance_andPersistsPortionOnConfirm() = runBlocking {
        val harness = createHarness(
            mockResponseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":118,\"kcal\":105,\"proteinG\":1.3,\"carbsG\":27,\"fatG\":0.4,\"servingQuantity\":1,\"servingUnit\":\"piece\",\"assumptions\":\"1 medium banana\",\"confidence\":\"HIGH\"},{\"name\":\"Protein oat latte\",\"estimatedGrams\":240,\"kcal\":180,\"proteinG\":14,\"carbsG\":15,\"fatG\":6,\"servingQuantity\":1,\"servingUnit\":\"cup\",\"assumptions\":\"1 cup oat latte\",\"confidence\":\"MEDIUM\"}]}"
                      }]
                    }
                  }]
                }
            """.trimIndent(),
        )
        var vm: AiEstimatorViewModel? = null
        try {
            vm = harness.createViewModel(initialMealSlotName = MealSlot.BREAKFAST.name)
            vm.awaitState { it.apiKeyStatus.isConfigured }
            vm.updatePromptText("1 banana and 1 cup protein oat latte")
            vm.estimateMeal()

            val staged = vm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            val bananaId = staged.reviewItems[0].localId
            val latteId = staged.reviewItems[1].localId

            // 1. Switch catalog item to 2 pieces (236g) -> preserves CATALOG provenance and rescales macros
            vm.updateItemPortion(bananaId, quantity = 2.0, unit = "pieces", grams = 236.0)
            val twoPieces = vm.awaitState { it.reviewItems[0].estimatedGrams == 236.0 }.reviewItems[0]
            assertEquals(2.0, twoPieces.servingQuantity!!, 0.001)
            assertEquals("piece", twoPieces.servingUnit)
            assertEquals(89.0 * 2.36, twoPieces.kcal, 0.05)
            assertTrue(twoPieces.isUnmodifiedCatalogMatch)
            assertEquals(AiSource.CATALOG, twoPieces.effectiveAiSource)
            assertFalse(twoPieces.canSaveToMyFoods)

            // 2. Switch catalog item to grams -> clears servingQuantity & servingUnit
            vm.updateItemPortion(bananaId, quantity = 150.0, unit = "g", grams = 150.0)
            val gramMode = vm.awaitState { it.reviewItems[0].estimatedGrams == 150.0 }.reviewItems[0]
            assertNull(gramMode.servingQuantity)
            assertNull(gramMode.servingUnit)
            assertEquals(89.0 * 1.5, gramMode.kcal, 0.05)
            assertTrue(gramMode.isUnmodifiedCatalogMatch)

            // 3. Switch unlinked item to 1.5 cups (360g) and enable Save to My Foods
            vm.updateItemPortion(latteId, quantity = 1.5, unit = "cups", grams = 360.0)
            val latteRescaled = vm.awaitState { it.reviewItems[1].estimatedGrams == 360.0 }.reviewItems[1]
            assertEquals(1.5, latteRescaled.servingQuantity!!, 0.001)
            assertEquals("cup", latteRescaled.servingUnit)
            assertEquals(270.0, latteRescaled.kcal, 0.05)

            vm.toggleSaveToMyFoods(latteId, true)
            vm.awaitState { it.reviewItems[1].saveToMyFoods }

            vm.confirmAndLog()
            vm.awaitState { it.confirmedNavigationEventId != null }

            val logs = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first()
            assertEquals(2, logs.size)
            val bananaLog = logs.first { it.foodName == "Bananas, raw" }
            assertEquals(150.0, bananaLog.grams, 0.01)
            assertNull(bananaLog.portionQuantity)
            assertNull(bananaLog.portionUnit)

            val latteLog = logs.first { it.foodName == "Protein oat latte" }
            assertEquals(360.0, latteLog.grams, 0.01)
            assertEquals(1.5, latteLog.portionQuantity!!, 0.01)
            assertEquals("cup", latteLog.portionUnit)

            val customFoods = harness.userDatabase.customFoodDao().observeActiveCustomFoods().first()
            assertEquals(1, customFoods.size)
            val customPortions = harness.userDatabase.customFoodDao().getPortionsForFood(customFoods.single().id)
            assertEquals(1, customPortions.size)
            assertEquals("cup", customPortions.single().unitLabel)
            assertEquals(240.0, customPortions.single().gramsPerUnit, 0.01)
            assertEquals(1.5, customPortions.single().defaultQuantity, 0.01)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun confirmAndLog_persistsIncludedItemsAndCatchesInvalidConfirmWithoutClosingSheet() = runBlocking {
        val harness = createHarness(
            mockResponseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":100,\"kcal\":89,\"proteinG\":1.1,\"carbsG\":22.8,\"fatG\":0.3,\"assumptions\":\"1 small\",\"confidence\":\"HIGH\"},{\"name\":\"Matcha latte\",\"estimatedGrams\":250,\"kcal\":140,\"proteinG\":6,\"carbsG\":18,\"fatG\":4,\"assumptions\":\"oat milk\",\"confidence\":\"MEDIUM\"},{\"name\":\"Ignored cookie\",\"estimatedGrams\":40,\"kcal\":180,\"proteinG\":2,\"carbsG\":24,\"fatG\":8,\"assumptions\":\"extra\",\"confidence\":\"LOW\"}]}"
                      }]
                    }
                  }]
                }
            """.trimIndent(),
        )
        var vm: AiEstimatorViewModel? = null
        try {
            vm = harness.createViewModel(initialMealSlotName = MealSlot.BREAKFAST.name)
            vm.awaitState { it.apiKeyStatus.isConfigured }

            // openReviewSheet is a no-op when reviewItems is empty
            vm.openReviewSheet()
            assertFalse(vm.uiState.value.isReviewSheetOpen)

            vm.updatePromptText("Breakfast snack")
            vm.estimateMeal()

            val staged = vm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            assertEquals(3, staged.reviewItems.size)
            val bananaId = staged.reviewItems[0].localId
            val matchaId = staged.reviewItems[1].localId
            val cookieId = staged.reviewItems[2].localId

            // dismissReviewSheet followed by openReviewSheet reopens staged items
            vm.dismissReviewSheet()
            vm.awaitState { !it.isReviewSheetOpen }
            vm.openReviewSheet()
            assertTrue(vm.awaitState { it.isReviewSheetOpen }.reviewItems.size == 3)

            // Exclude all items first -> confirmAndLog must keep sheet open and show error
            vm.toggleItemIncluded(bananaId, false)
            vm.toggleItemIncluded(matchaId, false)
            vm.toggleItemIncluded(cookieId, false)
            vm.awaitState { it.reviewItems.none { item -> item.included } }

            vm.confirmAndLog()
            val errorState = vm.awaitState { !it.isConfirming && it.confirmError != null }
            assertTrue(errorState.isReviewSheetOpen)
            assertEquals(3, errorState.reviewItems.size)

            // Re-include Banana (CATALOG) and Matcha latte (CLOUD_BYOK + Save to My Foods)
            vm.toggleItemIncluded(bananaId, true)
            vm.toggleItemIncluded(matchaId, true)
            vm.toggleSaveToMyFoods(matchaId, true)
            vm.awaitState { it.reviewItems[1].saveToMyFoods }

            vm.confirmAndLog()
            val afterConfirm = vm.awaitState { it.confirmedNavigationEventId != null }
            assertFalse(afterConfirm.isReviewSheetOpen)
            assertTrue(afterConfirm.reviewItems.isEmpty())
            assertNull(afterConfirm.confirmError)

            // consumeConfirmedNavigationEvent ignores mismatched ID and clears matching ID
            val eventId = afterConfirm.confirmedNavigationEventId!!
            vm.consumeConfirmedNavigationEvent(eventId + 999L)
            assertEquals(eventId, vm.uiState.value.confirmedNavigationEventId)
            vm.consumeConfirmedNavigationEvent(eventId)
            assertNull(vm.awaitState { it.confirmedNavigationEventId == null }.confirmedNavigationEventId)

            val logged = harness.diaryRepository.observeLogsForDate(fixedToday.toString()).first()
            assertEquals(2, logged.size)
            assertEquals("Bananas, raw", logged[0].foodName)
            assertEquals(AiSource.CATALOG, logged[0].aiSource)
            assertEquals("Matcha latte", logged[1].foodName)
            assertEquals(AiSource.CLOUD_BYOK, logged[1].aiSource)

            val customFoods = harness.userDatabase.customFoodDao().observeActiveCustomFoods().first()
            assertEquals(1, customFoods.size)
            assertEquals("Matcha latte", customFoods.single().name)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun estimationErrors_mapMissingKeyAndUnauthorizedToSettingsAction() = runBlocking {
        val harnessMissingKey = createHarness(initialApiKey = null, statusCode = HttpStatusCode.OK, mockResponseJson = "{}")
        var missingKeyVm: AiEstimatorViewModel? = null
        try {
            harnessMissingKey.userPreferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            missingKeyVm = harnessMissingKey.createViewModel()
            missingKeyVm.awaitState {
                !it.apiKeyStatus.isConfigured && it.routingMode == AiRoutingMode.BYOK_ONLY
            }
            missingKeyVm.updatePromptText("Toast")
            missingKeyVm.estimateMeal()

            val errState = missingKeyVm.awaitState { !it.isEstimating && it.estimationError != null }
            assertTrue(errState.estimationError is AiEstimatorError.MissingApiKey)
            assertTrue(errState.estimationError!!.requiresSettingsAction)

            missingKeyVm.dismissError()
            assertNull(missingKeyVm.awaitState { it.estimationError == null }.estimationError)
        } finally {
            missingKeyVm?.cancelAndJoinScope()
            harnessMissingKey.close()
        }

        val harness401 = createHarness(
            initialApiKey = "bad-key-1234",
            statusCode = HttpStatusCode.Unauthorized,
            mockResponseJson = """{"error":{"code":401,"message":"API key invalid"}}""",
        )
        var unauthVm: AiEstimatorViewModel? = null
        try {
            unauthVm = harness401.createViewModel()
            unauthVm.awaitState { it.apiKeyStatus.isConfigured }
            unauthVm.updatePromptText("Toast")
            unauthVm.estimateMeal()

            val errState = unauthVm.awaitState { !it.isEstimating && it.estimationError != null }
            assertTrue(errState.estimationError is AiEstimatorError.Unauthorized)
            assertTrue(errState.estimationError!!.requiresSettingsAction)
        } finally {
            unauthVm?.cancelAndJoinScope()
            harness401.close()
        }
    }

    @Test
    fun milestone4Routing_warmupGating_onClearedClose_401ExplicitNanoFallback_savedState_andDisabledGuard() = runBlocking {
        val harness = createHarness(
            initialApiKey = "bad-key-1234",
            statusCode = HttpStatusCode.Unauthorized,
            mockResponseJson = """{"error":{"code":401,"message":"API key invalid"}}""",
        )
        val recordedWarmupModes = Collections.synchronizedList(mutableListOf<AiRoutingMode>())
        val warmupCalled = CompletableDeferred<Unit>()
        val closeCalls = AtomicInteger(0)
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() {
                recordedWarmupModes.add(harness.userPreferencesStore.getAiPreferences().routingMode)
                warmupCalled.complete(Unit)
            }
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(
                prompt: String,
                image: NanoMealImage?,
            ): ParsedMealResult {
                return ParsedMealResult(
                    items = listOf(
                        ParsedFoodItem(
                            name = "Protein Smoothie",
                            estimatedGrams = 350.0,
                            kcal = 280.0,
                            proteinG = 28.0,
                            carbsG = 26.0,
                            fatG = 6.0,
                            assumptions = "On-device estimate",
                            confidence = ConfidenceLevel.MEDIUM,
                        ),
                    ),
                )
            }
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() {
                closeCalls.incrementAndGet()
            }
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        val networkMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(true)
        }
        val usageRepo = RoomAiUsageRepository(harness.userDatabase, nowEpochMs = { 1_735_400_000_000L })
        val routingEngine = AiRoutingEngine(
            networkMonitor = networkMonitor,
            apiKeyStore = harness.apiKeyStore,
            userPreferencesStore = harness.userPreferencesStore,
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
            byokAiClient = harness.restClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )
        val routingUseCase = EstimateMealWithRoutingUseCase(routingEngine)

        var vm: AiEstimatorViewModel? = null
        var recreatedVm: AiEstimatorViewModel? = null
        try {
            val savedState = SavedStateHandle()
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.DISABLED)
            vm = AiEstimatorViewModel(
                savedStateHandle = savedState,
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.LUNCH.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = routingUseCase,
                geminiNanoClient = nanoClient,
                networkMonitor = networkMonitor,
            )

            // 1. DISABLED and BYOK_ONLY do NOT warm up Nano; AUTO DOES warm up Nano
            vm.awaitState { it.routingMode == AiRoutingMode.DISABLED }
            vm.onEstimatorOpened()

            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.BYOK_ONLY)
            vm.awaitState { it.routingMode == AiRoutingMode.BYOK_ONLY }
            vm.onEstimatorOpened()

            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.AUTO)
            vm.awaitState { it.routingMode == AiRoutingMode.AUTO }
            vm.onEstimatorOpened()
            withTimeout(5_000.milliseconds) { warmupCalled.await() }
            assertEquals(listOf(AiRoutingMode.AUTO), recordedWarmupModes.toList())

            // 2. 401 in AUTO surfaces Unauthorized(canFallbackToNano = true), then explicit Nano fallback opens review
            vm.updatePromptText("Protein smoothie")
            vm.estimateMeal()
            val unauthState = vm.awaitState { it.estimationError is AiEstimatorError.Unauthorized }
            val unauthErr = unauthState.estimationError as AiEstimatorError.Unauthorized
            assertTrue(unauthErr.canFallbackToNano)

            vm.useNanoFallbackAfterUnauthorized()
            val reviewState = vm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            assertEquals(AiSource.ON_DEVICE_NANO, reviewState.lastEngineUsed)
            assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, reviewState.fallbackReason)
            assertEquals(AiSource.ON_DEVICE_NANO, reviewState.reviewItems.single().effectiveAiSource)

            // 3. SavedStateHandle restores fallbackReason & lastEngineUsed across ViewModel recreation
            val vmStore = ViewModelStore()
            vmStore.put("ai_m4", vm)
            vmStore.clear() // invokes onCleared() -> geminiNanoClient.close()
            assertEquals(1, closeCalls.get())

            recreatedVm = AiEstimatorViewModel(
                savedStateHandle = savedState,
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.LUNCH.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = routingUseCase,
                geminiNanoClient = nanoClient,
                networkMonitor = networkMonitor,
            )
            val restoredState = recreatedVm.awaitState { it.isReviewSheetOpen }
            assertEquals(AiSource.ON_DEVICE_NANO, restoredState.lastEngineUsed)
            assertEquals(AiFallbackReason.EXPLICIT_USER_AFTER_UNAUTHORIZED, restoredState.fallbackReason)

            // 4. DISABLED mode blocks estimation & updates UI flags
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.DISABLED)
            val disabledState = recreatedVm.awaitState { it.isAiDisabled }
            assertFalse(disabledState.canEstimate)

            recreatedVm.dismissReviewSheet()
            recreatedVm.estimateMeal()
            val disabledErr = recreatedVm.awaitState { !it.isEstimating && it.estimationError != null }
            assertTrue(disabledErr.estimationError is AiEstimatorError.General)
            assertTrue(disabledErr.estimationError!!.requiresSettingsAction)
        } finally {
            vm?.cancelAndJoinScope()
            recreatedVm?.cancelAndJoinScope()
            nanoClient.close()
            harness.close()
        }
    }

    @Test
    fun savedStateHandle_preservesFallbackReasonOnOfflineFailure_andIgnoresCorruptEnums() = runBlocking {
        val harness = createHarness(
            initialApiKey = null,
            statusCode = HttpStatusCode.OK,
            mockResponseJson = "{}",
        )
        val offlineMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(false)
        }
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
        val usageRepo = RoomAiUsageRepository(harness.userDatabase, nowEpochMs = { 1_735_400_000_000L })
        val routingEngine = AiRoutingEngine(
            networkMonitor = offlineMonitor,
            apiKeyStore = harness.apiKeyStore,
            userPreferencesStore = harness.userPreferencesStore,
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
            byokAiClient = harness.restClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
        )
        val routingUseCase = EstimateMealWithRoutingUseCase(routingEngine)
        val savedState = SavedStateHandle()
        var vm1: AiEstimatorViewModel? = null
        var vm2: AiEstimatorViewModel? = null
        var corruptVm: AiEstimatorViewModel? = null

        try {
            vm1 = AiEstimatorViewModel(
                savedStateHandle = savedState,
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.DINNER.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = routingUseCase,
                geminiNanoClient = nanoClient,
                networkMonitor = offlineMonitor,
            )
            vm1.awaitState { !it.isOnline }
            vm1.updatePromptText("Salmon and rice")
            vm1.estimateMeal()

            // Exercises AiEstimateOutcome.Failure branch on offline + unavailable Nano
            val failed = vm1.awaitState { !it.isEstimating && it.estimationError != null }
            assertTrue(failed.estimationError is AiEstimatorError.General)
            assertTrue(failed.estimationError!!.suggestManualEntry)
            assertEquals(AiFallbackReason.OFFLINE, failed.fallbackReason)
            assertNull(failed.lastEngineUsed)

            vm1.cancelAndJoinScope()
            vm1 = null

            vm2 = AiEstimatorViewModel(
                savedStateHandle = savedState,
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.DINNER.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = routingUseCase,
                geminiNanoClient = nanoClient,
                networkMonitor = offlineMonitor,
            )
            val restored = vm2.awaitState { !it.isOnline && it.fallbackReason == AiFallbackReason.OFFLINE }
            assertEquals(AiFallbackReason.OFFLINE, restored.fallbackReason)
            assertNull(restored.lastEngineUsed)

            // Corrupt KEY_FALLBACK_REASON and KEY_LAST_ENGINE_USED decode cleanly to null
            val corruptState = SavedStateHandle(
                mapOf(
                    AiEstimatorViewModel.KEY_FALLBACK_REASON to "NOT_A_VALID_REASON",
                    AiEstimatorViewModel.KEY_LAST_ENGINE_USED to "NOT_A_VALID_ENGINE",
                ),
            )
            corruptVm = harness.createViewModel(savedStateHandle = corruptState)
            val sanitized = corruptVm.awaitState { it.routingMode == AiRoutingMode.AUTO }
            assertNull(sanitized.fallbackReason)
            assertNull(sanitized.lastEngineUsed)
        } finally {
            vm1?.cancelAndJoinScope()
            vm2?.cancelAndJoinScope()
            corruptVm?.cancelAndJoinScope()
            nanoClient.close()
            harness.close()
        }
    }

    @Test
    fun onCleared_cleansUpAttachedAndPendingTempCameraImagesWithoutDuplicates() = runBlocking {
        val harness = createHarness(
            mockResponseJson = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\"items\":[{\"name\":\"Banana\",\"estimatedGrams\":100,\"kcal\":89,\"proteinG\":1.1,\"carbsG\":22.8,\"fatG\":0.3,\"assumptions\":\"1 small\",\"confidence\":\"HIGH\"}]}"
                      }]
                    }
                  }]
                }
            """.trimIndent(),
        )
        var vmDistinct: AiEstimatorViewModel? = null
        var vmSame: AiEstimatorViewModel? = null
        var vmConfirm: AiEstimatorViewModel? = null
        try {
            // 1. Distinct attached and pending URIs are each cleaned once onCleared()
            vmDistinct = harness.createViewModel()
            vmDistinct.awaitState { it.apiKeyStatus.isConfigured }

            val attachedUri = "content://com.kcalio.app.fileprovider/ai_capture_images/attached_temp.jpg"
            val pendingUri = "content://com.kcalio.app.fileprovider/ai_capture_images/pending_temp.jpg"
            vmDistinct.prepareCameraCapture(attachedUri)
            vmDistinct.onCameraCaptureResult(success = true)
            vmDistinct.prepareCameraCapture(pendingUri)
            vmDistinct.awaitState { it.attachedImageUri == attachedUri && it.pendingCaptureUri == pendingUri }

            val distinctStore = ViewModelStore()
            distinctStore.put("ai_cleanup_distinct", vmDistinct)
            distinctStore.clear()
            assertEquals(listOf(attachedUri, pendingUri), harness.cleanedUris)

            // 2. pending == attached dedup: cleaned only once onCleared()
            harness.cleanedUris.clear()
            vmSame = harness.createViewModel()
            vmSame.awaitState { it.apiKeyStatus.isConfigured }
            val sharedUri = "content://com.kcalio.app.fileprovider/ai_capture_images/shared_temp.jpg"
            vmSame.prepareCameraCapture(sharedUri)
            vmSame.onCameraCaptureResult(success = true)
            vmSame.prepareCameraCapture(sharedUri)
            vmSame.awaitState { it.attachedImageUri == sharedUri && it.pendingCaptureUri == sharedUri }

            val sameStore = ViewModelStore()
            sameStore.put("ai_cleanup_same", vmSame)
            sameStore.clear()
            assertEquals(listOf(sharedUri), harness.cleanedUris)

            // 3. confirmAndLog() cleans attached temp image and clears URI so onCleared() does not double-delete
            harness.cleanedUris.clear()
            vmConfirm = harness.createViewModel()
            vmConfirm.awaitState { it.apiKeyStatus.isConfigured }
            val confirmedUri = "content://com.kcalio.app.fileprovider/ai_capture_images/confirmed_temp.jpg"
            vmConfirm.prepareCameraCapture(confirmedUri)
            vmConfirm.onCameraCaptureResult(success = true)
            vmConfirm.updatePromptText("Banana")
            vmConfirm.estimateMeal()
            vmConfirm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            vmConfirm.confirmAndLog()
            val afterConfirm = vmConfirm.awaitState { it.confirmedNavigationEventId != null }
            assertNull(afterConfirm.attachedImageUri)
            assertEquals(listOf(confirmedUri), harness.cleanedUris)

            val confirmStore = ViewModelStore()
            confirmStore.put("ai_cleanup_confirm", vmConfirm)
            confirmStore.clear()
            assertEquals(listOf(confirmedUri), harness.cleanedUris)
        } finally {
            vmDistinct?.cancelAndJoinScope()
            vmSame?.cancelAndJoinScope()
            vmConfirm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun onEstimatorOpened_fallsBackClosedToDisabledWhenPreferencesThrow() = runBlocking {
        val harness = createHarness(mockResponseJson = "{}")
        val collectCalls = AtomicInteger(0)
        val throwingPrefsDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                if (collectCalls.incrementAndGet() == 1) {
                    emit(emptyPreferences())
                    awaitCancellation()
                } else {
                    throw IOException("Preferences store corrupted")
                }
            }

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                emptyPreferences()
        }
        val throwingPrefsStore = UserPreferencesStore(throwingPrefsDataStore)
        val warmupCalls = AtomicInteger(0)
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() {
                warmupCalls.incrementAndGet()
            }
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = UnconfinedTestDispatcher(),
        )
        var vm: AiEstimatorViewModel? = null
        try {
            vm = AiEstimatorViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = throwingPrefsStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.LUNCH.name,
                todayProvider = { fixedToday },
                geminiNanoClient = nanoClient,
            )
            vm.awaitState { it.routingMode == AiRoutingMode.AUTO }
            assertEquals(1, collectCalls.get())

            vm.onEstimatorOpened()
            assertEquals(
                "Expected onEstimatorOpened() to read preferences and hit the IOException fallback",
                2,
                collectCalls.get(),
            )
            assertEquals(
                "Preferences read error in onEstimatorOpened() must fail closed to DISABLED and skip warmup",
                0,
                warmupCalls.get(),
            )
        } finally {
            vm?.cancelAndJoinScope()
            nanoClient.close()
            harness.close()
        }
    }

    @Test
    fun savedStateHandle_boundsReviewItemsCountAndSerializedJsonSize() = runBlocking {
        val harness = createHarness(mockResponseJson = "{}")
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val serializer = ListSerializer(ReviewMealItem.serializer())
        var vmExactJson: AiEstimatorViewModel? = null
        var vmOversizedJson: AiEstimatorViewModel? = null
        var vmTooManyItems: AiEstimatorViewModel? = null
        var vmSaveCountCap: AiEstimatorViewModel? = null
        var vmSaveSizeCap: AiEstimatorViewModel? = null
        var vmSaveSingleOversized: AiEstimatorViewModel? = null

        fun createViewModelWithCloudItems(
            items: List<ParsedFoodItem>,
            handle: SavedStateHandle,
        ): AiEstimatorViewModel {
            val client = object : ByokAiClient {
                override suspend fun estimateMeal(
                    config: ByokRequestConfig,
                    prompt: String,
                    image: EncodedMealImage?,
                ): ByokEstimateResult = ByokEstimateResult.Success(ParsedMealResult(items = items))

                override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                    ByokTestConnectionResult.Success
            }
            val estimateUseCase = EstimateMealWithByokUseCase(
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                imagePreprocessor = object : ImagePreprocessor {
                    override suspend fun prepareImage(uriString: String): EncodedMealImage =
                        EncodedMealImage("image/jpeg", "ZmFrZQ==", 640, 480, 128)
                },
                byokAiClient = client,
                aiUsageRepository = RoomAiUsageRepository(harness.userDatabase),
            )
            return AiEstimatorViewModel(
                savedStateHandle = handle,
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.DINNER.name,
                todayProvider = { fixedToday },
            )
        }

        try {
            // 1. decodeReviewItems exact 131,072-char boundary (succeeds) vs 131,073 chars (returns emptyList)
            val baseItem = ReviewMealItem(
                localId = "boundary-1",
                name = "Boundary Meal",
                estimatedGrams = 200.0,
                kcal = 300.0,
                proteinG = 15.0,
                carbsG = 35.0,
                fatG = 10.0,
                assumptions = "",
            )
            val baseJsonLen = json.encodeToString(serializer, listOf(baseItem)).length
            val exactMaxJson = json.encodeToString(
                serializer,
                listOf(baseItem.copy(assumptions = "A".repeat(AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS - baseJsonLen))),
            )
            assertEquals(AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS, exactMaxJson.length)
            vmExactJson = harness.createViewModel(
                savedStateHandle = SavedStateHandle(
                    mapOf(
                        AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON to exactMaxJson,
                        AiEstimatorViewModel.KEY_REVIEW_SHEET_OPEN to true,
                    ),
                ),
            )
            val fromExact = vmExactJson.awaitState { it.isReviewSheetOpen }
            assertEquals(1, fromExact.reviewItems.size)
            assertEquals("boundary-1", fromExact.reviewItems.single().localId)

            val overByOneJson = json.encodeToString(
                serializer,
                listOf(baseItem.copy(assumptions = "A".repeat(AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS + 1 - baseJsonLen))),
            )
            assertEquals(AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS + 1, overByOneJson.length)
            vmOversizedJson = harness.createViewModel(
                savedStateHandle = SavedStateHandle(
                    mapOf(
                        AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON to overByOneJson,
                        AiEstimatorViewModel.KEY_REVIEW_SHEET_OPEN to true,
                    ),
                ),
            )
            val fromOversized = vmOversizedJson.awaitState { it.isReviewSheetOpen }
            assertTrue(fromOversized.reviewItems.isEmpty())

            // 2. > 25 serialized review items in SavedStateHandle are capped to exact 25 preserving order
            val thirtyItems = (1..30).map { idx ->
                ReviewMealItem(
                    localId = "item-$idx",
                    name = "Food $idx",
                    estimatedGrams = 100.0,
                    kcal = 100.0,
                    proteinG = 5.0,
                    carbsG = 10.0,
                    fatG = 4.0,
                )
            }
            val thirtyJson = json.encodeToString(serializer, thirtyItems)
            assertTrue(thirtyJson.length <= AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS)
            vmTooManyItems = harness.createViewModel(
                savedStateHandle = SavedStateHandle(
                    mapOf(
                        AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON to thirtyJson,
                        AiEstimatorViewModel.KEY_REVIEW_SHEET_OPEN to true,
                    ),
                ),
            )
            val fromTooMany = vmTooManyItems.awaitState { it.isReviewSheetOpen }
            assertEquals(AiEstimatorViewModel.MAX_REVIEW_ITEMS, fromTooMany.reviewItems.size)
            assertEquals("item-1", fromTooMany.reviewItems.first().localId)
            assertEquals("item-25", fromTooMany.reviewItems.last().localId)

            // 3a. saveReviewItems count cap isolated: 30 small items (< 128 KB total) cap to exact 25
            val countCapHandle = SavedStateHandle()
            val thirtySmallItems = (1..30).map { idx ->
                ParsedFoodItem(
                    name = "Small Dish $idx",
                    estimatedGrams = 100.0,
                    kcal = 150.0,
                    proteinG = 8.0,
                    carbsG = 15.0,
                    fatG = 5.0,
                    assumptions = "short",
                    confidence = ConfidenceLevel.HIGH,
                )
            }
            vmSaveCountCap = createViewModelWithCloudItems(thirtySmallItems, countCapHandle)
            vmSaveCountCap.awaitState { it.apiKeyStatus.isConfigured }
            vmSaveCountCap.updatePromptText("Small buffet")
            vmSaveCountCap.estimateMeal()

            val countCapState = vmSaveCountCap.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            val countCapRaw = countCapHandle.get<String>(AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON)
            assertNotNull(countCapRaw)
            assertTrue(countCapRaw!!.length < AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS)
            assertEquals(AiEstimatorViewModel.MAX_REVIEW_ITEMS, countCapState.reviewItems.size)
            assertEquals(
                AiEstimatorViewModel.MAX_REVIEW_ITEMS,
                json.decodeFromString(serializer, countCapRaw).size,
            )

            // 3b. saveReviewItems JSON char cap isolated: <= 25 bloated items (> 128 KB total) drop trailing items
            val sizeCapHandle = SavedStateHandle()
            val twentyBloatedItems = (1..20).map { idx ->
                ParsedFoodItem(
                    name = "Bloated Dish $idx",
                    estimatedGrams = 120.0,
                    kcal = 180.0,
                    proteinG = 10.0,
                    carbsG = 20.0,
                    fatG = 6.0,
                    assumptions = "X".repeat(8_000),
                    confidence = ConfidenceLevel.MEDIUM,
                )
            }
            vmSaveSizeCap = createViewModelWithCloudItems(twentyBloatedItems, sizeCapHandle)
            vmSaveSizeCap.awaitState { it.apiKeyStatus.isConfigured }
            vmSaveSizeCap.updatePromptText("Bloated banquet")
            vmSaveSizeCap.estimateMeal()

            val sizeCapState = vmSaveSizeCap.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            val sizeCapRaw = sizeCapHandle.get<String>(AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON)
            assertNotNull(sizeCapRaw)
            assertTrue(
                "Saved review JSON must be <= 131072 chars, got ${sizeCapRaw!!.length}",
                sizeCapRaw.length <= AiEstimatorViewModel.MAX_REVIEW_ITEMS_JSON_CHARS,
            )
            assertTrue(
                "Expected size cap to trim 20 bloated items below 20, got ${sizeCapState.reviewItems.size}",
                sizeCapState.reviewItems.size in 1..19,
            )

            // 3c. saveReviewItems single item exceeding 128 KB stores null (cannot fit even 1 item)
            val singleOversizedHandle = SavedStateHandle()
            val singleHugeItem = listOf(
                ParsedFoodItem(
                    name = "Massive Single Dish",
                    estimatedGrams = 200.0,
                    kcal = 300.0,
                    proteinG = 15.0,
                    carbsG = 35.0,
                    fatG = 10.0,
                    assumptions = "Y".repeat(140_000),
                    confidence = ConfidenceLevel.LOW,
                ),
            )
            vmSaveSingleOversized = createViewModelWithCloudItems(singleHugeItem, singleOversizedHandle)
            vmSaveSingleOversized.awaitState { it.apiKeyStatus.isConfigured }
            vmSaveSingleOversized.updatePromptText("Massive single dish")
            vmSaveSingleOversized.estimateMeal()

            val singleOversizedState = vmSaveSingleOversized.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            assertNull(singleOversizedHandle.get<String>(AiEstimatorViewModel.KEY_REVIEW_ITEMS_JSON))
            assertTrue(singleOversizedState.reviewItems.isEmpty())
        } finally {
            vmExactJson?.cancelAndJoinScope()
            vmOversizedJson?.cancelAndJoinScope()
            vmTooManyItems?.cancelAndJoinScope()
            vmSaveCountCap?.cancelAndJoinScope()
            vmSaveSizeCap?.cancelAndJoinScope()
            vmSaveSingleOversized?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun fossBuild_onEstimatorOpenedSkipsWarmup_andNormalizesEffectiveRoutingMode() = runBlocking {
        val harness = createHarness(mockResponseJson = "{}")
        val warmupCalls = AtomicInteger(0)
        val gateway = object : NanoPromptGateway {
            override suspend fun checkStatus(): NanoFeatureStatus = NanoFeatureStatus.AVAILABLE
            override fun download(): Flow<NanoDownloadEvent> = emptyFlow()
            override suspend fun warmup() {
                warmupCalls.incrementAndGet()
            }
            override suspend fun supportsStructuredOutput(): Boolean = true
            override suspend fun generateStructuredMeal(prompt: String, image: NanoMealImage?): ParsedMealResult? = null
            override suspend fun generateTextMeal(prompt: String, image: NanoMealImage?): String = "{}"
            override fun close() = Unit
        }
        val nanoClient = GeminiNanoClient(
            gatewayFactory = { gateway },
            isAppInForeground = { true },
            ioDispatcher = Dispatchers.IO,
        )
        var vm: AiEstimatorViewModel? = null
        try {
            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.AUTO)
            vm = AiEstimatorViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.LUNCH.name,
                todayProvider = { fixedToday },
                geminiNanoClient = nanoClient,
                onDeviceNanoSupported = false,
            )

            val autoNormalized = vm.awaitState { it.routingMode == AiRoutingMode.BYOK_ONLY }
            assertFalse(autoNormalized.onDeviceNanoSupported)
            assertFalse(autoNormalized.isAiDisabled)

            vm.onEstimatorOpened()
            assertEquals(0, warmupCalls.get())

            harness.userPreferencesStore.setAiRoutingMode(AiRoutingMode.NANO_ONLY)
            val nanoDisabled = vm.awaitState { it.routingMode == AiRoutingMode.DISABLED }
            assertTrue(nanoDisabled.isAiDisabled)
            assertFalse(nanoDisabled.canEstimate)

            vm.onEstimatorOpened()
            assertEquals(0, warmupCalls.get())
        } finally {
            vm?.cancelAndJoinScope()
            nanoClient.close()
            harness.close()
        }
    }

    @Test
    fun providerScopedKeyStatus_updatesReactivelyOnPresetSwitch() = runBlocking {
        val harness = createHarness(initialApiKey = "AIzaGeminiKey1234", mockResponseJson = "{}")
        var vm: AiEstimatorViewModel? = null
        try {
            vm = harness.createViewModel()
            val geminiState = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.GEMINI &&
                    it.apiKeyStatus.isConfigured
            }
            assertEquals("••••1234", geminiState.apiKeyStatus.maskedPreview)

            // Switching to OpenAI with no OpenAI key shows unconfigured
            harness.userPreferencesStore.selectProviderPreset(AiProviderPreset.OPENAI)
            val openAiUnconfigured = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.OPENAI &&
                    !it.apiKeyStatus.isConfigured
            }
            assertNull(openAiUnconfigured.apiKeyStatus.maskedPreview)

            // Saving an OpenAI key flips apiKeyStatus reactively
            harness.apiKeyStore.saveApiKey(AiProviderPreset.OPENAI, "sk-openai-9999")
            val openAiConfigured = vm.awaitState { it.apiKeyStatus.isConfigured }
            assertEquals("••••9999", openAiConfigured.apiKeyStatus.maskedPreview)

            // Switching to Ollama Local shows unconfigured key status while requiresApiKey is false
            harness.userPreferencesStore.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            val ollamaState = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.OLLAMA_LOCAL &&
                    !it.apiKeyStatus.isConfigured
            }
            assertFalse(ollamaState.aiPreferences.requiresApiKey)
        } finally {
            vm?.cancelAndJoinScope()
            harness.close()
        }
    }

    @Test
    fun endpointLocalOrPrivateDetection_andKeylessOfflineLocalEstimation() = runBlocking {
        val harness = createHarness(
            initialApiKey = null,
            mockResponseJson = "{}",
        )
        val offlineMonitor = object : NetworkMonitor {
            override val isOnline: StateFlow<Boolean> = MutableStateFlow(false)
        }
        val recordedConfigs = mutableListOf<ByokRequestConfig>()
        val localClient = object : ByokAiClient {
            override suspend fun estimateMeal(
                config: ByokRequestConfig,
                prompt: String,
                image: EncodedMealImage?,
            ): ByokEstimateResult {
                recordedConfigs.add(config)
                return ByokEstimateResult.Success(
                    ParsedMealResult(
                        items = listOf(
                            ParsedFoodItem(
                                name = "Banana",
                                estimatedGrams = 118.0,
                                kcal = 105.0,
                                proteinG = 1.3,
                                carbsG = 27.0,
                                fatG = 0.4,
                                assumptions = "Local Ollama estimate",
                                confidence = ConfidenceLevel.HIGH,
                            ),
                        ),
                    ),
                )
            }

            override suspend fun testConnection(config: ByokRequestConfig): ByokTestConnectionResult =
                ByokTestConnectionResult.Success
        }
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
        val usageRepo = RoomAiUsageRepository(harness.userDatabase, nowEpochMs = { 1_735_400_000_000L })
        val routingEngine = AiRoutingEngine(
            networkMonitor = offlineMonitor,
            apiKeyStore = harness.apiKeyStore,
            userPreferencesStore = harness.userPreferencesStore,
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
            byokAiClient = localClient,
            geminiNanoClient = nanoClient,
            aiUsageRepository = usageRepo,
            onDeviceNanoSupported = false,
        )
        var vm: AiEstimatorViewModel? = null
        try {
            vm = AiEstimatorViewModel(
                savedStateHandle = SavedStateHandle(),
                apiKeyStore = harness.apiKeyStore,
                userPreferencesStore = harness.userPreferencesStore,
                estimateMealWithByokUseCase = harness.estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = harness.reconcileUseCase,
                confirmAiMealLogUseCase = harness.confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = MealSlot.BREAKFAST.name,
                todayProvider = { fixedToday },
                estimateMealWithRoutingUseCase = EstimateMealWithRoutingUseCase(routingEngine),
                geminiNanoClient = nanoClient,
                networkMonitor = offlineMonitor,
                onDeviceNanoSupported = false,
            )

            // 1. Default GEMINI endpoint is public (not local/private)
            val geminiState = vm.awaitState { !it.isOnline }
            assertFalse(geminiState.isEndpointLocalOrPrivate)

            // 2. CUSTOM with private LAN HTTPS vs public HTTPS
            harness.userPreferencesStore.selectProviderPreset(AiProviderPreset.CUSTOM)
            harness.userPreferencesStore.updateEndpointConfig(
                baseUrl = "https://192.168.1.50:8443/v1",
                allowLocalHttp = false,
            )
            val privateHttpsState = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.CUSTOM &&
                    it.isEndpointLocalOrPrivate
            }
            assertTrue(privateHttpsState.isEndpointLocalOrPrivate)

            harness.userPreferencesStore.updateEndpointConfig(
                baseUrl = "https://api.example.com/v1",
                allowLocalHttp = false,
            )
            val publicHttpsState = vm.awaitState {
                it.aiPreferences.effectiveBaseUrl == "https://api.example.com/v1" &&
                    !it.isEndpointLocalOrPrivate
            }
            assertFalse(publicHttpsState.isEndpointLocalOrPrivate)

            // 3. OLLAMA_LOCAL detects local endpoint and estimates cleanly while offline with no API key
            harness.userPreferencesStore.selectProviderPreset(AiProviderPreset.OLLAMA_LOCAL)
            val ollamaState = vm.awaitState {
                it.aiPreferences.providerPreset == AiProviderPreset.OLLAMA_LOCAL &&
                    it.isEndpointLocalOrPrivate
            }
            assertFalse(ollamaState.isOnline)
            assertFalse(ollamaState.apiKeyStatus.isConfigured)
            assertFalse(ollamaState.aiPreferences.requiresApiKey)

            vm.updatePromptText("1 banana")
            vm.estimateMeal()

            val reviewState = vm.awaitState { !it.isEstimating && it.isReviewSheetOpen }
            assertEquals(1, recordedConfigs.size)
            assertEquals("http://127.0.0.1:11434/v1", recordedConfigs.single().baseUrl)
            assertFalse(recordedConfigs.single().requiresApiKey)
            assertEquals("", recordedConfigs.single().apiKey)
            assertEquals(AiSource.CLOUD_BYOK, reviewState.lastEngineUsed)
            assertEquals(1, reviewState.reviewItems.size)
        } finally {
            vm?.cancelAndJoinScope()
            nanoClient.close()
            harness.close()
        }
    }

    private inner class TestHarness(
        val userDatabase: com.kcalio.app.data.local.user.UserDatabase,
        val catalogDatabase: com.kcalio.app.data.local.catalog.CatalogDatabase,
        val diaryRepository: RoomDiaryRepository,
        val apiKeyStore: FakeApiKeyStore,
        val userPreferencesStore: UserPreferencesStore,
        val estimateUseCase: EstimateMealWithByokUseCase,
        val reconcileUseCase: ReconcileAiItemsWithCatalogUseCase,
        val confirmUseCase: ConfirmAiMealLogUseCase,
        val prefsScope: CoroutineScope,
        val restClient: ByokGeminiRestClient,
        val cleanedUris: MutableList<String>,
    ) {
        fun createViewModel(
            savedStateHandle: SavedStateHandle = SavedStateHandle(),
            initialMealSlotName: String? = MealSlot.BREAKFAST.name,
        ): AiEstimatorViewModel {
            return AiEstimatorViewModel(
                savedStateHandle = savedStateHandle,
                apiKeyStore = apiKeyStore,
                userPreferencesStore = userPreferencesStore,
                estimateMealWithByokUseCase = estimateUseCase,
                reconcileAiItemsWithCatalogUseCase = reconcileUseCase,
                confirmAiMealLogUseCase = confirmUseCase,
                targetDateIso = fixedToday.toString(),
                initialMealSlotName = initialMealSlotName,
                todayProvider = { fixedToday },
                tempImageCleaner = { uri -> cleanedUris.add(uri) },
            )
        }

        suspend fun close() {
            restClient.close()
            prefsScope.coroutineContext.job.cancelAndJoin()
            catalogDatabase.close()
            userDatabase.close()
        }
    }

    private fun createHarness(
        mockResponseJson: String,
        statusCode: HttpStatusCode = HttpStatusCode.OK,
        initialApiKey: String? = "AIzaTestKey1234",
    ): TestHarness {
        val userDb = UserDatabaseHolder.createInMemoryUserDatabaseForTest()
        val catalogFile = createSeededCatalogDb()
        val catalogDb = CatalogDatabaseHolder.createFileCatalogDatabaseForTest(catalogFile.absolutePath)
        val diaryRepo = RoomDiaryRepository(database = userDb, catalogDatabase = catalogDb)
        val usageRepo = RoomAiUsageRepository(userDb)
        val prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = prefsScope,
            produceFile = { File(tempFolder.newFolder(), "ai_vm_prefs.preferences_pb") },
        )
        val prefsStore = UserPreferencesStore(dataStore)
        val keyStore = FakeApiKeyStore(initialApiKey)
        val restClient = ByokGeminiRestClient(
            engine = MockEngine {
                respond(
                    content = mockResponseJson,
                    status = statusCode,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val imagePreprocessor = object : ImagePreprocessor {
            override suspend fun prepareImage(uriString: String): EncodedMealImage =
                EncodedMealImage("image/jpeg", "ZmFrZQ==", 800, 600, 128)
        }
        val estimateUseCase = EstimateMealWithByokUseCase(
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            imagePreprocessor = imagePreprocessor,
            byokAiClient = restClient,
            aiUsageRepository = usageRepo,
        )
        var counter = 0
        val reconcileUseCase = ReconcileAiItemsWithCatalogUseCase(
            catalogDao = catalogDb.catalogDao(),
            idGenerator = { "item-${++counter}" },
        )
        val confirmUseCase = ConfirmAiMealLogUseCase(userDb)
        return TestHarness(
            userDatabase = userDb,
            catalogDatabase = catalogDb,
            diaryRepository = diaryRepo,
            apiKeyStore = keyStore,
            userPreferencesStore = prefsStore,
            estimateUseCase = estimateUseCase,
            reconcileUseCase = reconcileUseCase,
            confirmUseCase = confirmUseCase,
            prefsScope = prefsScope,
            restClient = restClient,
            cleanedUris = mutableListOf(),
        )
    }

    private fun createSeededCatalogDb(): File {
        val dbFile = File(tempFolder.newFolder(), "test_ai_vm_catalog.db")
        val conn = BundledSQLiteDriver().open(dbFile.absolutePath)
        try {
            listOf(
                "PRAGMA journal_mode = DELETE;",
                """
                CREATE TABLE IF NOT EXISTS `catalog_foods` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL COLLATE NOCASE,
                    `brand` TEXT NOT NULL DEFAULT '',
                    `kcal_per_100g` REAL NOT NULL,
                    `protein_per_100g` REAL NOT NULL,
                    `carbs_per_100g` REAL NOT NULL,
                    `fat_per_100g` REAL NOT NULL,
                    PRIMARY KEY(`id`)
                );
                """.trimIndent(),
                "CREATE INDEX IF NOT EXISTS `idx_catalog_foods_name` ON `catalog_foods` (`name`);",
                """
                CREATE TABLE IF NOT EXISTS `catalog_food_portions` (
                    `id` INTEGER NOT NULL,
                    `catalog_food_id` INTEGER NOT NULL,
                    `unit_label` TEXT NOT NULL,
                    `grams_per_unit` REAL NOT NULL,
                    `default_quantity` REAL NOT NULL DEFAULT 1.0,
                    `sort_order` INTEGER NOT NULL DEFAULT 0,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`catalog_food_id`) REFERENCES `catalog_foods`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                );
                """.trimIndent(),
                "CREATE UNIQUE INDEX IF NOT EXISTS `idx_catalog_food_portions_food_sort` ON `catalog_food_portions` (`catalog_food_id`, `sort_order`);",
                "CREATE VIRTUAL TABLE IF NOT EXISTS `catalog_foods_fts` USING FTS5(`name`, `brand`, tokenize=`unicode61 remove_diacritics 2`, content=`catalog_foods`, content_rowid=`id`);",
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);",
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '62a03fa7535be933c2c1fdf5ecc17ded');",
                "PRAGMA user_version = 2;",
                """
                INSERT INTO catalog_foods(
                    id, name, brand, kcal_per_100g, protein_per_100g, carbs_per_100g, fat_per_100g
                ) VALUES (173944, 'Bananas, raw', 'Fruits and Fruit Juices', 89.0, 1.09, 22.84, 0.33);
                """.trimIndent(),
                """
                INSERT INTO catalog_food_portions(
                    id, catalog_food_id, unit_label, grams_per_unit, default_quantity, sort_order
                ) VALUES (1, 173944, 'piece', 118.0, 1.0, 0);
                """.trimIndent(),
                "INSERT INTO `catalog_foods_fts`(`catalog_foods_fts`) VALUES('rebuild');",
            ).forEach { sql ->
                conn.prepare(sql).use { it.step() }
            }
        } finally {
            conn.close()
        }
        return dbFile
    }

    private suspend fun AiEstimatorViewModel.awaitState(
        predicate: (AiEstimatorUiState) -> Boolean,
    ): AiEstimatorUiState = withTimeout(5_000.milliseconds) {
        uiState.first(predicate)
    }

    class MainDispatcherRule : TestWatcher() {
        @OptIn(ExperimentalCoroutinesApi::class)
        private val testDispatcher = UnconfinedTestDispatcher()

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun starting(description: Description) {
            Dispatchers.setMain(testDispatcher)
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        override fun finished(description: Description) {
            Dispatchers.resetMain()
        }
    }
}