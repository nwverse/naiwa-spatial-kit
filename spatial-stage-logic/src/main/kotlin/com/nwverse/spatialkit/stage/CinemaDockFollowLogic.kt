package com.nwverse.spatialkit.stage

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/** 简单三维点（米），舞台局部坐标。 */
data class Vec3(val x: Float, val y: Float, val z: Float)

/**
 * 影院近场控制台在头部坐标系中的相对摆放：沿水平前向距离、绕竖轴（+Y）方位角、相对默认垂向位置的抬升。
 * [yawDeg] 与 `EulerAngles` 一致（右手系绕 +Y，正值向左），控制台始终朝向观众。
 */
data class DockPlacement(
    val distanceM: Float,
    val yawDeg: Float,
    val liftM: Float,
)

/** 懒跟随采样状态：头部偏离超出阈值的起始时间戳（毫秒），未超出时为 `-1L`。 */
data class DockFollowState(val outsideSinceMs: Long = -1L)

/** 单次懒跟随步进结果：新状态与需要补间转向的目标方位角（`null` 表示保持不动）。 */
data class DockFollowStep(
    val state: DockFollowState,
    val targetYawDeg: Float?,
)

/**
 * 懒跟随参数（C7：阈值尚未佩戴标定，参数化以便真机标定后统一）。默认值即两仓现值。
 *
 * @param triggerDeg 头部偏离控制台超过该角度开始计时。
 * @param hysteresisDeg 回到 `triggerDeg - hysteresisDeg` 以内才清零计时。
 * @param dwellMs 持续偏离多久后转向。
 * @param maxPitchDeg 躺姿俯仰超过该值不跟随（头部偏航不稳定）。
 */
data class DockFollowConfig(
    val triggerDeg: Float = 35f,
    val hysteresisDeg: Float = 5f,
    val dwellMs: Long = 1_000L,
    val maxPitchDeg: Float = 5f,
) {
    val resetDeg: Float get() = triggerDeg - hysteresisDeg
}

/**
 * PMAX 式影院控制台懒跟随纯逻辑（零 `android.*`、零 `Regex`）：仅坐姿且非全景时启用；
 * 头部偏航偏离超过 [DockFollowConfig.triggerDeg] 并持续 [DockFollowConfig.dwellMs] 后输出短弧目标角；
 * 迟滞带内保留计时但不触发；远场巨幕始终世界锚定。所有输入非有限时安全退化。
 */
object CinemaDockFollowLogic {
    val DEFAULT_CONFIG: DockFollowConfig = DockFollowConfig()

    /** 归一到 `(-180°, 180°]`，非有限值回退 `0f`。 */
    fun wrapDeg(deg: Float): Float {
        if (!deg.isFinite()) return 0f
        var d = deg % 360f
        if (d > 180f) d -= 360f
        if (d <= -180f) d += 360f
        return if (d == -0f) 0f else d
    }

    /** 从 [fromDeg] 转向 [toDeg] 的最短有符号角位移（度）。 */
    fun deltaDeg(fromDeg: Float, toDeg: Float): Float {
        if (!fromDeg.isFinite() || !toDeg.isFinite()) return 0f
        return wrapDeg(toDeg - fromDeg)
    }

    /** 与 [fromDeg] 等价且沿短弧可达的目标角。 */
    fun shortestTarget(fromDeg: Float, toDeg: Float): Float {
        val safeFrom = if (fromDeg.isFinite()) fromDeg else 0f
        return safeFrom + deltaDeg(safeFrom, toDeg)
    }

    /** 是否允许懒跟随：坐姿（俯仰不超过 [DockFollowConfig.maxPitchDeg]）且非全景。 */
    fun followAllowed(
        reclinePitchDeg: Float,
        isPanoramic: Boolean = false,
        config: DockFollowConfig = DEFAULT_CONFIG,
    ): Boolean {
        if (isPanoramic || !reclinePitchDeg.isFinite()) return false
        return reclinePitchDeg <= config.maxPitchDeg
    }

