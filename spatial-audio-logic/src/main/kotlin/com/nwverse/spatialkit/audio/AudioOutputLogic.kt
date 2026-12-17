package com.nwverse.spatialkit.audio

/**
 * 音频输出纯决策层（零 `android.*`、零 `Regex`），两宿主共用：
 * - Media3 `AudioAttributes` 空间化行为（AUTO / NEVER）；
 * - PICO SDK 声场模式（NONE / CHANNEL / AMBIENT / OBJECT）与 Ambisonic 标记；
 * - 影院远场 `OBJECT` 是否启用 `FIXED` 距离衰减；
 * - 多声道保留或受控下混（含下混原因）；
 * - Hi-Res（FLAC / ALAC 或 >48 kHz）且 1× 常速下的 float PCM 输出与增益旁路。
 *
 * 不变量：[AudioOutputDecision.trackMode]、[AudioOutputDecision.spatializationAuto]、
 * [AudioOutputDecision.ambisonic]、[AudioOutputDecision.floatOutput]、[AudioOutputDecision.keepMultichannel]、
 * [AudioOutputDecision.spatialPathPossible] 均与舞台（[AudioStage]）无关，进出影院无需重建 AudioTrack、
 * 不会因 `setAudioAttributes` 触发 flush；舞台只影响 [AudioOutputDecision.spatializerOn] 与
 * [AudioOutputDecision.fixedAttenuation]，桥在现有音轨上原地切换。
 *
 * 两宿主的业务差异全部收在 [AudioOutputPolicy]，默认值即 naiwa-player 现有行为，
 * naiwa-pili 传 [AudioOutputPolicy.PILI]。
 */
enum class AudioStage { WINDOW, CINEMA }

enum class SpatialTrackMode { NONE, CHANNEL, AMBIENT, OBJECT }

/** 声源挂载目标：窗口阶段为窗口视频实体，影院阶段为巨幕屏幕实体（由桥按舞台选取）。 */
enum class SpatialAnchor { NONE, VIDEO_ENTITY }

/** 多声道被下混为双声道的原因（文案见 [SoundFieldLabels]）。 */
enum class DownmixReason { SPATIALIZER_UNAVAILABLE, LAYOUT_UNSUPPORTED }

/** 用户关闭空间声场（[SpatialAudioModePreference.OFF]）时的 SDK 模式。 */
enum class OffBehavior {
    /** 严格原生直出：`NONE`，不创建 SDK 扩展（naiwa-player 默认）。 */
    NATIVE_NONE,

    /** 头锁 `CHANNEL`：多声道仍保留头锁环绕空间化，立体声原生直出（naiwa-pili）。 */
    HEAD_LOCKED_CHANNEL,
}

/**
 * 宿主业务策略。
 *
 * @param offBehavior 关空间时用 NONE 还是头锁 CHANNEL。
 * @param cinemaForcesChannelSpatial `CHANNEL` 模式在影院内是否对立体声也强制空间化（player=true，pili=false）。
 * @param ambisonicTitleTokens 是否用片名/URI 词元（ambix / foa ...）补充 Ambisonic 判定（本地片源有用）。
 */
data class AudioOutputPolicy(
    val offBehavior: OffBehavior = OffBehavior.NATIVE_NONE,
    val cinemaForcesChannelSpatial: Boolean = true,
    val ambisonicTitleTokens: Boolean = true,
) {
    companion object {
        /** naiwa-player 现有行为。 */
        val PLAYER: AudioOutputPolicy = AudioOutputPolicy()

        /** naiwa-pili 现有行为：关空间 → 头锁 CHANNEL，仅多声道空间化，只认码流声明的 Ambisonic。 */
        val PILI: AudioOutputPolicy = AudioOutputPolicy(
            offBehavior = OffBehavior.HEAD_LOCKED_CHANNEL,
            cinemaForcesChannelSpatial = false,
            ambisonicTitleTokens = false,
        )
    }
}

