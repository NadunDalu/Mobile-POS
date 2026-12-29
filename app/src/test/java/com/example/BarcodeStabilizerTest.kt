package com.example

import com.example.util.BarcodeCandidate
import com.example.util.BarcodeFormatCodes
import com.example.util.BarcodeStabilizer
import com.example.util.BarcodeValidationResult
import com.example.util.BarcodeValidator
import com.example.util.NormalizedRect
import com.example.util.StabilizerConfig
import com.example.util.StabilizerOutput
import com.example.util.StabilizerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeStabilizerTest {

    // Valid GS1 retail barcodes
    private val validEan13A = "4792014006012" // Valid GS1 check digit 2
    private val validEan13B = "4006381333931" // Classic valid EAN-13
    private val invalidEan13Checksum = "4006381333932" // Wrong check digit
    private val validEan8 = "96385074"
    private val validUpcA = "036000291452"

    private val centeredBox = NormalizedRect(left = 0.20f, top = 0.30f, right = 0.80f, bottom = 0.48f)

    private fun testConfig(
        requiredHits: Int = 3,
        cooldownMs: Long = 1350L
    ) = StabilizerConfig(
        requiredConsecutiveHits = requiredHits,
        maxFrameGapMs = 700L,
        sameBarcodeCooldownMs = cooldownMs,
        differentBarcodeMinIntervalMs = 0L,
        emptyFramesBeforeReset = 2,
        scanningFrame = NormalizedRect(left = 0.08f, top = 0.23f, right = 0.92f, bottom = 0.55f),
        minContainedRatio = 0.85f,
        minBarcodeWidthRatio = 0.12f
    )

    @Test
    fun `validator checks GS1 checksums and rejects incomplete or corrupted barcodes`() {
        assertTrue(BarcodeValidator.isValidGs1CheckDigit(validEan13A))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit(validEan13B))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit("4792014001017"))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit("4792014001024"))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit("4792014006050"))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit("4792014007019"))
        assertFalse(BarcodeValidator.isValidGs1CheckDigit(invalidEan13Checksum))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit(validEan8))
        assertTrue(BarcodeValidator.isValidGs1CheckDigit(validUpcA))

        assertTrue(BarcodeValidator.validate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13) is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validate(invalidEan13Checksum, BarcodeFormatCodes.FORMAT_EAN_13) is BarcodeValidationResult.Invalid)
        assertTrue(BarcodeValidator.validate("4006381", BarcodeFormatCodes.FORMAT_EAN_13) is BarcodeValidationResult.Invalid)
        assertTrue(BarcodeValidator.validate(validEan8, BarcodeFormatCodes.FORMAT_EAN_8) is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validate(validUpcA, BarcodeFormatCodes.FORMAT_UPC_A) is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validate("STN-ATBP-001", BarcodeFormatCodes.FORMAT_CODE_128) is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validate("ITEM-01", BarcodeFormatCodes.FORMAT_CODE_39) is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validate("123456", BarcodeFormatCodes.FORMAT_ITF) is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validate("12345", BarcodeFormatCodes.FORMAT_ITF) is BarcodeValidationResult.Invalid) // odd length
        assertTrue(BarcodeValidator.validate("bad\u0007code", BarcodeFormatCodes.FORMAT_CODE_128) is BarcodeValidationResult.Invalid)
        assertTrue(BarcodeValidator.validate("https://example.com/item", BarcodeFormatCodes.FORMAT_QR_CODE) is BarcodeValidationResult.Valid)

        // Manual entry rules
        assertTrue(BarcodeValidator.validateManualEntry("4006381333931") is BarcodeValidationResult.Valid)
        assertTrue(BarcodeValidator.validateManualEntry("A") is BarcodeValidationResult.Invalid)
        assertTrue(BarcodeValidator.validateManualEntry("   ") is BarcodeValidationResult.Invalid)
    }

    @Test
    fun `requires consecutive matching frames before confirming barcode`() {
        val stabilizer = BarcodeStabilizer(testConfig(requiredHits = 3))
        val candidate = listOf(BarcodeCandidate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox))

        val out1 = stabilizer.processFrame(candidate, 1000L)
        assertTrue(out1 is StabilizerOutput.StateUpdate)
        val s1 = (out1 as StabilizerOutput.StateUpdate).state as StabilizerState.Stabilizing
        assertEquals(1, s1.hits)
        assertEquals(3, s1.requiredHits)

        val out2 = stabilizer.processFrame(candidate, 1080L)
        val s2 = (out2 as StabilizerOutput.StateUpdate).state as StabilizerState.Stabilizing
        assertEquals(2, s2.hits)

        val out3 = stabilizer.processFrame(candidate, 1160L)
        assertTrue(out3 is StabilizerOutput.Confirmed)
        assertEquals(validEan13B, (out3 as StabilizerOutput.Confirmed).barcode)
        stabilizer.finishProcessing()
    }

    @Test
    fun `quickly waving barcode in and out does not confirm`() {
        val stabilizer = BarcodeStabilizer(testConfig(requiredHits = 3))
        val candidate = listOf(BarcodeCandidate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox))

        assertTrue(stabilizer.processFrame(candidate, 1000L) is StabilizerOutput.StateUpdate)
        assertTrue(stabilizer.processFrame(candidate, 1080L) is StabilizerOutput.StateUpdate)
        // Barcode leaves frame for 2 consecutive empty frames
        stabilizer.processFrame(emptyList(), 1160L)
        stabilizer.processFrame(emptyList(), 1240L)

        // Returns briefly -> restarts from 1/3, does NOT confirm
        val restarted = stabilizer.processFrame(candidate, 1320L)
        val state = (restarted as StabilizerOutput.StateUpdate).state as StabilizerState.Stabilizing
        assertEquals(1, state.hits)
    }

    @Test
    fun `rejects partially visible, clipped, and too-small barcodes`() {
        val stabilizer = BarcodeStabilizer(testConfig(requiredHits = 3))

        // Partially sticking outside right side of frame
        val clippedFrame = NormalizedRect(left = 0.65f, top = 0.30f, right = 0.995f, bottom = 0.48f)
        val outPartial = stabilizer.processFrame(
            listOf(BarcodeCandidate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13, clippedFrame)),
            1000L
        )
        assertTrue((outPartial as StabilizerOutput.StateUpdate).state is StabilizerState.Guidance)

        // Too small / distant
        val tinyBox = NormalizedRect(left = 0.45f, top = 0.35f, right = 0.52f, bottom = 0.40f)
        val outTiny = stabilizer.processFrame(
            listOf(BarcodeCandidate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13, tinyBox)),
            1100L
        )
        val tinyGuidance = (outTiny as StabilizerOutput.StateUpdate).state as StabilizerState.Guidance
        assertTrue(tinyGuidance.message.contains("closer", ignoreCase = true))

        // Invalid checksum inside frame
        val outBadCheck = stabilizer.processFrame(
            listOf(BarcodeCandidate(invalidEan13Checksum, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox)),
            1200L
        )
        val badGuidance = (outBadCheck as StabilizerOutput.StateUpdate).state as StabilizerState.Guidance
        assertTrue(badGuidance.isError)
    }

    @Test
    fun `continuous scanning blocks same barcode during cooldown but accepts different barcode immediately`() {
        val stabilizer = BarcodeStabilizer(testConfig(requiredHits = 3, cooldownMs = 1350L))
        val prodA = listOf(BarcodeCandidate(validEan13A, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox))
        val prodB = listOf(BarcodeCandidate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox))

        // Confirm Product A
        stabilizer.processFrame(prodA, 1000L)
        stabilizer.processFrame(prodA, 1050L)
        val confirmA = stabilizer.processFrame(prodA, 1100L)
        assertTrue(confirmA is StabilizerOutput.Confirmed)
        assertEquals(validEan13A, (confirmA as StabilizerOutput.Confirmed).barcode)
        stabilizer.finishProcessing()

        // Holding Product A still during cooldown MUST NOT re-confirm
        val heldA = stabilizer.processFrame(prodA, 1400L)
        assertTrue((heldA as StabilizerOutput.StateUpdate).state is StabilizerState.Cooldown)
        assertTrue(stabilizer.isInCooldown(validEan13A, 1400L))

        // Product B presented IMMEDIATELY (0ms global cooldown!) confirms smoothly
        stabilizer.processFrame(prodB, 1450L)
        stabilizer.processFrame(prodB, 1500L)
        val confirmB = stabilizer.processFrame(prodB, 1550L)
        assertTrue(confirmB is StabilizerOutput.Confirmed)
        assertEquals(validEan13B, (confirmB as StabilizerOutput.Confirmed).barcode)
        stabilizer.finishProcessing()

        // Product A scanned again AFTER its cooldown expires confirms again!
        val afterCooldown = 1100L + 1400L
        assertFalse(stabilizer.isInCooldown(validEan13A, afterCooldown))
        stabilizer.processFrame(prodA, afterCooldown)
        stabilizer.processFrame(prodA, afterCooldown + 50L)
        val confirmA2 = stabilizer.processFrame(prodA, afterCooldown + 100L)
        assertTrue(confirmA2 is StabilizerOutput.Confirmed)
        assertEquals(validEan13A, (confirmA2 as StabilizerOutput.Confirmed).barcode)
        stabilizer.finishProcessing()
    }

    @Test
    fun `pause ignores frames and overlapping processing lock prevents duplicate confirms`() {
        val stabilizer = BarcodeStabilizer(testConfig(requiredHits = 2, cooldownMs = 1000L))
        val prodA = listOf(BarcodeCandidate(validEan13B, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox))

        // First frame, then pause
        stabilizer.processFrame(prodA, 1000L)
        stabilizer.pause()
        val pausedOut = stabilizer.processFrame(prodA, 1050L)
        assertEquals(StabilizerState.Paused, (pausedOut as StabilizerOutput.StateUpdate).state)

        // Resume resets streak so it requires full 2 frames again
        stabilizer.resume()
        val r1 = stabilizer.processFrame(prodA, 1100L)
        assertEquals(1, ((r1 as StabilizerOutput.StateUpdate).state as StabilizerState.Stabilizing).hits)

        // Confirm without calling finishProcessing() yet
        val confirmed = stabilizer.processFrame(prodA, 1150L)
        assertTrue(confirmed is StabilizerOutput.Confirmed)

        // While processing lock is held, even a DIFFERENT barcode is safely ignored
        val prodB = listOf(BarcodeCandidate(validEan13A, BarcodeFormatCodes.FORMAT_EAN_13, centeredBox))
        assertEquals(StabilizerOutput.Ignored, stabilizer.processFrame(prodB, 1180L))

        // Releasing lock restores immediate scanning
        stabilizer.finishProcessing()
        val next = stabilizer.processFrame(prodB, 1200L)
        assertTrue((next as StabilizerOutput.StateUpdate).state is StabilizerState.Stabilizing)
    }
}
