package com.nwverse.spatialkit.audio

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator

/** 音量写入目标（宿主通常包装 `ExoPlayer.volume`）；返回 null 表示当前没有播放器。 */
fun interface VolumeTarget {
    fun setVolume(volume: Float)
}

/**
 * 淡出 → 切换 → 线性淡入（默认 120 ms / 460 ms，对齐 PICO 官方进出沉浸），掩盖重挂实体、切声场、重建音轨的爆音。
 *
 * - 只在主线程调用；音量 = [AudioFadeLogic.volumeFor]（基准与系数都夹紧到 [0, 1]，C4）；
 * - 淡出期间的新切换合并进同一次淡出，淡入期间的新切换从当前音量重新淡出，动作不会丢；
 * - [cancel]（宿主 release 时调用）取消动画并清空待执行动作，不会在已释放播放器上执行。
 *
 * 宿主注入：[target]、[baseVolume]、[fadeOutMs] / [fadeInMs]（pili 传 `NaiwaMotion` 令牌）、[logger]。
 */
class AudioVolumeFader(
    private val target: () -> VolumeTarget?,
    private val baseVolume: () -> Float,
    private val fadeOutMs: Int = AudioFadeLogic.DEFAULT_FADE_OUT_MS,
    private val fadeInMs: Int = AudioFadeLogic.DEFAULT_FADE_IN_MS,
    private val logger: KitLogger = KitLogger.NONE,
) {
    private var animator: ValueAnimator? = null
    private var generation: Int = 0
    private var fadingOut: Boolean = false
    private val pending = mutableListOf<() -> Unit>()
    private var factor: Float = 1f

    /** 当前淡入系数（0..1）。 */
    val currentFactor: Float get() = factor

    fun fadeAround(reason: String, action: () -> Unit) {
        pending += action
        if (fadingOut) return
        if (target() == null) {
            runPending()
            return
        }
        fadingOut = true
        logger.i("AUDIO_FADE out reason=$reason from=$factor")
        animate(0f, fadeOutMs) {
            fadingOut = false
            runPending()
            animate(1f, fadeInMs) { logger.i("AUDIO_FADE in done reason=$reason") }
        }
    }

    /** 静音或外部改音量后，按当前淡入系数立即重写音量。 */
    fun reapplyVolume() {
        setFactor(factor)
    }

    fun cancel() {
        generation++
        animator?.cancel()
        animator = null
        fadingOut = false
        pending.clear()
        factor = 1f
    }

    private fun runPending() {
        val actions = pending.toList()
        pending.clear()
        actions.forEach { block -> runCatching(block).onFailure { e -> logger.w("fade action failed: ${e.message}") } }
    }

    private fun animate(to: Float, durationMs: Int, onEnd: () -> Unit) {
        val token = ++generation
        animator?.cancel()
        if (durationMs <= 0) {
            animator = null
            setFactor(to)
            onEnd()
            return
        }
        animator = ValueAnimator.ofFloat(factor, to).apply {
            duration = durationMs.toLong()
            interpolator = LinearInterpolator()
            addUpdateListener { anim -> if (token == generation) setFactor(anim.animatedValue as Float) }
            addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (token != generation) return
                        setFactor(to)
                        onEnd()
                    }
                },
            )
            start()
        }
    }

    private fun setFactor(f: Float) {
        factor = AudioFadeLogic.clampUnit(f)
        target()?.setVolume(AudioFadeLogic.volumeFor(baseVolume(), factor))
    }
}
