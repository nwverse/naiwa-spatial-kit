package com.nwverse.spatialkit.stage

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 主空间 `WindowContainer` 的动画尺寸持有者（PICO SDK 6.3.4 无内置窗口形变动画）：逐帧插值宽高并把去重后的帧回调给宿主
 * （宿主再驱动 `resizeCurrentWindowContainer` / `windowConstraints`）。
 *
 * 动画 spec 由宿主注入 [animationSpec]（pili 守卫要求 tween/spring 集中在 `NaiwaMotion`，共享仓不写死）；
 * 尺寸边界由 [bounds] 注入。减弱动效或藏在影院后直接 snap。
 */
@Stable
class PlayerWindowMorph(
    initialWidthDp: Float,
    initialHeightDp: Float,
    private val bounds: MorphBounds = PlayerWindowMorphLogic.DEFAULT_BOUNDS,
    private val animationSpec: (durationMs: Int) -> AnimationSpec<Float>,
) {
    private val initial = PlayerWindowMorphLogic.sanitize(initialWidthDp, initialHeightDp, bounds)
    private val width = Animatable(initial.widthDp)
    private val height = Animatable(initial.heightDp)

    val widthDp: Float get() = width.value
    val heightDp: Float get() = height.value
    val currentSize: MorphSizeDp get() = MorphSizeDp(width.value, height.value)

    /** 从当前实时尺寸形变到目标，逐帧回调 [onFrame]，最后一次回调一定落在精确目标上。 */
    suspend fun morphTo(
        targetWidthDp: Float,
        targetHeightDp: Float,
        reduceMotion: Boolean = false,
        hiddenBehindStage: Boolean = false,
        baseDurationMs: Int = PlayerWindowMorphLogic.MORPH_DURATION_MS,
        onFrame: (Float, Float) -> Unit = { _, _ -> },
    ) {
        val target = PlayerWindowMorphLogic.sanitize(targetWidthDp, targetHeightDp, bounds)
        val durationMs = PlayerWindowMorphLogic.resolveDurationMs(
            current = currentSize,
            target = target,
            reduceMotion = reduceMotion,
            hiddenBehindStage = hiddenBehindStage,
            baseDurationMs = baseDurationMs,
        )
        if (durationMs <= 0) {
            snapTo(target.widthDp, target.heightDp)
            onFrame(target.widthDp, target.heightDp)
            return
        }
        val spec = animationSpec(durationMs)
        coroutineScope {
            val sync = launch {
                snapshotFlow { width.value to height.value }
                    .distinctUntilChanged()
                    .collect { (w, h) -> onFrame(w, h) }
            }
            val wJob = launch { width.animateTo(target.widthDp, spec) }
            val hJob = launch { height.animateTo(target.heightDp, spec) }
            wJob.join()
            hJob.join()
            sync.cancel()
        }
        onFrame(target.widthDp, target.heightDp)
    }

    /** 不带动画立刻跳到（钳制后的）尺寸。 */
    suspend fun snapTo(widthDp: Float, heightDp: Float) {
        val target = PlayerWindowMorphLogic.sanitize(widthDp, heightDp, bounds)
        width.snapTo(target.widthDp)
        height.snapTo(target.heightDp)
    }
}

@Composable
fun rememberPlayerWindowMorph(
    initialWidthDp: Float,
    initialHeightDp: Float,
    bounds: MorphBounds = PlayerWindowMorphLogic.DEFAULT_BOUNDS,
    animationSpec: (durationMs: Int) -> AnimationSpec<Float>,
): PlayerWindowMorph = remember { PlayerWindowMorph(initialWidthDp, initialHeightDp, bounds, animationSpec) }

/** 系统减弱动效（ANIMATOR_DURATION_SCALE <= 0）。 */
fun isSystemReduceMotionEnabled(context: Context): Boolean {
    val scale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    return PlayerWindowMorphLogic.isReduceMotionScale(scale)
}
