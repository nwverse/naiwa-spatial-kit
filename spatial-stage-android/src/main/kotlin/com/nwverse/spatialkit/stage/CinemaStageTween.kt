package com.nwverse.spatialkit.stage

import android.content.Context
import android.provider.Settings
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationBindTarget
import com.pico.spatial.core.ecs.animation.CustomTimingCurve
import com.pico.spatial.core.ecs.animation.TweenAnimation
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3

/**
 * 影院 ECS 实体原生补间（引擎按显示刷新率驱动 [TweenAnimation]，替代 Compose 逐帧回写 TransformComponent）。
 *
 * 时长（ms）由调用方逐次传入、曲线由宿主注入 [curve]（pili 传 `NaiwaMotion.stageCurve()`），共享仓不持有任何动效令牌；
 * 减弱动效或时长 `<= 0` 直接落定终点；引擎拒绝播放时也落定终点，实体不会停在半途。
 *
 * @param namePrefix 动画名前缀（仅用于引擎调试）。
 */
class CinemaStageTween(
    private val curve: () -> CustomTimingCurve = { defaultCurve() },
    private val logger: KitLogger = KitLogger.NONE,
    private val namePrefix: String = "spatialkit_stage",
) {
    fun euler(entity: Entity, position: Vector3, from: EulerAngles, to: EulerAngles, ms: Int, reduceMotion: Boolean = false) {
        val end = { setPose(entity, position, to, one()) }
        val sec = stageSeconds(ms, reduceMotion)
        if (sec <= 0f) {
            stop(entity)
            end()
            return
        }
        setPose(entity, position, from, one())
        play(entity, end) {
            TweenAnimation.createTweenAnimation(
                name = "${namePrefix}_euler",
                bindTarget = AnimationBindTarget.bindEulerAngles(),
                from = from,
                to = to,
                duration = sec,
                timingCurve = curve(),
            )
        }
    }

    fun position(entity: Entity, from: Vector3, to: Vector3, euler: EulerAngles, ms: Int, reduceMotion: Boolean = false) {
        val end = { setPose(entity, to, euler, one()) }
        val sec = stageSeconds(ms, reduceMotion)
        if (sec <= 0f) {
            stop(entity)
            end()
            return
        }
        setPose(entity, from, euler, one())
        play(entity, end) {
            TweenAnimation.createTweenAnimation(
                name = "${namePrefix}_position",
                bindTarget = AnimationBindTarget.bindPosition(),
                from = from,
                to = to,
                duration = sec,
                timingCurve = curve(),
            )
        }
    }

    /** 平面附件均匀 X/Y 缩放（Z 固定 1）。 */
    fun scale(entity: Entity, position: Vector3, from: Float, to: Float, ms: Int, reduceMotion: Boolean = false) {
        val end = { setPose(entity, position, zeroEuler(), Vector3(to, to, 1f)) }
        val sec = stageSeconds(ms, reduceMotion)
        if (sec <= 0f) {
            stop(entity)
            end()
            return
        }
        setPose(entity, position, zeroEuler(), Vector3(from, from, 1f))
        play(entity, end) {
            TweenAnimation.createTweenAnimation(
                name = "${namePrefix}_scale",
                bindTarget = AnimationBindTarget.bindScale(),
                from = Vector3(from, from, 1f),
                to = Vector3(to, to, 1f),
                duration = sec,
                timingCurve = curve(),
            )
        }
    }

    private inline fun play(entity: Entity, end: () -> Unit, build: () -> TweenAnimation) {
        stop(entity)
        runCatching { entity.playAnimation(AnimationResource.generate(build())) }
            .onFailure {
                logger.w("stage tween refused, snapping to end pose: ${it.message}")
                end()
            }
    }

    private fun stop(entity: Entity) {
        runCatching { entity.stopAllAnimations() }
    }

    private fun setPose(entity: Entity, position: Vector3, euler: EulerAngles, scale: Vector3) {
        entity.components.set(TransformComponent(position, euler, scale))
    }

    private fun one() = Vector3(1f, 1f, 1f)

    private fun zeroEuler() = EulerAngles(0f, 0f, 0f)

    companion object {
        /** 补间秒数；减弱动效或非正时长返回 0（调用方直落终点）。 */
        fun stageSeconds(ms: Int, reduceMotion: Boolean): Float = if (reduceMotion || ms <= 0) 0f else ms / 1000f

        /** 官方影院面板一致的 CubicBezier(0.4, 0, 0.2, 1)（两仓现值）。 */
        fun defaultCurve(): CustomTimingCurve = CustomTimingCurve.cubicBezier(Vector2(0.4f, 0f), Vector2(0.2f, 1f))

        /** 系统「减弱动效」（ANIMATOR_DURATION_SCALE <= 0）。 */
        fun isReduceMotion(context: Context): Boolean = runCatching {
            PlayerWindowMorphLogic.isReduceMotionScale(
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f),
            )
        }.getOrDefault(false)
    }
}
