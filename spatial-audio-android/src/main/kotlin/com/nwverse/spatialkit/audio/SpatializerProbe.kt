package com.nwverse.spatialkit.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.Spatializer

/** 系统 Spatializer 探测结果。 */
data class SpatializerCapability(val available: Boolean, val canSpatializeLayout: Boolean) {
    companion object {
        val NONE: SpatializerCapability = SpatializerCapability(available = false, canSpatializeLayout = false)
    }
}

/**
 * 系统 Spatializer 探针（B1，两仓等价实现合并）：
 * - 绝不复用当前播放器的 AudioAttributes（关闭空间音频时带 NEVER 会让 `canBeSpatialized` 恒 false 自锁），
 *   一律用独立的 USAGE_MEDIA + [contentType] + SPATIALIZATION_BEHAVIOR_AUTO 探针属性；
 * - 声道掩码用 [ChannelLayoutLogic.channelMaskFor]，补 7.1.2 / 7.1.4 / 5.1.2（C6）。
 *
 * @param contentType 探针 ContentType，默认 MOVIE（两仓现值；原生为 UNKNOWN，C3 由宿主决定）。
 */
object SpatializerProbe {

    fun probe(
        context: Context,
        channels: Int,
        preferHeight: Boolean = false,
        contentType: Int = AudioAttributes.CONTENT_TYPE_MOVIE,
        logger: KitLogger = KitLogger.NONE,
    ): SpatializerCapability = runCatching {
        val sp = context.getSystemService(AudioManager::class.java)?.spatializer ?: return SpatializerCapability.NONE
        val available = sp.isAvailable && sp.isEnabled &&
            sp.immersiveAudioLevel != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE
        if (!available) return SpatializerCapability.NONE
        val fmt = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(PROBE_SAMPLE_RATE_HZ)
            .setChannelMask(ChannelLayoutLogic.channelMaskFor(channels, preferHeight))
            .build()
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(contentType)
            .setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_AUTO)
            .build()
        SpatializerCapability(available = true, canSpatializeLayout = sp.canBeSpatialized(attrs, fmt))
    }.getOrElse {
        logger.w("spatializer probe failed: ${it.message}")
        SpatializerCapability.NONE
    }

    /** SPATIALIZER 输出线程实际采样率（B3110：48 kHz / 16-bit）。 */
    const val PROBE_SAMPLE_RATE_HZ: Int = 48_000
}
