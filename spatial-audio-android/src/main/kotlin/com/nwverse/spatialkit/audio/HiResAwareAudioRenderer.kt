package com.nwverse.spatialkit.audio

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Hi-Res 感知音频渲染器（naiwa-player 的回调注入形态 + naiwa-pili 的关闭 LoudnessCodecController）：
 * - sink 开 float 后 Media3 会让解码器统一请求 `pcm-encoding=float`（绕过 Sonic 变速）；仅 [wantsFloatOutput] 为 true
 *   的音轨保留该键，其余移除回到常规 PCM；
 * - 多声道无法空间化时按 [maxOutputChannels] 设置 `KEY_MAX_OUTPUT_CHANNEL_COUNT` 受控下混；
 * - 构造第 8 参传 null：关闭 Android 15 自动 `LoudnessCodecController`（AAC MPEG-4 DRC 动态压缩），对齐官方
 *   PicoVideoPlayer 未压缩动态范围（B2；Media3 1.8 起默认启用，必须显式关闭）。
 */
@OptIn(UnstableApi::class)
class HiResAwareAudioRenderer(
    context: Context,
    codecAdapterFactory: MediaCodecAdapter.Factory,
    selector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    sink: AudioSink,
    private val wantsFloatOutput: (Format) -> Boolean,
    private val maxOutputChannels: (Format) -> Int?,
) : MediaCodecAudioRenderer(
    context,
    codecAdapterFactory,
    selector,
    enableDecoderFallback,
    eventHandler,
    eventListener,
    sink,
    null,
) {
    override fun getMediaFormat(
        format: Format,
        codecMimeType: String,
        codecMaxInputSize: Int,
        codecOperatingRate: Float,
    ): MediaFormat {
        val mf = super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
        if (!wantsFloatOutput(format) && mf.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            mf.removeKey(MediaFormat.KEY_PCM_ENCODING)
        }
        maxOutputChannels(format)?.let { mf.setInteger(MediaFormat.KEY_MAX_OUTPUT_CHANNEL_COUNT, it) }
        return mf
    }
}
