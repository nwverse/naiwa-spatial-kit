package com.nwverse.spatialkit.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** 移植自 naiwa-player CinemaDockFollowLogicTest（源码路径守卫改由本仓 KitSourceGuardTest 负责）。 */
class PlayerCinemaDockFollowLogicTest {

    private val b = DockPlacementBounds.PLAYER

    private val logic = CinemaDockFollowLogic

    @Test
    fun wrapAndDeltaKeepAnglesNormalizedAndUseShortestArc() {
        assertEquals(-170f, logic.wrapDeg(190f), 1e-3f)
        assertEquals(180f, logic.wrapDeg(-180f), 1e-3f)
        assertEquals(10f, logic.wrapDeg(730f), 1e-3f)
        assertEquals(0f, logic.wrapDeg(Float.NaN), 1e-3f)
        assertEquals(0f, logic.wrapDeg(Float.POSITIVE_INFINITY), 1e-3f)

        assertEquals(-20f, logic.deltaDeg(170f, 150f), 1e-3f)
        assertEquals(20f, logic.deltaDeg(170f, -170f), 1e-3f)
        assertEquals(-20f, logic.deltaDeg(-170f, 170f), 1e-3f)
        assertEquals(190f, logic.shortestTarget(170f, -170f), 1e-3f)
    }

    @Test
    fun smallHeadTurnsNeverMoveDock() {
        var state = DockFollowState()
        for (t in 0L..5_000L step 100L) {
            val step = logic.step(state, dockYawDeg = 0f, headYawDeg = 30f, nowMs = t)
            assertNull(step.targetYawDeg)
            assertEquals(-1L, step.state.outsideSinceMs)
            state = step.state
        }
    }

    @Test
    fun dockFollowsOnlyAfterFullDwellDurationBeyondTriggerAngle() {
        var state = DockFollowState()
        var step = logic.step(state, 0f, 36f, 1_000L)
        assertNull(step.targetYawDeg)
        assertEquals(1_000L, step.state.outsideSinceMs)
        state = step.state

        step = logic.step(state, 0f, 50f, 1_999L)
        assertNull(step.targetYawDeg)
        assertEquals(1_000L, step.state.outsideSinceMs)
        state = step.state

        step = logic.step(state, 0f, 52f, 2_000L)
        assertNotNull(step.targetYawDeg)
        assertEquals(52f, step.targetYawDeg!!, 1e-3f)
        assertEquals(-1L, step.state.outsideSinceMs)
    }

    @Test
    fun returningInsideThirtyDegreesClearsTimer() {
        var step = logic.step(DockFollowState(), 0f, 40f, 0L)
        assertEquals(0L, step.state.outsideSinceMs)

        // Return to 30° (<= FOLLOW_RESET_DEG) clears timer immediately
        step = logic.step(step.state, 0f, 30f, 500L)
        assertEquals(-1L, step.state.outsideSinceMs)
        assertNull(step.targetYawDeg)

        // Re-exceeding at 900 ms must wait a fresh 1000 ms (not fire at 1800 ms)
        step = logic.step(step.state, 0f, 40f, 900L)
        assertEquals(900L, step.state.outsideSinceMs)
        step = logic.step(step.state, 0f, 40f, 1_899L)
        assertNull("Timer must restart from 900 ms", step.targetYawDeg)
        step = logic.step(step.state, 0f, 40f, 1_900L)
        assertNotNull(step.targetYawDeg)
        assertEquals(40f, step.targetYawDeg!!, 1e-3f)
    }

    @Test
    fun hysteresisBandPreservesActiveTimerWithoutFiringAndIgnoresFreshEntry() {
        // Fresh entry inside (30°, 35°] does not start timer
        val fresh = logic.step(DockFollowState(), 0f, 32f, 0L)
        assertEquals(-1L, fresh.state.outsideSinceMs)
        assertNull(fresh.targetYawDeg)

        // Active timer survives jitter inside (30°, 35°], never fires while in band
        var step = logic.step(DockFollowState(), 0f, 40f, 0L)
        step = logic.step(step.state, 0f, 32f, 600L)
        assertEquals(0L, step.state.outsideSinceMs)
        assertNull(step.targetYawDeg)

        step = logic.step(step.state, 0f, 32f, 5_000L)
        assertNull("Inside hysteresis band must not fire", step.targetYawDeg)
        assertEquals(0L, step.state.outsideSinceMs)

        // Stepping back above 35° fires using preserved start timestamp
        step = logic.step(step.state, 0f, 36f, 5_100L)
        assertNotNull("Timer survived hysteresis band", step.targetYawDeg)
        assertEquals(36f, step.targetYawDeg!!, 1e-3f)
    }

    @Test
    fun followTargetCrosses180SeamViaShortestArc() {
        var step = logic.step(DockFollowState(), 160f, -150f, 0L)
        assertNull(step.targetYawDeg)
        step = logic.step(step.state, 160f, -150f, 1_000L)
        assertNotNull(step.targetYawDeg)
        assertEquals(210f, step.targetYawDeg!!, 1e-3f)
    }

    @Test
    fun followGatedToSeatedNonPanoramicOnly() {
        assertTrue(logic.followAllowed(0f, isPanoramic = false))
        assertTrue(logic.followAllowed(5f, isPanoramic = false))
        assertFalse(logic.followAllowed(5.1f, isPanoramic = false))
        assertFalse(logic.followAllowed(35f, isPanoramic = false))
        assertFalse(logic.followAllowed(80f, isPanoramic = false))
        assertFalse(logic.followAllowed(0f, isPanoramic = true))
        assertFalse(logic.followAllowed(Float.NaN, isPanoramic = false))
    }

