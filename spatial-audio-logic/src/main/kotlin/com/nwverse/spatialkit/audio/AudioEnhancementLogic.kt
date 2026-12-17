package com.nwverse.spatialkit.audio

import kotlin.math.abs
import kotlin.math.tanh

/**
 * 可选音频增强的运行期状态（纯 JVM，非全局单例）：
 * - 音量提升 `100..300` %，tanh 软膝限幅，避免 5.1/7.1 下混后小声对白提升时硬削波；
 * - 音画同步延迟 `-500..+500` ms（正值插静音，负值丢帧）。
 *
 * 读写线程安全（`@Volatile`），由 PCM 处理器在播放线程读取；宿主若需要状态流，自行包装（例如 StateFlow）。
 * 默认值 = 不增强、不延迟；共享仓不默认接线到任何宿主。
 */
class AudioEnhancementState(
    initialBoostPercent: Int = MIN_BOOST_PERCENT,
    initialDelayMs: Int = 0,
) {
    @Volatile
    var boostPercent: Int = clampBoost(initialBoostPercent)
        private set

    @Volatile
    var delayMs: Int = clampDelay(initialDelayMs)
        private set

    fun setBoostPercent(percent: Int) {
        boostPercent = clampBoost(percent)
    }

    fun setDelayMs(ms: Int) {
        delayMs = clampDelay(ms)
    }

    fun reset() {
        boostPercent = MIN_BOOST_PERCENT
        delayMs = 0
    }

    companion object {
        const val MIN_BOOST_PERCENT: Int = 100
        const val MAX_BOOST_PERCENT: Int = 300
        const val MAX_DELAY_MS: Int = 500

        val BOOST_TIERS: List<Int> = listOf(100, 150, 200, 250, 300)
        val DELAY_TIERS_MS: List<Int> = listOf(-200, -100, 0, 100, 200)

        fun clampBoost(percent: Int): Int = percent.coerceIn(MIN_BOOST_PERCENT, MAX_BOOST_PERCENT)

        fun clampDelay(ms: Int): Int = ms.coerceIn(-MAX_DELAY_MS, MAX_DELAY_MS)
    }
}

/** 增强处理的纯数学部分。 */
object AudioEnhancementLogic {
    /** 线性区上限；超出后 tanh 软膝。 */
    const val SOFT_KNEE: Float = 0.85f

    /** tanh 软膝采样限幅：200%–300% 提升对白但不硬削波。非有限输入回 0。 */
    fun applySoftBoostSample(normalizedSample: Float, gain: Float): Float {
        if (!normalizedSample.isFinite()) return 0f
        if (!gain.isFinite() || gain <= 1.001f) return normalizedSample
        val amplified = normalizedSample * gain
        return if (amplified in -SOFT_KNEE..SOFT_KNEE) {
            amplified
        } else {
            tanh(amplified.toDouble()).toFloat().coerceIn(-1f, 1f)
        }
    }

    /** [delayMs] 在 [sampleRateHz] 下对应的 PCM 帧数（取绝对值）。 */
    fun delayFramesForMs(delayMs: Int, sampleRateHz: Int): Int {
        if (delayMs == 0 || sampleRateHz <= 0) return 0
        return ((abs(delayMs).toLong() * sampleRateHz.toLong()) / 1000L).toInt()
    }
}

/** 淡入淡出音量换算（C4：基准音量与淡入系数都夹紧到 [0, 1]，非有限值按 0 处理）。 */
object AudioFadeLogic {
    /** 淡出时长默认值（ms），宿主可注入自己的动效令牌。 */
    const val DEFAULT_FADE_OUT_MS: Int = 120

    /** 淡入时长默认值（ms），对齐 PICO 官方播放器进出沉浸 460 ms 线性淡入。 */
    const val DEFAULT_FADE_IN_MS: Int = 460

    fun clampUnit(v: Float): Float = if (v.isFinite()) v.coerceIn(0f, 1f) else 0f

    fun volumeFor(baseVolume: Float, factor: Float): Float = clampUnit(clampUnit(baseVolume) * clampUnit(factor))
}
