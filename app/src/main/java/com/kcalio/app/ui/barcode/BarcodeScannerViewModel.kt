package com.kcalio.app.ui.barcode

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.kcalio.app.data.local.preferences.UserPreferencesStore
import com.kcalio.app.data.ocr.NutritionLabelOcrEngine
import com.kcalio.app.data.ocr.OcrModelManager
import com.kcalio.app.data.ocr.computeRoiCropBounds
import com.kcalio.app.data.repository.BarcodeRepository
import com.kcalio.app.data.repository.ValidationGuards
import com.kcalio.app.domain.model.AiRoutingMode
import com.kcalio.app.domain.model.BarcodeLookupResult
import com.kcalio.app.domain.model.BarcodeMissReason
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.FieldParseConfidence
import com.kcalio.app.domain.model.FoodPortion
import com.kcalio.app.domain.model.MealSlot
import com.kcalio.app.domain.model.NutritionLabelBasis
import com.kcalio.app.domain.model.NutritionLabelDraftResult
import com.kcalio.app.domain.model.OcrModelState
import com.kcalio.app.domain.model.ParsedNutritionLabel
import com.kcalio.app.domain.model.PortionUnitNormalizer
import com.kcalio.app.domain.model.ScannerLaunchMode
import com.kcalio.app.domain.model.ScannerMode
import com.kcalio.app.domain.model.StandardPortionUnit
import com.kcalio.app.domain.usecase.EnhanceLabelResult
import com.kcalio.app.domain.usecase.EnhanceNutritionLabelWithAiUseCase
import com.kcalio.app.domain.usecase.LookupBarcodeUseCase
import com.kcalio.app.domain.usecase.SaveAndLogBarcodeFoodUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

data class LabelReviewDraft(
    val name: String = "",
    val brand: String = "",
    val barcode: String? = null,
    val basis: NutritionLabelBasis = NutritionLabelBasis.PER_SERVING,
    val kcalText: String = "",
    val proteinText: String = "",
    val carbsText: String = "",
    val fatText: String = "",
    val kcalConfidence: FieldParseConfidence = FieldParseConfidence.MISSING,
    val proteinConfidence: FieldParseConfidence = FieldParseConfidence.MISSING,
    val carbsConfidence: FieldParseConfidence = FieldParseConfidence.MISSING,
    val fatConfidence: FieldParseConfidence = FieldParseConfidence.MISSING,
    val servingQuantityText: String = "1",
    val servingUnit: String = StandardPortionUnit.SERVING.singular,
    val servingGramsText: String = "",
    val atwaterMismatchWarning: String? = null,
    val rawOcrText: String = "",
    val previewBitmap: Bitmap? = null,
    val sourceBitmap: Bitmap? = null,
    val appliedCropRect: RectF? = null,
    val appliedRotationQuarterTurns: Int = 0,
    val isAiEnhanced: Boolean = false,
    val isAiEnhancing: Boolean = false,
    val aiEnhanceError: String? = null,
    val aiEnhanceRequiresSettings: Boolean = false,
    val aiAppliedRevision: Int = 0,
    val isEditingBarcodeProduct: Boolean = false,
    val preserveLinkedCustomFood: Boolean = false,
)

sealed interface BarcodeScannerStage {
    data object Scanning : BarcodeScannerStage

    data class LookingUp(
        val barcode: String,
    ) : BarcodeScannerStage

    data class ProductFound(
        val product: BarcodeProduct,
        val isLinkedCustomFood: Boolean,
        val fromOpenFoodFacts: Boolean,
    ) : BarcodeScannerStage

    data class NotFoundFallback(
        val barcode: String,
        val reason: BarcodeMissReason,
        val partialMetadata: BarcodeLookupResult.PartialMetadata? = null,
    ) : BarcodeScannerStage

    data object OcrProcessing : BarcodeScannerStage

    data class LabelCrop(
        val sourceBitmap: Bitmap,
        val initialCropRect: RectF = RectF(0.05f, 0.05f, 0.95f, 0.95f),
        val rotationQuarterTurns: Int = 0,
        val returnToReviewOnCancel: Boolean = false,
    ) : BarcodeScannerStage

    data class LabelReview(
        val draft: LabelReviewDraft,
    ) : BarcodeScannerStage
}

data class BarcodeScannerUiState(
    val targetDate: LocalDate = LocalDate.now(),
    val mealSlot: MealSlot = MealSlot.BREAKFAST,
    val launchMode: ScannerLaunchMode = ScannerLaunchMode.LOG_FOOD,
    val scannerMode: ScannerMode = ScannerMode.BARCODE,
    val stage: BarcodeScannerStage = BarcodeScannerStage.Scanning,
    val torchEnabled: Boolean = false,
    val recentScans: List<BarcodeProduct> = emptyList(),
    val ocrModelState: OcrModelState = OcrModelState.NotDownloaded,
    val isAiEnabled: Boolean = false,
    val manualBarcodeError: String? = null,
    val scannerError: String? = null,
    val isConfirming: Boolean = false,
    val confirmError: String? = null,
)

sealed interface BarcodeScannerEvent {
    data class LoggedToDiary(
        val foodName: String,
        val kcal: Double,
    ) : BarcodeScannerEvent

    data class ApplyToCustomFood(
        val draft: NutritionLabelDraftResult,
    ) : BarcodeScannerEvent

    data class ShowMessage(
        val message: String,
    ) : BarcodeScannerEvent
}

@Serializable
private data class SavedLabelReviewDraft(
    val name: String = "",
    val brand: String = "",
    val barcode: String? = null,
    val basisName: String = NutritionLabelBasis.PER_SERVING.name,
    val kcalText: String = "",
    val proteinText: String = "",
    val carbsText: String = "",
    val fatText: String = "",
    val kcalConfidenceName: String = FieldParseConfidence.MISSING.name,
    val proteinConfidenceName: String = FieldParseConfidence.MISSING.name,
    val carbsConfidenceName: String = FieldParseConfidence.MISSING.name,
    val fatConfidenceName: String = FieldParseConfidence.MISSING.name,
    val servingQuantityText: String = "1",
    val servingUnit: String = StandardPortionUnit.SERVING.singular,
    val servingGramsText: String = "",
    val atwaterMismatchWarning: String? = null,
    val rawOcrText: String = "",
    val isAiEnhanced: Boolean = false,
    val aiAppliedRevision: Int = 0,
    val isEditingBarcodeProduct: Boolean = false,
    val preserveLinkedCustomFood: Boolean = false,
)