    @Test
    fun placementClampsDistanceYawLiftAndHandlesNonFiniteValues() {
        val high = CinemaDockPlacementLogic.clamp(DockPlacement(distanceM = 3.5f, yawDeg = 120f, liftM = 1.0f), b)
        assertEquals(b.maxDistanceM, high.distanceM, 1e-4f)
        assertEquals(b.maxYawDeg, high.yawDeg, 1e-4f)
        assertEquals(b.maxLiftM, high.liftM, 1e-4f)

        val low = CinemaDockPlacementLogic.clamp(DockPlacement(distanceM = 0.05f, yawDeg = -140f, liftM = -0.9f), b)
        assertEquals(b.minDistanceM, low.distanceM, 1e-4f)
        assertEquals(-b.maxYawDeg, low.yawDeg, 1e-4f)
        assertEquals(-b.maxLiftM, low.liftM, 1e-4f)

        // Wrap around 200° -> -160° -> clamped to -75°
        val wrapped = CinemaDockPlacementLogic.clamp(DockPlacement(0.8f, 200f, 0f), b)
        assertEquals(-b.maxYawDeg, wrapped.yawDeg, 1e-4f)

        val fallback = CinemaDockPlacementLogic.clamp(DockPlacement(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY), b)
        assertEquals(b.default, fallback)
        assertTrue(CinemaDockPlacementLogic.isDefault(fallback, b))
    }

    @Test
    fun dragPullLiftOrbitRotateAndResetBehaveDeterministically() {
        val start = DockPlacement(distanceM = 0.8f, yawDeg = 0f, liftM = 0f)
        // Pull 0.2m toward viewer (+Z) and lift +0.05m (+Y)
        val pulled = CinemaDockPlacementLogic.applyDrag(start, dxM = 0f, dyM = 0.05f, dzM = 0.2f, rotateYawDeg = 0f, bounds = b)
        assertEquals(0.6f, pulled.distanceM, 1e-4f)
        assertEquals(0f, pulled.yawDeg, 1e-3f)
        assertEquals(0.05f, pulled.liftM, 1e-4f)
        assertFalse(CinemaDockPlacementLogic.isDefault(pulled, b))

        // Over-pull clamps cleanly at MIN_DISTANCE_M (0.4 m)
        val tooClose = CinemaDockPlacementLogic.applyDrag(pulled, dxM = 0f, dyM = 0f, dzM = 1.0f, rotateYawDeg = 0f, bounds = b)
        assertEquals(b.minDistanceM, tooClose.distanceM, 1e-4f)

        // Sideways drag left (-1m at 1m distance) orbits +45° left and clamps distance to 1.2m
        val orbited = CinemaDockPlacementLogic.applyDrag(DockPlacement(1.0f, 0f, 0f), dxM = -1.0f, dyM = 0f, dzM = 0f, rotateYawDeg = 0f, bounds = b)
        assertEquals(45f, orbited.yawDeg, 1e-2f)
        assertEquals(sqrt(2.0).toFloat().coerceAtMost(b.maxDistanceM), orbited.distanceM, 1e-4f)

        // Pure Y-axis rotation preserves distance & lift
        val rotated = CinemaDockPlacementLogic.applyDrag(DockPlacement(0.7f, 10f, 0.1f), dxM = 0f, dyM = 0f, dzM = 0f, rotateYawDeg = 15f, bounds = b)
        assertEquals(25f, rotated.yawDeg, 1e-3f)
        assertEquals(0.7f, rotated.distanceM, 1e-4f)
        assertEquals(0.1f, rotated.liftM, 1e-4f)

        // Reset restores exact default placement
        assertTrue(CinemaDockPlacementLogic.isDefault(b.default, b))
        assertEquals(0.60f, b.default.distanceM, 1e-4f)
        assertEquals(0f, b.default.yawDeg, 1e-4f)
        assertEquals(0f, b.default.liftM, 1e-4f)
    }

    @Test
    fun pivotRotationReproducesExactControlBarReclineArcAndEntryPushFraction() {
        // naiwa-player SpatialExperienceLogic.controlBarPoseForPitch: 0.60 m, 30° depression, eye tilt applied separately.
        val defaultLocal = CinemaDockPlacementLogic.seatedLocalOffset(b.default, 30f, b)
        val y0 = -0.60f * kotlin.math.tan(Math.toRadians(30.0)).toFloat()
        val z0 = -0.60f
        assertEquals(y0, defaultLocal.y, 1e-4f)
        assertEquals(z0, defaultLocal.z, 1e-4f)
        for (pitch in listOf(0f, 20f, 35f, 80f)) {
            val r = Math.toRadians(pitch.toDouble())
            val c = kotlin.math.cos(r).toFloat()
            val sn = kotlin.math.sin(r).toFloat()
            val (dy, dz) = CinemaStagePivotLogic.rotateAboutEyeX(defaultLocal.y, defaultLocal.z, pitch)
            assertEquals("y mismatch at pitch=$pitch", y0 * c - z0 * sn, dy, 1e-3f)
            assertEquals("z mismatch at pitch=$pitch", z0 * c + y0 * sn, dz, 1e-3f)
        }

        // Entry push starts at 55% distance (pulled forward by 45% of seat distance)
        assertEquals(37f * 0.45f, CinemaStagePivotLogic.entryPullStartZ(37f), 1e-3f)
        assertEquals(0f, CinemaStagePivotLogic.entryPullStartZ(0f), 1e-4f)
        assertEquals(0f, CinemaStagePivotLogic.entryPullStartZ(Float.NaN), 1e-4f)
    }
}
