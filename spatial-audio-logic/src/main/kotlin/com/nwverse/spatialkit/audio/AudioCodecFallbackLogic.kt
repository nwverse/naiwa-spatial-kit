package com.nwverse.spatialkit.audio

/**
 * Pure Kotlin (Android-free, zero Regex) audio decoder capability probing,
 * capability summary formatting, and runtime multi-track audio fallback logic.
 */
object AudioCodecFallbackLogic {

    const val MIME_EAC3 = "audio/eac3"
    const val MIME_EAC3_JOC = "audio/eac3-joc"
    const val MIME_AC3 = "audio/ac3"
    const val MIME_DTS = "audio/vnd.dts"
    const val MIME_DTS_HD = "audio/vnd.dts.hd"
    const val MIME_TRUEHD = "audio/true-hd"
    const val MIME_FLAC = "audio/flac"
    const val MIME_AAC = "audio/mp4a-latm"
    const val MIME_OPUS = "audio/opus"
    const val MIME_MP3 = "audio/mpeg"
    const val MIME_RAW = "audio/raw"

    // Media3 PlaybackException error codes related to audio decoder / AudioTrack sink.
    const val ERROR_CODE_DECODER_INIT_FAILED = 4001
    const val ERROR_CODE_DECODER_QUERY_FAILED = 4002
    const val ERROR_CODE_DECODING_FAILED = 4003
    const val ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES = 4004
    const val ERROR_CODE_DECODING_FORMAT_UNSUPPORTED = 4005
    const val ERROR_CODE_AUDIO_TRACK_INIT_FAILED = 5001
    const val ERROR_CODE_AUDIO_TRACK_WRITE_FAILED = 5002
    const val ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED = 5003
    const val ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED = 5004

    /** Superset of both hosts' caps; defaults match naiwa-pili (`flac = true`, everything else unknown = false). */
    data class AudioDecoderCaps(
        val eac3: Boolean = false,
        val eac3Joc: Boolean = false,
        val dts: Boolean = false,
        val trueHd: Boolean = false,
        val flac: Boolean = true,
    ) {
        val supportsDolbyAudio: Boolean get() = eac3 || eac3Joc

        fun supportsMime(mime: String?): Boolean {
            val m = mime?.trim()?.lowercase().orEmpty()
            if (m.isEmpty()) return true
            return when {
                m == MIME_EAC3_JOC -> eac3Joc
                m == MIME_EAC3 -> eac3
                m == MIME_DTS || m == MIME_DTS_HD -> dts
                m == MIME_TRUEHD -> trueHd
                m == MIME_FLAC -> flac
                else -> true
            }
        }
    }

    data class AudioTrackCandidate(
        val id: String,
        val label: String,
        val mimeType: String?,
        val channelCount: Int,
        val orderIndex: Int,
    )

    /**
     * Builds caps from the union of hardware MediaCodec MIME types and the MIME types an optional software
     * decoder (e.g. a host-provided FFmpeg extension) reports. An E-AC-3 JOC decoder also decodes plain E-AC-3.
     */
    fun probeFromMimeSet(supportedDecoderMimes: Set<String>): AudioDecoderCaps {
        val lower = HashSet<String>(supportedDecoderMimes.size)
        for (m in supportedDecoderMimes) lower.add(m.trim().lowercase())
        return AudioDecoderCaps(
            eac3 = MIME_EAC3 in lower || MIME_EAC3_JOC in lower,
            eac3Joc = MIME_EAC3_JOC in lower,
            dts = (MIME_DTS in lower) || (MIME_DTS_HD in lower),
            trueHd = MIME_TRUEHD in lower,
            flac = MIME_FLAC in lower,
        )
    }

    fun formatCapabilitySummary(caps: AudioDecoderCaps): String {
        fun mark(ok: Boolean) = if (ok) "支持" else "不支持"
        return "Atmos ${mark(caps.eac3Joc)} · E-AC-3 ${mark(caps.eac3)} · " +
            "DTS ${mark(caps.dts)} · TrueHD ${mark(caps.trueHd)} · FLAC ${mark(caps.flac)}"
    }

    /**
     * Returns true when a Media3 error is caused by audio decoding or AudioTrack
     * initialization/write failure (never triggers on network or video-only errors).
     */
    fun isAudioDecodeOrSinkError(
        errorCode: Int,
        causeClassNames: List<String>,
        message: String?,
    ): Boolean {
        if (errorCode in ERROR_CODE_AUDIO_TRACK_INIT_FAILED..ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED) {
            return true
        }
        val isDecoderCode = errorCode in ERROR_CODE_DECODER_INIT_FAILED..ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        if (!isDecoderCode) return false
        for (name in causeClassNames) {
            val low = name.lowercase()
            if ("audio" in low) return true
        }
        val msg = message?.lowercase().orEmpty()
        return "audio/" in msg || "audiotrack" in msg || "audiosink" in msg
    }

    /**
     * Picks the best surviving fallback audio track after [failedIds] failed to
     * decode or open an AudioTrack.
     *
     * Priority:
     * 1. Device-supported universal / safe codecs (`aac`/`opus`/`mp3`/`raw`/`ac3`) and
     *    codecs explicitly declared supported by [caps];
     * 2. Higher channel count within the same compatibility tier;
     * 3. Earlier track order.
     */
    fun pickFallbackAudioTrack(
        tracks: List<AudioTrackCandidate>,
        failedIds: Set<String>,
        caps: AudioDecoderCaps,
    ): AudioTrackCandidate? {
        val remaining = tracks.filter { it.id !in failedIds }
        if (remaining.isEmpty()) return null
        return remaining.sortedWith(
            compareByDescending<AudioTrackCandidate> { compatibilityRank(it.mimeType, caps) }
                .thenByDescending { it.channelCount }
                .thenBy { it.orderIndex },
        ).first()
    }

    private fun compatibilityRank(mimeType: String?, caps: AudioDecoderCaps): Int {
        val m = mimeType?.trim()?.lowercase().orEmpty()
        return when {
            m == MIME_AAC || m == MIME_OPUS || m == MIME_MP3 || m == MIME_RAW -> 3
            m == MIME_AC3 -> 2
            caps.supportsMime(m) -> 2
            else -> 0
        }
    }
}
