package com.nwverse.spatialkit.audio

/**
 * 影院混响档位（仅在影院巨幕内生效，普通窗口播放一律关闭）。
 * 持久化使用 [name]，不要改枚举名。
 */
enum class CinemaReverbLevel(val label: String) {
    OFF("关"),
    LIGHT("轻"),
    MEDIUM("中"),
    ;

    fun next(): CinemaReverbLevel = entries[(ordinal + 1) % entries.size]

    companion object {
        /** 默认关闭：对齐官方 0 滤镜直通 SPATIALIZER，避免 NXP 软混响增加 CPU 耗时并影响通透度。 */
        val DEFAULT: CinemaReverbLevel = OFF

        fun fromName(name: String?): CinemaReverbLevel =
            entries.firstOrNull { it.name.equals(name?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Android `EnvironmentalReverb` 参数（ms / 千分比 / mB）与 aux 发送量 [sendLevel]（0..1）。
 * 约束范围：decayTime 100..20000，decayHFRatio 100..2000，reflectionsDelay 0..300，
 * reverbDelay 0..100，level -9000..2000，density/diffusion 0..1000。
 */
data class EnvReverbParams(
    val decayTimeMs: Int,
    val decayHfRatio: Int,
    val reflectionsDelayMs: Int,
    val reflectionsLevelMb: Int,
    val reverbDelayMs: Int,
    val reverbLevelMb: Int,
    val roomLevelMb: Int,
    val roomHfLevelMb: Int,
    val density: Int,
    val diffusion: Int,
    val sendLevel: Float,
)

/** 影院混响纯参数解算（零 `android.*`、零 `Regex`）。 */
object CinemaReverbLogic {
    /** 默认座位距离区间：前排 25 m / 标准 37 m / 后排 50 m；宿主座位表不同时经 `seatFactor` 参数传入。 */
    const val NEAR_SEAT_M: Float = 25f
    const val FAR_SEAT_M: Float = 50f

    /** 混响开启时额外增益下调 1.5 dB（150 mB），避免湿声叠加削波。 */
    const val LOUDNESS_HEADROOM_MB: Int = 150

    /** 0 = 前排，1 = 后排；未知距离按标准巨幕（0.5）。 */
    fun seatFactor(seatDistanceM: Float?, nearSeatM: Float = NEAR_SEAT_M, farSeatM: Float = FAR_SEAT_M): Float {
        val d = seatDistanceM ?: return 0.5f
        if (!d.isFinite()) return 0.5f
        val span = farSeatM - nearSeatM
        if (!span.isFinite() || span <= 0f) return 0.5f
        return ((d - nearSeatM) / span).coerceIn(0f, 1f)
    }

    fun active(level: CinemaReverbLevel, stage: AudioStage): Boolean =
        level != CinemaReverbLevel.OFF && stage == AudioStage.CINEMA

    /**
     * 系统 `EnvironmentalReverb`（aux，挂 session 0）参数；关闭或窗口态返回 null。
     * 轻档起点：decay 900 ms、reverbDelay 25 ms、reflectionsDelay 15 ms、reverbLevel -1600 mB；
     * 中档更长更湿；座位越远 decay 越长。
     */
    fun envReverb(level: CinemaReverbLevel, stage: AudioStage, seatDistanceM: Float?): EnvReverbParams? {
        if (!active(level, stage)) return null
        val f = seatFactor(seatDistanceM)
        val medium = level == CinemaReverbLevel.MEDIUM
        val baseDecay = if (medium) 1300 else 900
        val decay = (baseDecay * (1f + 0.3f * f)).toInt().coerceIn(100, 20_000)
        return EnvReverbParams(
            decayTimeMs = decay,
            decayHfRatio = if (medium) 700 else 600,
            reflectionsDelayMs = (15 + 10 * f).toInt().coerceIn(0, 300),
            reflectionsLevelMb = if (medium) -1400 else -1800,
            reverbDelayMs = (25 + 10 * f).toInt().coerceIn(0, 100),
            reverbLevelMb = (if (medium) -1100 else -1600).coerceIn(-9000, 2000),
            roomLevelMb = if (medium) -800 else -1000,
            roomHfLevelMb = -600,
            density = 800,
            diffusion = 900,
            sendLevel = ((if (medium) 0.35f else 0.22f) + 0.08f * f).coerceIn(0f, 1f),
        )
    }

    /** `SCREEN_ANCHOR`（OBJECT）模式子实体的 `reverbVolume`；前排 0.15 / 中排 0.25 / 后排 0.35，中档 +0.10。 */
    fun objectReverbVolume(level: CinemaReverbLevel, stage: AudioStage, seatDistanceM: Float?): Float {
        if (!active(level, stage)) return 0f
        val seatBase = 0.15f + 0.20f * seatFactor(seatDistanceM)
        val extra = if (level == CinemaReverbLevel.MEDIUM) 0.10f else 0f
        return (seatBase + extra).coerceIn(0f, 1f)
    }

    fun loudnessGainMb(baseGainMb: Int, reverbActive: Boolean): Int =
        if (reverbActive) baseGainMb - LOUDNESS_HEADROOM_MB else baseGainMb

    /** 调试统计卡混响段，例如「混响：轻（aux 生效）」；窗口态显示「混响：轻（仅影院）」。 */
    fun osdLabel(
        level: CinemaReverbLevel,
        stage: AudioStage,
        auxApplied: Boolean?,
        objectApplied: Boolean,
    ): String {
        if (level == CinemaReverbLevel.OFF) return "混响：关"
        if (stage != AudioStage.CINEMA) return "混响：${level.label}（仅影院）"
        val how = when {
            objectApplied -> "点声源生效"
            auxApplied == true -> "aux 生效"
            auxApplied == false -> "aux 未生效"
            else -> "待挂载"
        }
        return "混响：${level.label}（$how）"
    }
}
