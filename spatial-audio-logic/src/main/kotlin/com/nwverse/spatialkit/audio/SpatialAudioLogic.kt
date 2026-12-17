package com.nwverse.spatialkit.audio

/**
 * User-facing spatial-audio preference. [label]/[subtitle] default to naiwa-player's
 * `播放设置 → 空间声场` copy; hosts may map the enum to their own strings.
 * naiwa-pili's boolean switch maps to [AUTO] (on) / [OFF] (off).
 *
 * The enum is Android-free so the resolution policy is host-unit-testable.
 */
enum class SpatialAudioModePreference(
    val label: String,
    val subtitle: String,
) {
    AUTO(
        "智能",
        "多声道/全景声自动启用空间声场，常规立体声保持原声道分离",
    ),
    SCREEN_ANCHOR(
        "声随屏动",
        "声音锚定视频银幕实体，拖移或推远窗口时声源随屏移动",
    ),
    OFF(
        "原生直出",
        "关闭空间声场渲染，按原始声道直出",
    );

    companion object {
        /** Unknown / null persisted values fall back to [AUTO]. */
        fun fromRaw(raw: String?): SpatialAudioModePreference =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

/**
 * Maps the pure preference onto the PICO `SpatialAudioTrackExtension` mode.
 * [CHANNEL] is the plain native path (no extension configuration); [OBJECT] is
 * screen-anchored object audio; [AMBIENT] is bed/ambisonic rendering.
 */
enum class SpatialAudioSdkTarget { CHANNEL, OBJECT, AMBIENT }

/**
 * Resolved audio topology for one AudioTrack / media context.
 *
 * @param enabled whether the PICO spatial extension should be attached.
 * @param target SDK spatialization mode.
 * @param isAmbisonic true only for true Ambisonics (FOA/SOA/B-format) beds;
 *   plain 5.1/7.1 [AMBIENT] beds pass `false` to `setAmbisonicContent`.
 * @param hint optional sanitized, user/log-readable reason.
 */
data class ResolvedSpatialAudio(
    val enabled: Boolean,
    val target: SpatialAudioSdkTarget,
    val isAmbisonic: Boolean,
    val hint: String? = null,
) {
    companion object {
        val NATIVE_CHANNEL = ResolvedSpatialAudio(
            enabled = false,
            target = SpatialAudioSdkTarget.CHANNEL,
            isAmbisonic = false,
        )
    }
}

/**
 * Pure policy for turning a preference + track geometry into a concrete spatial
 * audio resolution. No Android / PICO SDK types are touched here.
 */
object SpatialAudioLogic {

    /**
     * Ambisonics markers. Matched on ASCII alphanumeric token boundaries so a
     * marker embedded inside a larger token (e.g. `foaxy`) does not
     * false-positive, while underscore/hyphen delimiters in filenames
     * (`movie_foa_4ch.mkv`) still separate tokens. Case-insensitive, zero Regex.
     */
    private val AMBISONIC_TOKENS = setOf(
        "ambix",
        "ambi",
        "ambisonic",
        "ambisonics",
        "foa",
        "soa",
        "bformat",
        "sn3d",
        "acn",
    )

    private fun isAsciiAlnum(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    fun containsAmbisonicToken(text: String): Boolean {
        var i = 0
        val n = text.length
        while (i < n) {
            while (i < n && !isAsciiAlnum(text[i])) i++
            val start = i
            while (i < n && isAsciiAlnum(text[i])) i++
            if (i > start && text.substring(start, i).lowercase() in AMBISONIC_TOKENS) {
                return true
            }
        }
        return false
    }

    /** Minimum channel count for a credible Ambisonics bed (FOA = 4). */
    const val AMBISONIC_MIN_CHANNELS = 4

    /** 5.1 = 6, 7.1 = 8; six channels is the floor for a discrete surround bed. */
    const val SURROUND_MIN_CHANNELS = 6

    fun resolve(
        pref: SpatialAudioModePreference,
        channelCount: Int,
        titleOrUri: String?,
    ): ResolvedSpatialAudio {
        val channels = channelCount.coerceAtLeast(0)
        return when (pref) {
            SpatialAudioModePreference.OFF -> ResolvedSpatialAudio.NATIVE_CHANNEL.copy(
                hint = "用户选择原生直出",
            )

            SpatialAudioModePreference.SCREEN_ANCHOR -> ResolvedSpatialAudio(
                enabled = true,
                target = SpatialAudioSdkTarget.OBJECT,
                isAmbisonic = false,
                hint = "声随屏动：OBJECT 锚定银幕",
            )

            SpatialAudioModePreference.AUTO -> resolveAuto(channels, titleOrUri)
        }
    }

    private fun resolveAuto(channels: Int, titleOrUri: String?): ResolvedSpatialAudio {
        val label = titleOrUri.orEmpty()
        val ambisonicTagged = label.isNotBlank() && containsAmbisonicToken(label)
        return when {
            ambisonicTagged && channels >= AMBISONIC_MIN_CHANNELS -> ResolvedSpatialAudio(
                enabled = true,
                target = SpatialAudioSdkTarget.AMBIENT,
                isAmbisonic = true,
                hint = "检测到 Ambisonics 标记且 ${channels} 声道，按全景声渲染",
            )

            channels >= SURROUND_MIN_CHANNELS -> ResolvedSpatialAudio(
                enabled = true,
                target = SpatialAudioSdkTarget.AMBIENT,
                isAmbisonic = false,
                hint = "${channels} 声道环绕声，按环境声场渲染",
            )

            else -> ResolvedSpatialAudio.NATIVE_CHANNEL.copy(
                hint = "常规 ${channels} 声道保持原声道分离",
            )
        }
    }

    /**
     * A topology rebuild is required only when a non-null previous resolution
     * exists and one of the three topology-defining fields changed. [hint] is
     * telemetry only and never triggers a rebuild.
     */
    fun requiresTrackRebuild(
        prev: ResolvedSpatialAudio?,
        next: ResolvedSpatialAudio,
    ): Boolean {
        if (prev == null) return false
        return prev.enabled != next.enabled ||
            prev.target != next.target ||
            prev.isAmbisonic != next.isAmbisonic
    }

    /** Counts the set speaker bits in an Android `AudioFormat.CHANNEL_OUT_*` bitmask. */
    fun channelCountFromMask(channelMask: Int): Int = ChannelLayoutLogic.channelCountFromMask(channelMask)
}
