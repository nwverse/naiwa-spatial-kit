package com.nwverse.spatialkit.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * PCM 音量提升处理器（16-bit 与 float，硬解与 FFmpeg 软解都适用），tanh 软膝限幅。
 * [bypass] 为 true（例如 Hi-Res float 直出）时原样透传。读取 [AudioEnhancementState] 实例而非全局单例。
 */
@OptIn(UnstableApi::class)
class VolumeBoostAudioProcessor(
    private val boostPercent: () -> Int,
    private val bypass: () -> Boolean = { false },
) : BaseAudioProcessor() {

    constructor(state: AudioEnhancementState, bypass: () -> Boolean = { false }) :
        this({ state.boostPercent }, bypass)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat = when (inputAudioFormat.encoding) {
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
        else -> AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val gain = AudioEnhancementState.clampBoost(boostPercent()) / 100f
        val out = replaceOutputBuffer(remaining)
        if (bypass() || gain <= 1.001f) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> while (inputBuffer.remaining() >= 2) {
                val s = inputBuffer.short / 32768f
                val boosted = AudioEnhancementLogic.applySoftBoostSample(s, gain)
                out.putShort((boosted * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
            }
            C.ENCODING_PCM_FLOAT -> while (inputBuffer.remaining() >= 4) {
                out.putFloat(AudioEnhancementLogic.applySoftBoostSample(inputBuffer.float, gain))
            }
            else -> out.put(inputBuffer)
        }
        out.flip()
    }
}

/**
 * PCM 音画同步延迟处理器（`-500..+500` ms）：正值在开始 / flush / 增大时插入静音，负值丢弃相应帧。
 */
@OptIn(UnstableApi::class)
class AudioDelayAudioProcessor(
    private val delayMs: () -> Int,
) : BaseAudioProcessor() {

    constructor(state: AudioEnhancementState) : this({ state.delayMs })

    private var appliedDelayMs: Int = 0
    private var pendingSilenceBytes: Int = 0
    private var pendingDropBytes: Int = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat = when (inputAudioFormat.encoding) {
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
        else -> AudioFormat.NOT_SET
    }

    override fun onFlush() {
        appliedDelayMs = 0
        pendingSilenceBytes = 0
        pendingDropBytes = 0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val targetMs = AudioEnhancementState.clampDelay(delayMs())
        val deltaMs = targetMs - appliedDelayMs
        if (deltaMs != 0 && inputAudioFormat.bytesPerFrame > 0) {
            val deltaBytes = AudioEnhancementLogic.delayFramesForMs(deltaMs, inputAudioFormat.sampleRate) *
                inputAudioFormat.bytesPerFrame
            if (deltaMs > 0) pendingSilenceBytes += deltaBytes else pendingDropBytes += deltaBytes
            appliedDelayMs = targetMs
        }
        if (pendingDropBytes > 0) {
            val drop = minOf(pendingDropBytes, inputBuffer.remaining())
            inputBuffer.position(inputBuffer.position() + drop)
            pendingDropBytes -= drop
            if (!inputBuffer.hasRemaining()) return
        }
        val silenceChunk = minOf(pendingSilenceBytes, MAX_SILENCE_CHUNK_BYTES)
        val total = silenceChunk + inputBuffer.remaining()
        if (total == 0) return
        val out = replaceOutputBuffer(total)
        if (silenceChunk > 0) {
            repeat(silenceChunk) { out.put(0) }
            pendingSilenceBytes -= silenceChunk
        }
        out.put(inputBuffer)
        out.flip()
    }

    private companion object {
        const val MAX_SILENCE_CHUNK_BYTES = 65_536
    }
}
