package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 移植自 naiwa-player AudioOutputLogicTest 与 naiwa-pili AudioOutputLogicTest，按 [AudioOutputPolicy] 分两组。 */
class AudioOutputLogicTest {

    private val stereo = AudioContentInfo(2, 48_000, "audio/mp4a-latm", "mp4a.40.2")
    private val surround = AudioContentInfo(6, 48_000, "audio/eac3", "ec-3")
    private val atmos = AudioContentInfo(8, 48_000, "audio/eac3-joc", "ec+3")
    private val hiResFlac = AudioContentInfo(2, 96_000, "audio/flac", "fLaC")
    private val hiResAlac = AudioContentInfo(2, 48_000, "audio/alac", "alac")
    private val contents = listOf(stereo, surround, atmos, hiResFlac, hiResAlac)

    private val autoSupported = AudioEnvironment(
        sdkSpatialAvailable = true,
        spatializerAvailable = true,
        canSpatializeLayout = true,
        spatialAudioMode = SpatialAudioModePreference.AUTO,
    )
    private val anchorSupported = autoSupported.copy(spatialAudioMode = SpatialAudioModePreference.SCREEN_ANCHOR)
    private val offSupported = autoSupported.copy(spatialAudioMode = SpatialAudioModePreference.OFF)
    private val unsupportedSpatializer = AudioEnvironment(
        spatializerAvailable = false,
        canSpatializeLayout = false,
        spatialAudioMode = SpatialAudioModePreference.OFF,
    )
    private val sdkBroken = autoSupported.copy(sdkSpatialAvailable = false)
    private val allEnvs = listOf(autoSupported, anchorSupported, offSupported, unsupportedSpatializer, sdkBroken)

    private val player = AudioOutputPolicy.PLAYER
    private val pili = AudioOutputPolicy.PILI
    private val headLocked = AudioOutputPolicy(offBehavior = OffBehavior.HEAD_LOCKED_CHANNEL)

    private fun d(stage: AudioStage, c: AudioContentInfo, env: AudioEnvironment, p: AudioOutputPolicy = player) =
        AudioOutputLogic.decide(stage, c, env, p)

    @Test
    fun stageIndependentFieldsNeverChangeAcrossCinemaToggle() {
        for (p in listOf(player, pili, headLocked)) for (c in contents) for (env in allEnvs + autoSupported.copy(objectDebug = true)) {
            val w = d(AudioStage.WINDOW, c, env, p)
            val k = d(AudioStage.CINEMA, c, env, p)
            val tag = "$p / $c / $env"
            assertEquals(tag, w.trackMode, k.trackMode)
            assertEquals(tag, w.spatializationAuto, k.spatializationAuto)
            assertEquals(tag, w.ambisonic, k.ambisonic)
            assertEquals(tag, w.floatOutput, k.floatOutput)
            assertEquals(tag, w.keepMultichannel, k.keepMultichannel)
            assertEquals(tag, w.spatialPathPossible, k.spatialPathPossible)
        }
    }

    @Test
    fun autoModeUsesAmbientAnchoredToVideoEntityWithoutFixedAttenuation() {
        for (p in listOf(player, pili)) for (c in contents) for (stage in AudioStage.entries) {
            val r = d(stage, c, autoSupported, p)
            assertEquals(SpatialTrackMode.AMBIENT, r.trackMode)
            assertEquals(SpatialAnchor.VIDEO_ENTITY, r.anchor)
            assertTrue(r.spatializerOn)
            assertFalse(r.fixedAttenuation)
            assertFalse(r.ambisonic)
            assertTrue(r.spatialPathPossible)
        }
        val r = d(AudioStage.CINEMA, surround, autoSupported.copy(canSpatializeLayout = false))
        assertTrue(r.keepMultichannel)
        assertNull(r.downmixReason)
    }

    @Test
    fun screenAnchorAndObjectDebugUseObjectWithFixedAttenuationOnlyInCinema() {
        for (env in listOf(anchorSupported, autoSupported.copy(objectDebug = true))) {
            val w = d(AudioStage.WINDOW, stereo, env)
            val c = d(AudioStage.CINEMA, stereo, env)
            assertEquals(SpatialTrackMode.OBJECT, w.trackMode)
            assertEquals(SpatialAnchor.VIDEO_ENTITY, w.anchor)
            assertFalse(w.fixedAttenuation)
            assertTrue(c.fixedAttenuation)
        }
        // objectDebug 只对立体声生效，多声道仍 AMBIENT（pili 行为）。
        assertEquals(SpatialTrackMode.AMBIENT, d(AudioStage.WINDOW, surround, autoSupported.copy(objectDebug = true), pili).trackMode)
    }

