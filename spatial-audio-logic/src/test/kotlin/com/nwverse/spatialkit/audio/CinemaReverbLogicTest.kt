package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaReverbLogicTest {

    @Test
    fun defaultLevelIsOffAndNamesRoundTripCaseInsensitive() {
        assertEquals(CinemaReverbLevel.OFF, CinemaReverbLevel.DEFAULT)
        assertEquals(CinemaReverbLevel.OFF, CinemaReverbLevel.fromName(null))
        assertEquals(CinemaReverbLevel.OFF, CinemaReverbLevel.fromName("unknown"))
        assertEquals(CinemaReverbLevel.OFF, CinemaReverbLevel.fromName("off"))
        assertEquals(CinemaReverbLevel.LIGHT, CinemaReverbLevel.fromName(" light "))
        assertEquals(CinemaReverbLevel.MEDIUM, CinemaReverbLevel.fromName(" medium "))
        for (level in CinemaReverbLevel.entries) {
            assertEquals(level, CinemaReverbLevel.fromName(level.name))
        }
        assertEquals(CinemaReverbLevel.LIGHT, CinemaReverbLevel.OFF.next())
        assertEquals(CinemaReverbLevel.MEDIUM, CinemaReverbLevel.LIGHT.next())
        assertEquals(CinemaReverbLevel.OFF, CinemaReverbLevel.MEDIUM.next())
    }

    @Test
    fun reverbActiveOnlyInCinemaWhenNotOff() {
        for (level in CinemaReverbLevel.entries) {
            assertFalse(CinemaReverbLogic.active(level, AudioStage.WINDOW))
            assertNull(CinemaReverbLogic.envReverb(level, AudioStage.WINDOW, 37f))
            assertEquals(0f, CinemaReverbLogic.objectReverbVolume(level, AudioStage.WINDOW, 37f), 0f)
        }
        assertFalse(CinemaReverbLogic.active(CinemaReverbLevel.OFF, AudioStage.CINEMA))
        assertNull(CinemaReverbLogic.envReverb(CinemaReverbLevel.OFF, AudioStage.CINEMA, 37f))
        assertEquals(0f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.OFF, AudioStage.CINEMA, 37f), 0f)
        assertTrue(CinemaReverbLogic.active(CinemaReverbLevel.LIGHT, AudioStage.CINEMA))
        assertTrue(CinemaReverbLogic.active(CinemaReverbLevel.MEDIUM, AudioStage.CINEMA))
    }

    @Test
    fun lightBaselineMatchesSpecAtFrontSeat() {
        val p = CinemaReverbLogic.envReverb(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 25f)
        assertNotNull(p)
        p!!
        assertEquals(900, p.decayTimeMs)
        assertEquals(25, p.reverbDelayMs)
        assertEquals(15, p.reflectionsDelayMs)
        assertEquals(-1600, p.reverbLevelMb)
        assertEquals(0.22f, p.sendLevel, 1e-4f)
    }

    @Test
    fun mediumIsStrongerAndFarSeatsHaveLongerDecayWithinAndroidBounds() {
        val light37 = CinemaReverbLogic.envReverb(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 37f)!!
        val medium37 = CinemaReverbLogic.envReverb(CinemaReverbLevel.MEDIUM, AudioStage.CINEMA, 37f)!!
        assertTrue(medium37.decayTimeMs > light37.decayTimeMs)
        assertTrue(medium37.reverbLevelMb > light37.reverbLevelMb)
        assertTrue(medium37.sendLevel > light37.sendLevel)

        val near = CinemaReverbLogic.envReverb(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 25f)!!
        val far = CinemaReverbLogic.envReverb(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 50f)!!
        assertTrue(far.decayTimeMs > near.decayTimeMs)
        assertTrue(far.reverbDelayMs >= near.reverbDelayMs)
        assertTrue(far.sendLevel > near.sendLevel)

        for (p in listOf(light37, medium37, near, far)) {
            assertTrue(p.decayTimeMs in 100..20_000)
            assertTrue(p.decayHfRatio in 100..2000)
            assertTrue(p.reflectionsDelayMs in 0..300)
            assertTrue(p.reverbDelayMs in 0..100)
            assertTrue(p.reverbLevelMb in -9000..2000)
            assertTrue(p.density in 0..1000)
            assertTrue(p.diffusion in 0..1000)
            assertTrue(p.sendLevel in 0f..1f)
        }
    }

    @Test
    fun seatFactorHandlesNullNaNInfinityAndClampsRange() {
        assertEquals(0.5f, CinemaReverbLogic.seatFactor(null), 1e-4f)
        assertEquals(0.5f, CinemaReverbLogic.seatFactor(Float.NaN), 1e-4f)
        assertEquals(0.5f, CinemaReverbLogic.seatFactor(Float.POSITIVE_INFINITY), 1e-4f)
        assertEquals(0f, CinemaReverbLogic.seatFactor(10f), 1e-4f)
        assertEquals(0f, CinemaReverbLogic.seatFactor(25f), 1e-4f)
        assertEquals(0.5f, CinemaReverbLogic.seatFactor(37.5f), 1e-4f)
        assertEquals(1f, CinemaReverbLogic.seatFactor(50f), 1e-4f)
        assertEquals(1f, CinemaReverbLogic.seatFactor(80f), 1e-4f)
    }

    @Test
    fun objectReverbVolumeScalesWithSeatAndTier() {
        assertEquals(0.15f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 25f), 1e-4f)
        assertEquals(0.25f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 37.5f), 1e-4f)
        assertEquals(0.35f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 50f), 1e-4f)
        assertEquals(0.25f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, null), 1e-4f)
        assertEquals(0.45f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.MEDIUM, AudioStage.CINEMA, 50f), 1e-4f)
        assertEquals(0.15f, CinemaReverbLogic.objectReverbVolume(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, 8f), 1e-4f)
    }

    @Test
    fun loudnessHeadroomDrops150MbOnlyWhenReverbActive() {
        assertEquals(450, CinemaReverbLogic.loudnessGainMb(600, reverbActive = true))
        assertEquals(600, CinemaReverbLogic.loudnessGainMb(600, reverbActive = false))
    }

    @Test
    fun osdLabelCoversAllStates() {
        assertEquals("混响：关", CinemaReverbLogic.osdLabel(CinemaReverbLevel.OFF, AudioStage.CINEMA, null, false))
        assertEquals("混响：轻（仅影院）", CinemaReverbLogic.osdLabel(CinemaReverbLevel.LIGHT, AudioStage.WINDOW, null, false))
        assertEquals("混响：轻（aux 生效）", CinemaReverbLogic.osdLabel(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, true, false))
        assertEquals("混响：中（aux 未生效）", CinemaReverbLogic.osdLabel(CinemaReverbLevel.MEDIUM, AudioStage.CINEMA, false, false))
        assertEquals("混响：轻（待挂载）", CinemaReverbLogic.osdLabel(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, null, false))
        assertEquals("混响：轻（点声源生效）", CinemaReverbLogic.osdLabel(CinemaReverbLevel.LIGHT, AudioStage.CINEMA, false, true))
    }
}
