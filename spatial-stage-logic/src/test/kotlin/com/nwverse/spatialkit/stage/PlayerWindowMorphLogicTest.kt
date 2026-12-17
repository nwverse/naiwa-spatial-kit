package com.nwverse.spatialkit.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM tests for [PlayerWindowMorphLogic] (ported from naiwa-player; host wiring checks stay in the host).
 */
class PlayerWindowMorphLogicTest {

    private val B = PlayerWindowMorphLogic.DEFAULT_BOUNDS


    @Test
    fun constants_match450msMorphSpec() {
        assertEquals(450, PlayerWindowMorphLogic.MORPH_DURATION_MS)
        assertEquals(0.5f, PlayerWindowMorphLogic.SETTLE_EPSILON_DP, 1e-6f)
        assertEquals(320f, B.minWidthDp, 1e-6f)
        assertEquals(2700f, B.maxWidthDp, 1e-6f)
    }

    @Test
    fun sanitize_clampsToBoundsAndRecoversFromInvalidValues() {
        val normal = PlayerWindowMorphLogic.sanitize(1360f, 765f)
        assertEquals(1360f, normal.widthDp, 1e-4f)
        assertEquals(765f, normal.heightDp, 1e-4f)
        assertFalse(normal.isPortrait)

        val portrait = PlayerWindowMorphLogic.sanitize(540f, 960f)
        assertTrue(portrait.isPortrait)
        assertEquals(540f / 960f, portrait.aspect, 1e-4f)

        val clampedLow = PlayerWindowMorphLogic.sanitize(100f, 50f)
        assertEquals(B.minWidthDp, clampedLow.widthDp, 1e-4f)
        assertEquals(B.minHeightDp, clampedLow.heightDp, 1e-4f)

        val clampedHigh = PlayerWindowMorphLogic.sanitize(5000f, 4000f)
        assertEquals(B.maxWidthDp, clampedHigh.widthDp, 1e-4f)
        assertEquals(B.maxHeightDp, clampedHigh.heightDp, 1e-4f)

        val invalid = PlayerWindowMorphLogic.sanitize(Float.NaN, Float.POSITIVE_INFINITY)
        assertEquals(B.fallback, invalid)

        val nonPositive = PlayerWindowMorphLogic.sanitize(-10f, 0f)
        assertEquals(B.fallback, nonPositive)
    }

    @Test
    fun shouldAnimateAndDuration_respectReduceMotionStageHiddenAndTolerance() {
        val landscape = MorphSizeDp(1360f, 765f)
        val portrait = MorphSizeDp(540f, 960f)
        val nearSame = MorphSizeDp(1360.3f, 765.2f)

        assertTrue(PlayerWindowMorphLogic.shouldAnimate(landscape, portrait, reduceMotion = false))
        assertEquals(
            450,
            PlayerWindowMorphLogic.resolveDurationMs(landscape, portrait, reduceMotion = false),
        )

        // Reduce Motion jumps immediately.
        assertFalse(PlayerWindowMorphLogic.shouldAnimate(landscape, portrait, reduceMotion = true))
        assertEquals(
            0,
            PlayerWindowMorphLogic.resolveDurationMs(landscape, portrait, reduceMotion = true),
        )

        // Hidden behind Full-Space theater stage jumps immediately.
        assertFalse(
            PlayerWindowMorphLogic.shouldAnimate(
                landscape,
                portrait,
                reduceMotion = false,
                hiddenBehindStage = true,
            ),
        )
        assertEquals(
            0,
            PlayerWindowMorphLogic.resolveDurationMs(
                landscape,
                portrait,
                reduceMotion = false,
                hiddenBehindStage = true,
            ),
        )

        // Within 0.5dp tolerance skips redundant animation.
        assertTrue(PlayerWindowMorphLogic.isWithinTolerance(landscape, nearSame))
        assertFalse(PlayerWindowMorphLogic.shouldAnimate(landscape, nearSame, reduceMotion = false))
        assertEquals(
            0,
            PlayerWindowMorphLogic.resolveDurationMs(landscape, nearSame, reduceMotion = false),
        )
    }