    /**
     * @param dockYawDeg 控制台当前相对舞台头锚的水平方位角
     * @param headYawDeg 头部当前相对舞台头锚的水平偏航角
     * @param nowMs 单调时间戳
     */
    fun step(
        state: DockFollowState,
        dockYawDeg: Float,
        headYawDeg: Float,
        nowMs: Long,
        config: DockFollowConfig = DEFAULT_CONFIG,
    ): DockFollowStep {
        if (!dockYawDeg.isFinite() || !headYawDeg.isFinite()) {
            return DockFollowStep(DockFollowState(), null)
        }
        val off = abs(deltaDeg(dockYawDeg, headYawDeg))
        return when {
            off > config.triggerDeg -> {
                val since = if (state.outsideSinceMs < 0L) nowMs else state.outsideSinceMs
                if (nowMs - since >= config.dwellMs) {
                    DockFollowStep(DockFollowState(), shortestTarget(dockYawDeg, headYawDeg))
                } else {
                    DockFollowStep(DockFollowState(since), null)
                }
            }
            off > config.resetDeg && state.outsideSinceMs >= 0L -> DockFollowStep(state, null)
            else -> DockFollowStep(DockFollowState(), null)
        }
    }
}

/**
 * 抓取条位姿边界。[defaultDistanceM] 由宿主给（player 0.60 m，pili 0.72 m）。
 */
data class DockPlacementBounds(
    val defaultDistanceM: Float,
    val minDistanceM: Float = 0.4f,
    val maxDistanceM: Float = 1.2f,
    val maxYawDeg: Float = 75f,
    val maxLiftM: Float = 0.35f,
) {
    val default: DockPlacement get() = DockPlacement(defaultDistanceM, 0f, 0f)

    companion object {
        /** naiwa-player 默认控制条距离。 */
        val PLAYER: DockPlacementBounds = DockPlacementBounds(defaultDistanceM = 0.60f)

        /** naiwa-pili 默认控制台距离。 */
        val PILI: DockPlacementBounds = DockPlacementBounds(defaultDistanceM = 0.72f)
    }
}

/** 控制台抓取条位姿约束纯逻辑：仅平移与绕竖轴旋转，全部输入带有限值防护。 */
object CinemaDockPlacementLogic {

    fun clamp(placement: DockPlacement, bounds: DockPlacementBounds): DockPlacement {
        fun finite(v: Float, fallback: Float): Float = if (v.isFinite()) v else fallback
        return DockPlacement(
            distanceM = finite(placement.distanceM, bounds.defaultDistanceM)
                .coerceIn(bounds.minDistanceM, bounds.maxDistanceM),
            yawDeg = CinemaDockFollowLogic.wrapDeg(finite(placement.yawDeg, 0f))
                .coerceIn(-bounds.maxYawDeg, bounds.maxYawDeg),
            liftM = finite(placement.liftM, 0f).coerceIn(-bounds.maxLiftM, bounds.maxLiftM),
        )
    }

    /**
     * 叠加一次抓取：[dxM]/[dyM]/[dzM] 位于控制台局部坐标系（右 +X、上 +Y、朝向观众 +Z），
     * [rotateYawDeg] 为绕 +Y 的角度增量。
     */
    fun applyDrag(
        current: DockPlacement,
        dxM: Float,
        dyM: Float,
        dzM: Float,
        rotateYawDeg: Float,
        bounds: DockPlacementBounds,
    ): DockPlacement {
        val base = clamp(current, bounds)
        val safeDx = if (dxM.isFinite()) dxM else 0f
        val safeDy = if (dyM.isFinite()) dyM else 0f
        val safeDz = if (dzM.isFinite()) dzM else 0f
        val safeRot = if (rotateYawDeg.isFinite()) rotateYawDeg else 0f
        val rad = Math.toRadians(base.yawDeg.toDouble())
        val s = sin(rad).toFloat()
        val c = cos(rad).toFloat()
        // forward = (-sin, 0, -cos)，right = (cos, 0, -sin)，back = (sin, 0, cos)。
        val px = -base.distanceM * s + safeDx * c + safeDz * s
        val pz = -base.distanceM * c - safeDx * s + safeDz * c
        val distance = hypot(px, pz)
        val yaw = if (distance < 1e-4f) base.yawDeg else Math.toDegrees(atan2(-px, -pz).toDouble()).toFloat()
        return clamp(DockPlacement(distance, yaw + safeRot, base.liftM + safeDy), bounds)
    }

