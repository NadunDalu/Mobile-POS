package com.example.util

import kotlin.math.abs

/**
 * Pure-Kotlin barcode validation, ROI checking, consecutive-frame stabilization,
 * and per-barcode cooldown engine used by both POS Continuous Scanning and Inventory Scanning.
 *
 * Kept free of Android framework imports so all rules are rigorously JVM unit-testable.
 */
object BarcodeFormatCodes {
    const val FORMAT_UNKNOWN = -1
    const val FORMAT_CODE_128 = 1
    const val FORMAT_CODE_39 = 2
    const val FORMAT_CODE_93 = 4
    const val FORMAT_CODABAR = 8
    const val FORMAT_DATA_MATRIX = 16
    const val FORMAT_EAN_13 = 32
    const val FORMAT_EAN_8 = 64
    const val FORMAT_ITF = 128
    const val FORMAT_QR_CODE = 256
    const val FORMAT_UPC_A = 512
    const val FORMAT_UPC_E = 1024
    const val FORMAT_PDF417 = 2048
    const val FORMAT_AZTEC = 4096
}

data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val area: Float get() = width * height
}

data class BarcodeCandidate(
    val rawValue: String,
    val format: Int,
    /** Normalized [0..1] bounding box in the upright frame, or null if unavailable (e.g., unit tests). */
    val boundingBox: NormalizedRect? = null
)

sealed interface BarcodeValidationResult {
    data class Valid(val normalized: String, val formatLabel: String) : BarcodeValidationResult
    data class Invalid(val reason: String) : BarcodeValidationResult
}

enum class RoiCheckStatus {
    OK,
    OUTSIDE_FRAME,
    PARTIALLY_VISIBLE,
    TOO_SMALL
}

data class StabilizerConfig(
    /** Exact same valid barcode must appear across this many consecutive valid frames. */
    val requiredConsecutiveHits: Int = 3,
    /** Maximum gap between matching frames before resetting an unconfirmed streak. */
    val maxFrameGapMs: Long = 700L,
    /** Per-barcode cooldown preventing a single physical scan from adding duplicates. */
    val sameBarcodeCooldownMs: Long = 1350L,
    /** Minimum interval allowed before accepting a *different* barcode (0 = instant). */
    val differentBarcodeMinIntervalMs: Long = 0L,
    /** Number of consecutive empty frames before clearing an unconfirmed candidate streak. */
    val emptyFramesBeforeReset: Int = 2,
    /** Active aiming frame in normalized [0..1] upright coordinates. */
    val scanningFrame: NormalizedRect = NormalizedRect(
        left = 0.08f,
        top = 0.24f,
        right = 0.92f,
        bottom = 0.76f
    ),
    /** Minimum fraction of barcode width/height that must lie inside the frame to avoid partial reads. */
    val minContainedRatio: Float = 0.85f,
    /** Minimum normalized width for 1D/2D codes to filter tiny/blurred distant detections. */
    val minBarcodeWidthRatio: Float = 0.12f,
    /** Maximum age of cooldown cache entries before pruning. */
    val cooldownPruneAgeMs: Long = 30_000L
)

sealed interface StabilizerState {
    data object Idle : StabilizerState
    data object Paused : StabilizerState
    data object Scanning : StabilizerState
    data class Stabilizing(
        val candidate: String,
        val formatLabel: String,
        val hits: Int,
        val requiredHits: Int
    ) : StabilizerState
    data class Guidance(val message: String, val isError: Boolean = false) : StabilizerState
    data class Cooldown(val barcode: String) : StabilizerState
}

sealed interface StabilizerOutput {
    data class StateUpdate(val state: StabilizerState) : StabilizerOutput
    data class Confirmed(val barcode: String, val formatLabel: String) : StabilizerOutput
    data object Ignored : StabilizerOutput
}