data class AudioContentInfo(
    val channelCount: Int = 2,
    val sampleRateHz: Int = 0,
    val mime: String? = null,
    val codecs: String? = null,
    /**
     * 码流头部明确声明的 Ambisonic（如 OpusHead channel mapping family 2/3）。
     * 普通 5.1（6 声道）与 1 阶 Ambisonic + 2 头锁声道数重合，不可仅凭声道数判定。
     */
    val declaredAmbisonic: Boolean = false,
    /** 可选片名或 URI，[AudioOutputPolicy.ambisonicTitleTokens] 开启时作为 Ambisonic 词元补充信号。 */
    val titleOrUri: String? = null,
) {
    private val tag: String
        get() = "${mime.orEmpty()} ${codecs.orEmpty()}".lowercase()

    val lossless: Boolean
        get() = "flac" in tag || "alac" in tag

    val hiRes: Boolean
        get() = lossless || sampleRateHz > 48_000

    val multichannel: Boolean
        get() = channelCount > 2

    val atmos: Boolean
        get() = "joc" in tag || "ec+3" in tag || "ac-4" in tag || "ac4" in tag
}

data class AudioEnvironment(
    /** PICO `SpatialAudioTrackExtension` 可用且尚未出现致命失败。 */
    val sdkSpatialAvailable: Boolean = true,
    /** Android 系统 `Spatializer` 可用且已启用。 */
    val spatializerAvailable: Boolean = false,
    /** 系统 `Spatializer.canBeSpatialized` 对当前声道布局返回 true。 */
    val canSpatializeLayout: Boolean = false,
    /** 用户「空间声场」偏好；pili 的布尔开关映射为 AUTO / OFF。 */
    val spatialAudioMode: SpatialAudioModePreference = SpatialAudioModePreference.AUTO,
    /** 开发者调试：AUTO 下立体声用 OBJECT 点声源代替 AMBIENT。 */
    val objectDebug: Boolean = false,
    /** 是否处于 1× 常速（float PCM 会绕过 Sonic 变速处理器，非 1× 禁用 float）。 */
    val normalSpeed: Boolean = true,
)

data class AudioOutputDecision(
    val spatializationAuto: Boolean,
    val trackMode: SpatialTrackMode,
    val spatializerOn: Boolean,
    val anchor: SpatialAnchor,
    /** 声道布局为 1~3 阶 ACN Ambisonic（可外加 2 路头锁立体声），仅 AMBIENT 下为 true。 */
    val ambisonic: Boolean,
    /** OBJECT 在影院远场启用 FIXED 距离衰减，防止过远听不见。 */
    val fixedAttenuation: Boolean,
    val floatOutput: Boolean,
    val keepMultichannel: Boolean,
    val downmixReason: DownmixReason?,
    /** Hi-Res float 激活时为 false，额外响度/音量增益应旁路以保真防削波。 */
    val loudnessAllowed: Boolean,
    /** 任一舞台下本音轨可能经 SDK 空间化：需要在 AudioTrack.Builder 阶段创建 SDK 扩展。与舞台无关。 */
    val spatialPathPossible: Boolean,
)

object AudioOutputLogic {

    /** (n+1)² 或 (n+1)²+2，n = 1..3（FOA/SOA/TOA，可选 +2 头锁立体声）。 */
    val AMBISONIC_CHANNEL_COUNTS: Set<Int> = setOf(4, 9, 16, 6, 11, 18)

    /** OpusHead 第 18 字节为 channel mapping family；RFC 8486 定义 2 / 3 为 Ambisonic。 */
    fun opusHeaderIsAmbisonic(header: ByteArray?): Boolean {
        if (header == null || header.size < 19) return false
        val family = header[18].toInt() and 0xFF
        return family == 2 || family == 3
    }

    /** 码流声明，或（策略允许时）文件名词元。 */
    fun hasAmbisonicMarker(content: AudioContentInfo, policy: AudioOutputPolicy = AudioOutputPolicy.PLAYER): Boolean {
        if (content.declaredAmbisonic) return true
        if (!policy.ambisonicTitleTokens) return false
        val title = content.titleOrUri
        return !title.isNullOrBlank() && SpatialAudioLogic.containsAmbisonicToken(title)
    }