    /**
     * 舞台世界坐标的拖动增量先按 [dockHeadingDeg]（`stageRootYaw + followYaw + placement.yaw`）逆旋转到控制台
     * 水平坐标系，再 [applyDrag]：懒跟随转向或头部重定位后拖动方向仍与手一致（pili #132 真机已验）。
     */
    fun applyWorldDrag(
        current: DockPlacement,
        dxWorldM: Float,
        dyWorldM: Float,
        dzWorldM: Float,
        rotateYawDeg: Float,
        dockHeadingDeg: Float,
        bounds: DockPlacementBounds,
    ): DockPlacement {
        val heading = if (dockHeadingDeg.isFinite()) dockHeadingDeg else 0f
        val dx = if (dxWorldM.isFinite()) dxWorldM else 0f
        val dz = if (dzWorldM.isFinite()) dzWorldM else 0f
        val rad = Math.toRadians(heading.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        // 绕 Y 旋转 +heading 的逆：localRight = (c, 0, -s)，localBack = (s, 0, c)。
        val localDx = dx * c - dz * s
        val localDz = dx * s + dz * c
        return applyDrag(current, localDx, dyWorldM, localDz, rotateYawDeg, bounds)
    }

    /** 是否处于默认偏移（容差 1e-3 m / 1e-2°）。 */
    fun isDefault(placement: DockPlacement, bounds: DockPlacementBounds): Boolean =
        abs(placement.distanceM - bounds.defaultDistanceM) < 1e-3f &&
            abs(placement.yawDeg) < 1e-2f &&
            abs(placement.liftM) < 1e-3f

    /**
     * 控制台在眼点局部坐标系（坐姿 0° 俯仰、父 pivot 已施加方位角后）的偏移：
     * 沿 [depressionDeg] 俯视射线按距离缩放并叠加抬升。player 用 30°，pili 用 24°。
     */
    fun seatedLocalOffset(placement: DockPlacement, depressionDeg: Float, bounds: DockPlacementBounds): Vec3 {
        val p = clamp(placement, bounds)
        val dep = if (depressionDeg.isFinite()) depressionDeg else 0f
        val dropY = -p.distanceM * tan(Math.toRadians(dep.toDouble())).toFloat()
        return Vec3(x = 0f, y = dropY + p.liftM, z = -p.distanceM)
    }
}

/** 眼点 Pivot 刚体旋转与进场推远几何。 */
object CinemaStagePivotLogic {
    /** 进场推远默认拉近比例：巨幕从座位距离的 55% 处推远至 100%（player）。 */
    const val ENTRY_PULL_FRACTION: Float = 0.45f

    /** 坐姿局部偏移 `(dy, dz)` 绕眼点 +X 轴旋转 [pitchDeg] 后的 `(dy', dz')`。非有限角按 0°。 */
    fun rotateAboutEyeX(dy: Float, dz: Float, pitchDeg: Float): Pair<Float, Float> {
        val safe = if (pitchDeg.isFinite()) pitchDeg else 0f
        val rad = Math.toRadians(safe.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return (dy * c - dz * s) to (dy * s + dz * c)
    }

    /** 进场推远动画中 screenPivot 的起始 Z 偏移（正值 = 向观众拉近）。 */
    fun entryPullStartZ(distanceMeters: Float, fraction: Float = ENTRY_PULL_FRACTION): Float {
        if (!distanceMeters.isFinite() || distanceMeters <= 0f || !fraction.isFinite()) return 0f
        return distanceMeters * fraction.coerceIn(0f, 1f)
    }
}
