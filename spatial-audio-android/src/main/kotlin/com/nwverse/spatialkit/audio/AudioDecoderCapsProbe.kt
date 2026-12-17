package com.nwverse.spatialkit.audio

import android.media.MediaCodecList

/**
 * 音频解码能力探测（B8）：硬件 MediaCodec 支持的 MIME ∪ 宿主注入的软解能力（例如 FFmpeg 扩展的
 * `FfmpegLibrary.supportsFormat`），再交给 [AudioCodecFallbackLogic.probeFromMimeSet]。
 * 共享仓不依赖、不打包 FFmpeg 构件；宿主未注入时只看硬件。视频能力留在宿主。
 */
object AudioDecoderCapsProbe {

    /** 参与探测的候选 MIME（E-AC-3 / JOC / AC-3 / DTS / TrueHD / FLAC）。 */
    val CANDIDATE_MIMES: List<String> = listOf(
        AudioCodecFallbackLogic.MIME_EAC3,
        AudioCodecFallbackLogic.MIME_EAC3_JOC,
        AudioCodecFallbackLogic.MIME_AC3,
        AudioCodecFallbackLogic.MIME_DTS,
        AudioCodecFallbackLogic.MIME_DTS_HD,
        AudioCodecFallbackLogic.MIME_TRUEHD,
        AudioCodecFallbackLogic.MIME_FLAC,
    )

    /** 硬件解码器声明的全部 MIME（小写）。 */
    fun hardwareDecoderMimes(): Set<String> = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { !it.isEncoder }
            .flatMap { it.supportedTypes.asList() }
            .map { it.lowercase() }
            .toSet()
    }.getOrDefault(emptySet())

    /**
     * @param softwareSupports 宿主软解能力（异常按不支持处理）；null = 无软解。
     */
    fun probe(
        softwareSupports: ((String) -> Boolean)? = null,
        logger: KitLogger = KitLogger.NONE,
    ): AudioCodecFallbackLogic.AudioDecoderCaps {
        val mimes = hardwareDecoderMimes().toMutableSet()
        if (softwareSupports != null) {
            for (m in CANDIDATE_MIMES) {
                if (runCatching { softwareSupports(m) }.getOrDefault(false)) mimes += m
            }
        }
        return AudioCodecFallbackLogic.probeFromMimeSet(mimes).also {
            logger.i("AUDIO_CAPS $it software=${softwareSupports != null}")
        }
    }
}
