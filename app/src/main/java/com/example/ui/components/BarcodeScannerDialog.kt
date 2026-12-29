package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import android.util.Size
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.BarcodeCandidate
import com.example.util.BarcodeStabilizer
import com.example.util.BarcodeValidationResult
import com.example.util.BarcodeValidator
import com.example.util.NormalizedRect
import com.example.util.StabilizerConfig
import com.example.util.StabilizerOutput
import com.example.util.StabilizerState
import com.example.viewmodel.BarcodeScanFeedback
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

@Composable
fun BarcodeScannerDialog(
    title: String,
    subtitle: String = "Fit the entire barcode inside the frame",
    continuousMode: Boolean = false,
    cartSummaryText: String? = null,
    onBarcodeScanned: (String) -> BarcodeScanFeedback?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }

    // Camera lifecycle & hardware controls
    var isCameraActive by remember { mutableStateOf(true) }
    var isPaused by remember { mutableStateOf(false) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var canSwitchCamera by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(1f) }
    var focusPulseKey by remember { mutableIntStateOf(0) }
    var lastTapPoint by remember { mutableStateOf<Offset?>(null) }

    // Stabilizer & scan status
    val stabilizer = remember {
        BarcodeStabilizer(
            StabilizerConfig(
                requiredConsecutiveHits = 3,
                maxFrameGapMs = 700L,
                sameBarcodeCooldownMs = 1350L,
                differentBarcodeMinIntervalMs = 0L,
                emptyFramesBeforeReset = 2,
                scanningFrame = NormalizedRect(
                    left = 0.08f,
                    top = 0.23f,
                    right = 0.92f,
                    bottom = 0.55f
                ),
                minContainedRatio = 0.85f,
                minBarcodeWidthRatio = 0.12f
            )
        )
    }
    var stabilizerState by remember { mutableStateOf<StabilizerState>(StabilizerState.Scanning) }
    var manualBarcode by remember { mutableStateOf("") }
    var lastFeedback by remember { mutableStateOf<BarcodeScanFeedback?>(null) }
    var feedbackSeq by remember { mutableIntStateOf(0) }
    var confirmFlashActive by remember { mutableStateOf(false) }
    var sessionScansCount by remember { mutableIntStateOf(0) }
    var singleScanClosing by remember { mutableStateOf(false) }

    // Always clean up stabilizer state when dialog leaves composition
    DisposableEffect(Unit) {
        onDispose { stabilizer.resetAll() }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionRequested = true
        if (granted) {
            isCameraActive = true
            isPaused = false
            stabilizer.start()
            stabilizerState = StabilizerState.Scanning
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Brief visual confirmation burst so continuous scanning feels snappy and returns to ready immediately
    LaunchedEffect(feedbackSeq) {
        if (feedbackSeq > 0) {
            confirmFlashActive = true
            delay(420L)
            confirmFlashActive = false
            if (singleScanClosing) {
                onDismiss()
            }
        }
    }

    // Clear tap-to-focus reticle indicator after 900ms
    LaunchedEffect(focusPulseKey) {
        if (focusPulseKey > 0) {
            delay(900L)
            lastTapPoint = null
        }
    }

    fun triggerCenterFocus() {
        val cam = boundCamera ?: return
        val pv = previewViewRef ?: return
        try {
            val factory = pv.meteringPointFactory
            val centerPoint = factory.createPoint(pv.width / 2f, pv.height / 2f)
            val action = FocusMeteringAction.Builder(
                centerPoint,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
            )
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            cam.cameraControl.startFocusAndMetering(action)
        } catch (e: Exception) {
            Log.d("BarcodeScanner", "Center focus metering unavailable", e)
        }
    }

    fun triggerTapFocus(offset: Offset) {
        val cam = boundCamera ?: return
        val pv = previewViewRef ?: return
        lastTapPoint = offset
        focusPulseKey += 1
        try {
            val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
            )
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            cam.cameraControl.startFocusAndMetering(action)
        } catch (e: Exception) {
            Log.d("BarcodeScanner", "Tap focus metering unavailable", e)
        }
    }

    fun cycleZoom() {
        val cam = boundCamera ?: return
        if (maxZoomRatio <= 1.1f) return
        val next = when {
            zoomRatio < 1.3f && maxZoomRatio >= 1.5f -> 1.5f
            zoomRatio < 1.8f && maxZoomRatio >= 2.0f -> 2.0f
            else -> 1.0f
        }.coerceAtMost(maxZoomRatio)
        zoomRatio = next
        cam.cameraControl.setZoomRatio(next)
    }

    fun processConfirmedBarcode(code: String, formatLabel: String, fromManual: Boolean) {
        try {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val feedback = onBarcodeScanned(code)
            if (feedback != null) {
                lastFeedback = feedback
                if (feedback.isSuccess) {
                    sessionScansCount += 1
                }
            } else {
                lastFeedback = BarcodeScanFeedback(true, "Confirmed $formatLabel: $code", code)
                sessionScansCount += 1
            }
            feedbackSeq += 1
            if (fromManual) {
                manualBarcode = ""
            }
            if (!continuousMode && !singleScanClosing) {
                singleScanClosing = true
            }
        } finally {
            stabilizer.finishProcessing()
        }
    }

    fun submitManualBarcode(raw: String) {
        when (val validation = BarcodeValidator.validateManualEntry(raw)) {
            is BarcodeValidationResult.Invalid -> {
                lastFeedback = BarcodeScanFeedback(false, validation.reason, raw.trim())
                feedbackSeq += 1
            }
            is BarcodeValidationResult.Valid -> {
                if (!stabilizer.tryBeginManualProcessing()) return
                stabilizer.recordManualConfirmation(validation.normalized, System.currentTimeMillis())
                processConfirmedBarcode(validation.normalized, validation.formatLabel, fromManual = true)
            }
        }
    }

    fun pauseScanner() {
        isPaused = true
        stabilizer.pause()
        stabilizerState = StabilizerState.Paused
    }

    fun resumeScanner() {
        if (!isCameraActive) {
            isCameraActive = true
            cameraError = null
        }
        isPaused = false
        stabilizer.start()
        stabilizerState = StabilizerState.Scanning
        triggerCenterFocus()
    }

    fun stopScanner() {
        isCameraActive = false
        isPaused = false
        torchEnabled = false
        boundCamera = null
        hasFlashUnit = false
        stabilizer.stop()
        stabilizerState = StabilizerState.Idle
    }

    fun startScanner() {
        cameraError = null
        isCameraActive = true
        isPaused = false
        stabilizer.start()
        stabilizerState = StabilizerState.Scanning
    }

    // Animated laser sweep while actively scanning
    val infiniteTransition = rememberInfiniteTransition(label = "laser")
    val laserProgress by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laserProgress"
    )

    val frameAccentColor = when {
        confirmFlashActive && lastFeedback?.isSuccess == true -> StatusSuccess
        confirmFlashActive && lastFeedback?.isSuccess == false -> StatusDanger
        stabilizerState is StabilizerState.Stabilizing -> StatusWarning
        stabilizerState is StabilizerState.Guidance && (stabilizerState as StabilizerState.Guidance).isError -> StatusDanger
        stabilizerState is StabilizerState.Guidance -> StatusWarning
        stabilizerState is StabilizerState.Paused -> Color(0xFF94A3B8)
        stabilizerState is StabilizerState.Idle -> Color(0xFF64748B)
        else -> MaterialTheme.colorScheme.secondary
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0F14))
                .safeDrawingPadding()
                .imePadding()
        ) {
            // Camera Preview when permitted, active, and healthy
            if (hasCameraPermission && isCameraActive && cameraError == null) {
                CameraBarcodePreview(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(boundCamera) {
                            detectTapGestures { offset -> triggerTapFocus(offset) }
                        },
                    lensFacing = lensFacing,
                    isPaused = isPaused,
                    onPreviewReady = { previewViewRef = it },
                    onCameraCapabilities = { hasSwitch, hasFlash, maxZoom ->
                        canSwitchCamera = hasSwitch
                        hasFlashUnit = hasFlash
                        maxZoomRatio = maxZoom
                        if (zoomRatio > maxZoom) zoomRatio = 1f
                    },
                    onCameraReady = { cam ->
                        boundCamera = cam
                        if (torchEnabled && cam.cameraInfo.hasFlashUnit()) {
                            cam.cameraControl.enableTorch(true)
                        }
                        if (zoomRatio > 1f) {
                            cam.cameraControl.setZoomRatio(zoomRatio.coerceAtMost(maxZoomRatio))
                        }
                        triggerCenterFocus()
                    },
                    onError = { msg -> cameraError = msg },
                    onCandidatesDetected = { candidates, nowMs ->
                        if (singleScanClosing) return@CameraBarcodePreview
                        when (val output = stabilizer.processFrame(candidates, nowMs)) {
                            is StabilizerOutput.Confirmed -> {
                                stabilizerState = StabilizerState.Scanning
                                processConfirmedBarcode(output.barcode, output.formatLabel, fromManual = false)
                            }
                            is StabilizerOutput.StateUpdate -> {
                                stabilizerState = output.state
                            }
                            StabilizerOutput.Ignored -> Unit
                        }
                    }
                )

                // Professional aiming overlay with dark outer scrim, clear cutout & corner brackets
                ScannerReticleOverlay(
                    frameRect = stabilizer.config.scanningFrame,
                    accentColor = frameAccentColor,
                    showLaser = !isPaused && isCameraActive && stabilizerState !is StabilizerState.Paused,
                    laserProgress = laserProgress,
                    tapFocusPoint = lastTapPoint,
                    modifier = Modifier.fillMaxSize()
                )

                // Status Guidance Pill positioned just above the scanning frame
                ScannerStatusBadge(
                    state = stabilizerState,
                    isPaused = isPaused,
                    confirmFlashActive = confirmFlashActive,
                    lastFeedback = lastFeedback,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 74.dp, start = 20.dp, end = 20.dp)
                )
            } else {
                // Graceful fallback when permission denied, stopped, or unavailable
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.size(72.dp)
                    ) {
                        Icon(
                            imageVector = if (!isCameraActive && cameraError == null && hasCameraPermission) {
                                Icons.Default.QrCodeScanner
                            } else {
                                Icons.Default.CameraAlt
                            },
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = when {
                            cameraError != null -> "Camera Unavailable"
                            !hasCameraPermission -> "Camera Permission Needed"
                            else -> "Scanner Stopped"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = when {
                            cameraError != null -> cameraError!!
                            !hasCameraPermission -> "Grant camera access to scan barcodes, or type/scan with a USB scanner below."
                            else -> "Tap Start Scanner to resume camera scanning, or enter barcodes manually below."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (cameraError == null && !hasCameraPermission) {
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.testTag("grant_camera_permission_button")
                        ) {
                            Text("Enable Camera")
                        }
                    } else if (hasCameraPermission && !isCameraActive) {
                        Button(
                            onClick = ::startScanner,
                            modifier = Modifier.testTag("scanner_start_fallback_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Start Scanner")
                        }
                    } else if (cameraError != null && hasCameraPermission) {
                        Button(
                            onClick = ::startScanner,
                            modifier = Modifier.testTag("scanner_retry_camera_button")
                        ) {
                            Text("Retry Camera")
                        }
                    }
                }
            }

            // Top Header Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (continuousMode && sessionScansCount > 0) {
                            "Scanned $sessionScansCount item(s) • $subtitle"
                        } else subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isCameraActive && hasCameraPermission && cameraError == null && maxZoomRatio >= 1.5f) {
                        Surface(
                            onClick = ::cycleZoom,
                            shape = RoundedCornerShape(8.dp),
                            color = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .testTag("scanner_zoom_button")
                        ) {
                            Text(
                                text = if (zoomRatio == 1f) "1×" else String.format("%.1f×", zoomRatio),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                    if (isCameraActive && hasCameraPermission && cameraError == null) {
                        IconButton(
                            onClick = ::triggerCenterFocus,
                            modifier = Modifier.testTag("scanner_focus_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CenterFocusStrong,
                                contentDescription = "Refocus camera",
                                tint = Color.White
                            )
                        }
                    }
                    if (hasFlashUnit && isCameraActive && hasCameraPermission && cameraError == null) {
                        IconButton(
                            onClick = {
                                val next = !torchEnabled
                                torchEnabled = next
                                boundCamera?.cameraControl?.enableTorch(next)
                            },
                            modifier = Modifier.testTag("scanner_torch_button")
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                contentDescription = "Toggle flashlight",
                                tint = if (torchEnabled) MaterialTheme.colorScheme.secondary else Color.White
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("scanner_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close scanner",
                            tint = Color.White
                        )
                    }
                }
            }

            // Bottom Controls Panel (Controls + Feedback + Manual/USB Input + Live Cart Summary)
            Surface(
                color = Color(0xF0111923),
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Stability Progress Bar while confirming consecutive frames
                    val stabilizing = stabilizerState as? StabilizerState.Stabilizing
                    if (stabilizing != null && !isPaused && isCameraActive) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Confirming ${stabilizing.formatLabel}: ${stabilizing.candidate}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMono,
                                    color = StatusWarning,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${stabilizing.hits}/${stabilizing.requiredHits}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMono,
                                    color = StatusWarning,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = {
                                    (stabilizing.hits.toFloat() / stabilizing.requiredHits.coerceAtLeast(1))
                                        .coerceIn(0f, 1f)
                                },
                                color = StatusWarning,
                                trackColor = Color.White.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                            )
                        }
                    }

                    // Last scan feedback banner (always non-blocking in continuous mode)
                    lastFeedback?.let { fb ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (fb.isSuccess) StatusSuccess.copy(alpha = 0.22f)
                            else StatusDanger.copy(alpha = 0.24f),
                            border = BorderStroke(
                                1.dp,
                                if (fb.isSuccess) StatusSuccess else StatusDanger
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_feedback_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (fb.isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (fb.isSuccess) StatusSuccess else StatusDanger,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = fb.message,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = fb.barcode,
                                        color = Color.White.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMono
                                    )
                                }
                            }
                        }
                    }

                    // Dedicated Scanner Controls Row: Start / Pause / Resume / Stop / Switch Camera
                    if (hasCameraPermission) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!isCameraActive) {
                                Button(
                                    onClick = ::startScanner,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("scanner_start_button")
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Start")
                                }
                            } else {
                                if (isPaused) {
                                    Button(
                                        onClick = ::resumeScanner,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("scanner_resume_button")
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Resume")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = ::pauseScanner,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("scanner_pause_button")
                                    ) {
                                        Icon(Icons.Default.Pause, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Pause", color = Color.White)
                                    }
                                }

                                OutlinedButton(
                                    onClick = ::stopScanner,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, StatusDanger.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("scanner_stop_button")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null, tint = StatusDanger, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Stop", color = StatusDanger)
                                }
                            }

                            if (canSwitchCamera && isCameraActive) {
                                OutlinedButton(
                                    onClick = {
                                        torchEnabled = false
                                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                            CameraSelector.LENS_FACING_FRONT
                                        } else {
                                            CameraSelector.LENS_FACING_BACK
                                        }
                                        stabilizer.start()
                                        isPaused = false
                                        stabilizerState = StabilizerState.Scanning
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("scanner_switch_camera_button")
                                ) {
                                    Icon(
                                        Icons.Default.Cameraswitch,
                                        contentDescription = "Switch camera",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Manual / USB Barcode Input
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = manualBarcode,
                            onValueChange = { manualBarcode = it },
                            placeholder = { Text("Enter barcode manually...", color = Color.White.copy(alpha = 0.6f)) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Keyboard,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.75f)
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = Color.White,
                                fontFamily = JetBrainsMono
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.secondary,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                                cursorColor = MaterialTheme.colorScheme.secondary
                            ),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = { submitManualBarcode(manualBarcode) }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scanner_manual_barcode_input")
                        )
                        Button(
                            onClick = { submitManualBarcode(manualBarcode) },
                            enabled = manualBarcode.trim().isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("scanner_manual_submit_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (continuousMode) "Add" else "Use")
                        }
                    }

                    // Continuous summary / Done button
                    if (continuousMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cartSummaryText ?: "Continuous scan ready",
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = JetBrainsMono,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onDismiss,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("scanner_done_button")
                            ) {
                                Text("Done", fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Cancel", color = Color.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerStatusBadge(
    state: StabilizerState,
    isPaused: Boolean,
    confirmFlashActive: Boolean,
    lastFeedback: BarcodeScanFeedback?,
    modifier: Modifier = Modifier
) {
    val (bgColor, borderColor, text, icon) = when {
        confirmFlashActive && lastFeedback?.isSuccess == true ->
            Quad(StatusSuccess.copy(alpha = 0.88f), StatusSuccess, "Confirmed!", Icons.Default.CheckCircle)
        confirmFlashActive && lastFeedback?.isSuccess == false ->
            Quad(StatusDanger.copy(alpha = 0.88f), StatusDanger, "Check barcode", Icons.Default.ErrorOutline)
        isPaused || state is StabilizerState.Paused ->
            Quad(Color(0xCC334155), Color(0xFF94A3B8), "Scanner paused — tap Resume", Icons.Default.Pause)
        state is StabilizerState.Stabilizing ->
            Quad(StatusWarning.copy(alpha = 0.85f), StatusWarning, "Hold steady (${state.hits}/${state.requiredHits})...", Icons.Default.QrCodeScanner)
        state is StabilizerState.Guidance ->
            Quad(
                if (state.isError) StatusDanger.copy(alpha = 0.82f) else StatusWarning.copy(alpha = 0.82f),
                if (state.isError) StatusDanger else StatusWarning,
                state.message,
                Icons.Default.WarningAmber
            )
        state is StabilizerState.Cooldown ->
            Quad(Color(0xCC0F766E), Color(0xFF5EEAD4), "Scanned — move away to rescan", Icons.Default.CheckCircle)
        else ->
            Quad(Color(0xB30F172A), Color.White.copy(alpha = 0.35f), "Align full barcode inside frame", Icons.Default.QrCodeScanner)
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun ScannerReticleOverlay(
    frameRect: NormalizedRect,
    accentColor: Color,
    showLaser: Boolean,
    laserProgress: Float,
    tapFocusPoint: Offset?,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        val left = size.width * frameRect.left
        val top = size.height * frameRect.top
        val width = size.width * frameRect.width
        val height = size.height * frameRect.height
        val right = left + width
        val bottom = top + height
        val radius = 20.dp.toPx()

        // Dim surrounding viewport outside aiming frame
        drawRect(color = Color.Black.copy(alpha = 0.52f))
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = ComposeSize(width, height),
            cornerRadius = CornerRadius(radius, radius),
            blendMode = BlendMode.Clear
        )

        // Subtle outer border around the frame
        drawRoundRect(
            color = accentColor.copy(alpha = 0.7f),
            topLeft = Offset(left, top),
            size = ComposeSize(width, height),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = 2.dp.toPx())
        )

        // High-contrast corner brackets for fast aiming
        val bracketLen = min(width, height) * 0.14f
        val strokeW = 4.dp.toPx()
        // Top-left
        drawLine(accentColor, Offset(left, top + bracketLen), Offset(left, top + radius * 0.6f), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(left + radius * 0.6f, top), Offset(left + bracketLen, top), strokeW, StrokeCap.Round)
        // Top-right
        drawLine(accentColor, Offset(right, top + bracketLen), Offset(right, top + radius * 0.6f), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(right - radius * 0.6f, top), Offset(right - bracketLen, top), strokeW, StrokeCap.Round)
        // Bottom-left
        drawLine(accentColor, Offset(left, bottom - bracketLen), Offset(left, bottom - radius * 0.6f), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(left + radius * 0.6f, bottom), Offset(left + bracketLen, bottom), strokeW, StrokeCap.Round)
        // Bottom-right
        drawLine(accentColor, Offset(right, bottom - bracketLen), Offset(right, bottom - radius * 0.6f), strokeW, StrokeCap.Round)
        drawLine(accentColor, Offset(right - radius * 0.6f, bottom), Offset(right - bracketLen, bottom), strokeW, StrokeCap.Round)

        // Sweeping laser indicator when active
        if (showLaser) {
            val laserY = top + (height * laserProgress)
            drawLine(
                color = accentColor.copy(alpha = 0.85f),
                start = Offset(left + 12.dp.toPx(), laserY),
                end = Offset(right - 12.dp.toPx(), laserY),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }

        // Tap-to-focus pulse ring
        if (tapFocusPoint != null) {
            drawCircle(
                color = Color.White.copy(alpha = 0.9f),
                radius = 28.dp.toPx(),
                center = tapFocusPoint,
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraBarcodePreview(
    modifier: Modifier = Modifier,
    lensFacing: Int,
    isPaused: Boolean,
    onPreviewReady: (PreviewView) -> Unit,
    onCameraCapabilities: (canSwitch: Boolean, hasFlash: Boolean, maxZoom: Float) -> Unit,
    onCameraReady: (Camera) -> Unit,
    onError: (String) -> Unit,
    onCandidatesDetected: (List<BarcodeCandidate>, Long) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    // Restrict ML Kit to retail 1D/2D barcode formats for higher accuracy and lower latency
    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_CODE_93,
                Barcode.FORMAT_ITF,
                Barcode.FORMAT_CODABAR,
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_DATA_MATRIX
            )
            .build()
        BarcodeScanning.getClient(options)
    }

    val pausedRef = remember { AtomicBoolean(isPaused) }
    val analyzingRef = remember { AtomicBoolean(false) }
    val callbackRef = remember { AtomicReference(onCandidatesDetected) }
    callbackRef.set(onCandidatesDetected)
    pausedRef.set(isPaused)

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(previewView) {
        onPreviewReady(previewView)
    }

    // Properly release ML Kit client and background thread once when the preview leaves composition
    DisposableEffect(Unit) {
        onDispose {
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {
            }
            barcodeScanner.close()
            analysisExecutor.shutdown()
        }
    }

    // Rebind CameraX only when lifecycleOwner or lensFacing changes (Pause/Resume keeps camera warm!)
    DisposableEffect(lifecycleOwner, lensFacing) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val cameraProvider = providerFuture.get()
                cameraProviderRef = cameraProvider

                val hasBack = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val hasFront = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                val resolvedLens = when {
                    lensFacing == CameraSelector.LENS_FACING_BACK && hasBack -> CameraSelector.LENS_FACING_BACK
                    lensFacing == CameraSelector.LENS_FACING_FRONT && hasFront -> CameraSelector.LENS_FACING_FRONT
                    hasBack -> CameraSelector.LENS_FACING_BACK
                    hasFront -> CameraSelector.LENS_FACING_FRONT
                    else -> {
                        onError("No camera was found on this device. Use manual barcode entry below.")
                        return@addListener
                    }
                }

                val selector = CameraSelector.Builder()
                    .requireLensFacing(resolvedLens)
                    .build()

                // Optimal HD target resolution for crisp 1D barcode bars with low CPU latency
                val resolutionSelector = ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()

                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    // Instant zero-cost drop while paused or when a previous frame is still running
                    if (pausedRef.get() || !analyzingRef.compareAndSet(false, true)) {
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        analyzingRef.set(false)
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    val rotation = imageProxy.imageInfo.rotationDegrees
                    val uprightWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
                    val uprightHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
                    val mirrorX = resolvedLens == CameraSelector.LENS_FACING_FRONT
                    val frameTimeMs = System.currentTimeMillis()

                    val image = InputImage.fromMediaImage(mediaImage, rotation)
                    barcodeScanner.process(image)
                        .addOnSuccessListener { barcodes ->
                            if (pausedRef.get()) return@addOnSuccessListener
                            val viewW = previewView.width.toFloat()
                            val viewH = previewView.height.toFloat()
                            val candidates = barcodes.mapNotNull { bc ->
                                val raw = bc.rawValue
                                if (bc.format == Barcode.FORMAT_UNKNOWN || raw.isNullOrBlank()) {
                                    null
                                } else {
                                    val normalizedBox = bc.boundingBox?.let { rect ->
                                        mapToPreviewNormalizedRect(
                                            left = rect.left.toFloat(),
                                            top = rect.top.toFloat(),
                                            right = rect.right.toFloat(),
                                            bottom = rect.bottom.toFloat(),
                                            imageWidth = uprightWidth.toFloat(),
                                            imageHeight = uprightHeight.toFloat(),
                                            viewWidth = viewW,
                                            viewHeight = viewH,
                                            mirrorX = mirrorX
                                        )
                                    }
                                    BarcodeCandidate(
                                        rawValue = raw,
                                        format = bc.format,
                                        boundingBox = normalizedBox
                                    )
                                }
                            }
                            mainExecutor.execute {
                                if (!pausedRef.get()) {
                                    callbackRef.get().invoke(candidates, frameTimeMs)
                                }
                            }
                        }
                        .addOnFailureListener { e ->
                            Log.w("BarcodeScanner", "ML Kit frame analysis failed", e)
                        }
                        .addOnCompleteListener {
                            analyzingRef.set(false)
                            imageProxy.close()
                        }
                }

                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    analysis
                )
                val maxZoom = camera.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
                onCameraCapabilities(hasBack && hasFront, camera.cameraInfo.hasFlashUnit(), maxZoom)
                onCameraReady(camera)
            } catch (e: Exception) {
                Log.e("BarcodeScanner", "Failed to bind CameraX", e)
                onError("Unable to open camera on this device. Use manual barcode entry below.")
            }
        }, mainExecutor)

        onDispose {
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {
            }
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}

/**
 * Maps a bounding box from upright ML Kit image coordinates into normalized [0..1]
 * PreviewView FILL_CENTER coordinates so the ROI check aligns accurately with the visible reticle.
 */
private fun mapToPreviewNormalizedRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    imageWidth: Float,
    imageHeight: Float,
    viewWidth: Float,
    viewHeight: Float,
    mirrorX: Boolean
): NormalizedRect {
    if (imageWidth <= 0f || imageHeight <= 0f) {
        return NormalizedRect(0f, 0f, 1f, 1f)
    }
    if (viewWidth <= 0f || viewHeight <= 0f) {
        val l = (left / imageWidth).coerceIn(0f, 1f)
        val r = (right / imageWidth).coerceIn(0f, 1f)
        return NormalizedRect(
            left = if (mirrorX) 1f - r else l,
            top = (top / imageHeight).coerceIn(0f, 1f),
            right = if (mirrorX) 1f - l else r,
            bottom = (bottom / imageHeight).coerceIn(0f, 1f)
        )
    }
    val scale = max(viewWidth / imageWidth, viewHeight / imageHeight)
    val scaledW = imageWidth * scale
    val scaledH = imageHeight * scale
    val offsetX = (scaledW - viewWidth) / 2f
    val offsetY = (scaledH - viewHeight) / 2f

    var nl = (left * scale - offsetX) / viewWidth
    var nr = (right * scale - offsetX) / viewWidth
    val nt = (top * scale - offsetY) / viewHeight
    val nb = (bottom * scale - offsetY) / viewHeight

    if (mirrorX) {
        val temp = nl
        nl = 1f - nr
        nr = 1f - temp
    }

    return NormalizedRect(
        left = nl.coerceIn(0f, 1f),
        top = nt.coerceIn(0f, 1f),
        right = nr.coerceIn(0f, 1f),
        bottom = nb.coerceIn(0f, 1f)
    )
}
