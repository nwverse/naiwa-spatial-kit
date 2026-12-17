package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioCodecFallbackLogicTest {

    @Test
    fun probeFromMimeSet_detectsHighResAndSurroundDecoders() {
        val caps = AudioCodecFallbackLogic.probeFromMimeSet(
            setOf("audio/mp4a-latm", "AUDIO/EAC3", "audio/flac", "audio/vnd.dts.hd"),
        )
        assertTrue(caps.eac3)
        assertFalse(caps.eac3Joc)
        assertTrue(caps.dts)
        assertFalse(caps.trueHd)
        assertTrue(caps.flac)

        val summary = AudioCodecFallbackLogic.formatCapabilitySummary(caps)
        assertTrue(summary.contains("Atmos 不支持"))
        assertTrue(summary.contains("E-AC-3 支持"))
        assertTrue(summary.contains("DTS 支持"))
        assertTrue(summary.contains("TrueHD 不支持"))
        assertTrue(summary.contains("FLAC 支持"))
    }

    @Test
    fun isAudioDecodeOrSinkError_matchesAudioErrorsOnly() {
        assertTrue(
            AudioCodecFallbackLogic.isAudioDecodeOrSinkError(
                AudioCodecFallbackLogic.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
                emptyList(),
                null,
            ),
        )
        assertTrue(
            AudioCodecFallbackLogic.isAudioDecodeOrSinkError(
                AudioCodecFallbackLogic.ERROR_CODE_DECODER_INIT_FAILED,
                listOf("androidx.media3.exoplayer.audio.AudioSink\$InitializationException"),
                "init failed",
            ),
        )
        assertFalse(
            AudioCodecFallbackLogic.isAudioDecodeOrSinkError(
                AudioCodecFallbackLogic.ERROR_CODE_DECODER_INIT_FAILED,
                listOf("androidx.media3.exoplayer.video.MediaCodecVideoDecoderException"),
                "video/hevc failed",
            ),
        )
        assertFalse(
            AudioCodecFallbackLogic.isAudioDecodeOrSinkError(
                2001, // IO_NETWORK_CONNECTION_FAILED
                listOf("java.io.IOException"),
                "audio/eac3 timeout",
            ),
        )
    }

    @Test
    fun pickFallbackAudioTrack_prefersUniversalSupportedTrackOverUnsupportedTrueHd() {
        val caps = AudioCodecFallbackLogic.AudioDecoderCaps(
            eac3 = true,
            eac3Joc = false,
            dts = false,
            trueHd = false,
            flac = true,
        )
        val tracks = listOf(
            AudioCodecFallbackLogic.AudioTrackCandidate("t1", "TrueHD 7.1", "audio/true-hd", 8, 0),
            AudioCodecFallbackLogic.AudioTrackCandidate("t2", "DTS-HD 5.1", "audio/vnd.dts.hd", 6, 1),
            AudioCodecFallbackLogic.AudioTrackCandidate("t3", "E-AC-3 5.1", "audio/eac3", 6, 2),
            AudioCodecFallbackLogic.AudioTrackCandidate("t4", "AAC 2.0", "audio/mp4a-latm", 2, 3),
        )
        val pick1 = AudioCodecFallbackLogic.pickFallbackAudioTrack(tracks, setOf("t1"), caps)
        assertNotNull(pick1)
        assertEquals("t4", pick1!!.id)

        val pick2 = AudioCodecFallbackLogic.pickFallbackAudioTrack(tracks, setOf("t1", "t4"), caps)
        assertNotNull(pick2)
        assertEquals("t3", pick2!!.id)

        val none = AudioCodecFallbackLogic.pickFallbackAudioTrack(tracks, setOf("t1", "t2", "t3", "t4"), caps)
        assertNull(none)
    }

    @Test
    fun probeFromMimeSet_jocDecoderImpliesPlainEac3AndDefaultsMatchPili() {
        val caps = AudioCodecFallbackLogic.probeFromMimeSet(setOf("audio/eac3-joc"))
        assertTrue(caps.eac3Joc)
        assertTrue(caps.eac3)
        assertTrue(caps.supportsDolbyAudio)
        val defaults = AudioCodecFallbackLogic.AudioDecoderCaps()
        assertTrue(defaults.flac)
        assertFalse(defaults.eac3 || defaults.eac3Joc || defaults.dts || defaults.trueHd)
    }
}