object BarcodeValidator {
    private val code39Regex = Regex("^[0-9A-Z\\-. $/+%]+$")
    private val codabarRegex = Regex("^[A-Da-d]?[0-9\\-$:/.+]+[A-Da-d]?$")

    fun formatLabel(format: Int): String = when (format) {
        BarcodeFormatCodes.FORMAT_EAN_13 -> "EAN-13"
        BarcodeFormatCodes.FORMAT_EAN_8 -> "EAN-8"
        BarcodeFormatCodes.FORMAT_UPC_A -> "UPC-A"
        BarcodeFormatCodes.FORMAT_UPC_E -> "UPC-E"
        BarcodeFormatCodes.FORMAT_CODE_128 -> "CODE-128"
        BarcodeFormatCodes.FORMAT_CODE_39 -> "CODE-39"
        BarcodeFormatCodes.FORMAT_CODE_93 -> "CODE-93"
        BarcodeFormatCodes.FORMAT_ITF -> "ITF"
        BarcodeFormatCodes.FORMAT_CODABAR -> "CODABAR"
        BarcodeFormatCodes.FORMAT_QR_CODE -> "QR"
        BarcodeFormatCodes.FORMAT_DATA_MATRIX -> "DATA MATRIX"
        BarcodeFormatCodes.FORMAT_PDF417 -> "PDF417"
        BarcodeFormatCodes.FORMAT_AZTEC -> "AZTEC"
        else -> "BARCODE"
    }

