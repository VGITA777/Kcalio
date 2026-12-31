package com.kcalio.app.ui.barcode

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview as CameraXPreview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kcalio.app.R
import com.kcalio.app.data.barcode.ZxingCppBarcodeAnalyzer
import com.kcalio.app.data.ocr.mapReticleToNormalizedBitmapRoi
import com.kcalio.app.domain.model.BarcodeMissReason
import com.kcalio.app.domain.model.BarcodeNormalizer
import com.kcalio.app.domain.model.BarcodeProduct
import com.kcalio.app.domain.model.BarcodeProductSource
import com.kcalio.app.domain.model.NutritionLabelDraftResult
import com.kcalio.app.domain.model.OcrModelState
import com.kcalio.app.domain.model.ScannerLaunchMode
import com.kcalio.app.domain.model.ScannerMode
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.theme.DataNumeralMediumStyle
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun BarcodeScannerScreen(
    viewModel: BarcodeScannerViewModel,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onFoodLogged: (foodName: String, kcal: Double) -> Unit,
    onApplyNutritionLabelResult: (NutritionLabelDraftResult) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val currentOnFoodLogged by rememberUpdatedState(onFoodLogged)
    val currentOnApplyResult by rememberUpdatedState(onApplyNutritionLabelResult)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BarcodeScannerEvent.LoggedToDiary -> {
                    currentOnFoodLogged(event.foodName, event.kcal)
                }
                is BarcodeScannerEvent.ApplyToCustomFood -> {
                    currentOnApplyResult(event.draft)
                }
                is BarcodeScannerEvent.ShowMessage -> Unit
            }
        }
    }

    BarcodeScannerScreenContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onOpenSettings = onOpenSettings,
        onSetScannerMode = viewModel::setScannerMode,
        onToggleTorch = viewModel::toggleTorch,
        onBarcodeDetected = viewModel::onBarcodeDetected,
        onSubmitManualBarcode = viewModel::submitManualBarcode,
        onClearManualBarcodeError = viewModel::clearManualBarcodeError,
        onClearScannerError = viewModel::clearScannerError,
        onSelectRecentScan = viewModel::selectRecentScan,
        onDownloadOcrModel = viewModel::downloadOcrModel,
        onCancelOcrModelDownload = viewModel::cancelOcrModelDownload,
        onProcessLabelBitmap = viewModel::processLabelBitmap,
        onProcessLabelPhotoUri = viewModel::processLabelPhotoUri,
        onSelectMealSlot = viewModel::selectMealSlot,
        onConfirmBarcodeLog = { slot, grams, saveToMyFoods, qty, unit, notes ->
            viewModel.confirmBarcodeLog(
                mealSlot = slot,
                grams = grams,
                editedNutrition = false,
                saveToMyFoods = saveToMyFoods,
                portionQuantity = qty,
                portionUnit = unit,
                notes = notes,
            )
        },
        onEditProductNutrition = viewModel::editProductNutrition,
        onSwitchToLabelFallback = { barcode, name, brand ->
            viewModel.switchToNutritionLabelFallback(barcode, name, brand)
        },
        onOpenManualNutritionEntry = { barcode, name, brand ->
            viewModel.openManualNutritionEntry(barcode, name, brand)
        },
        onRetakeLabel = viewModel::retakeLabel,
        onAdjustLabelCrop = viewModel::openAdjustCrop,
        onConfirmLabelCrop = viewModel::confirmLabelCrop,
        onCancelLabelCrop = viewModel::cancelLabelCrop,
        onEnhanceWithAi = viewModel::enhanceWithAi,
        onConfirmOrApplyNutritionLabel = viewModel::confirmOrApplyNutritionLabel,
        onResumeScanning = viewModel::resumeScanning,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun BarcodeScannerScreenContent(
    uiState: BarcodeScannerUiState,
    onNavigateBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSetScannerMode: (ScannerMode) -> Unit,
    onToggleTorch: () -> Unit,
    onBarcodeDetected: (String) -> Unit,
    onSubmitManualBarcode: (String) -> Unit,
    onClearManualBarcodeError: () -> Unit,
    onClearScannerError: () -> Unit,
    onSelectRecentScan: (BarcodeProduct) -> Unit,
    onDownloadOcrModel: () -> Unit,
    onCancelOcrModelDownload: () -> Unit,
    onProcessLabelBitmap: (Bitmap, RectF?) -> Unit,
    onProcessLabelPhotoUri: (Uri) -> Unit,
    onSelectMealSlot: (com.kcalio.app.domain.model.MealSlot) -> Unit,
    onConfirmBarcodeLog: (
        mealSlot: com.kcalio.app.domain.model.MealSlot,
        grams: Double,
        saveToMyFoods: Boolean,
        portionQuantity: Double?,
        portionUnit: String?,
        notes: String,
    ) -> Unit,
    onEditProductNutrition: () -> Unit,
    onSwitchToLabelFallback: (barcode: String?, name: String?, brand: String?) -> Unit,
    onOpenManualNutritionEntry: (barcode: String?, name: String?, brand: String?) -> Unit,
    onRetakeLabel: () -> Unit,
    onAdjustLabelCrop: () -> Unit = {},
    onConfirmLabelCrop: (RectF, Int) -> Unit = { _, _ -> },
    onCancelLabelCrop: () -> Unit = {},
    onEnhanceWithAi: () -> Unit,
    onConfirmOrApplyNutritionLabel: (
        name: String,
        brand: String,
        basis: com.kcalio.app.domain.model.NutritionLabelBasis,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        servingQuantity: Double?,
        servingUnit: String?,
        servingGrams: Double?,
        mealSlot: com.kcalio.app.domain.model.MealSlot,
        notes: String,
        barcode: String?,
    ) -> Unit,
    onResumeScanning: () -> Unit,
    previewOnlyWithoutCamera: Boolean = false,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasRequestedPermissionThisSession by rememberSaveable { mutableStateOf(false) }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            permissionDeniedOnce = true
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasCameraPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
    }

    LaunchedEffect(hasCameraPermission, previewOnlyWithoutCamera) {
        if (!previewOnlyWithoutCamera &&
            !hasCameraPermission &&
            !hasRequestedPermissionThisSession
        ) {
            hasRequestedPermissionThisSession = true
            val showRationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.CAMERA,
                )
            if (!showRationale) {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    val pickLabelPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onProcessLabelPhotoUri(uri)
        }
    }
    val launchPickLabelPhoto = {
        pickLabelPhotoLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    var showManualBarcodeDialog by rememberSaveable { mutableStateOf(false) }
    var recentScansExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.stage) {
        if (uiState.stage is BarcodeScannerStage.ProductFound ||
            uiState.stage is BarcodeScannerStage.NotFoundFallback ||
            uiState.stage is BarcodeScannerStage.LabelReview
        ) {
            showManualBarcodeDialog = false
        }
    }

    val openCameraSettings = {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    val requestCameraPermission = {
        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    val showRationaleNow = activity != null &&
        ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
    val isPermanentlyDenied = !hasCameraPermission && permissionDeniedOnce && !showRationaleNow

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        val cropStage = uiState.stage as? BarcodeScannerStage.LabelCrop
        if (cropStage != null) {
            LabelCropOverlay(
                sourceBitmap = cropStage.sourceBitmap,
                initialCropRect = cropStage.initialCropRect,
                initialRotationQuarterTurns = cropStage.rotationQuarterTurns,
                onConfirmCrop = onConfirmLabelCrop,
                onCancel = onCancelLabelCrop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (isExpandedTwoPane) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1.1f)
                        .fillMaxHeight(),
                ) {
                    ScannerCameraPane(
                        uiState = uiState,
                        hasCameraPermission = hasCameraPermission,
                        isPermanentlyDenied = isPermanentlyDenied,
                        isExpandedTwoPane = true,
                        isManualEntryDialogOpen = showManualBarcodeDialog,
                        recentScansExpanded = false,
                        previewOnlyWithoutCamera = previewOnlyWithoutCamera,
                        onNavigateBack = onNavigateBack,
                        onSetScannerMode = onSetScannerMode,
                        onToggleTorch = onToggleTorch,
                        onBarcodeDetected = onBarcodeDetected,
                        onOpenManualBarcode = {
                            onClearManualBarcodeError()
                            showManualBarcodeDialog = true
                        },
                        onToggleRecentScans = {},
                        onSelectRecentScan = onSelectRecentScan,
                        onPickLabelPhoto = launchPickLabelPhoto,
                        onCaptureLabelBitmap = onProcessLabelBitmap,
                        onOpenManualNutritionEntry = onOpenManualNutritionEntry,
                        onDownloadOcrModel = onDownloadOcrModel,
                        onCancelOcrModelDownload = onCancelOcrModelDownload,
                        onClearScannerError = onClearScannerError,
                        onRequestCameraPermission = requestCameraPermission,
                        onOpenAppSettings = openCameraSettings,
                    )
                }

                ExpandedScannerSupportingPane(
                    uiState = uiState,
                    onOpenManualBarcode = {
                        onClearManualBarcodeError()
                        showManualBarcodeDialog = true
                    },
                    onPickLabelPhoto = launchPickLabelPhoto,
                    onSelectRecentScan = onSelectRecentScan,
                    onDownloadOcrModel = onDownloadOcrModel,
                    onCancelOcrModelDownload = onCancelOcrModelDownload,
                    onSelectMealSlot = onSelectMealSlot,
                    onConfirmBarcodeLog = onConfirmBarcodeLog,
                    onEditProductNutrition = onEditProductNutrition,
                    onSwitchToLabelFallback = onSwitchToLabelFallback,
                    onOpenManualNutritionEntry = onOpenManualNutritionEntry,
                    onRetakeLabel = onRetakeLabel,
                    onAdjustLabelCrop = onAdjustLabelCrop,
                    onEnhanceWithAi = onEnhanceWithAi,
                    onOpenSettings = onOpenSettings,
                    onConfirmOrApplyNutritionLabel = onConfirmOrApplyNutritionLabel,
                    onResumeScanning = onResumeScanning,
                    modifier = Modifier
                        .weight(0.9f)
                        .fillMaxHeight(),
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                ScannerCameraPane(
                    uiState = uiState,
                    hasCameraPermission = hasCameraPermission,
                    isPermanentlyDenied = isPermanentlyDenied,
                    isExpandedTwoPane = false,
                    isManualEntryDialogOpen = showManualBarcodeDialog,
                    recentScansExpanded = recentScansExpanded,
                    previewOnlyWithoutCamera = previewOnlyWithoutCamera,
                    onNavigateBack = onNavigateBack,
                    onSetScannerMode = onSetScannerMode,
                    onToggleTorch = onToggleTorch,
                    onBarcodeDetected = onBarcodeDetected,
                    onOpenManualBarcode = {
                        onClearManualBarcodeError()
                        showManualBarcodeDialog = true
                    },
                    onToggleRecentScans = { recentScansExpanded = !recentScansExpanded },
                    onSelectRecentScan = onSelectRecentScan,
                    onPickLabelPhoto = launchPickLabelPhoto,
                    onCaptureLabelBitmap = onProcessLabelBitmap,
                    onOpenManualNutritionEntry = onOpenManualNutritionEntry,
                    onDownloadOcrModel = onDownloadOcrModel,
                    onCancelOcrModelDownload = onCancelOcrModelDownload,
                    onClearScannerError = onClearScannerError,
                    onRequestCameraPermission = requestCameraPermission,
                    onOpenAppSettings = openCameraSettings,
                )

                // Compact / medium processing indicator overlay
                if (uiState.stage is BarcodeScannerStage.LookingUp ||
                    uiState.stage is BarcodeScannerStage.OcrProcessing
                ) {
                    ScannerBusyOverlay(stage = uiState.stage)
                }
            }

            // Compact / medium sheets
            when (val stage = uiState.stage) {
                is BarcodeScannerStage.ProductFound -> {
                    ScannedProductLogSheet(
                        product = stage.product,
                        isLinkedCustomFood = stage.isLinkedCustomFood,
                        fromOpenFoodFacts = stage.fromOpenFoodFacts,
                        selectedMealSlot = uiState.mealSlot,
                        isConfirming = uiState.isConfirming,
                        confirmError = uiState.confirmError,
                        onSelectMealSlot = onSelectMealSlot,
                        onConfirmLog = onConfirmBarcodeLog,
                        onEditNutrition = onEditProductNutrition,
                        onScanLabelInstead = {
                            onSwitchToLabelFallback(
                                stage.product.barcode,
                                stage.product.name,
                                stage.product.brand,
                            )
                        },
                        onDismiss = onResumeScanning,
                    )
                }

                is BarcodeScannerStage.NotFoundFallback -> {
                    NotFoundFallbackModalSheet(
                        stage = stage,
                        onScanLabelInstead = {
                            onSwitchToLabelFallback(
                                stage.barcode,
                                stage.partialMetadata?.name,
                                stage.partialMetadata?.brand,
                            )
                        },
                        onEnterManually = {
                            onOpenManualNutritionEntry(
                                stage.barcode,
                                stage.partialMetadata?.name,
                                stage.partialMetadata?.brand,
                            )
                        },
                        onDismiss = onResumeScanning,
                    )
                }

                is BarcodeScannerStage.LabelReview -> {
                    NutritionLabelReviewSheet(
                        draft = stage.draft,
                        launchMode = uiState.launchMode,
                        selectedMealSlot = uiState.mealSlot,
                        isAiEnabled = uiState.isAiEnabled,
                        isConfirming = uiState.isConfirming,
                        confirmError = uiState.confirmError,
                        onSelectMealSlot = onSelectMealSlot,
                        onRetake = onRetakeLabel,
                        onAdjustCrop = onAdjustLabelCrop,
                        onEnhanceWithAi = onEnhanceWithAi,
                        onOpenSettings = onOpenSettings,
                        onConfirmOrApply = onConfirmOrApplyNutritionLabel,
                        onDismiss = onResumeScanning,
                    )
                }

                else -> Unit
            }
        }
    }

    if (showManualBarcodeDialog) {
        ManualBarcodeEntryDialog(
            errorMessage = uiState.manualBarcodeError,
            onClearError = onClearManualBarcodeError,
            onSubmit = onSubmitManualBarcode,
            onDismiss = {
                onClearManualBarcodeError()
                showManualBarcodeDialog = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ScannerCameraPane(
    uiState: BarcodeScannerUiState,
    hasCameraPermission: Boolean,
    isPermanentlyDenied: Boolean,
    isExpandedTwoPane: Boolean,
    isManualEntryDialogOpen: Boolean,
    recentScansExpanded: Boolean,
    previewOnlyWithoutCamera: Boolean,
    onNavigateBack: () -> Unit,
    onSetScannerMode: (ScannerMode) -> Unit,
    onToggleTorch: () -> Unit,
    onBarcodeDetected: (String) -> Unit,
    onOpenManualBarcode: () -> Unit,
    onToggleRecentScans: () -> Unit,
    onSelectRecentScan: (BarcodeProduct) -> Unit,
    onPickLabelPhoto: () -> Unit,
    onCaptureLabelBitmap: (Bitmap, RectF?) -> Unit,
    onOpenManualNutritionEntry: (barcode: String?, name: String?, brand: String?) -> Unit,
    onDownloadOcrModel: () -> Unit,
    onCancelOcrModelDownload: () -> Unit,
    onClearScannerError: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var cameraBindFailed by remember { mutableStateOf(false) }
    var isCapturingFrame by remember { mutableStateOf(false) }
    var viewfinderSize by remember { mutableStateOf(IntSize.Zero) }
    var currentZoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(1f) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(1100L)
            focusTapOffset = null
        }
    }

    DisposableEffect(boundCamera, lifecycleOwner) {
        val camera = boundCamera
        if (camera == null) {
            currentZoomRatio = 1f
            minZoomRatio = 1f
            maxZoomRatio = 1f
            onDispose {}
        } else {
            val observer = androidx.lifecycle.Observer<androidx.camera.core.ZoomState> { zs ->
                if (zs != null) {
                    currentZoomRatio = zs.zoomRatio
                    minZoomRatio = zs.minZoomRatio
                    maxZoomRatio = zs.maxZoomRatio
                }
            }
            camera.cameraInfo.zoomState.observe(lifecycleOwner, observer)
            onDispose {
                camera.cameraInfo.zoomState.removeObserver(observer)
            }
        }
    }

    val currentOnBarcodeDetected by rememberUpdatedState(onBarcodeDetected)
    val currentOnCaptureBitmap by rememberUpdatedState(onCaptureLabelBitmap)

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdown()
        }
    }

    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val barcodeAnalyzer = remember {
        ZxingCppBarcodeAnalyzer(
            onBarcodeConfirmed = { barcode ->
                mainExecutor.execute {
                    currentOnBarcodeDetected(barcode)
                }
            },
        )
    }

    val shouldAnalyzeBarcode = hasCameraPermission &&
        !cameraBindFailed &&
        !isManualEntryDialogOpen &&
        uiState.scannerMode == ScannerMode.BARCODE &&
        uiState.stage is BarcodeScannerStage.Scanning

    LaunchedEffect(shouldAnalyzeBarcode) {
        barcodeAnalyzer.setPaused(!shouldAnalyzeBarcode)
    }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    LaunchedEffect(hasCameraPermission, previewOnlyWithoutCamera) {
        if (!hasCameraPermission || previewOnlyWithoutCamera) {
            cameraProvider = null
            boundCamera = null
            hasFlashUnit = false
            surfaceRequest = null
            return@LaunchedEffect
        }
        try {
            cameraProvider = ProcessCameraProvider.awaitInstance(context)
            cameraBindFailed = false
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            cameraBindFailed = true
        }
    }

    DisposableEffect(cameraProvider, lifecycleOwner, hasCameraPermission) {
        val provider = cameraProvider
        if (provider == null || !hasCameraPermission) {
            onDispose {}
        } else {
            val preview = CameraXPreview.Builder().build().apply {
                setSurfaceProvider(mainExecutor) { request ->
                    surfaceRequest = request
                }
            }
            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .apply {
                    setAnalyzer(analysisExecutor, barcodeAnalyzer)
                }
            try {
                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis,
                    imageCapture,
                )
                boundCamera = camera
                hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                cameraBindFailed = false
            } catch (_: Exception) {
                cameraBindFailed = true
                boundCamera = null
                hasFlashUnit = false
            }

            onDispose {
                try {
                    provider.unbindAll()
                } catch (_: Exception) {
                }
                boundCamera = null
                hasFlashUnit = false
                surfaceRequest = null
            }
        }
    }

    LaunchedEffect(boundCamera, hasFlashUnit, uiState.torchEnabled) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (hasFlashUnit) {
            try {
                camera.cameraControl.enableTorch(uiState.torchEnabled)
            } catch (_: Exception) {
            }
        }
    }

    val captureLabelFromCamera = {
        if (!isCapturingFrame && uiState.stage !is BarcodeScannerStage.OcrProcessing) {
            isCapturingFrame = true
            imageCapture.takePicture(
                analysisExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val rotationDegrees = image.imageInfo.rotationDegrees
                        var rawBitmap: Bitmap? = null
                        val uprightBitmap = try {
                            val decoded = try {
                                image.toBitmap()
                            } finally {
                                image.close()
                            }
                            rawBitmap = decoded
                            val rotated = rotateBitmapDegrees(decoded, rotationDegrees)
                            if (rotated !== decoded && !decoded.isRecycled) {
                                decoded.recycle()
                            }
                            rotated
                        } catch (_: Throwable) {
                            rawBitmap?.let { bmp ->
                                if (!bmp.isRecycled) {
                                    bmp.recycle()
                                }
                            }
                            mainExecutor.execute {
                                isCapturingFrame = false
                            }
                            return
                        }
                        val vfW = viewfinderSize.width.toFloat()
                        val vfH = viewfinderSize.height.toFloat()
                        val roi = if (vfW > 0f && vfH > 0f) {
                            val reticle = computeReticleRect(vfW, vfH, ScannerMode.NUTRITION_LABEL)
                            mapReticleToNormalizedBitmapRoi(
                                viewfinderWidth = vfW,
                                viewfinderHeight = vfH,
                                reticleLeft = reticle.left,
                                reticleTop = reticle.top,
                                reticleRight = reticle.right,
                                reticleBottom = reticle.bottom,
                                bitmapWidth = uprightBitmap.width,
                                bitmapHeight = uprightBitmap.height,
                                marginFraction = 0.08f,
                            )
                        } else {
                            RectF(0.06f, 0.12f, 0.94f, 0.88f)
                        }
                        mainExecutor.execute {
                            isCapturingFrame = false
                            currentOnCaptureBitmap(uprightBitmap, roi)
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        mainExecutor.execute {
                            isCapturingFrame = false
                        }
                    }
                },
            )
        }
    }

    val darkCameraBackdrop = MaterialTheme.colorScheme.scrim

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(darkCameraBackdrop),
    ) {
        when {
            !hasCameraPermission -> {
                CameraPermissionFallbackCard(
                    isPermanentlyDenied = isPermanentlyDenied,
                    launchMode = uiState.launchMode,
                    onRequestPermission = onRequestCameraPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onEnterManualBarcode = onOpenManualBarcode,
                    onPickLabelPhoto = onPickLabelPhoto,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 72.dp),
                )
            }

            cameraBindFailed -> {
                CameraUnavailableFallbackCard(
                    launchMode = uiState.launchMode,
                    onEnterManualBarcode = onOpenManualBarcode,
                    onPickLabelPhoto = onPickLabelPhoto,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 72.dp),
                )
            }

            else -> {
                val currentSurfaceRequest = surfaceRequest
                if (currentSurfaceRequest != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { viewfinderSize = it }
                            .pointerInput(boundCamera, viewfinderSize) {
                                detectTapGestures { offset ->
                                    val camera = boundCamera ?: return@detectTapGestures
                                    val vfW = viewfinderSize.width.toFloat()
                                    val vfH = viewfinderSize.height.toFloat()
                                    if (vfW <= 0f || vfH <= 0f) return@detectTapGestures
                                    focusTapOffset = offset
                                    runCatching {
                                        val factory = SurfaceOrientedMeteringPointFactory(vfW, vfH)
                                        val point = factory.createPoint(offset.x, offset.y)
                                        val action = FocusMeteringAction.Builder(
                                            point,
                                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
                                        )
                                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                            .build()
                                        camera.cameraControl.startFocusAndMetering(action)
                                    }
                                }
                            }
                            .pointerInput(boundCamera, minZoomRatio, maxZoomRatio) {
                                detectTransformGestures { _, _, zoom, _ ->
                                    val camera = boundCamera ?: return@detectTransformGestures
                                    if (zoom != 1f && maxZoomRatio > minZoomRatio) {
                                        val nextZoom = (currentZoomRatio * zoom)
                                            .coerceIn(minZoomRatio, maxZoomRatio)
                                        runCatching { camera.cameraControl.setZoomRatio(nextZoom) }
                                    }
                                }
                            },
                    ) {
                        CameraXViewfinder(
                            surfaceRequest = currentSurfaceRequest,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                // Spring-morphing scanning reticle overlay
                ScanningReticleOverlay(
                    mode = uiState.scannerMode,
                    scrimColor = darkCameraBackdrop,
                    frameColor = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxSize(),
                )

                // Tap-to-focus visual ring
                val activeFocusTap = focusTapOffset
                if (activeFocusTap != null) {
                    val focusRingColor = MaterialTheme.colorScheme.primaryContainer
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            color = focusRingColor,
                            radius = 28.dp.toPx(),
                            center = activeFocusTap,
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                    }
                }
            }
        }

        // Top gradient scrim for system bar & overlay icon legibility
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .align(Alignment.TopCenter)
                .graphicsLayer { alpha = 0.72f }
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            darkCameraBackdrop,
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        // Bottom gradient scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .align(Alignment.BottomCenter)
                .graphicsLayer { alpha = 0.82f }
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            darkCameraBackdrop,
                        ),
                    ),
                ),
        )

        // Top bar
        ScannerTopOverlayBar(
            launchMode = uiState.launchMode,
            scannerMode = uiState.scannerMode,
            showTorch = hasCameraPermission && hasFlashUnit && !cameraBindFailed,
            torchEnabled = uiState.torchEnabled,
            onNavigateBack = onNavigateBack,
            onToggleTorch = onToggleTorch,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )

        // Bottom chrome: error pill, inline OCR download card, recent scans strip, shutter / controls, mode toggle
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(
                visible = uiState.scannerError != null,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                Surface(
                    onClick = onClearScannerError,
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.widthIn(max = 420.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_warning),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .size(18.dp)
                                .semantics { hideFromAccessibility() },
                        )
                        Text(
                            text = uiState.scannerError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
            }

            if (hasCameraPermission && !cameraBindFailed) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.scannerMode == ScannerMode.BARCODE) {
                                    R.string.barcode_hint_barcode
                                } else {
                                    R.string.barcode_hint_label
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }

                    if (uiState.scannerMode == ScannerMode.NUTRITION_LABEL && maxZoomRatio >= 2.0f) {
                        val isZoomed2x = currentZoomRatio >= 1.6f
                        val zoomToggleColors = ToggleButtonDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        ) {
                            ToggleButton(
                                checked = !isZoomed2x,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        runCatching { boundCamera?.cameraControl?.setZoomRatio(1.0f) }
                                    }
                                },
                                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                colors = zoomToggleColors,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { role = Role.RadioButton },
                            ) {
                                Text(
                                    text = stringResource(R.string.barcode_zoom_1x),
                                    style = DataNumeralSmallStyle,
                                    maxLines = 1,
                                )
                            }
                            ToggleButton(
                                checked = isZoomed2x,
                                onCheckedChange = { checked ->
                                    if (checked) {
                                        runCatching {
                                            boundCamera?.cameraControl?.setZoomRatio(
                                                2.0f.coerceIn(minZoomRatio, maxZoomRatio),
                                            )
                                        }
                                    }
                                },
                                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                colors = zoomToggleColors,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .semantics { role = Role.RadioButton },
                            ) {
                                Text(
                                    text = stringResource(R.string.barcode_zoom_2x),
                                    style = DataNumeralSmallStyle,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Inline OCR pack download card when in NUTRITION_LABEL mode and pack not ready
            if (!isExpandedTwoPane &&
                uiState.scannerMode == ScannerMode.NUTRITION_LABEL &&
                uiState.ocrModelState !is OcrModelState.Ready
            ) {
                OcrPackDownloadCard(
                    ocrModelState = uiState.ocrModelState,
                    onDownload = onDownloadOcrModel,
                    onCancel = onCancelOcrModelDownload,
                    modifier = Modifier.widthIn(max = 420.dp),
                )
            }

            // Recent scans expandable strip in BARCODE mode (compact/medium)
            if (!isExpandedTwoPane &&
                uiState.scannerMode == ScannerMode.BARCODE &&
                uiState.recentScans.isNotEmpty()
            ) {
                RecentScansStrip(
                    recentScans = uiState.recentScans,
                    expanded = recentScansExpanded,
                    onToggleExpanded = onToggleRecentScans,
                    onSelectRecentScan = onSelectRecentScan,
                    modifier = Modifier.widthIn(max = 460.dp),
                )
            }

            // Action row (shutter / manual / photo picker)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (uiState.scannerMode == ScannerMode.BARCODE) {
                    FilledTonalButton(
                        onClick = onOpenManualBarcode,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyboard),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.barcode_fallback_manual_cta),
                            style = ButtonDefaults.textStyleFor(ButtonDefaults.MinHeight),
                        )
                    }
                } else {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            TooltipAnchorPosition.Above,
                        ),
                        tooltip = {
                            PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                Text(stringResource(R.string.barcode_pick_photo_cd))
                            }
                        },
                        state = rememberTooltipState(),
                    ) {
                        FilledTonalIconButton(
                            onClick = onPickLabelPhoto,
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_photo_library),
                                contentDescription = stringResource(R.string.barcode_pick_photo_cd),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(24.dp))

                    val captureLabelCd = stringResource(R.string.barcode_capture_label_cd)
                    val shutterEnabled = hasCameraPermission &&
                        !cameraBindFailed &&
                        !isCapturingFrame &&
                        uiState.stage !is BarcodeScannerStage.OcrProcessing &&
                        (uiState.ocrModelState is OcrModelState.Ready || uiState.isAiEnabled)

                    Surface(
                        onClick = captureLabelFromCamera,
                        enabled = shutterEnabled,
                        shape = CircleShape,
                        color = if (shutterEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        border = BorderStroke(
                            width = 3.dp,
                            color = if (shutterEnabled) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                        modifier = Modifier
                            .size(72.dp)
                            .semantics {
                                role = Role.Button
                                contentDescription = captureLabelCd
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_document_scanner),
                                contentDescription = null,
                                tint = if (shutterEnabled) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .size(28.dp)
                                    .semantics { hideFromAccessibility() },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(24.dp))

                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            TooltipAnchorPosition.Above,
                        ),
                        tooltip = {
                            PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                Text(stringResource(R.string.barcode_enter_manually_cta))
                            }
                        },
                        state = rememberTooltipState(),
                    ) {
                        FilledTonalIconButton(
                            onClick = { onOpenManualNutritionEntry(null, null, null) },
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_edit),
                                contentDescription = stringResource(R.string.barcode_enter_manually_cta),
                            )
                        }
                    }
                }
            }

            // Connected mode switch (Barcode | Nutrition label)
            if (uiState.launchMode != ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
                ScannerModeToggleGroup(
                    selectedMode = uiState.scannerMode,
                    onSelectMode = onSetScannerMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScannerTopOverlayBar(
    launchMode: ScannerLaunchMode,
    scannerMode: ScannerMode,
    showTorch: Boolean,
    torchEnabled: Boolean,
    onNavigateBack: () -> Unit,
    onToggleTorch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                TooltipAnchorPosition.Below,
            ),
            tooltip = {
                PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                    Text(stringResource(R.string.barcode_close_cd))
                }
            },
            state = rememberTooltipState(),
        ) {
            FilledTonalIconButton(
                onClick = onNavigateBack,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.barcode_close_cd),
                )
            }
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = stringResource(
                    if (launchMode == ScannerLaunchMode.RETURN_NUTRITION_LABEL ||
                        scannerMode == ScannerMode.NUTRITION_LABEL
                    ) {
                        R.string.barcode_mode_label
                    } else {
                        R.string.barcode_scanner_title
                    },
                ),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }

        if (showTorch) {
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                    TooltipAnchorPosition.Below,
                ),
                tooltip = {
                    PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                        Text(
                            stringResource(
                                if (torchEnabled) R.string.barcode_torch_on_cd else R.string.barcode_torch_off_cd,
                            ),
                        )
                    }
                },
                state = rememberTooltipState(),
            ) {
                IconToggleButton(
                    checked = torchEnabled,
                    onCheckedChange = { onToggleTorch() },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    colors = IconButtonDefaults.filledTonalIconToggleButtonColors(),
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (torchEnabled) R.drawable.ic_flash_on else R.drawable.ic_flash_off,
                        ),
                        contentDescription = stringResource(
                            if (torchEnabled) R.string.barcode_torch_on_cd else R.string.barcode_torch_off_cd,
                        ),
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.size(48.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScannerModeToggleGroup(
    selectedMode: ScannerMode,
    onSelectMode: (ScannerMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        ToggleButton(
            checked = selectedMode == ScannerMode.BARCODE,
            onCheckedChange = { if (it) onSelectMode(ScannerMode.BARCODE) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .semantics { role = Role.RadioButton },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_barcode_scanner),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.barcode_mode_barcode),
                style = if (selectedMode == ScannerMode.BARCODE) {
                    MaterialTheme.typography.labelLargeEmphasized
                } else {
                    MaterialTheme.typography.labelLarge
                },
                maxLines = 1,
                softWrap = false,
            )
        }

        ToggleButton(
            checked = selectedMode == ScannerMode.NUTRITION_LABEL,
            onCheckedChange = { if (it) onSelectMode(ScannerMode.NUTRITION_LABEL) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .semantics { role = Role.RadioButton },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_document_scanner),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.barcode_mode_label),
                style = if (selectedMode == ScannerMode.NUTRITION_LABEL) {
                    MaterialTheme.typography.labelLargeEmphasized
                } else {
                    MaterialTheme.typography.labelLarge
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScanningReticleOverlay(
    mode: ScannerMode,
    scrimColor: Color,
    frameColor: Color,
    modifier: Modifier = Modifier,
) {
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val aspectRatioState = animateFloatAsState(
        targetValue = if (mode == ScannerMode.BARCODE) 16f / 9f else 3f / 4f,
        animationSpec = spatialSpec,
        label = "reticle_aspect_ratio",
    )
    val widthFractionState = animateFloatAsState(
        targetValue = if (mode == ScannerMode.BARCODE) 0.78f else 0.74f,
        animationSpec = spatialSpec,
        label = "reticle_width_fraction",
    )
    val cdText = stringResource(
        if (mode == ScannerMode.BARCODE) {
            R.string.barcode_reticle_barcode_cd
        } else {
            R.string.barcode_reticle_label_cd
        },
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithCache {
                val cornerPx = 22.dp.toPx()
                val strokePx = 3.dp.toPx()
                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                onDrawBehind {
                    val aspect = aspectRatioState.value.coerceAtLeast(0.5f)
                    val maxWidth = size.width * widthFractionState.value
                    val maxHeight = size.height * 0.50f
                    val targetWidth = min(maxWidth, maxHeight * aspect)
                    val targetHeight = targetWidth / aspect
                    val left = (size.width - targetWidth) / 2f
                    val top = (size.height - targetHeight) / 2f - size.height * 0.04f

                    drawRect(color = scrimColor, alpha = 0.42f)
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(targetWidth, targetHeight),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        blendMode = BlendMode.Clear,
                    )
                    drawRoundRect(
                        color = frameColor,
                        topLeft = Offset(left, top),
                        size = Size(targetWidth, targetHeight),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = stroke,
                    )
                }
            }
            .semantics {
                contentDescription = cdText
            },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OcrPackDownloadCard(
    ocrModelState: OcrModelState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_download),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(20.dp)
                        .semantics { hideFromAccessibility() },
                )
                Text(
                    text = stringResource(R.string.barcode_ocr_pack_title),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
            }

            when (ocrModelState) {
                OcrModelState.NotDownloaded -> {
                    Text(
                        text = stringResource(R.string.barcode_ocr_pack_not_downloaded),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onDownload,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_download),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.barcode_ocr_pack_download_cta))
                    }
                }

                is OcrModelState.Downloading -> {
                    val mb = ocrModelState.bytesRead / (1024.0 * 1024.0)
                    val label = if (ocrModelState.totalBytes != null && ocrModelState.totalBytes > 0L) {
                        stringResource(
                            R.string.barcode_ocr_pack_downloading,
                            (ocrModelState.progressFraction * 100f).roundToInt(),
                        )
                    } else {
                        stringResource(R.string.barcode_ocr_pack_downloading_bytes, mb)
                    }
                    Text(
                        text = label,
                        style = DataNumeralSmallStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (ocrModelState.totalBytes != null && ocrModelState.totalBytes > 0L) {
                        LinearWavyProgressIndicator(
                            progress = { ocrModelState.progressFraction.coerceIn(0f, 1f) },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearWavyProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.barcode_ocr_pack_cancel_cta))
                    }
                }

                is OcrModelState.Error -> {
                    Text(
                        text = ocrModelState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    FilledTonalButton(
                        onClick = onDownload,
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.barcode_ocr_pack_retry_cta))
                    }
                }

                is OcrModelState.Ready -> Unit
            }
        }
    }
}

