package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialAudioLogicTest {

    @Test
    fun fromRaw_defaultsToAutoForNullAndUnknown() {
        assertEquals(SpatialAudioModePreference.AUTO, SpatialAudioModePreference.fromRaw(null))
        assertEquals(SpatialAudioModePreference.AUTO, SpatialAudioModePreference.fromRaw(""))
        assertEquals(SpatialAudioModePreference.AUTO, SpatialAudioModePreference.fromRaw("WEIRD"))
    }

    @Test
    fun fromRaw_parsesNamesCaseInsensitive() {
        assertEquals(SpatialAudioModePreference.OFF, SpatialAudioModePreference.fromRaw("off"))
        assertEquals(
            SpatialAudioModePreference.SCREEN_ANCHOR,
            SpatialAudioModePreference.fromRaw("screen_anchor"),
        )
        assertEquals(
            SpatialAudioModePreference.SCREEN_ANCHOR,
            SpatialAudioModePreference.fromRaw("SCREEN_ANCHOR"),
        )
        assertEquals(SpatialAudioModePreference.AUTO, SpatialAudioModePreference.fromRaw("AUTO"))
    }

    @Test
    fun preferenceLabelsAreExactChineseCopy() {
        assertEquals("智能", SpatialAudioModePreference.AUTO.label)
        assertEquals("声随屏动", SpatialAudioModePreference.SCREEN_ANCHOR.label)
        assertEquals("原生直出", SpatialAudioModePreference.OFF.label)
        assertTrue(SpatialAudioModePreference.AUTO.subtitle.contains("多声道/全景声"))
        assertTrue(SpatialAudioModePreference.SCREEN_ANCHOR.subtitle.contains("锚定视频银幕"))
        assertTrue(SpatialAudioModePreference.OFF.subtitle.contains("原始声道"))
    }

    @Test
    fun off_alwaysNativeChannelRegardlessOfChannelsOrTitle() {
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.OFF,
            channelCount = 8,
            titleOrUri = "Movie_Ambisonic_FOA.mkv",
        )
        assertFalse(r.enabled)
        assertEquals(SpatialAudioSdkTarget.CHANNEL, r.target)
        assertFalse(r.isAmbisonic)
    }

    @Test
    fun screenAnchor_alwaysObjectEvenForStereo() {
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.SCREEN_ANCHOR,
            channelCount = 2,
            titleOrUri = "stereo drama",
        )
        assertTrue(r.enabled)
        assertEquals(SpatialAudioSdkTarget.OBJECT, r.target)
        assertFalse(r.isAmbisonic)
    }

    @Test
    fun auto_stereoStaysChannel() {
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO,
            channelCount = 2,
            titleOrUri = "普通剧集",
        )
        assertFalse(r.enabled)
        assertEquals(SpatialAudioSdkTarget.CHANNEL, r.target)
        assertFalse(r.isAmbisonic)
    }

    @Test
    fun auto_ambisonicKeywordWithFourChannels_resolvesAmbientAmbisonic() {
        listOf(
            "Show.Ambisonics.FOA.4ch.mkv",
            "movie_ambi_bformat.mka",
            "VR_SOA_9ch.mp4",
            "SN3D_ACN_4ch.mov",
            "ambix_test.webm",
        ).forEach { title ->
            val r = SpatialAudioLogic.resolve(SpatialAudioModePreference.AUTO, 4, title)
            assertTrue("expected enabled for $title", r.enabled)
            assertEquals("for $title", SpatialAudioSdkTarget.AMBIENT, r.target)
            assertTrue("for $title", r.isAmbisonic)
        }
    }

    @Test
    fun auto_ambisonicKeywordButTooFewChannels_fallsBack() {
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO,
            channelCount = 2,
            titleOrUri = "Ambisonic-tagged-but-stereo.mkv",
        )
        // 2 channels < 4 and < 6 → native channel.
        assertFalse(r.enabled)
        assertEquals(SpatialAudioSdkTarget.CHANNEL, r.target)
    }

    @Test
    fun auto_surroundSixChannels_resolvesAmbientBedNotAmbisonic() {
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO,
            channelCount = 6,
            titleOrUri = "Movie.5.1.Atmos.mkv",
        )
        assertTrue(r.enabled)
        assertEquals(SpatialAudioSdkTarget.AMBIENT, r.target)
        assertFalse(r.isAmbisonic)
    }

    @Test
    fun auto_sevenPointOneEightChannels_resolvesAmbient() {
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO,
            channelCount = 8,
            titleOrUri = "Movie.7.1.mkv",
        )
        assertTrue(r.enabled)
        assertEquals(SpatialAudioSdkTarget.AMBIENT, r.target)
        assertFalse(r.isAmbisonic)
    }

    @Test
    fun auto_keywordInsideLargerToken_doesNotMatch() {
        // "foaxy" must not be treated as the FOA marker.
        val r = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO,
            channelCount = 4,
            titleOrUri = "foaxy-compilation.mkv",
        )
        assertFalse(r.isAmbisonic)
        // 4 channels < 6 → disabled.
        assertFalse(r.enabled)
    }

    @Test
    fun requiresTrackRebuild_nullPrev_isFalse() {
        val next = SpatialAudioLogic.resolve(SpatialAudioModePreference.SCREEN_ANCHOR, 2, null)
        assertFalse(SpatialAudioLogic.requiresTrackRebuild(null, next))
    }

    @Test
    fun requiresTrackRebuild_detectsEachTopologyField() {
        val base = ResolvedSpatialAudio(true, SpatialAudioSdkTarget.OBJECT, false)
        assertFalse(
            SpatialAudioLogic.requiresTrackRebuild(
                base,
                base.copy(hint = "different hint must not matter"),
            ),
        )
        assertTrue(
            SpatialAudioLogic.requiresTrackRebuild(
                base,
                base.copy(enabled = false, target = SpatialAudioSdkTarget.CHANNEL),
            ),
        )
        assertTrue(
            SpatialAudioLogic.requiresTrackRebuild(
                base,
                base.copy(target = SpatialAudioSdkTarget.AMBIENT),
            ),
        )
        assertTrue(
            SpatialAudioLogic.requiresTrackRebuild(
                base.copy(target = SpatialAudioSdkTarget.AMBIENT),
                base.copy(isAmbisonic = true),
            ),
        )
    }

    @Test
    fun channelCountFromMask_popcountsBits() {
        // Stereo: front-left + front-right.
        assertEquals(2, SpatialAudioLogic.channelCountFromMask(0x3))
        // 5.1-ish six bits.
        assertEquals(6, SpatialAudioLogic.channelCountFromMask(0x3F))
        assertEquals(0, SpatialAudioLogic.channelCountFromMask(0))
    }
}