    @Test
    fun interpolate_exactEndpointsMidpointAndContinuousMidFlightRetarget() {
        val landscape = MorphSizeDp(1360f, 765f)
        val portrait = MorphSizeDp(540f, 960f)
        val imax = MorphSizeDp(1760f, 990f)

        assertEquals(landscape, PlayerWindowMorphLogic.interpolate(landscape, portrait, 0f))
        assertEquals(portrait, PlayerWindowMorphLogic.interpolate(landscape, portrait, 1f))
        assertEquals(landscape, PlayerWindowMorphLogic.interpolate(landscape, portrait, -0.5f))
        assertEquals(portrait, PlayerWindowMorphLogic.interpolate(landscape, portrait, 1.5f))
        assertEquals(portrait, PlayerWindowMorphLogic.interpolate(landscape, portrait, Float.NaN))

        val mid = PlayerWindowMorphLogic.interpolate(landscape, portrait, 0.5f)
        assertEquals(950f, mid.widthDp, 1e-4f)
        assertEquals(862.5f, mid.heightDp, 1e-4f)

        // Simulate mid-flight retargeting from `mid` to `imax`: starts continuously at `mid`.
        val retargetStart = PlayerWindowMorphLogic.interpolate(mid, imax, 0f)
        assertEquals(mid, retargetStart)
        val retargetHalf = PlayerWindowMorphLogic.interpolate(mid, imax, 0.5f)
        assertEquals((950f + 1760f) / 2f, retargetHalf.widthDp, 1e-4f)
        assertEquals((862.5f + 990f) / 2f, retargetHalf.heightDp, 1e-4f)
    }

    @Test
    fun reduceMotionScaleDetection_matchesAndroidAnimatorScaleSemantics() {
        assertTrue(PlayerWindowMorphLogic.isReduceMotionScale(0f))
        assertTrue(PlayerWindowMorphLogic.isReduceMotionScale(-1f))
        assertTrue(PlayerWindowMorphLogic.isReduceMotionScale(Float.NaN))
        assertTrue(PlayerWindowMorphLogic.isReduceMotionScale(Float.POSITIVE_INFINITY))
        assertFalse(PlayerWindowMorphLogic.isReduceMotionScale(1f))
        assertFalse(PlayerWindowMorphLogic.isReduceMotionScale(0.5f))
        assertFalse(PlayerWindowMorphLogic.isReduceMotionScale(0.01f))
    }

    @Test
    fun pixelFrameDedup_skipsIdenticalFramesAndRejectsNonPositive() {
        val k1 = PlayerWindowMorphLogic.packPixelSizeKey(1360, 765)
        val k2 = PlayerWindowMorphLogic.packPixelSizeKey(1360, 766)
        val k3 = PlayerWindowMorphLogic.packPixelSizeKey(1361, 765)
        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)

        assertTrue(PlayerWindowMorphLogic.shouldPushPixelFrame(0L, 1360, 765))
        assertFalse(PlayerWindowMorphLogic.shouldPushPixelFrame(k1, 1360, 765))
        assertTrue(PlayerWindowMorphLogic.shouldPushPixelFrame(k1, 1360, 766))
        assertFalse(PlayerWindowMorphLogic.shouldPushPixelFrame(0L, 0, 765))
        assertFalse(PlayerWindowMorphLogic.shouldPushPixelFrame(0L, 1360, -1))
    }

    @Test
    fun customBoundsAreHonouredAndInvertedBoundsNeverThrow() {
        val pili = MorphBounds(400f, 225f, 2000f, 1500f, MorphSizeDp(1280f, 720f))
        assertEquals(2000f, PlayerWindowMorphLogic.sanitize(5000f, 300f, pili).widthDp, 1e-4f)
        assertEquals(MorphSizeDp(1280f, 720f), PlayerWindowMorphLogic.sanitize(Float.NaN, -1f, pili))
        val broken = MorphBounds(500f, 500f, 100f, Float.NaN, MorphSizeDp(1f, 1f))
        val r = PlayerWindowMorphLogic.sanitize(300f, 300f, broken)
        assertEquals(500f, r.widthDp, 1e-4f)
        assertEquals(500f, r.heightDp, 1e-4f)
    }
}