@Composable
private fun RecentScansStrip(
    recentScans: List<BarcodeProduct>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectRecentScan: (BarcodeProduct) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClick = onToggleExpanded)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_history),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .semantics { hideFromAccessibility() },
                    )
                    Text(
                        text = stringResource(R.string.barcode_recent_scans_title, recentScans.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_keyboard_arrow_down),
                    contentDescription = stringResource(R.string.barcode_recent_scans_toggle_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                    shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 4.dp),
                ) {
                    items(
                        items = recentScans,
                        key = { it.barcode },
                        contentType = { "recent_scan_chip" },
                    ) { product ->
                        Surface(
                            onClick = { onSelectRecentScan(product) },
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            modifier = Modifier
                                .widthIn(min = 140.dp, max = 210.dp)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = product.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${product.kcalPer100g.roundToInt()} kcal / 100g",
                                    style = DataNumeralSmallStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CameraPermissionFallbackCard(
    isPermanentlyDenied: Boolean,
    launchMode: ScannerLaunchMode,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onEnterManualBarcode: () -> Unit,
    onPickLabelPhoto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.widthIn(max = 400.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_photo_camera),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(28.dp)
                    .semantics { hideFromAccessibility() },
            )
            Text(
                text = stringResource(R.string.barcode_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(
                    if (isPermanentlyDenied) {
                        R.string.barcode_permission_permanently_denied
                    } else {
                        R.string.barcode_permission_rationale
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val buttonHeight = ButtonDefaults.MinHeight
            Button(
                onClick = if (isPermanentlyDenied) onOpenAppSettings else onRequestPermission,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(
                        if (isPermanentlyDenied) {
                            R.string.barcode_permission_settings_cta
                        } else {
                            R.string.barcode_permission_allow_cta
                        },
                    ),
                )
            }

            if (launchMode != ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
                FilledTonalButton(
                    onClick = onEnterManualBarcode,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyboard),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.barcode_fallback_manual_cta))
                }
            }

            OutlinedButton(
                onClick = onPickLabelPhoto,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_photo_library),
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.barcode_fallback_pick_photo_cta))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CameraUnavailableFallbackCard(
    launchMode: ScannerLaunchMode,
    onEnterManualBarcode: () -> Unit,
    onPickLabelPhoto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.widthIn(max = 400.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.barcode_camera_unavailable_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = stringResource(R.string.barcode_camera_unavailable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val buttonHeight = ButtonDefaults.MinHeight
            if (launchMode != ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
                FilledTonalButton(
                    onClick = onEnterManualBarcode,
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.barcode_fallback_manual_cta))
                }
            }
            OutlinedButton(
                onClick = onPickLabelPhoto,
                shapes = ButtonDefaults.shapesFor(buttonHeight),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.barcode_fallback_pick_photo_cta))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ScannerBusyOverlay(
    stage: BarcodeScannerStage,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = 0.45f }
                .background(MaterialTheme.colorScheme.scrim),
        )
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(24.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ContainedLoadingIndicator()
                Text(
                    text = when (stage) {
                        is BarcodeScannerStage.LookingUp -> stringResource(
                            R.string.barcode_looking_up,
                            BarcodeNormalizer.formatForDisplay(stage.barcode),
                        )
                        BarcodeScannerStage.OcrProcessing -> stringResource(
                            R.string.barcode_processing_label,
                        )
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotFoundFallbackModalSheet(
    stage: BarcodeScannerStage.NotFoundFallback,
    onScanLabelInstead: () -> Unit,
    onEnterManually: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        NotFoundFallbackContent(
            stage = stage,
            onScanLabelInstead = onScanLabelInstead,
            onEnterManually = onEnterManually,
            onDismiss = onDismiss,
            modifier = Modifier.navigationBarsPadding(),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NotFoundFallbackContent(
    stage: BarcodeScannerStage.NotFoundFallback,
    onScanLabelInstead: () -> Unit,
    onEnterManually: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formattedBarcode = remember(stage.barcode) {
        BarcodeNormalizer.formatForDisplay(stage.barcode)
    }
    val bodyMessage = if (stage.partialMetadata != null) {
        stringResource(R.string.barcode_partial_metadata_body, stage.partialMetadata.name)
    } else {
        when (stage.reason) {
            BarcodeMissReason.OFFLINE -> stringResource(R.string.barcode_not_found_offline_body, formattedBarcode)
            BarcodeMissReason.ONLINE_LOOKUP_DISABLED -> stringResource(
                R.string.barcode_not_found_disabled_body,
                formattedBarcode,
            )
            BarcodeMissReason.RATE_LIMITED -> stringResource(R.string.barcode_not_found_rate_limited_body)
            BarcodeMissReason.NETWORK_ERROR -> stringResource(
                R.string.barcode_not_found_network_error_body,
                formattedBarcode,
            )
            BarcodeMissReason.NOT_IN_DATABASE -> stringResource(R.string.barcode_not_found_body, formattedBarcode)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = formattedBarcode,
                style = DataNumeralSmallStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Text(
            text = stringResource(R.string.barcode_not_found_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Text(
            text = bodyMessage,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val primaryHeight = ButtonDefaults.MediumContainerHeight
        Button(
            onClick = onScanLabelInstead,
            shapes = ButtonDefaults.shapesFor(primaryHeight),
            contentPadding = ButtonDefaults.contentPaddingFor(primaryHeight),
            modifier = Modifier
                .fillMaxWidth()
                .height(primaryHeight),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_document_scanner),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.iconSizeFor(primaryHeight)),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.barcode_scan_label_instead),
                style = ButtonDefaults.textStyleFor(primaryHeight),
            )
        }

        val secondaryHeight = ButtonDefaults.MinHeight
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = onEnterManually,
                shapes = ButtonDefaults.shapesFor(secondaryHeight),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.barcode_enter_manually_cta))
            }
            OutlinedButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapesFor(secondaryHeight),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.barcode_scan_another_cta))
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpandedScannerSupportingPane(
    uiState: BarcodeScannerUiState,
    onOpenManualBarcode: () -> Unit,
    onPickLabelPhoto: () -> Unit,
    onSelectRecentScan: (BarcodeProduct) -> Unit,
    onDownloadOcrModel: () -> Unit,
    onCancelOcrModelDownload: () -> Unit,
    onSelectMealSlot: (com.kcalio.app.domain.model.MealSlot) -> Unit,
    onConfirmBarcodeLog: (
        mealSlot: com.kcalio.app.domain.model.MealSlot,
        grams: Double,
        saveToMyFoods: Boolean,
        portionQuantity: Double?,
        portionUnit: String?,
        notes: String,
    ) -> Unit,
    onEditProductNutrition: () -> Unit,
    onSwitchToLabelFallback: (barcode: String?, name: String?, brand: String?) -> Unit,
    onOpenManualNutritionEntry: (barcode: String?, name: String?, brand: String?) -> Unit,
    onRetakeLabel: () -> Unit,
    onAdjustLabelCrop: () -> Unit = {},
    onEnhanceWithAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmOrApplyNutritionLabel: (
        name: String,
        brand: String,
        basis: com.kcalio.app.domain.model.NutritionLabelBasis,
        kcal: Double,
        proteinG: Double,
        carbsG: Double,
        fatG: Double,
        servingQuantity: Double?,
        servingUnit: String?,
        servingGrams: Double?,
        mealSlot: com.kcalio.app.domain.model.MealSlot,
        notes: String,
        barcode: String?,
    ) -> Unit,
    onResumeScanning: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        when (val stage = uiState.stage) {
            is BarcodeScannerStage.ProductFound -> {
                ScannedProductLogContent(
                    product = stage.product,
                    isLinkedCustomFood = stage.isLinkedCustomFood,
                    fromOpenFoodFacts = stage.fromOpenFoodFacts,
                    selectedMealSlot = uiState.mealSlot,
                    isConfirming = uiState.isConfirming,
                    confirmError = uiState.confirmError,
                    onSelectMealSlot = onSelectMealSlot,
                    onConfirmLog = onConfirmBarcodeLog,
                    onEditNutrition = onEditProductNutrition,
                    onScanLabelInstead = {
                        onSwitchToLabelFallback(
                            stage.product.barcode,
                            stage.product.name,
                            stage.product.brand,
                        )
                    },
                    onDismiss = onResumeScanning,
                    cancelButtonLabel = stringResource(R.string.barcode_scan_another_cta),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                )
            }

            is BarcodeScannerStage.LabelReview -> {
                NutritionLabelReviewContent(
                    draft = stage.draft,
                    launchMode = uiState.launchMode,
                    selectedMealSlot = uiState.mealSlot,
                    isAiEnabled = uiState.isAiEnabled,
                    isConfirming = uiState.isConfirming,
                    confirmError = uiState.confirmError,
                    onSelectMealSlot = onSelectMealSlot,
                    onRetake = onRetakeLabel,
                    onAdjustCrop = onAdjustLabelCrop,
                    onEnhanceWithAi = onEnhanceWithAi,
                    onOpenSettings = onOpenSettings,
                    onConfirmOrApply = onConfirmOrApplyNutritionLabel,
                    onDismiss = onResumeScanning,
                    cancelButtonLabel = stringResource(R.string.barcode_scan_another_cta),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                )
            }

            is BarcodeScannerStage.LabelCrop -> Unit

            is BarcodeScannerStage.NotFoundFallback -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 16.dp),
                ) {
                    NotFoundFallbackContent(
                        stage = stage,
                        onScanLabelInstead = {
                            onSwitchToLabelFallback(
                                stage.barcode,
                                stage.partialMetadata?.name,
                                stage.partialMetadata?.brand,
                            )
                        },
                        onEnterManually = {
                            onOpenManualNutritionEntry(
                                stage.barcode,
                                stage.partialMetadata?.name,
                                stage.partialMetadata?.brand,
                            )
                        },
                        onDismiss = onResumeScanning,
                    )
                }
            }

            is BarcodeScannerStage.LookingUp,
            BarcodeScannerStage.OcrProcessing -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        ContainedLoadingIndicator()
                        Text(
                            text = when (stage) {
                                is BarcodeScannerStage.LookingUp -> stringResource(
                                    R.string.barcode_looking_up,
                                    BarcodeNormalizer.formatForDisplay(stage.barcode),
                                )
                                BarcodeScannerStage.OcrProcessing -> stringResource(
                                    R.string.barcode_processing_label,
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            BarcodeScannerStage.Scanning -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (uiState.scannerMode == ScannerMode.NUTRITION_LABEL &&
                        uiState.ocrModelState !is OcrModelState.Ready
                    ) {
                        OcrPackDownloadCard(
                            ocrModelState = uiState.ocrModelState,
                            onDownload = onDownloadOcrModel,
                            onCancel = onCancelOcrModelDownload,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (uiState.launchMode != ScannerLaunchMode.RETURN_NUTRITION_LABEL) {
                            FilledTonalButton(
                                onClick = onOpenManualBarcode,
                                shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_keyboard),
                                    contentDescription = null,
                                    modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.barcode_fallback_manual_cta),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onPickLabelPhoto,
                            shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_photo_library),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.iconSizeFor(ButtonDefaults.MinHeight)),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.barcode_fallback_pick_photo_cta),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.barcode_recent_scans_title, uiState.recentScans.size),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )

                    if (uiState.recentScans.isEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.barcode_recent_scans_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    } else {
                        val listColors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                        ) {
                            itemsIndexed(
                                items = uiState.recentScans,
                                key = { _, item -> item.barcode },
                                contentType = { _, _ -> "expanded_recent_scan" },
                            ) { index, product ->
                                SegmentedListItem(
                                    onClick = { onSelectRecentScan(product) },
                                    shapes = ListItemDefaults.segmentedShapes(
                                        index = index,
                                        count = uiState.recentScans.size,
                                    ),
                                    colors = listColors,
                                    supportingContent = {
                                        Text(
                                            text = listOfNotNull(
                                                product.brand.takeIf { it.isNotBlank() },
                                                BarcodeNormalizer.formatForDisplay(product.barcode),
                                            ).joinToString(" · "),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailingContent = {
                                        Text(
                                            text = "${product.kcalPer100g.roundToInt()} kcal",
                                            style = DataNumeralSmallStyle,
                                        )
                                    },
                                ) {
                                    Text(
                                        text = product.name,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ManualBarcodeEntryDialog(
    errorMessage: String?,
    onClearError: () -> Unit,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val barcodeState = rememberTextFieldState()
    val localInvalidMsg = stringResource(R.string.barcode_manual_invalid_error)
    var localError by rememberSaveable { mutableStateOf<String?>(null) }
    val displayError = localError ?: errorMessage

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.barcode_manual_dialog_title),
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.barcode_manual_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextField(
                    state = barcodeState,
                    label = { Text(stringResource(R.string.barcode_manual_input_label)) },
                    placeholder = { Text(stringResource(R.string.barcode_manual_input_placeholder)) },
                    textStyle = DataNumeralMediumStyle,
                    isError = displayError != null,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    shape = TextFieldDefaults.roundedShape,
                    colors = TextFieldDefaults.tonalColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (displayError != null) {
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.portion_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val raw = barcodeState.text.toString()
                    if (BarcodeNormalizer.normalize(raw) == null) {
                        localError = localInvalidMsg
                    } else {
                        localError = null
                        onClearError()
                        onSubmit(raw)
                    }
                },
                shapes = ButtonDefaults.shapesFor(ButtonDefaults.MinHeight),
            ) {
                Text(stringResource(R.string.barcode_manual_lookup_cta))
            }
        },
    )
}

private fun computeReticleRect(
    viewfinderWidth: Float,
    viewfinderHeight: Float,
    mode: ScannerMode,
): RectF {
    val aspect = if (mode == ScannerMode.BARCODE) 16f / 9f else 3f / 4f
    val widthFraction = if (mode == ScannerMode.BARCODE) 0.78f else 0.74f
    val maxWidth = viewfinderWidth * widthFraction
    val maxHeight = viewfinderHeight * 0.50f
    val targetWidth = min(maxWidth, maxHeight * aspect)
    val targetHeight = targetWidth / aspect
    val left = (viewfinderWidth - targetWidth) / 2f
    val top = (viewfinderHeight - targetHeight) / 2f - viewfinderHeight * 0.04f
    return RectF(left, top, left + targetWidth, top + targetHeight)
}

private fun rotateBitmapDegrees(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
    if (rotationDegrees == 0) return bitmap
    val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Preview(name = "Scanner Compact Light", widthDp = 412, heightDp = 892, showBackground = true)
@Preview(name = "Scanner Expanded Dark", widthDp = 960, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun BarcodeScannerScreenPreview() {
    KcalioTheme(dynamicColor = false) {
        BarcodeScannerScreenContent(
            uiState = BarcodeScannerUiState(
                scannerMode = ScannerMode.BARCODE,
                recentScans = listOf(
                    BarcodeProduct(
                        barcode = "0049000042566",
                        name = "Greek Yogurt Plain 2%",
                        brand = "Fage",
                        kcalPer100g = 73.0,
                        proteinPer100g = 9.0,
                        carbsPer100g = 3.6,
                        fatPer100g = 2.0,
                        source = BarcodeProductSource.OPEN_FOOD_FACTS,
                    ),
                ),
            ),
            onNavigateBack = {},
            onOpenSettings = {},
            onSetScannerMode = {},
            onToggleTorch = {},
            onBarcodeDetected = {},
            onSubmitManualBarcode = {},
            onClearManualBarcodeError = {},
            onClearScannerError = {},
            onSelectRecentScan = {},
            onDownloadOcrModel = {},
            onCancelOcrModelDownload = {},
            onProcessLabelBitmap = { _, _ -> },
            onProcessLabelPhotoUri = {},
            onSelectMealSlot = {},
            onConfirmBarcodeLog = { _, _, _, _, _, _ -> },
            onEditProductNutrition = {},
            onSwitchToLabelFallback = { _, _, _ -> },
            onOpenManualNutritionEntry = { _, _, _ -> },
            onRetakeLabel = {},
            onEnhanceWithAi = {},
            onConfirmOrApplyNutritionLabel = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
            onResumeScanning = {},
            previewOnlyWithoutCamera = true,
        )
    }
}