    @Test
    fun playerOffIsNativeNoneAndOptionalHeadLockedChannelSpatializesCinemaOrMultichannel() {
        for (stage in AudioStage.entries) {
            val r = d(stage, stereo, offSupported)
            assertEquals(SpatialTrackMode.NONE, r.trackMode)
            assertFalse(r.spatializerOn)
            assertFalse(r.spatialPathPossible)
            assertEquals(SpatialAnchor.NONE, r.anchor)
        }
        assertFalse(d(AudioStage.WINDOW, stereo, offSupported, headLocked).spatializerOn)
        assertTrue(d(AudioStage.WINDOW, surround, offSupported, headLocked).spatializerOn)
        assertTrue(d(AudioStage.CINEMA, stereo, offSupported, headLocked).spatializerOn)
        assertTrue(d(AudioStage.WINDOW, stereo, offSupported, headLocked).spatialPathPossible)
        assertEquals(SpatialAnchor.NONE, d(AudioStage.CINEMA, stereo, offSupported, headLocked).anchor)
    }

    @Test
    fun piliOffKeepsStereoNativeAndVirtualizesMultichannelHeadLocked() {
        for (stage in AudioStage.entries) {
            val st = d(stage, stereo, offSupported, pili)
            assertEquals(SpatialTrackMode.CHANNEL, st.trackMode)
            assertFalse(st.spatializerOn)
            assertFalse(st.spatializationAuto)
            assertFalse(st.spatialPathPossible)
            assertEquals(SpatialAnchor.NONE, st.anchor)
            val mc = d(stage, surround, offSupported, pili)
            assertEquals(SpatialTrackMode.CHANNEL, mc.trackMode)
            assertTrue(mc.spatializerOn)
            assertTrue(mc.spatializationAuto)
            assertEquals(SpatialAnchor.NONE, mc.anchor)
        }
    }

    @Test
    fun opusHeaderMappingFamily2And3AreAmbisonic() {
        fun head(family: Int) = ByteArray(19).also { it[18] = family.toByte() }
        assertTrue(AudioOutputLogic.opusHeaderIsAmbisonic(head(2)))
        assertTrue(AudioOutputLogic.opusHeaderIsAmbisonic(head(3)))
        assertFalse(AudioOutputLogic.opusHeaderIsAmbisonic(head(0)))
        assertFalse(AudioOutputLogic.opusHeaderIsAmbisonic(head(1)))
        assertFalse(AudioOutputLogic.opusHeaderIsAmbisonic(ByteArray(18)))
        assertFalse(AudioOutputLogic.opusHeaderIsAmbisonic(null))
    }

    @Test
    fun ambisonicFromDeclarationAlwaysAndFromTitleTokenOnlyWhenPolicyAllows() {
        for (ch in listOf(4, 6, 9, 11, 16, 18)) {
            val declared = AudioContentInfo(channelCount = ch, declaredAmbisonic = true)
            assertTrue(d(AudioStage.CINEMA, declared, autoSupported).ambisonic)
            assertTrue(d(AudioStage.CINEMA, declared, autoSupported, pili).ambisonic)
            val plain = AudioContentInfo(channelCount = ch, titleOrUri = "Movie.5.1.Atmos.mkv")
            assertFalse(d(AudioStage.CINEMA, plain, autoSupported).ambisonic)
        }
        val tokenFoa = AudioContentInfo(channelCount = 4, titleOrUri = "VR_Ambisonics_FOA_4ch.mkv")
        assertTrue(d(AudioStage.WINDOW, tokenFoa, autoSupported).ambisonic)
        assertFalse(d(AudioStage.WINDOW, tokenFoa, autoSupported, pili).ambisonic)
        assertFalse(d(AudioStage.WINDOW, AudioContentInfo(4, titleOrUri = "foaxy_demo.mkv"), autoSupported).ambisonic)
        for (ch in listOf(1, 2, 8, 12)) {
            val invalid = AudioContentInfo(channelCount = ch, declaredAmbisonic = true, titleOrUri = "Ambisonics.mkv")
            assertFalse(d(AudioStage.CINEMA, invalid, autoSupported).ambisonic)
        }
        assertFalse(d(AudioStage.CINEMA, tokenFoa, anchorSupported).ambisonic)
        assertFalse(d(AudioStage.CINEMA, tokenFoa, offSupported).ambisonic)
    }

