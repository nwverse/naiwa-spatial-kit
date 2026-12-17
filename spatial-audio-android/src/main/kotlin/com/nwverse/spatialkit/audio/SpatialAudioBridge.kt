package com.nwverse.spatialkit.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackProvider
import com.pico.spatial.audio.SpatialAudioTrackExtension
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode

/**
 * PICO OS 6 [SpatialAudioTrackExtension] 与 Media3 1.8 [DefaultAudioSink] 的桥（两宿主合并实现）。
 *
 * - 声场模式与 Ambisonic 标记只能在 `AudioTrack.Builder` 阶段设定，由 [policy] 决定且与舞台无关；
 *   仅当 [AudioOutputDecision.spatialPathPossible] 时创建 SDK 扩展（立体声关空间直接原生直出）。
 * - 窗口视频实体与影院巨幕实体独立保存（`===` 早退，形变期间不刷 SOUND_FIELD）；进出影院只在主线程原地
 *   `attachToEntityWithAudioTrack` / `enableSpatialAudio`，零重建、零 seek。
 * - OBJECT：对目标实体本身与 SDK 子实体读-改-写 [ObjectAudioComponent]：影院 FIXED + 全向，窗口回写
 *   INVERSE_SQUARED，并写按座位的 `reverbVolume`；子实体晚一帧出现时重试最多 3 次。
 * - 任一 SDK 调用失败都在同一音轨回退 `enableSpatialAudio(false)`；连关闭也失败时经 [onFatalFailure] 让宿主重建
 *   纯原生 AudioTrack，保证始终有声。
 * - [onPipelineStopped]：宿主显式停管线/重建前调用，立刻释放旧扩展，避免残留旧 SDK 子实体。
 * - 所有 SDK 写入/释放严格在主线程，带 stale guard，全部 `runCatching` 保护；结构化回退原因见 [SpatialFallbackReason]。
 *
 * 宿主注入：[policy]、[onTrackInfo]、[onFatalFailure]、[objectReverb]、[logger]。
 */
