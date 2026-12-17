package com.nwverse.spatialkit.stage

import kotlin.math.abs

/**
 * Immutable window size in design dp for smooth playback window morphing.
 */
data class MorphSizeDp(
    val widthDp: Float,
    val heightDp: Float,
) {
    val aspect: Float get() = if (heightDp > 0f) widthDp / heightDp else 0f
    val isPortrait: Boolean get() = heightDp > widthDp
}

/**
 * Window size bounds (dp) and the fallback used for NaN / Infinity / non-positive input.
 * Supplied by the host (naiwa-player `AdaptiveAspectSolver`, naiwa-pili `PiliAdaptiveAspectSolver`).
 */
data class MorphBounds(
    val minWidthDp: Float,
    val minHeightDp: Float,
    val maxWidthDp: Float,
    val maxHeightDp: Float,
    val fallback: MorphSizeDp,
) {
    /** Guards against inverted or non-finite bounds so `coerceIn` never throws. */
    fun normalized(): MorphBounds {
        fun f(v: Float, d: Float) = if (v.isFinite() && v > 0f) v else d
        val minW = f(minWidthDp, 1f)
        val minH = f(minHeightDp, 1f)
        return copy(
            minWidthDp = minW,
            minHeightDp = minH,
            maxWidthDp = maxOf(minW, f(maxWidthDp, minW)),
            maxHeightDp = maxOf(minH, f(maxHeightDp, minH)),
        )
    }
}

/**
 * Pure, Android-free, Regex-free decision & interpolation helpers for
 * the host window morph holder.
 *
 * Keeps all bounds clamping, Reduce Motion detection, frame-pixel deduplication,
 * and linear interpolation deterministic so Host JVM tests cover every edge case
 * without Compose or Android dependencies.
 */
object PlayerWindowMorphLogic {

    /** Smooth window-level morph duration across portrait <-> landscape / preset switches. */
    const val MORPH_DURATION_MS: Int = 450

    /** Sizes within this dp tolerance are treated as already settled (skip animation). */
    const val SETTLE_EPSILON_DP: Float = 0.5f

    /** naiwa-player 的 PICO Planar 窗口边界与回退尺寸；pili 传自己的 [MorphBounds]。 */
    val DEFAULT_BOUNDS: MorphBounds = MorphBounds(
        minWidthDp = 320f,
        minHeightDp = 180f,
        maxWidthDp = 2700f,
        maxHeightDp = 1800f,
        fallback = MorphSizeDp(1360f, 765f),
    )

    /**
     * Clamp finite positive dp dimensions into [bounds],
     * falling back to [MorphBounds.fallback] on NaN, Infinity, or non-positive values.
     */
    fun sanitize(
        widthDp: Float,
        heightDp: Float,
        bounds: MorphBounds = DEFAULT_BOUNDS,
    ): MorphSizeDp {
        val b = bounds.normalized()
        val safeW = if (widthDp.isFinite() && widthDp > 0f) {
            widthDp.coerceIn(b.minWidthDp, b.maxWidthDp)
        } else {
            b.fallback.widthDp.coerceIn(b.minWidthDp, b.maxWidthDp)
        }
        val safeH = if (heightDp.isFinite() && heightDp > 0f) {
            heightDp.coerceIn(b.minHeightDp, b.maxHeightDp)
        } else {
            b.fallback.heightDp.coerceIn(b.minHeightDp, b.maxHeightDp)
        }
        return MorphSizeDp(widthDp = safeW, heightDp = safeH)
    }

    /** True when both axes are already within [epsDp] of each other. */
    fun isWithinTolerance(
        a: MorphSizeDp,
        b: MorphSizeDp,
        epsDp: Float = SETTLE_EPSILON_DP,
    ): Boolean {
        val safeEps = if (epsDp.isFinite() && epsDp >= 0f) epsDp else SETTLE_EPSILON_DP
        return abs(a.widthDp - b.widthDp) <= safeEps && abs(a.heightDp - b.heightDp) <= safeEps
    }

    /**
     * Whether a transition from [current] to [target] should animate over time
     * instead of snapping immediately.
     */
    fun shouldAnimate(
        current: MorphSizeDp,
        target: MorphSizeDp,
        reduceMotion: Boolean,
        hiddenBehindStage: Boolean = false,
    ): Boolean {
        if (reduceMotion || hiddenBehindStage) return false
        return !isWithinTolerance(current, target)
    }

    /** Effective morph duration in ms: `0` when snapping, else [baseDurationMs]. */
    fun resolveDurationMs(
        current: MorphSizeDp,
        target: MorphSizeDp,
        reduceMotion: Boolean,
        hiddenBehindStage: Boolean = false,
        baseDurationMs: Int = MORPH_DURATION_MS,
    ): Int = if (shouldAnimate(current, target, reduceMotion, hiddenBehindStage)) {
        baseDurationMs.coerceAtLeast(0)
    } else {
        0
    }

    /**
     * Pure linear interpolation between sanitized [from] and [to] at [fraction] in `[0, 1]`.
     * Exact endpoints are preserved (`<= 0f` -> [from], `>= 1f` -> [to]).
     */
    fun interpolate(
        from: MorphSizeDp,
        to: MorphSizeDp,
        fraction: Float,
        bounds: MorphBounds = DEFAULT_BOUNDS,
    ): MorphSizeDp {
        val start = sanitize(from.widthDp, from.heightDp, bounds)
        val end = sanitize(to.widthDp, to.heightDp, bounds)
        val t = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 1f
        if (t <= 0f) return start
        if (t >= 1f) return end
        return MorphSizeDp(
            widthDp = start.widthDp + (end.widthDp - start.widthDp) * t,
            heightDp = start.heightDp + (end.heightDp - start.heightDp) * t,
        )
    }

    /**
     * Interpret Android's `Settings.Global.ANIMATOR_DURATION_SCALE`: `0f` (or non-finite /
     * negative) means Reduce Motion / animations disabled -> snap directly to target.
     */
    fun isReduceMotionScale(animatorDurationScale: Float): Boolean =
        !animatorDurationScale.isFinite() || animatorDurationScale <= 0f

    /** Pack integer pixel dimensions into a single Long key for frame deduplication. */
    fun packPixelSizeKey(widthPx: Int, heightPx: Int): Long {
        val w = widthPx.coerceAtLeast(0).toLong()
        val h = heightPx.coerceAtLeast(0).toLong() and 0xFFFF_FFFFL
        return (w shl 32) or h
    }

    /** True only when the rounded pixel frame is positive and differs from [lastKey]. */
    fun shouldPushPixelFrame(lastKey: Long, widthPx: Int, heightPx: Int): Boolean =
        widthPx > 0 && heightPx > 0 && packPixelSizeKey(widthPx, heightPx) != lastKey
}
