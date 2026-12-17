package com.nwverse.spatialkit.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.EnvironmentalReverb
import androidx.annotation.OptIn
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * 影院 aux 混响：系统 [EnvironmentalReverb]（session 0）+ [ExoPlayer.setAuxEffectInfo]。宿主需声明
 * `MODIFY_AUDIO_SETTINGS`。
 *
 * 采用 naiwa-pili 的 release 语义（B3，B3110 实证）：关闭或窗口态直接 [release]，而非仅 disable，避免
 * `AudioOut_435` 残留 `State 000` 僵尸效果；设备不支持时不碰 effect；相同参数去重不重复挂载。
 * 任何异常只关掉混响、不影响播放，[applied] 如实反馈给 OSD。
 */
@OptIn(UnstableApi::class)
class CinemaAuxReverb(private val logger: KitLogger = KitLogger.NONE) {
    private var effect: EnvironmentalReverb? = null
    private var supported: Boolean? = null
    private var attachedTo: ExoPlayer? = null
    private var appliedParams: EnvReverbParams? = null

    /** null = 未尝试（关闭或窗口内）；true / false = 最近一次挂载是否成功。 */
    @Volatile
    var applied: Boolean? = null
        private set

    fun apply(exo: ExoPlayer?, params: EnvReverbParams?, mode: SpatialTrackMode) {
        if (params == null || exo == null) {
            release()
            applied = null
            return
        }
        if (!isSupported()) {
            applied = false
            return
        }
        if (applied == true && attachedTo === exo && appliedParams == params) return
        val result = runCatching {
            val rev = effect ?: EnvironmentalReverb(0, 0).also { effect = it }
            rev.decayTime = params.decayTimeMs
            rev.decayHFRatio = params.decayHfRatio.toShort()
            rev.reflectionsDelay = params.reflectionsDelayMs
            rev.reflectionsLevel = params.reflectionsLevelMb.toShort()
            rev.reverbDelay = params.reverbDelayMs
            rev.reverbLevel = params.reverbLevelMb.toShort()
            rev.roomLevel = params.roomLevelMb.toShort()
            rev.roomHFLevel = params.roomHfLevelMb.toShort()
            rev.density = params.density.toShort()
            rev.diffusion = params.diffusion.toShort()
            check(rev.setEnabled(true) == AudioEffect.SUCCESS) { "setEnabled(true) failed" }
            exo.setAuxEffectInfo(AuxEffectInfo(rev.id, params.sendLevel))
            attachedTo = exo
            rev
        }
        applied = result.isSuccess
        appliedParams = params.takeIf { result.isSuccess }
        result.onSuccess { rev ->
            logger.i(
                "REVERB aux attached id=${rev.id} enabled=${rev.enabled} mode=$mode " +
                    "decay=${params.decayTimeMs} reverbLevel=${params.reverbLevelMb} send=${params.sendLevel}",
            )
        }.onFailure { err ->
            logger.w("REVERB aux failed (playback unaffected): ${err.javaClass.simpleName} ${err.message}")
            release()
            applied = false
        }
    }

    private fun isSupported(): Boolean {
        supported?.let { return it }
        val ok = runCatching {
            AudioEffect.queryEffects().orEmpty().any { it.type == AudioEffect.EFFECT_TYPE_ENV_REVERB }
        }.getOrDefault(false)
        supported = ok
        logger.i("REVERB queryEffects envReverbSupported=$ok")
        return ok
    }

    private fun detach() {
        val exo = attachedTo
        attachedTo = null
        appliedParams = null
        runCatching { exo?.setAuxEffectInfo(AuxEffectInfo(AuxEffectInfo.NO_AUX_EFFECT_ID, 0f)) }
        runCatching { effect?.enabled = false }
    }

    fun release() {
        detach()
        runCatching { effect?.release() }
        effect = null
    }
}
