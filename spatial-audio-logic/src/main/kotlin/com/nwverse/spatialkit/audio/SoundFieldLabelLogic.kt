package com.nwverse.spatialkit.audio

/** 桥在同一音轨上回退普通立体声 / 原生的结构化原因（C8：替代散落的中文字符串）。 */
enum class SpatialFallbackReason {
    SDK_INIT_FAILED,
    TRACK_CONFIG_FAILED,
    APPLY_FAILED,
    DISABLE_FAILED,
}

/** 当前活动 AudioTrack 的真实输出参数（OSD / 调试统计卡）。 */
data class ActiveTrackInfo(
    val mode: SpatialTrackMode = SpatialTrackMode.NONE,
    val channels: Int = 0,
    /** AudioTrack 实际 PCM 位深（0 = 未知/压缩直通）。 */
    val pcmBits: Int = 0,
    val isFloat: Boolean = false,
    val fallbackReason: SpatialFallbackReason? = null,
)

/**
 * OSD / 调试卡文案。默认值即两仓现有中文文案（naiwa-player），差异项见 [PILI]；宿主可整体替换做本地化。
 */
data class SoundFieldLabels(
    val windowStage: String = "窗口声场",
    val cinemaStage: String = "影院声场",
    val passthrough: String = "立体声直通",
    val ambisonicSuffix: String = " Ambisonic",
    val atmosSuffix: String = " Atmos",
    val unknownChannels: String = "未知",
    val downmixPrefix: String = "下混：",
    val fallbackPrefix: String = "回退：",
    val hiResBypass: String = "Hi-Res 已旁路增益",
    val downmixNoSpatializer: String = "系统空间化不可用",
    val downmixLayoutUnsupported: (String) -> String = { ch -> "设备不支持 $ch 空间化" },
    val floatBits: String = "32bit float",
    /** C1：走 SPATIALIZER 时通路固定 48 kHz / 16-bit，OSD 标通路真值而非源位深。 */
    val spatializerPathBits: String = "空间通路 48kHz/16bit",
    val fallbackSdkInit: String = "SDK 初始化失败",
    val fallbackTrackConfig: String = "声场配置失败",
    val fallbackApply: String = "空间声场调用失败",
    val fallbackDisable: String = "关闭空间声场失败",
) {
    fun fallback(reason: SpatialFallbackReason): String = when (reason) {
        SpatialFallbackReason.SDK_INIT_FAILED -> fallbackSdkInit
        SpatialFallbackReason.TRACK_CONFIG_FAILED -> fallbackTrackConfig
        SpatialFallbackReason.APPLY_FAILED -> fallbackApply
        SpatialFallbackReason.DISABLE_FAILED -> fallbackDisable
    }

    fun downmix(reason: DownmixReason, channels: Int): String = when (reason) {
        DownmixReason.SPATIALIZER_UNAVAILABLE -> downmixNoSpatializer
        DownmixReason.LAYOUT_UNSUPPORTED ->
            downmixLayoutUnsupported(ChannelLayoutLogic.channelLabel(channels, unknownChannels))
    }

    companion object {
        val DEFAULT: SoundFieldLabels = SoundFieldLabels()

        /** naiwa-pili：增益链是 LoudnessEnhancer。 */
        val PILI: SoundFieldLabels = SoundFieldLabels(hiResBypass = "Hi-Res 已旁路响度均衡")
    }
}

/** OSD 声场摘要，例如「影院声场：AMBIENT · 5.1 · 空间通路 48kHz/16bit（混响：轻（aux 生效））」。 */
object SoundFieldLabelLogic {

    /** 输出位深标签：16bit / 24bit / 32bit float；未知返回空串。 */
    fun bitDepthLabel(outputBits: Int, isFloat: Boolean, labels: SoundFieldLabels = SoundFieldLabels.DEFAULT): String =
        when {
            isFloat -> labels.floatBits
            outputBits > 0 -> "${outputBits}bit"
            else -> ""
        }

    /**
     * 通路位深标签（C1）：可能走 SPATIALIZER（[AudioOutputDecision.spatializationAuto] 或 SDK 已开空间化）时，
     * HAL 实际输出固定 48 kHz/16-bit，标 [SoundFieldLabels.spatializerPathBits]；原生直出标真实位深。
     */
    fun outputPathBitLabel(
        decision: AudioOutputDecision,
        track: ActiveTrackInfo,
        labels: SoundFieldLabels = SoundFieldLabels.DEFAULT,
    ): String = if (decision.spatializationAuto || (decision.spatializerOn && track.mode != SpatialTrackMode.NONE)) {
        labels.spatializerPathBits
    } else {
        bitDepthLabel(track.pcmBits, track.isFloat, labels)
    }

    fun soundFieldLabel(
        stage: AudioStage,
        decision: AudioOutputDecision,
        content: AudioContentInfo,
        track: ActiveTrackInfo,
        reverbLabel: String? = null,
        labels: SoundFieldLabels = SoundFieldLabels.DEFAULT,
    ): String {
        val where = if (stage == AudioStage.CINEMA) labels.cinemaStage else labels.windowStage
        val mode = if (decision.trackMode == SpatialTrackMode.NONE || !decision.spatializerOn) {
            labels.passthrough
        } else {
            decision.trackMode.name
        }
        val resolvedChannels = if (track.channels > 0) track.channels else content.channelCount
        val ch = ChannelLayoutLogic.channelLabel(resolvedChannels, labels.unknownChannels) +
            if (content.atmos) labels.atmosSuffix else ""
        val modePart = mode + if (decision.ambisonic) labels.ambisonicSuffix else ""
        val bitLabel = outputPathBitLabel(decision, track, labels)
        val parts = listOf(modePart, ch, bitLabel).filter { it.isNotBlank() }
        val extras = listOfNotNull(
            decision.downmixReason?.let { labels.downmixPrefix + labels.downmix(it, content.channelCount) },
            track.fallbackReason?.let { labels.fallbackPrefix + labels.fallback(it) },
            if (!decision.loudnessAllowed) labels.hiResBypass else null,
            reverbLabel,
        )
        val suffix = if (extras.isEmpty()) "" else "（${extras.joinToString("；")}）"
        return "$where：${parts.joinToString(" · ")}$suffix"
    }
}
