package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 移植自 naiwa-player AudioEnhanceAndRemoteSubtitlesTest（增强部分），状态改为实例；外加 C4 淡入夹紧。 */
class AudioEnhancementLogicTest {

    @Test
    fun softBoostAmplifiesQuietDialogueWithoutClipping() {
        assertEquals(0.25f, AudioEnhancementLogic.applySoftBoostSample(0.25f, 1.0f), 0.0001f)
        assertEquals(0.40f, AudioEnhancementLogic.applySoftBoostSample(0.20f, 2.0f), 0.0001f)
        assertTrue(AudioEnhancementLogic.applySoftBoostSample(0.8f, 3.0f) in 0.85f..1.0f)
        assertTrue(AudioEnhancementLogic.applySoftBoostSample(-0.8f, 3.0f) in -1.0f..-0.85f)
        assertEquals(0f, AudioEnhancementLogic.applySoftBoostSample(Float.NaN, 2f), 0f)
        assertEquals(0.3f, AudioEnhancementLogic.applySoftBoostSample(0.3f, Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun delayFramesComputationAndStateClamping() {
        assertEquals(4800, AudioEnhancementLogic.delayFramesForMs(100, 48_000))
        assertEquals(9600, AudioEnhancementLogic.delayFramesForMs(-200, 48_000))
        assertEquals(0, AudioEnhancementLogic.delayFramesForMs(0, 48_000))
        assertEquals(0, AudioEnhancementLogic.delayFramesForMs(100, 0))

        val state = AudioEnhancementState()
        state.setBoostPercent(999)
        assertEquals(300, state.boostPercent)
        state.setDelayMs(-999)
        assertEquals(-500, state.delayMs)
        state.reset()
        assertEquals(100, state.boostPercent)
        assertEquals(0, state.delayMs)
        assertEquals(100, AudioEnhancementState(initialBoostPercent = 10).boostPercent)
    }

    @Test
    fun fadeVolumeIsClampedToUnitRange() {
        assertEquals(0.5f, AudioFadeLogic.volumeFor(1f, 0.5f), 0f)
        assertEquals(1f, AudioFadeLogic.volumeFor(2f, 3f), 0f)
        assertEquals(0f, AudioFadeLogic.volumeFor(-1f, 0.5f), 0f)
        assertEquals(0f, AudioFadeLogic.volumeFor(Float.NaN, 1f), 0f)
        assertEquals(0f, AudioFadeLogic.volumeFor(1f, Float.NaN), 0f)
    }
}
