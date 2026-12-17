package com.nwverse.spatialkit.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink

/**
 * B4 float 闸门（抽自 naiwa-pili，真机已验）：在 [AudioSink] 层对 MediaCodec 与 FFmpeg 两类渲染器同时隐藏
 * `ENCODING_PCM_FLOAT` 支持——B3110 `AudioOut_435 SPATIALIZER` 锁死 48 kHz / 16-bit，送 float 会大量 Underrun；
 * [allowFloat] 为 true（原生直出）时保留 32-bit float。宿主一般传 `{ decide().floatOutput }`。
 *
 * 注意：`by delegate` 委托全部 [AudioSink] 方法；升级 Media3 时需核对接口新增方法。
 */
@OptIn(UnstableApi::class)
class SpatialFloatGateAudioSink(
    private val delegate: AudioSink,
    private val allowFloat: () -> Boolean,
) : AudioSink by delegate {
    override fun supportsFormat(format: Format): Boolean =
        if (format.pcmEncoding == C.ENCODING_PCM_FLOAT && !allowFloat()) false else delegate.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (format.pcmEncoding == C.ENCODING_PCM_FLOAT && !allowFloat()) {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        } else {
            delegate.getFormatSupport(format)
        }
}
