package com.nwverse.spatialkit.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 移植自 naiwa-pili CinemaDockFollowLogicTest。 */
class PiliCinemaDockFollowLogicTest {
    private val b = DockPlacementBounds.PILI


    private val logic = CinemaDockFollowLogic

    @Test
    fun `wrap keeps angles in -180 to 180`() {
        assertEquals(-170f, logic.wrapDeg(190f), 1e-3f)
        assertEquals(180f, logic.wrapDeg(-180f), 1e-3f)
        assertEquals(10f, logic.wrapDeg(730f), 1e-3f)
        assertEquals(-20f, logic.deltaDeg(170f, 150f), 1e-3f)
    }

    @Test
    fun `delta across the 180 seam takes the short way`() {
        assertEquals(20f, logic.deltaDeg(170f, -170f), 1e-3f)
        assertEquals(-20f, logic.deltaDeg(-170f, 170f), 1e-3f)
        assertEquals(190f, logic.shortestTarget(170f, -170f), 1e-3f)
    }

    @Test
    fun `small head turns never move the dock`() {
        var state = DockFollowState()
        for (t in 0L..5_000L step 100L) {
            val step = logic.step(state, dockYawDeg = 0f, headYawDeg = 30f, nowMs = t)
            assertNull(step.targetYawDeg)
            state = step.state
        }
    }

    @Test
    fun `dock follows only after the dwell time`() {
        var state = DockFollowState()
        var step = logic.step(state, 0f, 50f, 1_000L)
        assertNull(step.targetYawDeg)
        state = step.state
        step = logic.step(state, 0f, 50f, 1_999L)
        assertNull(step.targetYawDeg)
        state = step.state
        step = logic.step(state, 0f, 52f, 2_000L)
        assertEquals(52f, step.targetYawDeg!!, 1e-3f)
        assertEquals(-1L, step.state.outsideSinceMs)
    }

    @Test
    fun `returning inside the band resets the timer`() {
        var step = logic.step(DockFollowState(), 0f, 40f, 0L)
        step = logic.step(step.state, 0f, 20f, 500L)
        assertEquals(-1L, step.state.outsideSinceMs)
        step = logic.step(step.state, 0f, 40f, 900L)
        step = logic.step(step.state, 0f, 40f, 1_800L)
        assertNull("timer restarted at 900ms", step.targetYawDeg)
        step = logic.step(step.state, 0f, 40f, 1_900L)
        assertNotNull(step.targetYawDeg)
    }

    @Test
    fun `hysteresis band keeps the timer without firing`() {
        var step = logic.step(DockFollowState(), 0f, 40f, 0L)
        step = logic.step(step.state, 0f, 32f, 600L)
        assertEquals(0L, step.state.outsideSinceMs)
        assertNull(step.targetYawDeg)
        step = logic.step(step.state, 0f, 32f, 5_000L)
        assertNull("inside the band never fires", step.targetYawDeg)
        step = logic.step(step.state, 0f, 36f, 5_100L)
        assertNotNull("timer survived the band", step.targetYawDeg)
    }

    @Test
    fun `fresh entry inside the band does not start the timer`() {
        val step = logic.step(DockFollowState(), 0f, 32f, 0L)
        assertEquals(-1L, step.state.outsideSinceMs)
    }

    @Test
    fun `follow target crosses the seam the short way`() {
        var step = logic.step(DockFollowState(), 160f, -150f, 0L)
        step = logic.step(step.state, 160f, -150f, 1_000L)
        assertEquals(210f, step.targetYawDeg!!, 1e-3f)
    }

    @Test
    fun `follow is disabled while reclined`() {
        assertTrue(logic.followAllowed(0f))
        assertTrue(!logic.followAllowed(35f))
    }

    @Test
    fun `placement clamps distance yaw and lift`() {
        val p = CinemaDockPlacementLogic.clamp(DockPlacement(3f, 200f, 1f), b)
        assertEquals(b.maxDistanceM, p.distanceM, 1e-4f)
        assertEquals(-75f, p.yawDeg, 1e-4f)
        assertEquals(b.maxLiftM, p.liftM, 1e-4f)
        val n = CinemaDockPlacementLogic.clamp(DockPlacement(Float.NaN, Float.NaN, Float.NaN), b)
        assertEquals(b.default, n)
    }

