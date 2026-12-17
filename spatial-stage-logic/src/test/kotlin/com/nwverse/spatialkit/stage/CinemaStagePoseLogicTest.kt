package com.nwverse.spatialkit.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaStagePoseLogicTest {

    @Test
    fun `near-field theater control dock sits comfortably below eye level and tilts toward viewer`() {
        val y = CinemaStagePoseLogic.controlPanelY()
        assertTrue("Dock should sit below eye height (1.50m), got $y", y < CinemaStagePoseLogic.DEFAULT_CONFIG.eyeBaseHeightM)
        assertTrue("Dock should stay above knee height (>0.85m), got $y", y > 0.85f)
        assertTrue("Dock should tilt upward toward eyes (negative X pitch)", CinemaStagePoseLogic.DEFAULT_CONFIG.controlPanelPitchDeg < 0f)
        assertTrue("Near-field reach should match official PICO player (0.60m..0.85m)", CinemaStagePoseLogic.DEFAULT_CONFIG.controlPanelDistanceM in 0.60f..0.85f)
        assertTrue("Near-field physical scale should keep angular size balanced", PiliDock.CONTROL_PANEL_SCALE in 0.55f..0.75f)
    }

    @Test
    fun `lock button suppresses accidental screen taps while locked`() {
        assertTrue(CinemaStagePoseLogic.shouldScreenTapToggleControls(locked = false))
        assertFalse(CinemaStagePoseLogic.shouldScreenTapToggleControls(locked = true))
    }

    @Test
    fun `cinema seats use true distant IMAX convergence distances`() {
        assertEquals(4, PILI_CINEMA_SEATS.size)
        assertTrue(PILI_CINEMA_SEATS.all { it.distanceMeters >= 25.0f && it.widthMeters >= 40.0f })
        val farthestSeat = PILI_CINEMA_SEATS.maxOf { it.distanceMeters }
        assertTrue(
            "Tap shell (${CinemaStagePoseLogic.STAGE_TAP_SHELL_RADIUS_M}m) must sit behind farthest screen (${farthestSeat}m)",
            CinemaStagePoseLogic.STAGE_TAP_SHELL_RADIUS_M > farthestSeat,
        )
        assertTrue(
            "Tap shell must stay inside dark dome (${CinemaStagePoseLogic.DARK_DOME_RADIUS_M}m)",
            CinemaStagePoseLogic.STAGE_TAP_SHELL_RADIUS_M < CinemaStagePoseLogic.DARK_DOME_RADIUS_M,
        )
    }

    @Test
    fun `lock micro-dot and grab bar never overlap the dock or each other across DPI scales`() {
        val s = PiliDock.CONTROL_PANEL_SCALE
        for (metersPerDp in listOf(0.0006f, 0.00074f, 0.0008f, 0.0010f, 0.0012f)) {
            val dockH = PiliDock.DOCK_PANEL_HEIGHT_DP * metersPerDp * s
            val lockH = PiliDock.LOCK_PANEL_SIZE_DP * metersPerDp * s
            val dockGap = PiliDock.DOCK_TO_LOCK_GAP_DP * metersPerDp * s
            val grabGap = PiliDock.LOCK_TO_GRAB_GAP_DP * metersPerDp * s
            val layout = CinemaStagePoseLogic.solveDockAccessoriesLayout(dockH, lockH, dockGap, grabGap)

            val lockTopY = layout.lockCenterY + lockH / 2f
            val grabHitTopY = layout.grabCenterY + CinemaStagePoseLogic.GRAB_HIT_HEIGHT_M / 2f
            assertEquals("coplanar lock Z", 0f, layout.lockZ, 1e-6f)
            assertEquals("coplanar grab Z", 0f, layout.grabZ, 1e-6f)
            assertTrue(
                "Lock top ($lockTopY) must stay strictly below dock bottom (${layout.dockBottomY}) at $metersPerDp m/dp",
                layout.dockBottomY - lockTopY >= dockGap - 1e-4f,
            )
            assertTrue(
                "Grab hit top ($grabHitTopY) must stay strictly below lock bottom (${layout.lockBottomY}) at $metersPerDp m/dp",
                layout.lockBottomY - grabHitTopY >= grabGap - 1e-4f,
            )
        }
    }

    @Test
    fun `accessory layout and pitch tolerate non-finite input`() {
        val l = CinemaStagePoseLogic.solveDockAccessoriesLayout(Float.NaN, -1f, Float.POSITIVE_INFINITY, 0.01f)
        assertEquals(0f, l.dockBottomY, 0f)
        assertTrue(l.grabCenterY.isFinite())
        assertEquals(0f, CinemaStagePoseLogic.screenPoseForPitch(37f, Float.NaN).pitchDeg, 0f)
        assertEquals(80f, CinemaStagePoseLogic.screenPoseForPitch(37f, 120f).pitchDeg, 0f)
    }
}
