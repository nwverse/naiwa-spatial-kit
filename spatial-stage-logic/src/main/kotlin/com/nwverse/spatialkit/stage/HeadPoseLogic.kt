package com.nwverse.spatialkit.stage

import kotlin.math.atan2
import kotlin.math.hypot

/** 一次 HMD 采样换算出的头部锚点：位置、眼高、偏航与俯仰（度）。 */
data class HeadAnchor(
    val x: Float,
    val eyeY: Float,
    val z: Float,
    val yawDeg: Float,
    val headPitchDeg: Float = 0f,
)

/**
 * 头部姿态纯数学（抽自 naiwa-pili `CinemaHeadAnchorLogic`）：四元数 → 偏航/俯仰、官方三档姿态桶、
 * 舞台根重定位。眼高夹紧范围参数化（pili 0.15–2.30 m，player 0.30–2.20 m）。
 * player 的 rotate/lockButton/躺姿 bezier 部分尚未合并（见 README「未纳入」）。
 */
object HeadPoseLogic {
    const val DEFAULT_MIN_EYE_Y_M: Float = 0.15f
    const val DEFAULT_MAX_EYE_Y_M: Float = 2.30f

    /** -Z 前向轴绕 +Y 的航向（度，右手系，与 `EulerAngles` yaw 一致）。正上/正下看时航向未定义返回 0。 */
    fun yawFromQuaternion(qx: Float, qy: Float, qz: Float, qw: Float): Float {
        val cx = 2f * (qx * qz + qw * qy)
        val cz = 1f - 2f * (qx * qx + qy * qy)
        if (!cx.isFinite() || !cz.isFinite() || cx * cx + cz * cz < 1e-6f) return 0f
        return Math.toDegrees(atan2(cx, cz).toDouble()).toFloat()
    }

    /** -Z 前向轴的仰角（度，正值 = 抬头）。 */
    fun pitchFromQuaternion(qx: Float, qy: Float, qz: Float, qw: Float): Float {
        val cx = 2f * (qx * qz + qw * qy)
        val cy = 2f * (qy * qz - qw * qx)
        val cz = 1f - 2f * (qx * qx + qy * qy)
        val r = Math.toDegrees(atan2(-cy, hypot(cx, cz)).toDouble()).toFloat()
        return if (r.isFinite()) r else 0f
    }

    /** 官方姿态桶：< 17.5° 坐（0°），< 57.5° 半躺（35°），否则仰卧（80°）。 */
    fun postureDegForHeadPitch(headPitchDeg: Float): Int = when {
        !headPitchDeg.isFinite() || headPitchDeg < 17.5f -> 0
        headPitchDeg < 57.5f -> 35
        else -> 80
    }

    /** 由一次 HMD 位姿构造锚点；追踪尚未产出可用位姿（全 0 或非有限）时返回 null。 */
    fun fromHmdPose(
        px: Float,
        py: Float,
        pz: Float,
        qx: Float,
        qy: Float,
        qz: Float,
        qw: Float,
        minEyeYM: Float = DEFAULT_MIN_EYE_Y_M,
        maxEyeYM: Float = DEFAULT_MAX_EYE_Y_M,
    ): HeadAnchor? {
        if (!(px.isFinite() && py.isFinite() && pz.isFinite() && qx.isFinite() && qy.isFinite() &&
                qz.isFinite() && qw.isFinite())
        ) {
            return null
        }
        if (py == 0f && px == 0f && pz == 0f) return null
        return HeadAnchor(
            x = px,
            eyeY = py.coerceIn(minEyeYM, maxEyeYM),
            z = pz,
            yawDeg = yawFromQuaternion(qx, qy, qz, qw),
            headPitchDeg = pitchFromQuaternion(qx, qy, qz, qw),
        )
    }

    /** 把设计眼高 [eyeBaseHeightM] 映射到真实眼高所需的舞台根 Y 平移。 */
    fun stageRootY(anchor: HeadAnchor, eyeBaseHeightM: Float): Float = anchor.eyeY - eyeBaseHeightM
}