    @Test
    fun `pulling the dock toward the viewer shortens the distance`() {
        val p = CinemaDockPlacementLogic.applyDrag(DockPlacement(0.8f, 0f, 0f), 0f, 0.05f, 0.2f, 0f, b)
        assertEquals(0.6f, p.distanceM, 1e-4f)
        assertEquals(0f, p.yawDeg, 1e-3f)
        assertEquals(0.05f, p.liftM, 1e-4f)
        val near = CinemaDockPlacementLogic.applyDrag(p, 0f, 0f, 1f, 0f, b)
        assertEquals(b.minDistanceM, near.distanceM, 1e-4f)
    }

    @Test
    fun `sideways drag orbits the dock around the head`() {
        val p = CinemaDockPlacementLogic.applyDrag(DockPlacement(1f, 0f, 0f), -1f, 0f, 0f, 0f, b)
        // Dragging left by 1m at 1m distance swings the dock 45 degrees to the left (positive yaw).
        assertEquals(45f, p.yawDeg, 1e-2f)
        assertEquals(Math.sqrt(2.0).toFloat().coerceAtMost(1.2f), p.distanceM, 1e-4f)
        val r = CinemaDockPlacementLogic.applyDrag(DockPlacement(0.7f, 10f, 0f), 0f, 0f, 0f, 15f, b)
        assertEquals(25f, r.yawDeg, 1e-3f)
        assertEquals(0.7f, r.distanceM, 1e-4f)
    }

    @Test
    fun `world drag un-rotates dock heading so pull-toward-viewer stays accurate after yaw`() {
        // Dock turned +90 deg left (facing +X, sitting at x=-0.8, z=0); pulling along world +X pulls toward viewer!
        val pulled = CinemaDockPlacementLogic.applyWorldDrag(
            DockPlacement(0.8f, 0f, 0f),
            dxWorldM = 0.2f,
            dyWorldM = 0f,
            dzWorldM = 0f,
            rotateYawDeg = 0f,
            dockHeadingDeg = 90f,
            bounds = b,
        )
        assertEquals(0.6f, pulled.distanceM, 1e-3f)
        assertEquals(0f, pulled.yawDeg, 1e-2f)
    }
}

class PiliCinemaStagePivotLogicTest {
    @Test
    fun `pivot rotation about the eye reproduces the lie-down arc`() {
        val eye = CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM
        for (seat in PILI_CINEMA_SEATS) {
            val sit = CinemaStagePoseLogic.screenPoseForPitch(seat.distanceMeters, 0f, elevationM = seat.elevationMeters)
            for (p in listOf(0f, 20f, 35f, 80f)) {
                val want = CinemaStagePoseLogic.screenPoseForPitch(seat.distanceMeters, p, elevationM = seat.elevationMeters)
                val (dy, dz) = CinemaStagePivotLogic.rotateAboutEyeX(sit.y - eye, sit.z, p)
                assertEquals(want.y, dy + eye, 1e-3f)
                assertEquals(want.z, dz, 1e-3f)
            }
        }
        val dockSit = CinemaStagePoseLogic.controlRootPoseForPitch(0f)
        val dockLie = CinemaStagePoseLogic.controlRootPoseForPitch(80f)
        val (dy, dz) = CinemaStagePivotLogic.rotateAboutEyeX(dockSit.y - eye, dockSit.z, 80f)
        assertEquals(dockLie.y, dy + eye, 1e-3f)
        assertEquals(dockLie.z, dz, 1e-3f)
        assertEquals(dockLie.pitchDeg, dockSit.pitchDeg + 80f, 1e-3f)
    }

    @Test
    fun `dock distance scales the reach along the same drop angle`() {
        val near = CinemaStagePoseLogic.controlRootPoseForPitch(0f, distanceM = 0.4f)
        val far = CinemaStagePoseLogic.controlRootPoseForPitch(0f, distanceM = 1.2f)
        val eye = CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM
        assertEquals(-0.4f, near.z, 1e-4f)
        assertEquals((near.y - eye) * 3f, far.y - eye, 1e-4f)
    }
}