    /** AudioTrack.Builder 阶段锁定的 SDK 声场模式（与 [AudioStage] 无关）。 */
    fun trackModeFor(
        content: AudioContentInfo,
        env: AudioEnvironment,
        policy: AudioOutputPolicy = AudioOutputPolicy.PLAYER,
    ): SpatialTrackMode = when {
        !env.sdkSpatialAvailable -> SpatialTrackMode.NONE
        env.spatialAudioMode == SpatialAudioModePreference.OFF -> when (policy.offBehavior) {
            OffBehavior.NATIVE_NONE -> SpatialTrackMode.NONE
            OffBehavior.HEAD_LOCKED_CHANNEL -> SpatialTrackMode.CHANNEL
        }
        env.spatialAudioMode == SpatialAudioModePreference.SCREEN_ANCHOR -> SpatialTrackMode.OBJECT
        env.objectDebug && !content.multichannel -> SpatialTrackMode.OBJECT
        else -> SpatialTrackMode.AMBIENT
    }

    fun ambisonicFor(
        mode: SpatialTrackMode,
        content: AudioContentInfo,
        policy: AudioOutputPolicy = AudioOutputPolicy.PLAYER,
    ): Boolean = mode == SpatialTrackMode.AMBIENT &&
        content.channelCount in AMBISONIC_CHANNEL_COUNTS &&
        hasAmbisonicMarker(content, policy)

    fun decide(
        stage: AudioStage,
        content: AudioContentInfo,
        env: AudioEnvironment,
        policy: AudioOutputPolicy = AudioOutputPolicy.PLAYER,
    ): AudioOutputDecision {
        val mode = trackModeFor(content, env, policy)
        val channelMaySpatialize = content.multichannel || policy.cinemaForcesChannelSpatial
        // 与舞台无关：任一舞台下 SDK 可能把本音轨空间化。
        val spatialPathPossible = when (mode) {
            SpatialTrackMode.NONE -> false
            SpatialTrackMode.AMBIENT, SpatialTrackMode.OBJECT -> true
            SpatialTrackMode.CHANNEL -> channelMaySpatialize
        }
        val spatializerOn = when (mode) {
            SpatialTrackMode.NONE -> false
            SpatialTrackMode.AMBIENT, SpatialTrackMode.OBJECT -> true
            SpatialTrackMode.CHANNEL -> content.multichannel ||
                (policy.cinemaForcesChannelSpatial && stage == AudioStage.CINEMA)
        }
        val anchor = if (mode == SpatialTrackMode.AMBIENT || mode == SpatialTrackMode.OBJECT) {
            SpatialAnchor.VIDEO_ENTITY
        } else {
            SpatialAnchor.NONE
        }
        val keepMultichannel = content.multichannel &&
            (env.canSpatializeLayout || mode == SpatialTrackMode.CHANNEL || mode == SpatialTrackMode.AMBIENT)
        val downmixReason = when {
            !content.multichannel || keepMultichannel -> null
            !env.spatializerAvailable -> DownmixReason.SPATIALIZER_UNAVAILABLE
            else -> DownmixReason.LAYOUT_UNSUPPORTED
        }
        val spatializationAuto = env.spatializerAvailable &&
            (spatialPathPossible || (content.multichannel && env.canSpatializeLayout))
        // B4 硬约束（B3110 AudioFlinger 实测）：SPATIALIZER 输出线程锁死 PCM_16_BIT / 48 kHz，强送 PCM_FLOAT
        // 拿不到高位深还会大量 Underruns。任何可能走 SPATIALIZER 的路径（含 SDK 不可用但系统 AUTO 空间化的
        // 多声道，A1）都禁用 float；只有原生直出且 1× 常速才启用 Hi-Res float。
        val usesSpatializerPath = spatialPathPossible || spatializationAuto
        val floatOutput = content.hiRes && env.normalSpeed && !usesSpatializerPath
        return AudioOutputDecision(
            spatializationAuto = spatializationAuto,
            trackMode = mode,
            spatializerOn = spatializerOn,
            anchor = anchor,
            ambisonic = ambisonicFor(mode, content, policy),
            fixedAttenuation = mode == SpatialTrackMode.OBJECT && stage == AudioStage.CINEMA,
            floatOutput = floatOutput,
            keepMultichannel = keepMultichannel,
            downmixReason = downmixReason,
            loudnessAllowed = !floatOutput,
            spatialPathPossible = spatialPathPossible,
        )
    }
}