@OptIn(UnstableApi::class)
class SpatialAudioBridge(
    private val policy: (AudioStage, Int) -> AudioOutputDecision = { stage, channels ->
        AudioOutputLogic.decide(stage, AudioContentInfo(channelCount = channels), AudioEnvironment())
    },
    private val onTrackInfo: (ActiveTrackInfo) -> Unit = {},
    private val onFatalFailure: (SpatialFallbackReason) -> Unit = {},
    /** OBJECT 子实体 reverbVolume（宿主一般给 `CinemaReverbLogic.objectReverbVolume`）。 */
    private val objectReverb: (AudioStage) -> Float = { 0f },
    private val logger: KitLogger = KitLogger.NONE,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var windowEntity: Entity? = null

    @Volatile private var cinemaEntity: Entity? = null

    @Volatile
    var stage: AudioStage = AudioStage.WINDOW
        private set

    @Volatile private var activeExtension: SpatialAudioTrackExtension? = null

    @Volatile private var activeTrack: AudioTrack? = null

    @Volatile private var activeMode: SpatialTrackMode = SpatialTrackMode.NONE

    @Volatile private var activeAmbisonic: Boolean = false

    @Volatile private var trackChannels: Int = 2

    @Volatile private var trackInfo: ActiveTrackInfo = ActiveTrackInfo()

    /** 主线程独占：当前音轨已挂到的实体（SDK 每次 attach 都会重建子实体，避免重复 attach）。 */
    private var attachedTo: Entity? = null

    /** OBJECT reverbVolume 是否已成功写回。 */
    @Volatile
    var objectReverbApplied: Boolean = false
        private set

    /** 当前是否有活动 AudioTrack。 */
    val hasLiveTrack: Boolean get() = activeTrack != null

    /** 当前音轨的 SDK 声场模式（宿主据此判断用户开关是否需要重建）。 */
    val currentTrackMode: SpatialTrackMode get() = activeMode

    /** 当前音轨的 Ambisonic 标记。 */
    val currentAmbisonic: Boolean get() = activeAmbisonic

    /** 最近一次发布的音轨信息。 */
    val currentTrackInfo: ActiveTrackInfo get() = trackInfo

    /** 窗口阶段声源挂载点；同一实体重复设置直接返回。 */
    fun setWindowEntity(entity: Entity?) {
        if (windowEntity === entity) return
        windowEntity = entity
        logger.i("setWindowEntity entity=${entity != null} stage=$stage")
        reapply()
    }

    /** 影院阶段声源挂载点（巨幕屏幕实体，等价 PMAX 的 VideoComponent.audioBindId）。 */
    fun setCinemaEntity(entity: Entity?) {
        if (cinemaEntity === entity) return
        cinemaEntity = entity
        logger.i("setCinemaEntity entity=${entity != null} stage=$stage")
        reapply()
    }

    /** 原地切换舞台，不重建音轨。 */
    fun setStage(newStage: AudioStage) {
        if (stage == newStage) return
        stage = newStage
        logger.i("setStage stage=$newStage mode=$activeMode")
        reapply()
    }

    /** 主线程原地重新评估挂载点、开关与 OBJECT 组件。 */
    fun reapply() {
        val ext = activeExtension
        val track = activeTrack
        if (ext == null || track == null) {
            publish(trackInfo)
            return
        }
        postOnMain { applyOnMain(ext, track) }
    }

    /** 宿主显式停管线 / 重建前调用：立刻清理活动音轨并在主线程释放旧扩展。 */
    fun onPipelineStopped() {
        val ext = activeExtension
        val track = activeTrack
        activeTrack = null
        activeExtension = null
        activeMode = SpatialTrackMode.NONE
        activeAmbisonic = false
        objectReverbApplied = false
        postOnMain {
            attachedTo = null
            if (ext != null) {
                logger.i("onPipelineStopped: releasing previous extension")
                runCatching { track?.let { ext.enableSpatialAudio(false, it) } }
                runCatching { ext.release() }
            }
        }
    }

    /** Media3 1.8.0 四参数 [DefaultAudioSink.AudioTrackProvider]。 */
    fun createAudioTrackProvider(): DefaultAudioSink.AudioTrackProvider =
        object : DefaultAudioSink.AudioTrackProvider {
            override fun getAudioTrack(
                audioTrackConfig: AudioSink.AudioTrackConfig,
                audioAttributes: AudioAttributes,
                bufferSize: Int,
                context: Context?,
            ): AudioTrack = buildTrack(audioTrackConfig, audioAttributes, bufferSize, context)
        }

    private fun buildTrack(
        config: AudioSink.AudioTrackConfig,
        audioAttributes: AudioAttributes,
        bufferSize: Int,
        context: Context?,
    ): AudioTrack {
        val channels = ChannelLayoutLogic.channelCountFromMask(config.channelConfig).coerceAtLeast(1)
        val decision = policy(stage, channels)
        val mode = decision.trackMode
        val ambisonic = decision.ambisonic
        var fallback: SpatialFallbackReason? = null
        val extension = if (mode == SpatialTrackMode.NONE || !decision.spatialPathPossible) {
            null
        } else {
            runCatching { SpatialAudioTrackExtension() }
                .onFailure {
                    fallback = SpatialFallbackReason.SDK_INIT_FAILED
                    logger.w("extension ctor failed; native track: ${it.message}")
                }
                .getOrNull()
        }
        var configured = extension != null
        val behavior = if (decision.spatializationAuto && (extension != null || mode == SpatialTrackMode.NONE)) {
            C.SPATIALIZATION_BEHAVIOR_AUTO
        } else {
            C.SPATIALIZATION_BEHAVIOR_NEVER
        }
        val effectiveAttributes = AudioAttributes.Builder()
            .setUsage(audioAttributes.usage)
            .setContentType(audioAttributes.contentType)
            .setFlags(audioAttributes.flags)
            .setAllowedCapturePolicy(audioAttributes.allowedCapturePolicy)
            .setSpatializationBehavior(behavior)
            .build()
        val provider = object : DefaultAudioTrackProvider() {
            override fun customizeAudioTrackBuilder(builder: AudioTrack.Builder): AudioTrack.Builder {
                val ext = extension ?: return super.customizeAudioTrackBuilder(builder)
                runCatching { ext.spatialAudioTrackExtensionConfig(toSdkMode(mode), ambisonic, builder) }
                    .onFailure {
                        configured = false
                        fallback = SpatialFallbackReason.TRACK_CONFIG_FAILED
                        logger.w("spatialAudioTrackExtensionConfig failed mode=$mode amb=$ambisonic: ${it.message}")
                    }
                return super.customizeAudioTrackBuilder(builder)
            }
        }
        val track = provider.getAudioTrack(config, effectiveAttributes, bufferSize, context)
        val liveExt = extension?.takeIf { configured }
        if (extension != null && liveExt == null) postOnMain { runCatching { extension.release() } }
        val oldExt = activeExtension
        activeExtension = liveExt
        activeTrack = track
        activeMode = if (liveExt != null) mode else SpatialTrackMode.NONE
        activeAmbisonic = liveExt != null && ambisonic
        trackChannels = channels
        objectReverbApplied = false
        postOnMain { attachedTo = null }
        if (oldExt != null && oldExt !== liveExt) postOnMain { runCatching { oldExt.release() } }

        val enc = config.encoding
        logger.i(
            "AudioTrack created mode=$activeMode ambisonic=$activeAmbisonic ch=$channels enc=$enc " +
                "stage=$stage attrsSpat=${effectiveAttributes.spatializationBehavior}",
        )
        trackInfo = ActiveTrackInfo(
            mode = activeMode,
            channels = channels,
            pcmBits = pcmBits(enc),
            isFloat = enc == AudioFormat.ENCODING_PCM_FLOAT,
            fallbackReason = fallback,
        )
        if (liveExt != null) postOnMain { applyOnMain(liveExt, track) } else publish(trackInfo)
        return track
    }

    private fun applyOnMain(ext: SpatialAudioTrackExtension, track: AudioTrack) {
        // 已被 Media3 flush / 重建释放的旧音轨：跳过，不算失败（新音轨会自己 apply）。
        if (activeExtension !== ext || activeTrack !== track || track.state == AudioTrack.STATE_UNINITIALIZED) return
        val d = policy(stage, trackChannels)
        val target = when {
            d.anchor == SpatialAnchor.NONE -> null
            stage == AudioStage.CINEMA -> cinemaEntity
            else -> windowEntity
        }
        val needsEntity = d.anchor != SpatialAnchor.NONE
        val wantOn = d.spatializerOn && (!needsEntity || target != null)
        val result = runCatching {
            if (wantOn && target != null && attachedTo !== target) {
                ext.attachToEntityWithAudioTrack(target, track)
                attachedTo = target
                objectReverbApplied = false
            }
            if (wantOn && target != null && activeMode == SpatialTrackMode.OBJECT) {
                configureObjectComponents(target, d.fixedAttenuation, objectReverb(stage), attempt = 0)
            } else {
                objectReverbApplied = false
            }
            check(ext.enableSpatialAudio(wantOn, track)) { "enableSpatialAudio($wantOn) returned false" }
        }
        if (result.isSuccess) {
            logger.i(
                "SOUND_FIELD stage=$stage mode=$activeMode on=$wantOn anchor=${d.anchor} " +
                    "target=${targetLabel(target)} ambisonic=${d.ambisonic} fixed=${d.fixedAttenuation} ch=$trackChannels",
            )
            publish(trackInfo.copy(fallbackReason = trackInfo.fallbackReason.takeIf { !wantOn }))
            return
        }
        if (activeTrack !== track || track.state == AudioTrack.STATE_UNINITIALIZED) return
        logger.w("spatial apply failed, fallback to plain stereo: ${result.exceptionOrNull()?.message}")
        attachedTo = null
        objectReverbApplied = false
        val off = runCatching { ext.enableSpatialAudio(false, track) }.getOrDefault(false)
        if (off) {
            publish(trackInfo.copy(fallbackReason = SpatialFallbackReason.APPLY_FAILED))
        } else {
            onFatalFailure(SpatialFallbackReason.DISABLE_FAILED)
        }
    }

    /**
     * OBJECT：目标实体本身（若已有组件）与 SDK 子实体读-改-写，保留 SDK 既有 volume / soundRadiusLevel。
     * 影院 FIXED + 全向；窗口回写 INVERSE_SQUARED（影院→窗口后衰减正确）。
     */
    private fun configureObjectComponents(target: Entity, fixed: Boolean, reverb: Float, attempt: Int) {
        if (attachedTo !== target) return
        var written = 0
        fun patchEntity(e: Entity) {
            runCatching {
                val c = e.components.get(ObjectAudioComponent::class.java) ?: return@runCatching
                if (fixed) {
                    c.distanceAttenuationMode = DistanceAttenuationMode.FIXED
                    c.directivity = Directivity(0f, 0f)
                } else {
                    c.distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED
                }
                c.reverbVolume = reverb
                e.components.set(c)
                written++
            }.onFailure { logger.w("ObjectAudioComponent update failed: ${it.message}") }
        }
        patchEntity(target)
        val children = runCatching {
            target.getChildren().filter { it.getName().startsWith(SDK_CHILD_PREFIX) }
        }.getOrDefault(emptyList())
        children.forEach { patchEntity(it) }
        if (written == 0 && attempt < MAX_CHILD_RETRY) {
            mainHandler.postDelayed({ configureObjectComponents(target, fixed, reverb, attempt + 1) }, CHILD_RETRY_DELAY_MS)
            return
        }
        val appliedNow = written > 0 && reverb > 0f
        val changed = objectReverbApplied != appliedNow
        objectReverbApplied = appliedNow
        logger.i("OBJECT_COMPONENT children=${children.size} written=$written fixed=$fixed reverbVolume=$reverb attempt=$attempt")
        if (changed) publish(trackInfo)
    }

    private fun publish(info: ActiveTrackInfo) {
        trackInfo = info
        onTrackInfo(info)
    }

    private fun toSdkMode(mode: SpatialTrackMode): SpatialAudioTrackExtension.SpatialAudioMode = when (mode) {
        SpatialTrackMode.OBJECT -> SpatialAudioTrackExtension.SpatialAudioMode.OBJECT
        SpatialTrackMode.AMBIENT -> SpatialAudioTrackExtension.SpatialAudioMode.AMBIENT
        SpatialTrackMode.CHANNEL, SpatialTrackMode.NONE -> SpatialAudioTrackExtension.SpatialAudioMode.CHANNEL
    }

    /** 释放 SDK 资源，可重复调用。 */
    fun release() {
        val ext = activeExtension
        val track = activeTrack
        activeExtension = null
        activeTrack = null
        activeMode = SpatialTrackMode.NONE
        activeAmbisonic = false
        objectReverbApplied = false
        windowEntity = null
        cinemaEntity = null
        postOnMain {
            attachedTo = null
            if (ext != null) {
                runCatching { track?.let { ext.enableSpatialAudio(false, it) } }
                runCatching { ext.release() }
            }
        }
        logger.i("released")
    }

    private fun postOnMain(action: Runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run() else mainHandler.post(action)
    }

    private fun targetLabel(target: Entity?): String = when {
        target == null -> "none"
        target === cinemaEntity -> "cinemaScreen"
        target === windowEntity -> "windowVideo"
        else -> "other"
    }

    private companion object {
        const val SDK_CHILD_PREFIX = "SpatialAudioTrackExtension_ChildEntity_"
        const val MAX_CHILD_RETRY = 3

        /** 约一帧：等 SDK 子实体组件就绪（不是动效时长）。 */
        const val CHILD_RETRY_DELAY_MS = 16L

        fun pcmBits(encoding: Int): Int = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 8
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_32BIT -> 32
            AudioFormat.ENCODING_PCM_FLOAT -> 32
            else -> 0
        }
    }
}
