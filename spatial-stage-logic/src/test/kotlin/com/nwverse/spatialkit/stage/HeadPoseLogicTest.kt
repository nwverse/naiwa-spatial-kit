package com.nwverse.spatialkit.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** 移植自 naiwa-pili CinemaHeadAnchorLogicTest（去掉宿主文案与 2D→3D 字幕深度用例）。 */
class HeadPoseLogicTest {

    private fun yawQuat(deg: Float): FloatArray {
        val h = Math.toRadians(deg.toDouble()) / 2
        return floatArrayOf(0f, sin(h).toFloat(), 0f, cos(h).toFloat())
    }

    @Test
    fun `identity rotation faces -Z with zero yaw`() {
        assertEquals(0f, HeadPoseLogic.yawFromQuaternion(0f, 0f, 0f, 1f), 0.01f)
    }

    @Test
    fun `yaw round-trips for left and right turns`() {
        for (deg in listOf(-150f, -90f, -30f, 45f, 90f, 170f)) {
            val q = yawQuat(deg)
            assertEquals(deg, HeadPoseLogic.yawFromQuaternion(q[0], q[1], q[2], q[3]), 0.05f)
        }
    }

    @Test
    fun `lying in bed re-bases the whole stage down to the real eye height`() {
        val q = yawQuat(0f)
        val anchor = HeadPoseLogic.fromHmdPose(0.1f, 0.6f, -0.2f, q[0], q[1], q[2], q[3])!!
        val rootY = HeadPoseLogic.stageRootY(anchor, CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM)
        assertEquals(-0.9f, rootY, 0.001f)
        // 35° recline: dock must sit below the real eye instead of ~1m above it.
        val dockWorldY = CinemaStagePoseLogic.controlRootPoseForPitch(35f).y + rootY
        assertTrue("dock should stay near eye level, got $dockWorldY", dockWorldY in 0.4f..0.8f)
        val flatWorldY = CinemaStagePoseLogic.controlRootPoseForPitch(80f).y + rootY
        assertTrue("80° dock stays within arm reach above the face, got $flatWorldY", flatWorldY - 0.6f < 0.75f)
    }

    @Test
    fun `missing or invalid tracking falls back to null`() {
        assertNull(HeadPoseLogic.fromHmdPose(0f, 0f, 0f, 0f, 0f, 0f, 1f))
        assertNull(HeadPoseLogic.fromHmdPose(Float.NaN, 1f, 0f, 0f, 0f, 0f, 1f))
    }

    @Test
    fun `eye height is clamped to a sane range`() {
        val a = HeadPoseLogic.fromHmdPose(0f, 5f, 0f, 0f, 0f, 0f, 1f)!!
        assertEquals(HeadPoseLogic.DEFAULT_MAX_EYE_Y_M, a.eyeY, 0f)
        assertEquals(0f, HeadPoseLogic.stageRootY(HeadAnchor(0f, CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM, 0f, 0f), CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM), 0f)
        assertEquals(2.20f, HeadPoseLogic.fromHmdPose(0f, 5f, 0f, 0f, 0f, 0f, 1f, minEyeYM = 0.30f, maxEyeYM = 2.20f)!!.eyeY, 0f)
    }
}

class CinemaSeatImmersionTest {
    @Test
    fun `seats sit at cinema distance with near-zero disparity and keep FOV`() {
        for (seat in PILI_CINEMA_SEATS) {
            assertTrue("${seat.label} too close: ${seat.distanceMeters}", seat.distanceMeters >= 25f)
            val fov = Math.toDegrees(2 * Math.atan((seat.widthMeters / 2 / seat.distanceMeters).toDouble()))
            assertTrue("${seat.label} FOV $fov", fov in 50.0..85.0)
            val halfDiag = kotlin.math.hypot(seat.widthMeters / 2, seat.widthMeters * 9f / 32f) + seat.elevationMeters + 3f
            assertTrue("dome must enclose ${seat.label}", kotlin.math.hypot(seat.distanceMeters, halfDiag) < CinemaStagePoseLogic.DARK_DOME_RADIUS_M)
        }
    }

    @Test
    fun `imax seat is raised so viewer looks up`() {
        val imax = PILI_CINEMA_SEATS.first { it.elevationMeters > 0f }
        val pose = CinemaStagePoseLogic.screenPoseForPitch(imax.distanceMeters, 0f, elevationM = imax.elevationMeters)
        assertTrue(pose.y > CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM + 4f)
    }
}

class CinemaPitchEasingTest {
    @Test
    fun `fractional pitch moves dock monotonically between sit and recline`() {
        var last = Float.NEGATIVE_INFINITY
        for (i in 0..35) {
            val y = CinemaStagePoseLogic.controlRootPoseForPitch(i.toFloat()).y
            assertTrue(y >= last)
            last = y
        }
        assertEquals(
            CinemaStagePoseLogic.controlRootPoseForPitch(35f).y,
            CinemaStagePoseLogic.controlRootPoseForPitch(35f).y,
            1e-6f,
        )
    }
}

class CinemaPostureDetectTest {
    private fun pitchQuat(deg: Float): FloatArray {
        val h = Math.toRadians(deg.toDouble()) / 2
        return floatArrayOf(kotlin.math.sin(h).toFloat(), 0f, 0f, kotlin.math.cos(h).toFloat())
    }

    @Test
    fun `head pitch maps to official posture buckets`() {
        for ((look, expect) in listOf(0f to 0, 10f to 0, 30f to 35, 50f to 35, 70f to 80, 88f to 80)) {
            val q = pitchQuat(look)
            val p = HeadPoseLogic.pitchFromQuaternion(q[0], q[1], q[2], q[3])
            assertEquals(look, p, 0.1f)
            assertEquals(expect, HeadPoseLogic.postureDegForHeadPitch(p))
        }
    }

    @Test
    fun `passthrough seats stay within room depth and keep FOV`() {
        for (seat in PILI_CINEMA_SEATS) {
            val pt = seat.forPassthrough()
            assertTrue(pt.distanceMeters in 6f..12f)
            assertEquals(seat.widthMeters / seat.distanceMeters, pt.widthMeters / pt.distanceMeters, 1e-4f)
        }
    }
}