    fun validate(rawValue: String, format: Int): BarcodeValidationResult {
        val cleaned = rawValue.trim()
        if (cleaned.isEmpty()) {
            return BarcodeValidationResult.Invalid("Empty barcode reading.")
        }
        if (cleaned.any { it.code < 32 || it.code == 127 }) {
            return BarcodeValidationResult.Invalid("Corrupted barcode characters — hold steady.")
        }

        val label = formatLabel(format)
        return when (format) {
            BarcodeFormatCodes.FORMAT_UNKNOWN ->
                BarcodeValidationResult.Invalid("Unrecognized barcode format.")

            BarcodeFormatCodes.FORMAT_EAN_13 -> {
                if (cleaned.length != 13 || !cleaned.all { it.isDigit() }) {
                    BarcodeValidationResult.Invalid("Incomplete EAN-13 barcode (${cleaned.length}/13 digits).")
                } else if (!isValidGs1CheckDigit(cleaned)) {
                    BarcodeValidationResult.Invalid("Invalid EAN-13 check digit — hold steady.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_EAN_8 -> {
                if (cleaned.length != 8 || !cleaned.all { it.isDigit() }) {
                    BarcodeValidationResult.Invalid("Incomplete EAN-8 barcode (${cleaned.length}/8 digits).")
                } else if (!isValidGs1CheckDigit(cleaned)) {
                    BarcodeValidationResult.Invalid("Invalid EAN-8 check digit — hold steady.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_UPC_A -> {
                if (cleaned.length != 12 || !cleaned.all { it.isDigit() }) {
                    BarcodeValidationResult.Invalid("Incomplete UPC-A barcode (${cleaned.length}/12 digits).")
                } else if (!isValidGs1CheckDigit(cleaned)) {
                    BarcodeValidationResult.Invalid("Invalid UPC-A check digit — hold steady.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_UPC_E -> {
                if (cleaned.length !in setOf(6, 7, 8) || !cleaned.all { it.isDigit() }) {
                    BarcodeValidationResult.Invalid("Incomplete UPC-E barcode.")
                } else if (cleaned.length == 8 && !isValidGs1CheckDigit(cleaned)) {
                    BarcodeValidationResult.Invalid("Invalid UPC-E check digit — hold steady.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_ITF -> {
                if (cleaned.length < 6 || cleaned.length > 24 || cleaned.length % 2 != 0 || !cleaned.all { it.isDigit() }) {
                    BarcodeValidationResult.Invalid("Incomplete or invalid ITF barcode.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_CODE_39 -> {
                val upper = cleaned.uppercase()
                if (upper.length < 2 || upper.length > 48 || !code39Regex.matches(upper)) {
                    BarcodeValidationResult.Invalid("Invalid CODE-39 barcode reading.")
                } else {
                    BarcodeValidationResult.Valid(upper, label)
                }
            }

            BarcodeFormatCodes.FORMAT_CODE_93 -> {
                if (cleaned.length < 2 || cleaned.length > 48) {
                    BarcodeValidationResult.Invalid("Incomplete CODE-93 barcode.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_CODE_128 -> {
                if (cleaned.length < 2 || cleaned.length > 64) {
                    BarcodeValidationResult.Invalid("Incomplete CODE-128 barcode.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_CODABAR -> {
                if (cleaned.length < 4 || cleaned.length > 32 || !codabarRegex.matches(cleaned)) {
                    BarcodeValidationResult.Invalid("Invalid CODABAR reading.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            BarcodeFormatCodes.FORMAT_QR_CODE,
            BarcodeFormatCodes.FORMAT_DATA_MATRIX,
            BarcodeFormatCodes.FORMAT_PDF417,
            BarcodeFormatCodes.FORMAT_AZTEC -> {
                if (cleaned.length > 256) {
                    BarcodeValidationResult.Invalid("$label payload is too long.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }

            else -> {
                if (cleaned.length < 2 || cleaned.length > 64) {
                    BarcodeValidationResult.Invalid("Incomplete barcode reading.")
                } else {
                    BarcodeValidationResult.Valid(cleaned, label)
                }
            }
        }
    }

    fun validateManualEntry(rawValue: String): BarcodeValidationResult {
        val cleaned = rawValue.trim()
        if (cleaned.isEmpty()) {
            return BarcodeValidationResult.Invalid("Enter a barcode number.")
        }
        if (cleaned.length < 2 || cleaned.length > 64) {
            return BarcodeValidationResult.Invalid("Barcode must be between 2 and 64 characters.")
        }
        if (cleaned.any { it.code < 32 || it.code == 127 }) {
            return BarcodeValidationResult.Invalid("Barcode contains invalid characters.")
        }
        return BarcodeValidationResult.Valid(cleaned, "MANUAL")
    }

    /**
     * Standard GS1 Modulo-10 check digit validation for EAN-13, EAN-8, UPC-A, and 8-digit UPC-E.
     * Starting from the digit immediately left of the check digit, alternating weights 3 and 1 apply.
     */
    fun isValidGs1CheckDigit(digits: String): Boolean {
        if (digits.length < 2 || !digits.all { it.isDigit() }) return false
        val checkDigit = digits.last() - '0'
        var sum = 0
        var weight = 3
        for (i in digits.length - 2 downTo 0) {
            sum += (digits[i] - '0') * weight
            weight = if (weight == 3) 1 else 3
        }
        val expected = (10 - (sum % 10)) % 10
        return checkDigit == expected
    }

    fun checkRoi(box: NormalizedRect?, config: StabilizerConfig): RoiCheckStatus {
        if (box == null) return RoiCheckStatus.OK
        val frame = config.scanningFrame
        if (box.width < config.minBarcodeWidthRatio || box.height <= 0.01f) {
            return RoiCheckStatus.TOO_SMALL
        }
        val centerInside = box.centerX in frame.left..frame.right &&
            box.centerY in frame.top..frame.bottom
        if (!centerInside) {
            return RoiCheckStatus.OUTSIDE_FRAME
        }
        val interLeft = maxOf(box.left, frame.left)
        val interTop = maxOf(box.top, frame.top)
        val interRight = minOf(box.right, frame.right)
        val interBottom = minOf(box.bottom, frame.bottom)
        val interWidth = (interRight - interLeft).coerceAtLeast(0f)
        val interHeight = (interBottom - interTop).coerceAtLeast(0f)
        val widthRatio = if (box.width > 0f) interWidth / box.width else 0f
        val heightRatio = if (box.height > 0f) interHeight / box.height else 0f
        if (widthRatio < config.minContainedRatio || heightRatio < config.minContainedRatio) {
            return RoiCheckStatus.PARTIALLY_VISIBLE
        }
        // Reject barcodes clipped against the very edge of the camera image itself
        val edgeMargin = 0.01f
        if (box.left <= edgeMargin || box.right >= 1f - edgeMargin ||
            box.top <= edgeMargin || box.bottom >= 1f - edgeMargin
        ) {
            return RoiCheckStatus.PARTIALLY_VISIBLE
        }
        return RoiCheckStatus.OK
    }
}

/**
 * Thread-safe stabilizer that ensures only fully visible, format-valid, consecutive-frame-consistent
 * barcodes are accepted, while allowing rapid continuous scanning with per-barcode cooldowns.
 */
class BarcodeStabilizer(
    val config: StabilizerConfig = StabilizerConfig()
) {
    private val lock = Any()
    private var paused: Boolean = false
    private var stopped: Boolean = false
    private var processing: Boolean = false

    private var candidateValue: String? = null
    private var candidateFormatLabel: String = ""
    private var candidateHits: Int = 0
    private var lastCandidateSeenMs: Long = 0L
    private var consecutiveEmptyFrames: Int = 0

    private var lastAnyConfirmMs: Long = 0L
    private val lastConfirmedByBarcode = mutableMapOf<String, Long>()

    fun pause(): Unit = synchronized(lock) {
        paused = true
        clearCandidateLocked()
    }

    fun resume(): Unit = synchronized(lock) {
        if (!stopped) {
            paused = false
            clearCandidateLocked()
        }
    }

    fun stop(): Unit = synchronized(lock) {
        stopped = true
        paused = false
        clearCandidateLocked()
    }

    fun start(): Unit = synchronized(lock) {
        stopped = false
        paused = false
        clearCandidateLocked()
    }

    fun resetAll(): Unit = synchronized(lock) {
        paused = false
        stopped = false
        processing = false
        lastAnyConfirmMs = 0L
        lastConfirmedByBarcode.clear()
        clearCandidateLocked()
    }

    fun tryBeginManualProcessing(): Boolean = synchronized(lock) {
        if (processing) return false
        processing = true
        clearCandidateLocked()
        true
    }

    fun finishProcessing(): Unit = synchronized(lock) {
        processing = false
    }

    fun recordManualConfirmation(barcode: String, nowMs: Long): Unit = synchronized(lock) {
        lastConfirmedByBarcode[barcode] = nowMs
        lastAnyConfirmMs = nowMs
        clearCandidateLocked()
    }

    fun isInCooldown(barcode: String, nowMs: Long): Boolean = synchronized(lock) {
        val prev = lastConfirmedByBarcode[barcode] ?: return false
        (nowMs - prev) < config.sameBarcodeCooldownMs
    }

    fun processFrame(candidates: List<BarcodeCandidate>, nowMs: Long): StabilizerOutput = synchronized(lock) {
        if (stopped) return StabilizerOutput.StateUpdate(StabilizerState.Idle)
        if (paused) return StabilizerOutput.StateUpdate(StabilizerState.Paused)
        if (processing) return StabilizerOutput.Ignored

        pruneCooldownsLocked(nowMs)

        if (candidates.isEmpty()) {
            consecutiveEmptyFrames++
            if (candidateValue != null &&
                (consecutiveEmptyFrames >= config.emptyFramesBeforeReset ||
                    (nowMs - lastCandidateSeenMs) > config.maxFrameGapMs)
            ) {
                clearCandidateLocked()
            }
            return StabilizerOutput.StateUpdate(StabilizerState.Scanning)
        }

        consecutiveEmptyFrames = 0

        // Prefer candidates closest to the center of the scanning frame
        val frame = config.scanningFrame
        val ordered = candidates.sortedBy { c ->
            val b = c.boundingBox
            if (b == null) 0f
            else abs(b.centerX - frame.centerX) + abs(b.centerY - frame.centerY)
        }

        var bestGuidance: StabilizerState.Guidance? = null
        var chosenValid: BarcodeValidationResult.Valid? = null

        for (candidate in ordered) {
            val roiStatus = BarcodeValidator.checkRoi(candidate.boundingBox, config)
            if (roiStatus != RoiCheckStatus.OK) {
                if (bestGuidance == null) {
                    bestGuidance = when (roiStatus) {
                        RoiCheckStatus.TOO_SMALL -> StabilizerState.Guidance("Move closer to the barcode")
                        RoiCheckStatus.PARTIALLY_VISIBLE -> StabilizerState.Guidance("Fit the entire barcode inside the frame", isError = true)
                        RoiCheckStatus.OUTSIDE_FRAME -> StabilizerState.Guidance("Center the barcode inside the frame")
                        RoiCheckStatus.OK -> null
                    }
                }
                continue
            }

            when (val validation = BarcodeValidator.validate(candidate.rawValue, candidate.format)) {
                is BarcodeValidationResult.Valid -> {
                    chosenValid = validation
                    break
                }
                is BarcodeValidationResult.Invalid -> {
                    if (bestGuidance == null) {
                        bestGuidance = StabilizerState.Guidance(validation.reason, isError = true)
                    }
                }
            }
        }

        val valid = chosenValid ?: run {
            clearCandidateLocked()
            return StabilizerOutput.StateUpdate(bestGuidance ?: StabilizerState.Scanning)
        }

        // Barcode-specific cooldown (does NOT block different barcodes!)
        val prevBarcodeTime = lastConfirmedByBarcode[valid.normalized]
        if (prevBarcodeTime != null && (nowMs - prevBarcodeTime) < config.sameBarcodeCooldownMs) {
            clearCandidateLocked()
            return StabilizerOutput.StateUpdate(StabilizerState.Cooldown(valid.normalized))
        }

        // Optional minimal global guard (0ms by default for high-speed continuous scanning)
        if (config.differentBarcodeMinIntervalMs > 0L &&
            (nowMs - lastAnyConfirmMs) < config.differentBarcodeMinIntervalMs
        ) {
            return StabilizerOutput.Ignored
        }

        val gapExpired = candidateValue != null && (nowMs - lastCandidateSeenMs) > config.maxFrameGapMs
        if (candidateValue == valid.normalized && !gapExpired) {
            candidateHits += 1
        } else {
            candidateValue = valid.normalized
            candidateFormatLabel = valid.formatLabel
            candidateHits = 1
        }
        lastCandidateSeenMs = nowMs

        if (candidateHits >= config.requiredConsecutiveHits) {
            val confirmedCode = valid.normalized
            val confirmedLabel = valid.formatLabel
            lastConfirmedByBarcode[confirmedCode] = nowMs
            lastAnyConfirmMs = nowMs
            processing = true
            clearCandidateLocked()
            return StabilizerOutput.Confirmed(confirmedCode, confirmedLabel)
        }

        return StabilizerOutput.StateUpdate(
            StabilizerState.Stabilizing(
                candidate = valid.normalized,
                formatLabel = valid.formatLabel,
                hits = candidateHits,
                requiredHits = config.requiredConsecutiveHits
            )
        )
    }

    private fun clearCandidateLocked() {
        candidateValue = null
        candidateFormatLabel = ""
        candidateHits = 0
        lastCandidateSeenMs = 0L
        consecutiveEmptyFrames = 0
    }

    private fun pruneCooldownsLocked(nowMs: Long) {
        if (lastConfirmedByBarcode.size < 32) return
        val iter = lastConfirmedByBarcode.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if ((nowMs - entry.value) > config.cooldownPruneAgeMs) {
                iter.remove()
            }
        }
    }
}
