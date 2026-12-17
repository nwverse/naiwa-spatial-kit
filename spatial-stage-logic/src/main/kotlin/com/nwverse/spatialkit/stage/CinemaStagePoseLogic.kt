package com.nwverse.spatialkit.stage

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 影院座位：距离、巨幕宽度、额外抬升。[label] 为宿主文案（座位表由宿主提供）。
 */
data class CinemaSeatDistance(
    val label: String,
    val distanceMeters: Float,
    val widthMeters: Float,
    /** 巨幕中心在默认高度之上的额外抬升（PMAX 式仰视座）。 */
    val elevationMeters: Float = 0f,
) {
    /**
     * 暗化透视舞台在真实房间内渲染、会裁掉深度范围外的内容：把巨幕拉进 6–12 m，宽度/抬升同比缩放（视场角不变）。
     */
    fun forPassthrough(): CinemaSeatDistance {
        if (!distanceMeters.isFinite() || distanceMeters <= 0f) return this
        val d = (distanceMeters * 0.3f).coerceIn(6f, 12f)
        val k = d / distanceMeters
        return copy(distanceMeters = d, widthMeters = widthMeters * k, elevationMeters = elevationMeters * k)
    }
}

/**
 * 影院人体工学位姿参数。默认值 = naiwa-pili（对齐 PICO 原生 videoplayer）。
 */
data class StagePoseConfig(
    val eyeBaseHeightM: Float = 1.50f,
    val controlPanelDistanceM: Float = 0.72f,
    val controlPanelDropAngleDeg: Float = 24f,
    val controlPanelPitchDeg: Float = -16f,
    val screenCenterYM: Float = 2.15f,
    val maxPitchDeg: Float = 80f,
)

/**
 * 影院位姿纯逻辑（零 `android.*`）：巨幕/控制台随躺姿俯仰的刚体旋转、控制台附件（锁定点、抓取条）共面排布、
 * 点击壳与暗场穹顶半径。抽自 naiwa-pili `CinemaStagePoseLogic`（与 SDK 导航单例拆开）。
 */
object CinemaStagePoseLogic {
    val DEFAULT_CONFIG: StagePoseConfig = StagePoseConfig()

    const val GRAB_HIT_WIDTH_M: Float = 0.22f
    const val GRAB_HIT_HEIGHT_M: Float = 0.044f
    const val GRAB_HIT_DEPTH_M: Float = 0.016f

    /**
     * 点击切换控制的碰撞壳半径：严格位于最远 50 m 座位之后、150 m 暗场穹顶之内，射线落在巨幕本身而不是巨幕前的
     * 空气墙上（pili #132；player 旧值 40 m 在后排/大巨幕时会挡在巨幕前）。
     */
    const val STAGE_TAP_SHELL_RADIUS_M: Float = 80f
    const val DARK_DOME_RADIUS_M: Float = 150f

    /**
     * 控制台根实体下锁定点与抓取条的局部坐标（共面 Z=0，严格位于缩放后控制台下沿之下），由设备真实 dp→m 比例算出，
     * 替代硬编码偏移，消除重叠与 Z 前凸抢射线。
     */
    data class DockAccessoriesLayout(
        val dockBottomY: Float,
        val lockCenterY: Float,
        val lockBottomY: Float,
        val grabCenterY: Float,
        val lockZ: Float = 0f,
        val grabZ: Float = 0f,
    )

    fun solveDockAccessoriesLayout(
        dockHeightM: Float,
        lockPanelHeightM: Float,
        dockToLockGapM: Float,
        lockToGrabGapM: Float,
        grabHitHeightM: Float = GRAB_HIT_HEIGHT_M,
    ): DockAccessoriesLayout {
        fun nonNeg(v: Float) = if (v.isFinite() && v > 0f) v else 0f
        val dockBottomY = -nonNeg(dockHeightM) / 2f
        val lockCenterY = dockBottomY - nonNeg(dockToLockGapM) - nonNeg(lockPanelHeightM) / 2f
        val lockBottomY = lockCenterY - nonNeg(lockPanelHeightM) / 2f
        val grabCenterY = lockBottomY - nonNeg(lockToGrabGapM) - nonNeg(grabHitHeightM) / 2f
        return DockAccessoriesLayout(dockBottomY, lockCenterY, lockBottomY, grabCenterY)
    }

    /** 弹幕/字幕浮层与巨幕的间隙，随距离增大避免深度冲突。 */
    fun overlayGapM(distanceM: Float, curved: Boolean): Float =
        maxOf(if (curved) 0.55f else 0.35f, if (distanceM.isFinite()) distanceM * 0.015f else 0f)

    data class StagePose(val y: Float, val z: Float, val pitchDeg: Float)

    fun controlPanelY(
        eyeHeightM: Float = DEFAULT_CONFIG.eyeBaseHeightM,
        distanceM: Float = DEFAULT_CONFIG.controlPanelDistanceM,
        config: StagePoseConfig = DEFAULT_CONFIG,
    ): Float = eyeHeightM - distanceM * tan(Math.toRadians(config.controlPanelDropAngleDeg.toDouble())).toFloat()

    private fun clampPitch(pitchDeg: Float, config: StagePoseConfig): Float =
        if (pitchDeg.isFinite()) pitchDeg.coerceIn(0f, config.maxPitchDeg) else 0f

    /** 远场巨幕绕眼高向上旋转（0° 坐 → 35° 半躺 → 80° 仰卧）。 */
    fun screenPoseForPitch(
        distanceM: Float,
        pitchDeg: Float,
        eyeHeightM: Float = DEFAULT_CONFIG.eyeBaseHeightM,
        elevationM: Float = 0f,
        config: StagePoseConfig = DEFAULT_CONFIG,
    ): StagePose {
        val clamped = clampPitch(pitchDeg, config)
        val rad = Math.toRadians(clamped.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dy0 = config.screenCenterYM + elevationM - eyeHeightM
        return StagePose(y = eyeHeightM + dy0 * c + distanceM * s, z = -distanceM * c + dy0 * s, pitchDeg = clamped)
    }

    /** 近场控制台沿同一俯仰弧旋转，并叠加朝向眼睛的倾角。 */
    fun controlRootPoseForPitch(
        pitchDeg: Float,
        eyeHeightM: Float = DEFAULT_CONFIG.eyeBaseHeightM,
        distanceM: Float = DEFAULT_CONFIG.controlPanelDistanceM,
        config: StagePoseConfig = DEFAULT_CONFIG,
    ): StagePose {
        val clamped = clampPitch(pitchDeg, config)
        val rad = Math.toRadians(clamped.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dy0 = controlPanelY(eyeHeightM, distanceM, config) - eyeHeightM
        return StagePose(
            y = eyeHeightM + dy0 * c + distanceM * s,
            z = -distanceM * c + dy0 * s,
            pitchDeg = clamped + config.controlPanelPitchDeg,
        )
    }

    /** 锁定时点击巨幕不切换控制。 */
    fun shouldScreenTapToggleControls(locked: Boolean): Boolean = !locked
}
