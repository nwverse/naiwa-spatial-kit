package com.nwverse.spatialkit.stage

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.gesture.SpatialTransformValue
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTransformGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.PhysicalLengthConverter

/**
 * 控制台摆放持久化（宿主实现：naiwa-player 的 SharedPreferences、naiwa-pili 的 SpatialPrefs）。
 * [update] 的 `persist=false` 用于拖动中的实时值，`persist=true` 在松手时落盘。
 */
interface DockPlacementStore {
    val placement: DockPlacement

    fun update(placement: DockPlacement, persist: Boolean)
}

/** 抓取条外观（默认值 = pili 现值）。 */
data class DockGrabBarStyle(
    val name: String = "spatialkit_cinema_dock_grab_bar",
    val color: Color4 = Color4(0.78f, 0.80f, 0.86f, 1f),
    val visualSize: Vector3 = Vector3(0.12f, 0.010f, 0.006f),
    val cornerRadiusM: Float = 0.005f,
    val hitSize: Vector3 = Vector3(
        CinemaStagePoseLogic.GRAB_HIT_WIDTH_M,
        CinemaStagePoseLogic.GRAB_HIT_HEIGHT_M,
        CinemaStagePoseLogic.GRAB_HIT_DEPTH_M,
    ),
)

/**
 * 控制台下方可见抓取条（visionOS / PMAX 窗口条）。[yOffsetM] 一般取
 * [CinemaStagePoseLogic.solveDockAccessoriesLayout] 的 `grabCenterY`，共面 Z=0，命中盒不抢控制台与锁定点射线。
 */
fun buildCinemaDockGrabBar(yOffsetM: Float, zOffsetM: Float = 0f, style: DockGrabBarStyle = DockGrabBarStyle()): Entity =
    Entity().apply {
        setName(style.name)
        val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(style.color)
            setApplyToneMapping(false)
        }
        components.set(TransformComponent().apply { setPosition(Vector3(0f, yOffsetM, zOffsetM)) })
        components.set(ModelComponent(MeshResource.createBox(style.visualSize, style.cornerRadiusM), material))
        components.set(InteractableComponent())
        components.set(CollisionComponent(listOf(ShapeResource.createBox(style.hitSize)), PhysicsMaterialResource()))
    }

/**
 * 用 SDK 变换手势挪动控制台：仅平移 + 绕竖轴旋转，按 [bounds] 钳制，世界坐标增量经
 * [CinemaDockPlacementLogic.applyWorldDrag] 扣除 [dockHeadingDeg]；松手 / 取消时 `persist=true` 落盘。
 */
fun Modifier.cinemaDockGrab(
    context: Context,
    grabBar: () -> Entity?,
    converter: PhysicalLengthConverter,
    store: DockPlacementStore,
    bounds: DockPlacementBounds,
    dockHeadingDeg: () -> Float,
    onGrabbing: (Boolean) -> Unit,
    onPlacement: (DockPlacement) -> Unit,
): Modifier = pointerInput(converter, store, bounds) {
    detectSpatialTransformGesture(
        context = context,
        targetedToEntity = TargetEntity.any { it == grabBar() },
        constraintsRotationAxis = RotationAxis3D.Y,
        onTransformBegin = { onGrabbing(true) },
        onTransformEnd = {
            onGrabbing(false)
            store.update(store.placement, persist = true)
        },
        onTransformCancel = {
            onGrabbing(false)
            store.update(store.placement, persist = true)
        },
    ) { value: SpatialTransformValue ->
        fun meters(px: Float): Float = converter.dpToLength((px / density).dp, LengthUnit.Meters)
        val drag = value.dragAmount
        val yaw = value.rotation.degree * value.rotation.axis.y
        val next = CinemaDockPlacementLogic.applyWorldDrag(
            store.placement,
            dxWorldM = meters(drag.x),
            dyWorldM = -meters(drag.y),
            dzWorldM = meters(drag.z),
            rotateYawDeg = if (yaw.isFinite()) yaw else 0f,
            dockHeadingDeg = dockHeadingDeg(),
            bounds = bounds,
        )
        store.update(next, persist = false)
        onPlacement(next)
    }
}

/**
 * PMAX 式懒跟随：影院打开期间订阅 HMD，头部持续偏离控制台（[CinemaDockFollowLogic]）后把控制台（绝不动巨幕）
 * 转到当前朝向。转向补间由宿主 [animateFollow] 执行（一般走 [CinemaStageTween]）。
 *
 * @param followYawDeg 当前懒跟随偏航（followYawPivot）
 * @param placementYawDeg 当前抓取放置偏航（[DockPlacement.yawDeg]）
 * @param stageRootYawDeg 舞台根偏航（头锚）
 */
@Composable
fun CinemaDockLazyFollow(
    enabled: Boolean,
    stageRootYawDeg: Float,
    followYawDeg: () -> Float,
    placementYawDeg: () -> Float,
    animateFollow: (Float) -> Unit,
    grabbing: () -> Boolean,
    config: DockFollowConfig = CinemaDockFollowLogic.DEFAULT_CONFIG,
    sampleIntervalMs: Long = DEFAULT_FOLLOW_SAMPLE_INTERVAL_MS,
    logger: KitLogger = KitLogger.NONE,
) {
    val rootYaw by rememberUpdatedState(stageRootYawDeg)
    val isGrabbing by rememberUpdatedState(grabbing)
    val currentFollow by rememberUpdatedState(followYawDeg)
    val currentPlacement by rememberUpdatedState(placementYawDeg)
    val animate by rememberUpdatedState(animateFollow)
    LaunchedEffect(enabled) {
        if (!enabled) {
            if (currentFollow() != 0f) animate(0f)
            return@LaunchedEffect
        }
        val provider = runCatching { HMDTrackingProvider().also { it.start() } }
            .onFailure { logger.w("lazy follow: hmd tracking unavailable: ${it.message}") }
            .getOrNull() ?: return@LaunchedEffect
        var state = DockFollowState()
        var lastSampleMs = 0L
        try {
            provider.dataFlow.collect { data ->
                val now = System.currentTimeMillis()
                if (now - lastSampleMs < sampleIntervalMs) return@collect
                lastSampleMs = now
                if (isGrabbing()) {
                    state = DockFollowState()
                    return@collect
                }
                val q = data.hmdPose.rotation
                val head = CinemaDockFollowLogic.wrapDeg(HeadPoseLogic.yawFromQuaternion(q.x, q.y, q.z, q.w) - rootYaw)
                val placementYaw = currentPlacement()
                val step = CinemaDockFollowLogic.step(state, currentFollow() + placementYaw, head, now, config)
                state = step.state
                step.targetYawDeg?.let { target ->
                    logger.i("lazy follow: dock -> $target (head $head)")
                    animate(target - placementYaw)
                }
            }
        } finally {
            runCatching { provider.stop() }
        }
    }
}

/** 懒跟随头部采样节流：判定只需 ~20 Hz。 */
const val DEFAULT_FOLLOW_SAMPLE_INTERVAL_MS: Long = 50L