    @Test
    fun sdkFailureFallsBackToNativeEverywhere() {
        for (p in listOf(player, pili)) for (c in contents) for (stage in AudioStage.entries) {
            val r = d(stage, c, sdkBroken, p)
            assertEquals(SpatialTrackMode.NONE, r.trackMode)
            assertFalse(r.spatializerOn)
            assertFalse(r.spatialPathPossible)
            assertEquals(SpatialAnchor.NONE, r.anchor)
            assertFalse(r.fixedAttenuation)
        }
    }

    @Test
    fun multichannelKeptWhenSpatializableAndDownmixedWithReasonOtherwise() {
        val noSpat = AudioEnvironment(sdkSpatialAvailable = false, spatialAudioMode = SpatialAudioModePreference.OFF)
        val r1 = d(AudioStage.CINEMA, surround, noSpat)
        assertFalse(r1.keepMultichannel)
        assertEquals(DownmixReason.SPATIALIZER_UNAVAILABLE, r1.downmixReason)

        val r2 = d(AudioStage.WINDOW, atmos, noSpat.copy(spatializerAvailable = true))
        assertFalse(r2.keepMultichannel)
        assertEquals(DownmixReason.LAYOUT_UNSUPPORTED, r2.downmixReason)

        val r3 = d(AudioStage.CINEMA, surround, sdkBroken)
        assertTrue(r3.keepMultichannel)
        assertNull(r3.downmixReason)
        assertTrue(r3.spatializationAuto)

        assertNull(d(AudioStage.WINDOW, stereo, unsupportedSpatializer).downmixReason)
    }

    @Test
    fun hiResFloatOnlyOnNativeDirectOutAt1x() {
        val highSrAac = AudioContentInfo(2, 96_000, "audio/mp4a-latm")
        assertTrue(hiResFlac.lossless && hiResAlac.lossless && highSrAac.hiRes && !highSrAac.lossless)
        for (p in listOf(player, pili)) for (c in listOf(hiResFlac, hiResAlac, highSrAac)) for (stage in AudioStage.entries) {
            val spatial = d(stage, c, autoSupported, p)
            assertFalse("SPATIALIZER path must disable float for $c", spatial.floatOutput)
            assertTrue(spatial.loudnessAllowed)
            val direct = d(stage, c, offSupported, p)
            assertTrue("direct-out 1x must enable float for $c / $p", direct.floatOutput)
            assertFalse(direct.loudnessAllowed)
            assertFalse(d(stage, c, offSupported.copy(normalSpeed = false), p).floatOutput)
        }
        assertFalse(d(AudioStage.CINEMA, stereo, offSupported).floatOutput)
    }

    @Test
    fun floatGateCoversSdkUnavailableMultichannelThatSystemSpatializes() {
        // A1：SDK 不可用（NONE）但系统 AUTO 空间化多声道 → 仍进 SPATIALIZER，不得开 float（pili 旧漏洞）。
        val hiResSurround = AudioContentInfo(6, 96_000, "audio/flac", "fLaC")
        for (p in listOf(player, pili)) for (stage in AudioStage.entries) {
            val r = d(stage, hiResSurround, sdkBroken, p)
            assertEquals(SpatialTrackMode.NONE, r.trackMode)
            assertTrue(r.spatializationAuto)
            assertFalse(r.floatOutput)
        }
        // 系统也不能空间化时才走原生直出 float。
        assertTrue(d(AudioStage.WINDOW, hiResSurround, sdkBroken.copy(canSpatializeLayout = false)).floatOutput)
    }

    @Test
    fun spatializationAutoOnlyWhenSystemSpatializerUsable() {
        for (c in contents) {
            assertTrue(d(AudioStage.CINEMA, c, autoSupported, pili).spatializationAuto)
            assertFalse(d(AudioStage.CINEMA, c, unsupportedSpatializer.copy(spatialAudioMode = SpatialAudioModePreference.AUTO), pili).spatializationAuto)
        }
        assertFalse(d(AudioStage.CINEMA, stereo, offSupported, pili).spatializationAuto)
        assertTrue(d(AudioStage.CINEMA, surround, offSupported, pili).spatializationAuto)
        assertFalse(d(AudioStage.CINEMA, stereo, sdkBroken.copy(canSpatializeLayout = false)).spatializationAuto)
    }
}