class BarcodeScannerViewModel internal constructor(
    private val savedStateHandle: SavedStateHandle,
    private val lookupBarcodeUseCase: LookupBarcodeUseCase,
    private val saveAndLogBarcodeFoodUseCase: SaveAndLogBarcodeFoodUseCase,
    private val enhanceNutritionLabelWithAiUseCase: EnhanceNutritionLabelWithAiUseCase,
    private val ocrModelManager: OcrModelManager,
    private val nutritionLabelOcrEngine: NutritionLabelOcrEngine,
    private val barcodeRepository: BarcodeRepository,
    private val userPreferencesStore: UserPreferencesStore,
    targetDateIso: String? = null,
    initialMealSlotName: String? = null,
    initialModeName: String = ScannerMode.BARCODE.name,
    launchModeName: String = ScannerLaunchMode.LOG_FOOD.name,
    todayProvider: () -> LocalDate = LocalDate::now,
    private val onDeviceNanoSupported: Boolean = true,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val labelBitmapDecoder: suspend (Uri) -> Bitmap? = { null },
    private val cropLabelBitmap: (Bitmap, RectF?) -> Bitmap = ::defaultCropLabelBitmap,
    private val rotateLabelBitmap: (Bitmap, Int) -> Bitmap = ::defaultRotateLabelBitmap,
    private val recycleBitmap: (Bitmap) -> Unit = ::defaultRecycleBitmap,
) : ViewModel() {

    constructor(
        savedStateHandle: SavedStateHandle,
        lookupBarcodeUseCase: LookupBarcodeUseCase,
        saveAndLogBarcodeFoodUseCase: SaveAndLogBarcodeFoodUseCase,
        enhanceNutritionLabelWithAiUseCase: EnhanceNutritionLabelWithAiUseCase,
        ocrModelManager: OcrModelManager,
        nutritionLabelOcrEngine: NutritionLabelOcrEngine,
        barcodeRepository: BarcodeRepository,
        userPreferencesStore: UserPreferencesStore,
        targetDateIso: String? = null,
        initialMealSlotName: String? = null,
        initialModeName: String = ScannerMode.BARCODE.name,
        launchModeName: String = ScannerLaunchMode.LOG_FOOD.name,
        todayProvider: () -> LocalDate = LocalDate::now,
        onDeviceNanoSupported: Boolean = true,
        labelBitmapDecoder: suspend (Uri) -> Bitmap? = { null },
    ) : this(
        savedStateHandle = savedStateHandle,
        lookupBarcodeUseCase = lookupBarcodeUseCase,
        saveAndLogBarcodeFoodUseCase = saveAndLogBarcodeFoodUseCase,
        enhanceNutritionLabelWithAiUseCase = enhanceNutritionLabelWithAiUseCase,
        ocrModelManager = ocrModelManager,
        nutritionLabelOcrEngine = nutritionLabelOcrEngine,
        barcodeRepository = barcodeRepository,
        userPreferencesStore = userPreferencesStore,
        targetDateIso = targetDateIso,
        initialMealSlotName = initialMealSlotName,
        initialModeName = initialModeName,
        launchModeName = launchModeName,
        todayProvider = todayProvider,
        onDeviceNanoSupported = onDeviceNanoSupported,
        ioDispatcher = Dispatchers.IO,
        defaultDispatcher = Dispatchers.Default,
        labelBitmapDecoder = labelBitmapDecoder,
        cropLabelBitmap = ::defaultCropLabelBitmap,
        rotateLabelBitmap = ::defaultRotateLabelBitmap,
        recycleBitmap = ::defaultRecycleBitmap,
    )

    val targetDate: LocalDate = targetDateIso?.let { raw ->
        runCatching { LocalDate.parse(raw) }.getOrNull()
    } ?: todayProvider()

    val launchMode: ScannerLaunchMode = launchModeName.let { raw ->
        runCatching { ScannerLaunchMode.valueOf(raw) }.getOrNull()
    } ?: ScannerLaunchMode.LOG_FOOD

    private val initialMealSlot: MealSlot = initialMealSlotName?.let { raw ->
        runCatching { MealSlot.valueOf(raw) }.getOrNull()
    } ?: MealSlot.BREAKFAST

    private val initialScannerMode: ScannerMode = if (launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
        ScannerMode.NUTRITION_LABEL
    } else {
        runCatching { ScannerMode.valueOf(initialModeName) }.getOrDefault(ScannerMode.BARCODE)
    }

    init {
        if (!savedStateHandle.contains(KEY_MEAL_SLOT)) {
            savedStateHandle[KEY_MEAL_SLOT] = initialMealSlot.name
        }
        if (!savedStateHandle.contains(KEY_SCANNER_MODE)) {
            savedStateHandle[KEY_SCANNER_MODE] = initialScannerMode.name
        }
    }

    private val mealSlotNameFlow: StateFlow<String> = savedStateHandle.getStateFlow(
        key = KEY_MEAL_SLOT,
        initialValue = initialMealSlot.name,
    )
    private val scannerModeNameFlow: StateFlow<String> = savedStateHandle.getStateFlow(
        key = KEY_SCANNER_MODE,
        initialValue = initialScannerMode.name,
    )

    private val stageFlow = MutableStateFlow<BarcodeScannerStage>(
        restoreSavedLabelDraft(savedStateHandle[KEY_SAVED_LABEL_DRAFT_JSON])
            ?.let { BarcodeScannerStage.LabelReview(it) }
            ?: BarcodeScannerStage.Scanning,
    )
    private val torchEnabledFlow = MutableStateFlow(false)
    private val manualBarcodeErrorFlow = MutableStateFlow<String?>(null)
    private val scannerErrorFlow = MutableStateFlow<String?>(null)
    private val isConfirmingFlow = MutableStateFlow(false)
    private val confirmErrorFlow = MutableStateFlow<String?>(null)

    private val _events = Channel<BarcodeScannerEvent>(Channel.BUFFERED)
    val events: Flow<BarcodeScannerEvent> = _events.receiveAsFlow()

    private val bitmapRefCounts = IdentityHashMap<Bitmap, Int>()
    private val uiOwnedBitmaps: MutableSet<Bitmap> =
        Collections.newSetFromMap(IdentityHashMap())

    private var activeLookupJob: Job? = null
    private var activeOcrJob: Job? = null
    private var activeAiEnhanceJob: Job? = null
    private var suspendedReviewDraft: LabelReviewDraft? = null

    private data class ModeAndSlotSnapshot(
        val mealSlot: MealSlot,
        val scannerMode: ScannerMode,
    )

    private data class ErrorsAndFlagsSnapshot(
        val torchEnabled: Boolean,
        val manualBarcodeError: String?,
        val scannerError: String?,
        val isConfirming: Boolean,
        val confirmError: String?,
    )

    private val modeAndSlotFlow: Flow<ModeAndSlotSnapshot> = combine(
        mealSlotNameFlow,
        scannerModeNameFlow,
    ) { slotName, modeName ->
        ModeAndSlotSnapshot(
            mealSlot = runCatching { MealSlot.valueOf(slotName) }.getOrDefault(initialMealSlot),
            scannerMode = if (launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
                ScannerMode.NUTRITION_LABEL
            } else {
                runCatching { ScannerMode.valueOf(modeName) }.getOrDefault(initialScannerMode)
            },
        )
    }.distinctUntilChanged()

    private val errorsAndFlagsFlow: Flow<ErrorsAndFlagsSnapshot> = combine(
        torchEnabledFlow,
        manualBarcodeErrorFlow,
        scannerErrorFlow,
        isConfirmingFlow,
        confirmErrorFlow,
    ) { torch, manualErr, scanErr, confirming, confirmErr ->
        ErrorsAndFlagsSnapshot(
            torchEnabled = torch,
            manualBarcodeError = manualErr,
            scannerError = scanErr,
            isConfirming = confirming,
            confirmError = confirmErr,
        )
    }.distinctUntilChanged()

    private val isAiEnabledFlow: Flow<Boolean> = userPreferencesStore.aiPreferences
        .map { prefs -> prefs.effectiveRoutingMode(onDeviceNanoSupported) != AiRoutingMode.DISABLED }
        .distinctUntilChanged()

    private val recentScansFlow: Flow<List<BarcodeProduct>> = barcodeRepository
        .observeRecentScanned(RECENT_SCANS_LIMIT)
        .distinctUntilChanged()

    val uiState: StateFlow<BarcodeScannerUiState> = combine(
        modeAndSlotFlow,
        stageFlow,
        errorsAndFlagsFlow,
        recentScansFlow,
        ocrModelManager.state,
        isAiEnabledFlow,
    ) { values ->
        val modeAndSlot = values[0] as ModeAndSlotSnapshot
        val stage = values[1] as BarcodeScannerStage
        val flags = values[2] as ErrorsAndFlagsSnapshot
        @Suppress("UNCHECKED_CAST")
        val recents = values[3] as List<BarcodeProduct>
        val ocrState = values[4] as OcrModelState
        val aiEnabled = values[5] as Boolean

        BarcodeScannerUiState(
            targetDate = targetDate,
            mealSlot = modeAndSlot.mealSlot,
            launchMode = launchMode,
            scannerMode = modeAndSlot.scannerMode,
            stage = stage,
            torchEnabled = flags.torchEnabled,
            recentScans = recents,
            ocrModelState = ocrState,
            isAiEnabled = aiEnabled,
            manualBarcodeError = flags.manualBarcodeError,
            scannerError = flags.scannerError,
            isConfirming = flags.isConfirming,
            confirmError = flags.confirmError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BarcodeScannerUiState(
            targetDate = targetDate,
            mealSlot = initialMealSlot,
            launchMode = launchMode,
            scannerMode = initialScannerMode,
            stage = stageFlow.value,
            ocrModelState = ocrModelManager.state.value,
        ),
    )

    fun setScannerMode(mode: ScannerMode) {
        if (launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL && mode != ScannerMode.NUTRITION_LABEL) {
            return
        }
        savedStateHandle[KEY_SCANNER_MODE] = mode.name
        manualBarcodeErrorFlow.value = null
        scannerErrorFlow.value = null
        if (stageFlow.value !is BarcodeScannerStage.Scanning) {
            resumeScanning()
        }
    }

    fun setTorchEnabled(enabled: Boolean) {
        torchEnabledFlow.value = enabled
    }

    fun toggleTorch() {
        torchEnabledFlow.value = !torchEnabledFlow.value
    }

    fun selectMealSlot(mealSlot: MealSlot) {
        savedStateHandle[KEY_MEAL_SLOT] = mealSlot.name
        confirmErrorFlow.value = null
    }

    fun clearManualBarcodeError() {
        manualBarcodeErrorFlow.value = null
    }

    fun clearScannerError() {
        scannerErrorFlow.value = null
    }

    fun onBarcodeDetected(rawBarcode: String) {
        if (uiState.value.scannerMode != ScannerMode.BARCODE) return
        if (stageFlow.value !is BarcodeScannerStage.Scanning) return
        performBarcodeLookup(rawBarcode = rawBarcode, fromManualEntry = false)
    }

    fun submitManualBarcode(rawBarcode: String) {
        performBarcodeLookup(rawBarcode = rawBarcode, fromManualEntry = true)
    }

    private fun performBarcodeLookup(
        rawBarcode: String,
        fromManualEntry: Boolean,
    ) {
        val normalized = BarcodeNormalizer.normalize(rawBarcode)
        if (normalized == null) {
            if (fromManualEntry) {
                manualBarcodeErrorFlow.value = "Enter a valid 8–14 digit UPC, EAN, or GTIN barcode."
            }
            return
        }

        manualBarcodeErrorFlow.value = null
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        activeLookupJob?.cancel()
        stageFlow.value = BarcodeScannerStage.LookingUp(normalized)

        activeLookupJob = viewModelScope.launch {
            try {
                when (val result = lookupBarcodeUseCase(normalized)) {
                    is BarcodeLookupResult.LocalCacheHit -> {
                        clearPendingLabelMetadata()
                        stageFlow.value = BarcodeScannerStage.ProductFound(
                            product = result.product,
                            isLinkedCustomFood = result.isLinkedCustomFood,
                            fromOpenFoodFacts = false,
                        )
                    }

                    is BarcodeLookupResult.OpenFoodFactsHit -> {
                        clearPendingLabelMetadata()
                        stageFlow.value = BarcodeScannerStage.ProductFound(
                            product = result.product,
                            isLinkedCustomFood = false,
                            fromOpenFoodFacts = true,
                        )
                    }

                    is BarcodeLookupResult.PartialMetadata -> {
                        savePendingLabelMetadata(
                            barcode = result.barcode,
                            name = result.name,
                            brand = result.brand,
                        )
                        stageFlow.value = BarcodeScannerStage.NotFoundFallback(
                            barcode = result.barcode,
                            reason = BarcodeMissReason.NOT_IN_DATABASE,
                            partialMetadata = result,
                        )
                    }

                    is BarcodeLookupResult.NotFound -> {
                        savePendingLabelMetadata(
                            barcode = result.barcode,
                            name = null,
                            brand = null,
                        )
                        stageFlow.value = BarcodeScannerStage.NotFoundFallback(
                            barcode = result.barcode,
                            reason = result.reason,
                            partialMetadata = null,
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                scannerErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not complete barcode lookup."
                stageFlow.value = BarcodeScannerStage.Scanning
            }
        }
    }

    fun selectRecentScan(product: BarcodeProduct) {
        activeLookupJob?.cancel()
        clearPendingLabelMetadata()
        manualBarcodeErrorFlow.value = null
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.ProductFound(
            product = product,
            isLinkedCustomFood = product.linkedCustomFoodId != null,
            fromOpenFoodFacts = false,
        )
    }

    fun switchToNutritionLabelFallback(
        barcode: String? = null,
        prefillName: String? = null,
        prefillBrand: String? = null,
    ) {
        activeLookupJob?.cancel()
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        clearSavedLabelDraft()
        savePendingLabelMetadata(
            barcode = barcode ?: savedStateHandle[KEY_PENDING_BARCODE],
            name = prefillName ?: savedStateHandle[KEY_PENDING_NAME],
            brand = prefillBrand ?: savedStateHandle[KEY_PENDING_BRAND],
        )
        savedStateHandle[KEY_SCANNER_MODE] = ScannerMode.NUTRITION_LABEL.name
        manualBarcodeErrorFlow.value = null
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.Scanning
        releaseUiOwnedBitmaps()
    }

    fun openManualNutritionEntry(
        barcode: String? = null,
        prefillName: String? = null,
        prefillBrand: String? = null,
    ) {
        activeLookupJob?.cancel()
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        val resolvedBarcode = barcode ?: savedStateHandle.get<String>(KEY_PENDING_BARCODE)
        val resolvedName = prefillName ?: savedStateHandle.get<String>(KEY_PENDING_NAME).orEmpty()
        val resolvedBrand = prefillBrand ?: savedStateHandle.get<String>(KEY_PENDING_BRAND).orEmpty()
        val draft = LabelReviewDraft(
            name = resolvedName,
            brand = resolvedBrand,
            barcode = resolvedBarcode,
            basis = NutritionLabelBasis.PER_SERVING,
            kcalConfidence = FieldParseConfidence.MISSING,
            proteinConfidence = FieldParseConfidence.MISSING,
            carbsConfidence = FieldParseConfidence.MISSING,
            fatConfidence = FieldParseConfidence.MISSING,
        )
        persistSavedLabelDraft(draft)
        confirmErrorFlow.value = null
        scannerErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.LabelReview(draft)
        releaseUiOwnedBitmaps()
    }

    fun editProductNutrition() {
        val current = stageFlow.value as? BarcodeScannerStage.ProductFound ?: return
        val product = current.product
        val defaultPortion = product.defaultPortion
        val draft = if (defaultPortion != null &&
            !PortionUnitNormalizer.isGramUnit(defaultPortion.unitLabel)
        ) {
            val scale = defaultPortion.defaultTotalGrams / 100.0
            LabelReviewDraft(
                name = product.name,
                brand = product.brand,
                barcode = product.barcode,
                basis = NutritionLabelBasis.PER_SERVING,
                kcalText = formatDraftNumber(product.kcalPer100g * scale),
                proteinText = formatDraftNumber(product.proteinPer100g * scale),
                carbsText = formatDraftNumber(product.carbsPer100g * scale),
                fatText = formatDraftNumber(product.fatPer100g * scale),
                kcalConfidence = FieldParseConfidence.HIGH,
                proteinConfidence = FieldParseConfidence.HIGH,
                carbsConfidence = FieldParseConfidence.HIGH,
                fatConfidence = FieldParseConfidence.HIGH,
                servingQuantityText = formatDraftNumber(defaultPortion.defaultQuantity),
                servingUnit = defaultPortion.unitLabel,
                servingGramsText = formatDraftNumber(defaultPortion.gramsPerUnit),
                isEditingBarcodeProduct = true,
                preserveLinkedCustomFood = current.isLinkedCustomFood,
            )
        } else {
            LabelReviewDraft(
                name = product.name,
                brand = product.brand,
                barcode = product.barcode,
                basis = NutritionLabelBasis.PER_100G,
                kcalText = formatDraftNumber(product.kcalPer100g),
                proteinText = formatDraftNumber(product.proteinPer100g),
                carbsText = formatDraftNumber(product.carbsPer100g),
                fatText = formatDraftNumber(product.fatPer100g),
                kcalConfidence = FieldParseConfidence.HIGH,
                proteinConfidence = FieldParseConfidence.HIGH,
                carbsConfidence = FieldParseConfidence.HIGH,
                fatConfidence = FieldParseConfidence.HIGH,
                servingQuantityText = "1",
                servingUnit = StandardPortionUnit.SERVING.singular,
                servingGramsText = "",
                isEditingBarcodeProduct = true,
                preserveLinkedCustomFood = current.isLinkedCustomFood,
            )
        }
        persistSavedLabelDraft(draft)
        confirmErrorFlow.value = null
        scannerErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.LabelReview(draft)
        releaseUiOwnedBitmaps()
    }

    fun resumeScanning() {
        activeLookupJob?.cancel()
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        clearSavedLabelDraft()
        clearPendingLabelMetadata()
        manualBarcodeErrorFlow.value = null
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        suspendedReviewDraft = null
        stageFlow.value = BarcodeScannerStage.Scanning
        releaseUiOwnedBitmaps()
    }

    fun retakeLabel() {
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        clearSavedLabelDraft()
        suspendedReviewDraft = null
        savedStateHandle[KEY_SCANNER_MODE] = ScannerMode.NUTRITION_LABEL.name
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.Scanning
        releaseUiOwnedBitmaps()
    }

    fun downloadOcrModel() {
        scannerErrorFlow.value = null
        viewModelScope.launch {
            ocrModelManager.downloadModelPack()
        }
    }

    fun cancelOcrModelDownload() {
        ocrModelManager.cancelDownload()
    }

    fun processLabelPhotoUri(uri: Uri) {
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        suspendedReviewDraft = null
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.OcrProcessing
        releaseUiOwnedBitmaps()

        activeOcrJob = viewModelScope.launch {
            try {
                val decoded = withContext(ioDispatcher) {
                    labelBitmapDecoder(uri)
                }
                if (decoded == null) {
                    scannerErrorFlow.value = "Could not load that image. Please try another photo."
                    stageFlow.value = BarcodeScannerStage.Scanning
                    return@launch
                }
                ownUiBitmap(decoded)
                releaseUiOwnedBitmaps(keep = setOf(decoded))
                stageFlow.value = BarcodeScannerStage.LabelCrop(
                    sourceBitmap = decoded,
                    initialCropRect = RectF(0.05f, 0.05f, 0.95f, 0.95f),
                    rotationQuarterTurns = 0,
                    returnToReviewOnCancel = false,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                scannerErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not read nutrition label photo."
                stageFlow.value = BarcodeScannerStage.Scanning
                releaseUiOwnedBitmaps()
            }
        }
    }

    fun openAdjustCrop() {
        val current = stageFlow.value as? BarcodeScannerStage.LabelReview ?: return
        val source = current.draft.sourceBitmap ?: current.draft.previewBitmap ?: return
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        suspendedReviewDraft = current.draft
        confirmErrorFlow.value = null
        scannerErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.LabelCrop(
            sourceBitmap = source,
            initialCropRect = current.draft.appliedCropRect ?: RectF(0.05f, 0.05f, 0.95f, 0.95f),
            rotationQuarterTurns = current.draft.appliedRotationQuarterTurns,
            returnToReviewOnCancel = true,
        )
    }

    fun cancelLabelCrop() {
        val current = stageFlow.value as? BarcodeScannerStage.LabelCrop ?: return
        val previous = suspendedReviewDraft
        suspendedReviewDraft = null
        if (current.returnToReviewOnCancel && previous != null) {
            stageFlow.value = BarcodeScannerStage.LabelReview(previous)
        } else {
            stageFlow.value = BarcodeScannerStage.Scanning
            releaseUiOwnedBitmaps()
        }
    }

    fun confirmLabelCrop(
        cropRect: RectF,
        rotationQuarterTurns: Int = 0,
    ) {
        val current = stageFlow.value as? BarcodeScannerStage.LabelCrop ?: return
        val source = current.sourceBitmap
        val priorDraft = suspendedReviewDraft
        suspendedReviewDraft = null
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.OcrProcessing

        activeOcrJob = viewModelScope.launch {
            try {
                runOcrOnBitmap(
                    inputBitmap = source,
                    normalizedRoi = cropRect,
                    rotationQuarterTurns = rotationQuarterTurns,
                    priorDraft = priorDraft,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                scannerErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not process cropped nutrition label."
                stageFlow.value = if (priorDraft != null) {
                    BarcodeScannerStage.LabelReview(priorDraft)
                } else {
                    releaseUiOwnedBitmaps()
                    BarcodeScannerStage.Scanning
                }
            }
        }
    }

    fun processLabelBitmap(
        bitmap: Bitmap,
        normalizedRoi: RectF? = null,
    ) {
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        suspendedReviewDraft = null
        scannerErrorFlow.value = null
        confirmErrorFlow.value = null
        stageFlow.value = BarcodeScannerStage.OcrProcessing
        ownUiBitmap(bitmap)
        releaseUiOwnedBitmaps(keep = setOf(bitmap))

        activeOcrJob = viewModelScope.launch {
            try {
                runOcrOnBitmap(
                    inputBitmap = bitmap,
                    normalizedRoi = normalizedRoi,
                    rotationQuarterTurns = 0,
                    priorDraft = null,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                scannerErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not process captured nutrition label."
                stageFlow.value = BarcodeScannerStage.Scanning
                releaseUiOwnedBitmaps()
            }
        }
    }

    private suspend fun runOcrOnBitmap(
        inputBitmap: Bitmap,
        normalizedRoi: RectF?,
        rotationQuarterTurns: Int,
        priorDraft: LabelReviewDraft?,
    ) {
        ownUiBitmap(inputBitmap)
        retainBitmap(inputBitmap)
        val normalizedTurns = ((rotationQuarterTurns % 4) + 4) % 4
        val cropped = try {
            withContext(defaultDispatcher) {
                val rotated = if (normalizedTurns != 0) {
                    rotateLabelBitmap(inputBitmap, normalizedTurns * 90)
                } else {
                    inputBitmap
                }
                try {
                    cropLabelBitmap(rotated, normalizedRoi)
                } finally {
                    if (rotated !== inputBitmap) {
                        recycleBitmap(rotated)
                    }
                }
            }
        } finally {
            releaseBitmap(inputBitmap)
        }
        ownUiBitmap(cropped)
        releaseUiOwnedBitmaps(keep = setOf(inputBitmap, cropped))

        retainBitmap(cropped)
        val ocrResult = try {
            nutritionLabelOcrEngine.recognizeLabel(cropped)
        } finally {
            releaseBitmap(cropped)
        }
        val pendingBarcode = priorDraft?.barcode ?: savedStateHandle.get<String>(KEY_PENDING_BARCODE)
        val pendingName = priorDraft?.name?.takeIf { it.isNotBlank() }
            ?: savedStateHandle.get<String>(KEY_PENDING_NAME).orEmpty()
        val pendingBrand = priorDraft?.brand?.takeIf { it.isNotBlank() }
            ?: savedStateHandle.get<String>(KEY_PENDING_BRAND).orEmpty()
        val nextRevision = (priorDraft?.aiAppliedRevision ?: 0) + if (priorDraft != null) 1 else 0

        val draft = ocrResult.fold(
            onSuccess = { parsed ->
                parsed.toLabelReviewDraft(
                    existingName = pendingName,
                    existingBrand = pendingBrand,
                    barcode = pendingBarcode,
                    previewBitmap = cropped,
                    sourceBitmap = inputBitmap,
                    appliedCropRect = normalizedRoi,
                    appliedRotationQuarterTurns = normalizedTurns,
                    isAiEnhanced = false,
                ).copy(
                    aiAppliedRevision = nextRevision,
                    isEditingBarcodeProduct = priorDraft?.isEditingBarcodeProduct ?: false,
                    preserveLinkedCustomFood = priorDraft?.preserveLinkedCustomFood ?: false,
                )
            },
            onFailure = { error ->
                if (ocrModelManager.state.value !is OcrModelState.Ready && !uiState.value.isAiEnabled) {
                    scannerErrorFlow.value = error.message?.takeIf { it.isNotBlank() }
                        ?: "Download the PP-OCRv5 label pack before scanning a nutrition label."
                    stageFlow.value = BarcodeScannerStage.Scanning
                    releaseUiOwnedBitmaps()
                    return
                }
                LabelReviewDraft(
                    name = pendingName,
                    brand = pendingBrand,
                    barcode = pendingBarcode,
                    basis = NutritionLabelBasis.PER_SERVING,
                    previewBitmap = cropped,
                    sourceBitmap = inputBitmap,
                    appliedCropRect = normalizedRoi,
                    appliedRotationQuarterTurns = normalizedTurns,
                    aiEnhanceError = error.message?.takeIf { it.isNotBlank() },
                    aiAppliedRevision = nextRevision,
                    isEditingBarcodeProduct = priorDraft?.isEditingBarcodeProduct ?: false,
                    preserveLinkedCustomFood = priorDraft?.preserveLinkedCustomFood ?: false,
                )
            },
        )

        persistSavedLabelDraft(draft)
        stageFlow.value = BarcodeScannerStage.LabelReview(draft)
    }

    fun updateLabelDraft(transform: (LabelReviewDraft) -> LabelReviewDraft) {
        val current = stageFlow.value as? BarcodeScannerStage.LabelReview ?: return
        val updated = transform(current.draft)
        persistSavedLabelDraft(updated)
        stageFlow.value = BarcodeScannerStage.LabelReview(updated)
    }

    fun enhanceWithAi() {
        val current = stageFlow.value as? BarcodeScannerStage.LabelReview ?: return
        if (!uiState.value.isAiEnabled || current.draft.isAiEnhancing) return
        val bitmap = current.draft.previewBitmap
        if (bitmap == null) {
            updateLabelDraft {
                it.copy(
                    aiEnhanceError = "No captured label photo available to enhance. Retake or pick a photo.",
                    aiEnhanceRequiresSettings = false,
                )
            }
            return
        }

        activeAiEnhanceJob?.cancel()
        confirmErrorFlow.value = null
        updateLabelDraft {
            it.copy(
                isAiEnhancing = true,
                aiEnhanceError = null,
                aiEnhanceRequiresSettings = false,
            )
        }

        val rawOcrSnapshot = current.draft.rawOcrText
        retainBitmap(bitmap)
        val job = viewModelScope.launch {
            when (val result = enhanceNutritionLabelWithAiUseCase(bitmap, rawOcrSnapshot)) {
                is EnhanceLabelResult.Success -> {
                    val latestStage = stageFlow.value as? BarcodeScannerStage.LabelReview ?: return@launch
                    val existing = latestStage.draft
                    val merged = result.label.toLabelReviewDraft(
                        existingName = existing.name.ifBlank { result.suggestedName.orEmpty() },
                        existingBrand = existing.brand.ifBlank { result.suggestedBrand.orEmpty() },
                        barcode = existing.barcode,
                        previewBitmap = existing.previewBitmap,
                        sourceBitmap = existing.sourceBitmap,
                        appliedCropRect = existing.appliedCropRect,
                        appliedRotationQuarterTurns = existing.appliedRotationQuarterTurns,
                        isAiEnhanced = true,
                    ).copy(
                        rawOcrText = existing.rawOcrText.ifBlank { result.label.rawOcrText },
                        isAiEnhancing = false,
                        aiEnhanceError = null,
                        aiEnhanceRequiresSettings = false,
                        aiAppliedRevision = existing.aiAppliedRevision + 1,
                        isEditingBarcodeProduct = existing.isEditingBarcodeProduct,
                        preserveLinkedCustomFood = existing.preserveLinkedCustomFood,
                    )
                    persistSavedLabelDraft(merged)
                    stageFlow.value = BarcodeScannerStage.LabelReview(merged)
                }

                is EnhanceLabelResult.Failure -> {
                    updateLabelDraft {
                        it.copy(
                            isAiEnhancing = false,
                            aiEnhanceError = result.message,
                            aiEnhanceRequiresSettings = result.requiresSettingsAction,
                        )
                    }
                }
            }
        }
        job.invokeOnCompletion {
            releaseBitmap(bitmap)
        }
        activeAiEnhanceJob = job
    }

    fun confirmBarcodeLog(
        mealSlot: MealSlot,
        grams: Double,
        editedNutrition: Boolean = false,
        saveToMyFoods: Boolean = false,
        portionQuantity: Double? = null,
        portionUnit: String? = null,
        notes: String = "",
    ) {
        val current = stageFlow.value as? BarcodeScannerStage.ProductFound ?: return
        if (isConfirmingFlow.value) return

        isConfirmingFlow.value = true
        confirmErrorFlow.value = null
        savedStateHandle[KEY_MEAL_SLOT] = mealSlot.name

        viewModelScope.launch {
            try {
                val effectivePortionQty = if (portionUnit != null && PortionUnitNormalizer.isGramUnit(portionUnit)) {
                    null
                } else {
                    portionQuantity
                }
                val effectivePortionUnit = if (effectivePortionQty == null) null else portionUnit

                val result = saveAndLogBarcodeFoodUseCase.confirmBarcodeLog(
                    product = current.product,
                    date = targetDate,
                    mealSlot = mealSlot,
                    grams = grams,
                    editedNutrition = editedNutrition,
                    saveToMyFoods = saveToMyFoods,
                    portionQuantity = effectivePortionQty,
                    portionUnit = effectivePortionUnit,
                    notes = notes.trim(),
                )
                isConfirmingFlow.value = false
                if (result.foodLogId != null) {
                    val loggedKcal = (current.product.kcalPer100g * grams / 100.0).coerceAtLeast(0.0)
                    _events.send(
                        BarcodeScannerEvent.LoggedToDiary(
                            foodName = current.product.name,
                            kcal = loggedKcal,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                isConfirmingFlow.value = false
                throw ce
            } catch (e: Exception) {
                isConfirmingFlow.value = false
                confirmErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not log this food."
            }
        }
    }

    fun confirmOrApplyNutritionLabel(
        name: String,
        brand: String,
        basis: NutritionLabelBasis,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        servingQuantity: Double?,
        servingUnit: String?,
        servingGrams: Double?,
        mealSlot: MealSlot,
        notes: String = "",
        barcode: String? = null,
    ) {
        if (isConfirmingFlow.value) return
        val cleanName = name.trim()
        val cleanBrand = brand.trim()
        if (cleanName.isBlank()) {
            confirmErrorFlow.value = "Enter a food name before continuing."
            return
        }
        if (!kcal.isFinite() || kcal < 0.0 ||
            !proteinG.isFinite() || proteinG < 0.0 ||
            !carbsG.isFinite() || carbsG < 0.0 ||
            !fatG.isFinite() || fatG < 0.0
        ) {
            confirmErrorFlow.value = "Calories and macros must be valid non-negative numbers."
            return
        }
        if (basis == NutritionLabelBasis.PER_SERVING &&
            (servingGrams == null || !servingGrams.isFinite() || servingGrams < 0.1)
        ) {
            confirmErrorFlow.value = "Serving weight must be at least 0.1 g for per-serving labels."
            return
        }
        if (servingGrams != null && (!servingGrams.isFinite() || servingGrams < 0.1)) {
            confirmErrorFlow.value = "Serving weight must be at least 0.1 g."
            return
        }

        val currentStage = stageFlow.value as? BarcodeScannerStage.LabelReview
        val resolvedBarcode = barcode ?: currentStage?.draft?.barcode
        val cleanUnit = servingUnit?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
            ?.takeIf { it.isNotBlank() }
        val resolvedQty = servingQuantity?.takeIf { it.isFinite() && it > 0.0 }

        if (launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
            confirmErrorFlow.value = null
            val result = NutritionLabelDraftResult(
                name = cleanName,
                brand = cleanBrand,
                basis = basis,
                kcal = kcal,
                proteinG = proteinG,
                carbsG = carbsG,
                fatG = fatG,
                servingQuantity = resolvedQty,
                servingUnit = cleanUnit,
                servingGrams = servingGrams,
            )
            viewModelScope.launch {
                _events.send(BarcodeScannerEvent.ApplyToCustomFood(result))
            }
            return
        }

        isConfirmingFlow.value = true
        confirmErrorFlow.value = null
        savedStateHandle[KEY_MEAL_SLOT] = mealSlot.name

        viewModelScope.launch {
            try {
                val loggedKcal: Double
                if (currentStage?.draft?.isEditingBarcodeProduct == true && !resolvedBarcode.isNullOrBlank()) {
                    val gramsToLog = servingGrams ?: 100.0
                    val kcalPer100g: Double
                    val proteinPer100g: Double
                    val carbsPer100g: Double
                    val fatPer100g: Double
                    if (basis == NutritionLabelBasis.PER_SERVING) {
                        val scaleTo100g = 100.0 / gramsToLog
                        kcalPer100g = kcal * scaleTo100g
                        proteinPer100g = proteinG * scaleTo100g
                        carbsPer100g = carbsG * scaleTo100g
                        fatPer100g = fatG * scaleTo100g
                    } else {
                        kcalPer100g = kcal
                        proteinPer100g = proteinG
                        carbsPer100g = carbsG
                        fatPer100g = fatG
                    }

                    val nonGramUnit = cleanUnit?.takeIf {
                        !PortionUnitNormalizer.isGramUnit(it) &&
                            !ValidationGuards.isPureNumericOrFraction(it)
                    }
                    val portionForProduct = if (servingGrams != null && servingGrams >= 0.1) {
                        if (nonGramUnit != null) {
                            val qty = resolvedQty ?: 1.0
                            val gramsPerUnit = servingGrams / qty
                            if (gramsPerUnit.isFinite() && gramsPerUnit >= 0.1) {
                                FoodPortion(
                                    unitLabel = nonGramUnit,
                                    gramsPerUnit = gramsPerUnit,
                                    defaultQuantity = qty,
                                    sortOrder = 0,
                                )
                            } else {
                                FoodPortion(
                                    unitLabel = StandardPortionUnit.SERVING.singular,
                                    gramsPerUnit = servingGrams,
                                    defaultQuantity = 1.0,
                                    sortOrder = 0,
                                )
                            }
                        } else if (basis == NutritionLabelBasis.PER_SERVING || abs(servingGrams - 100.0) >= 0.01) {
                            FoodPortion(
                                unitLabel = StandardPortionUnit.SERVING.singular,
                                gramsPerUnit = servingGrams,
                                defaultQuantity = 1.0,
                                sortOrder = 0,
                            )
                        } else {
                            null
                        }
                    } else {
                        null
                    }

                    val effectivePortionQty = portionForProduct?.defaultQuantity
                    val effectivePortionUnit = portionForProduct?.unitLabel
                    val updatedProductWithUserManualSource = BarcodeProduct(
                        barcode = resolvedBarcode,
                        name = cleanName,
                        brand = cleanBrand,
                        kcalPer100g = kcalPer100g,
                        proteinPer100g = proteinPer100g,
                        carbsPer100g = carbsPer100g,
                        fatPer100g = fatPer100g,
                        portions = listOfNotNull(portionForProduct),
                        source = BarcodeProductSource.USER_MANUAL,
                    )

                    saveAndLogBarcodeFoodUseCase.confirmBarcodeLog(
                        product = updatedProductWithUserManualSource,
                        date = targetDate,
                        mealSlot = mealSlot,
                        grams = gramsToLog,
                        editedNutrition = true,
                        saveToMyFoods = currentStage.draft.preserveLinkedCustomFood,
                        portionQuantity = effectivePortionQty,
                        portionUnit = effectivePortionUnit,
                        notes = notes.trim(),
                    )
                    loggedKcal = (kcalPer100g * (gramsToLog / 100.0)).coerceAtLeast(0.0)
                } else {
                    saveAndLogBarcodeFoodUseCase.confirmNutritionLabel(
                        name = cleanName,
                        brand = cleanBrand,
                        basis = basis,
                        kcal = kcal,
                        proteinG = proteinG,
                        carbsG = carbsG,
                        fatG = fatG,
                        servingQuantity = resolvedQty,
                        servingUnit = cleanUnit,
                        servingGrams = servingGrams,
                        barcode = resolvedBarcode,
                        date = targetDate,
                        mealSlot = mealSlot,
                        notes = notes.trim(),
                        saveOnly = false,
                    )
                    loggedKcal = if (basis == NutritionLabelBasis.PER_SERVING) {
                        kcal
                    } else if (servingGrams != null && servingGrams >= 0.1) {
                        kcal * (servingGrams / 100.0)
                    } else {
                        kcal
                    }
                }
                isConfirmingFlow.value = false
                stageFlow.value = BarcodeScannerStage.Scanning
                releaseUiOwnedBitmaps()
                clearSavedLabelDraft()
                clearPendingLabelMetadata()
                _events.send(
                    BarcodeScannerEvent.LoggedToDiary(
                        foodName = cleanName,
                        kcal = loggedKcal,
                    ),
                )
            } catch (ce: CancellationException) {
                isConfirmingFlow.value = false
                throw ce
            } catch (e: Exception) {
                isConfirmingFlow.value = false
                confirmErrorFlow.value = e.message?.takeIf { it.isNotBlank() }
                    ?: "Could not save nutrition label."
            }
        }
    }

    override fun onCleared() {
        activeLookupJob?.cancel()
        activeOcrJob?.cancel()
        activeAiEnhanceJob?.cancel()
        releaseUiOwnedBitmaps()
        super.onCleared()
    }

    private fun retainBitmap(bitmap: Bitmap) {
        synchronized(bitmapRefCounts) {
            val count = bitmapRefCounts[bitmap] ?: 0
            bitmapRefCounts[bitmap] = count + 1
        }
    }

    private fun releaseBitmap(bitmap: Bitmap) {
        val shouldRecycle = synchronized(bitmapRefCounts) {
            val count = bitmapRefCounts[bitmap] ?: return
            if (count <= 1) {
                bitmapRefCounts.remove(bitmap)
                true
            } else {
                bitmapRefCounts[bitmap] = count - 1
                false
            }
        }
        if (shouldRecycle) {
            recycleBitmap(bitmap)
        }
    }

    private fun ownUiBitmap(bitmap: Bitmap) {
        if (uiOwnedBitmaps.add(bitmap)) {
            retainBitmap(bitmap)
        }
    }

    private fun releaseUiOwnedBitmaps(keep: Set<Bitmap> = emptySet()) {
        val iterator = uiOwnedBitmaps.iterator()
        while (iterator.hasNext()) {
            val bmp = iterator.next()
            if (keep.none { it === bmp }) {
                iterator.remove()
                releaseBitmap(bmp)
            }
        }
    }

    private fun savePendingLabelMetadata(
        barcode: String?,
        name: String?,
        brand: String?,
    ) {
        savedStateHandle[KEY_PENDING_BARCODE] = barcode
        savedStateHandle[KEY_PENDING_NAME] = name
        savedStateHandle[KEY_PENDING_BRAND] = brand
    }

    private fun clearPendingLabelMetadata() {
        savedStateHandle.remove<String>(KEY_PENDING_BARCODE)
        savedStateHandle.remove<String>(KEY_PENDING_NAME)
        savedStateHandle.remove<String>(KEY_PENDING_BRAND)
    }

    private fun persistSavedLabelDraft(draft: LabelReviewDraft) {
        val saved = SavedLabelReviewDraft(
            name = draft.name,
            brand = draft.brand,
            barcode = draft.barcode,
            basisName = draft.basis.name,
            kcalText = draft.kcalText,
            proteinText = draft.proteinText,
            carbsText = draft.carbsText,
            fatText = draft.fatText,
            kcalConfidenceName = draft.kcalConfidence.name,
            proteinConfidenceName = draft.proteinConfidence.name,
            carbsConfidenceName = draft.carbsConfidence.name,
            fatConfidenceName = draft.fatConfidence.name,
            servingQuantityText = draft.servingQuantityText,
            servingUnit = draft.servingUnit,
            servingGramsText = draft.servingGramsText,
            atwaterMismatchWarning = draft.atwaterMismatchWarning,
            rawOcrText = draft.rawOcrText,
            isAiEnhanced = draft.isAiEnhanced,
            aiAppliedRevision = draft.aiAppliedRevision,
            isEditingBarcodeProduct = draft.isEditingBarcodeProduct,
            preserveLinkedCustomFood = draft.preserveLinkedCustomFood,
        )
        savedStateHandle[KEY_SAVED_LABEL_DRAFT_JSON] =
            draftJson.encodeToString(SavedLabelReviewDraft.serializer(), saved)
    }

    private fun clearSavedLabelDraft() {
        savedStateHandle.remove<String>(KEY_SAVED_LABEL_DRAFT_JSON)
    }

    private fun restoreSavedLabelDraft(rawJson: String?): LabelReviewDraft? {
        if (rawJson.isNullOrBlank()) return null
        val saved = runCatching {
            draftJson.decodeFromString(SavedLabelReviewDraft.serializer(), rawJson)
        }.getOrNull() ?: return null
        return LabelReviewDraft(
            name = saved.name,
            brand = saved.brand,
            barcode = saved.barcode,
            basis = runCatching { NutritionLabelBasis.valueOf(saved.basisName) }
                .getOrDefault(NutritionLabelBasis.PER_SERVING),
            kcalText = saved.kcalText,
            proteinText = saved.proteinText,
            carbsText = saved.carbsText,
            fatText = saved.fatText,
            kcalConfidence = runCatching { FieldParseConfidence.valueOf(saved.kcalConfidenceName) }
                .getOrDefault(FieldParseConfidence.MISSING),
            proteinConfidence = runCatching { FieldParseConfidence.valueOf(saved.proteinConfidenceName) }
                .getOrDefault(FieldParseConfidence.MISSING),
            carbsConfidence = runCatching { FieldParseConfidence.valueOf(saved.carbsConfidenceName) }
                .getOrDefault(FieldParseConfidence.MISSING),
            fatConfidence = runCatching { FieldParseConfidence.valueOf(saved.fatConfidenceName) }
                .getOrDefault(FieldParseConfidence.MISSING),
            servingQuantityText = saved.servingQuantityText,
            servingUnit = saved.servingUnit,
            servingGramsText = saved.servingGramsText,
            atwaterMismatchWarning = saved.atwaterMismatchWarning,
            rawOcrText = saved.rawOcrText,
            previewBitmap = null,
            isAiEnhanced = saved.isAiEnhanced,
            aiAppliedRevision = saved.aiAppliedRevision,
            isEditingBarcodeProduct = saved.isEditingBarcodeProduct,
            preserveLinkedCustomFood = saved.preserveLinkedCustomFood,
        )
    }

    private fun ParsedNutritionLabel.toLabelReviewDraft(
        existingName: String,
        existingBrand: String,
        barcode: String?,
        previewBitmap: Bitmap?,
        sourceBitmap: Bitmap? = null,
        appliedCropRect: RectF? = null,
        appliedRotationQuarterTurns: Int = 0,
        isAiEnhanced: Boolean,
    ): LabelReviewDraft {
        val qty = servingQuantity?.takeIf { it.isFinite() && it > 0.0 } ?: 1.0
        val unit = servingUnit?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { PortionUnitNormalizer.normalizeUnitLabel(it) }
            ?.takeIf { it.isNotBlank() }
            ?: StandardPortionUnit.SERVING.singular
        val gramsPerUnit = if (servingGrams != null && servingGrams.isFinite() && servingGrams >= 0.1) {
            if (PortionUnitNormalizer.isGramUnit(unit)) 1.0 else (servingGrams / qty)
        } else {
            null
        }
        return LabelReviewDraft(
            name = existingName,
            brand = existingBrand,
            barcode = barcode,
            basis = basis,
            kcalText = kcal.value?.let(::formatDraftNumber).orEmpty(),
            proteinText = proteinG.value?.let(::formatDraftNumber).orEmpty(),
            carbsText = carbsG.value?.let(::formatDraftNumber).orEmpty(),
            fatText = fatG.value?.let(::formatDraftNumber).orEmpty(),
            kcalConfidence = kcal.confidence,
            proteinConfidence = proteinG.confidence,
            carbsConfidence = carbsG.confidence,
            fatConfidence = fatG.confidence,
            servingQuantityText = formatDraftNumber(qty),
            servingUnit = unit,
            servingGramsText = gramsPerUnit?.let(::formatDraftNumber).orEmpty(),
            atwaterMismatchWarning = atwaterMismatchWarning,
            rawOcrText = rawOcrText,
            previewBitmap = previewBitmap,
            sourceBitmap = sourceBitmap,
            appliedCropRect = appliedCropRect,
            appliedRotationQuarterTurns = appliedRotationQuarterTurns,
            isAiEnhanced = isAiEnhanced,
        )
    }

    companion object {
        private const val RECENT_SCANS_LIMIT = 10
        private const val MAX_DECODE_EDGE_PX = 2400

        private const val KEY_MEAL_SLOT = "barcode_scanner_meal_slot"
        private const val KEY_SCANNER_MODE = "barcode_scanner_mode"
        private const val KEY_SAVED_LABEL_DRAFT_JSON = "barcode_scanner_label_draft_json"
        private const val KEY_PENDING_BARCODE = "barcode_scanner_pending_barcode"
        private const val KEY_PENDING_NAME = "barcode_scanner_pending_name"
        private const val KEY_PENDING_BRAND = "barcode_scanner_pending_brand"

        private val draftJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private fun formatDraftNumber(value: Double): String {
            if (!value.isFinite()) return ""
            val rounded = value.toLong()
            return if (abs(value - rounded.toDouble()) < 1e-6) {
                rounded.toString()
            } else {
                String.format(Locale.US, "%.1f", value)
            }
        }

        private fun defaultCropLabelBitmap(bitmap: Bitmap, normalizedRoi: RectF?): Bitmap {
            if (normalizedRoi == null) return bitmap
            val readable = if (bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
            } else {
                bitmap
            }
            val bounds = computeRoiCropBounds(
                imageWidth = readable.width,
                imageHeight = readable.height,
                leftFraction = normalizedRoi.left,
                topFraction = normalizedRoi.top,
                rightFraction = normalizedRoi.right,
                bottomFraction = normalizedRoi.bottom,
            )
            if (bounds.left == 0 &&
                bounds.top == 0 &&
                bounds.width == readable.width &&
                bounds.height == readable.height
            ) {
                return readable
            }
            val cropped = Bitmap.createBitmap(
                readable,
                bounds.left,
                bounds.top,
                bounds.width,
                bounds.height,
            )
            if (readable !== bitmap && !readable.isRecycled) {
                readable.recycle()
            }
            return cropped
        }

        private fun defaultRotateLabelBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
            val normalized = ((degrees % 360) + 360) % 360
            if (normalized == 0) return bitmap
            val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }

        private fun defaultRecycleBitmap(bitmap: Bitmap) {
            try {
                if (!bitmap.isRecycled) {
                    bitmap.recycle()
                }
            } catch (_: Exception) {
            }
        }

        fun decodeLabelBitmapFromUri(context: Context, uri: Uri): Bitmap? {
            return runCatching {
                val resolver = context.contentResolver
                val orientation = resolver.openInputStream(uri)?.use { stream ->
                    runCatching {
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

                var sampleSize = 1
                val longest = max(bounds.outWidth, bounds.outHeight)
                while ((longest / (sampleSize * 2)) >= MAX_DECODE_EDGE_PX) {
                    sampleSize *= 2
                }

                val decodeOptions = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOptions)
                } ?: return null

                val rotated = rotateBitmapByExif(decoded, orientation)
                if (rotated !== decoded && !decoded.isRecycled) {
                    decoded.recycle()
                }
                rotated
            }.getOrNull()
        }

        private fun rotateBitmapByExif(bitmap: Bitmap, orientation: Int): Bitmap {
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.postScale(-1f, 1f)
                }
                else -> return bitmap
            }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }

        fun factory(
            lookupBarcodeUseCase: LookupBarcodeUseCase,
            saveAndLogBarcodeFoodUseCase: SaveAndLogBarcodeFoodUseCase,
            enhanceNutritionLabelWithAiUseCase: EnhanceNutritionLabelWithAiUseCase,
            ocrModelManager: OcrModelManager,
            nutritionLabelOcrEngine: NutritionLabelOcrEngine,
            barcodeRepository: BarcodeRepository,
            userPreferencesStore: UserPreferencesStore,
            targetDateIso: String? = null,
            initialMealSlotName: String? = null,
            initialModeName: String = ScannerMode.BARCODE.name,
            launchModeName: String = ScannerLaunchMode.LOG_FOOD.name,
            appContext: Context? = null,
            todayProvider: () -> LocalDate = LocalDate::now,
            onDeviceNanoSupported: Boolean = true,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras,
            ): T {
                require(modelClass.isAssignableFrom(BarcodeScannerViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val savedStateHandle = extras.createSavedStateHandle()
                val decoder: suspend (Uri) -> Bitmap? = if (appContext != null) {
                    val captured = appContext.applicationContext
                    { uri -> decodeLabelBitmapFromUri(captured, uri) }
                } else {
                    { null }
                }
                return BarcodeScannerViewModel(
                    savedStateHandle = savedStateHandle,
                    lookupBarcodeUseCase = lookupBarcodeUseCase,
                    saveAndLogBarcodeFoodUseCase = saveAndLogBarcodeFoodUseCase,
                    enhanceNutritionLabelWithAiUseCase = enhanceNutritionLabelWithAiUseCase,
                    ocrModelManager = ocrModelManager,
                    nutritionLabelOcrEngine = nutritionLabelOcrEngine,
                    barcodeRepository = barcodeRepository,
                    userPreferencesStore = userPreferencesStore,
                    targetDateIso = targetDateIso,
                    initialMealSlotName = initialMealSlotName,
                    initialModeName = initialModeName,
                    launchModeName = launchModeName,
                    todayProvider = todayProvider,
                    onDeviceNanoSupported = onDeviceNanoSupported,
                    labelBitmapDecoder = decoder,
                ) as T
            }
        }
    }
}
