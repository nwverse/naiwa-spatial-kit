package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelLayoutAndLabelLogicTest {

    @Test
    fun channelMasksMatchAndroidAudioFormatConstants() {
        // Values of android.media.AudioFormat.CHANNEL_OUT_* (API 36).
        assertEquals(4, ChannelLayoutLogic.channelMaskFor(1))
        assertEquals(12, ChannelLayoutLogic.channelMaskFor(2))
        assertEquals(204, ChannelLayoutLogic.channelMaskFor(4))
        assertEquals(252, ChannelLayoutLogic.channelMaskFor(6))
        assertEquals(6396, ChannelLayoutLogic.channelMaskFor(8))
        assertEquals(3145980, ChannelLayoutLogic.channelMaskFor(8, preferHeight = true))
        assertEquals(3152124, ChannelLayoutLogic.channelMaskFor(10))
        assertEquals(737532, ChannelLayoutLogic.channelMaskFor(10, preferHeight = true))
        assertEquals(743676, ChannelLayoutLogic.channelMaskFor(12))
        assertEquals(12, ChannelLayoutLogic.channelMaskFor(3))
        assertEquals(12, ChannelLayoutLogic.channelMaskFor(0))
    }

    @Test
    fun maskPopcountRoundTripsEveryMappedLayout() {
        for (ch in listOf(1, 2, 4, 6, 8, 10, 12)) {
            assertEquals(ch, ChannelLayoutLogic.channelCountFromMask(ChannelLayoutLogic.channelMaskFor(ch)))
            assertEquals(ch, ChannelLayoutLogic.channelCountFromMask(ChannelLayoutLogic.channelMaskFor(ch, preferHeight = true)))
        }
    }

    @Test
    fun channelAndBitLabels() {
        assertEquals("1.0", ChannelLayoutLogic.channelLabel(1))
        assertEquals("5.1", ChannelLayoutLogic.channelLabel(6))
        assertEquals("7.1", ChannelLayoutLogic.channelLabel(8))
        assertEquals("7.1.4", ChannelLayoutLogic.channelLabel(12))
        assertEquals("3ch", ChannelLayoutLogic.channelLabel(3))
        assertEquals("未知", ChannelLayoutLogic.channelLabel(0))
        assertEquals("0ch", ChannelLayoutLogic.channelLabel(0, unknown = "0ch"))
        assertEquals("32bit float", SoundFieldLabelLogic.bitDepthLabel(0, isFloat = true))
        assertEquals("24bit", SoundFieldLabelLogic.bitDepthLabel(24, isFloat = false))
        assertEquals("", SoundFieldLabelLogic.bitDepthLabel(0, isFloat = false))
    }

    private val surround = AudioContentInfo(6, 48_000, "audio/eac3", "ec-3")
    private val atmos = AudioContentInfo(8, 48_000, "audio/eac3-joc", "ec+3")
    private val hiResFlac = AudioContentInfo(2, 96_000, "audio/flac", "fLaC")
    private val auto = AudioEnvironment(spatializerAvailable = true, canSpatializeLayout = true)
    private val off = auto.copy(spatialAudioMode = SpatialAudioModePreference.OFF)

    @Test
    fun spatializerPathShowsTrue48k16BitInsteadOfSourceDepth() {
        val decision = AudioOutputLogic.decide(AudioStage.CINEMA, surround, auto)
        val track = ActiveTrackInfo(SpatialTrackMode.AMBIENT, channels = 6, pcmBits = 24)
        assertEquals(
            "影院声场：AMBIENT · 5.1 · 空间通路 48kHz/16bit（混响：轻（aux 生效））",
            SoundFieldLabelLogic.soundFieldLabel(AudioStage.CINEMA, decision, surround, track, "混响：轻（aux 生效）"),
        )
    }

    @Test
    fun nativeDirectOutShowsRealFloatDepthAndHostSpecificBypassCopy() {
        val decision = AudioOutputLogic.decide(AudioStage.WINDOW, hiResFlac, off)
        val track = ActiveTrackInfo(SpatialTrackMode.NONE, channels = 2, pcmBits = 32, isFloat = true)
        assertEquals(
            "窗口声场：立体声直通 · 2.0 · 32bit float（Hi-Res 已旁路增益）",
            SoundFieldLabelLogic.soundFieldLabel(AudioStage.WINDOW, decision, hiResFlac, track),
        )
        assertTrue(
            SoundFieldLabelLogic.soundFieldLabel(AudioStage.WINDOW, decision, hiResFlac, track, labels = SoundFieldLabels.PILI)
                .endsWith("（Hi-Res 已旁路响度均衡）"),
        )
    }

    @Test
    fun fallbackAndDownmixReasonsRenderThroughLabels() {
        val sdkBroken = auto.copy(sdkSpatialAvailable = false, spatializerAvailable = false, canSpatializeLayout = false)
        val decision = AudioOutputLogic.decide(AudioStage.CINEMA, atmos, sdkBroken)
        val track = ActiveTrackInfo(channels = 2, pcmBits = 16, fallbackReason = SpatialFallbackReason.APPLY_FAILED)
        assertEquals(
            "影院声场：立体声直通 · 2.0 Atmos · 16bit（下混：系统空间化不可用；回退：空间声场调用失败）",
            SoundFieldLabelLogic.soundFieldLabel(AudioStage.CINEMA, decision, atmos, track),
        )
        assertEquals("设备不支持 7.1 空间化", SoundFieldLabels.DEFAULT.downmix(DownmixReason.LAYOUT_UNSUPPORTED, 8))
    }
}
