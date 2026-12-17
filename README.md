# naiwa-spatial-kit

Naiwa PICO 应用（naiwa-player、naiwa-pili）共用的**空间音频 / 影院舞台**源码仓。两宿主以 git subtree 嵌入，
本仓自身可独立编译与测试。

## 模块边界

| 模块 | 内容 | 依赖 |
|---|---|---|
| `spatial-audio-logic` | 纯 Kotlin/JVM：声场决策 `AudioOutputLogic`（宿主策略 `AudioOutputPolicy`）、偏好/Ambisonic 词元 `SpatialAudioLogic`、声道掩码 `ChannelLayoutLogic`、OSD 文案 `SoundFieldLabelLogic`、解码回退 `AudioCodecFallbackLogic`、混响参数 `CinemaReverbLogic`、增强/淡入数学 | – |
| `spatial-audio-android` | `SpatialAudioBridge`（PICO `SpatialAudioTrackExtension` × Media3 `AudioTrackProvider`）、`SpatialFloatGateAudioSink`、`HiResAwareAudioRenderer`、`AudioVolumeFader`、`CinemaAuxReverb`、`VolumeBoost/AudioDelay` 处理器、`SpatializerProbe`、`AudioDecoderCapsProbe` | `spatial-audio-logic`；Media3 1.8.0、PICO Spatial SDK 6.3.4（均 `compileOnly`，宿主提供） |
| `spatial-stage-logic` | 纯 Kotlin/JVM：控制台懒跟随 / 抓取约束 / 眼点枢轴 `CinemaDockFollowLogic`、影院位姿 `CinemaStagePoseLogic`、头部姿态 `HeadPoseLogic`、窗口形变 `PlayerWindowMorphLogic`（morph 归 stage）、播放生命周期与前台保活 `PlaybackLifecycleLogic` | – |
| `spatial-stage-android` | `CinemaStageTween`（ECS 原生补间）、`StageTapShell`、控制台抓取条 / `cinemaDockGrab` / `CinemaDockLazyFollow`、`PlayerWindowMorph` | `spatial-stage-logic`；PICO Spatial SDK 6.3.4（含其 Compose 运行时，`compileOnly`） |

约束（`KitSourceGuardTest` 强制）：`*-logic` 与所有 `*Logic.kt` 零 `android.*`、零 Regex；单文件 ≤ 800 行；
不写死 Compose `tween` / `spring` / `durationMillis`（动画 spec 由宿主注入，满足 naiwa-pili `NaiwaMotion` 守卫）。

包名：`com.nwverse.spatialkit.audio`、`com.nwverse.spatialkit.stage`。

## 宿主注入点

宿主耦合（日志 TAG、持久化、文案、动效、ContentType）一律经参数 / 接口注入，默认值即两仓现有行为：

| 注入点 | 位置 | 说明 |
|---|---|---|
| `AudioOutputPolicy` | `AudioOutputLogic.decide(..., policy)` | 关空间时 NONE / 头锁 CHANNEL、影院是否强制 CHANNEL 空间化、Ambisonic 片名词元。`PLAYER`（默认）/ `PILI` 预设 |
| `AudioEnvironment` | 同上 | SDK / Spatializer 能力、用户模式（pili 布尔开关映射 AUTO/OFF）、`objectDebug`、倍速 |
| `SoundFieldLabels` | `SoundFieldLabelLogic.soundFieldLabel` | 全部 OSD 文案；`DEFAULT` / `PILI` 预设 |
| `KitLogger` | 所有 Android 类 | 日志（`AndroidKitLogger(tag)` 用宿主现有 TAG），默认静默 |
| `SpatialAudioBridge(policy, onTrackInfo, onFatalFailure, objectReverb, logger)` | audio-android | 决策回调、音轨信息、致命失败（`SpatialFallbackReason`）、OBJECT 混响量 |
| `SpatialFloatGateAudioSink(delegate, allowFloat)` | audio-android | 一般 `{ decide().floatOutput }` |
| `HiResAwareAudioRenderer(..., wantsFloatOutput, maxOutputChannels)` | audio-android | 渲染器内固定关闭 `LoudnessCodecController` |
| `AudioVolumeFader(target, baseVolume, fadeOutMs, fadeInMs, logger)` | audio-android | `VolumeTarget` 包装 `ExoPlayer.volume`；时长 pili 传 `NaiwaMotion` |
| `CinemaAuxReverb(logger)` | audio-android | 宿主需声明 `MODIFY_AUDIO_SETTINGS` |
| `AudioEnhancementState` | audio-logic | 实例（非全局单例），宿主自行包装状态流 |
| `AudioDecoderCapsProbe.probe(softwareSupports)` | audio-android | FFmpeg 能力由宿主以 `FfmpegLibrary::supportsFormat` 注入 |
| `SpatializerProbe.probe(context, channels, preferHeight, contentType)` | audio-android | ContentType 默认 MOVIE（原生为 UNKNOWN，待盲听决定） |
| `DockFollowConfig` / `DockPlacementBounds` | stage-logic | 懒跟随阈值、抓取边界与默认距离（`PLAYER` 0.60 m / `PILI` 0.72 m） |
| `StagePoseConfig` / `CinemaSeatDistance` | stage-logic | 眼高、控制台距离/俯角/倾角；座位表与文案由宿主给 |
| `MorphBounds` | stage-logic | 窗口尺寸边界与回退尺寸 |
| `CinemaStageTween(curve, logger, namePrefix)` | stage-android | 曲线注入，时长逐次传入 |
| `DockPlacementStore` / `DockGrabBarStyle` | stage-android | 控制台摆放持久化（SharedPreferences / SpatialPrefs）与抓取条外观 |
| `CinemaDockLazyFollow(..., followYawDeg, placementYawDeg, animateFollow, grabbing)` | stage-android | 不依赖宿主 Rig |
| `PlayerWindowMorph(..., bounds, animationSpec)` | stage-android | `animationSpec: (durationMs) -> AnimationSpec<Float>` |

## 版本基线

- Media3 **1.8.0**（`AudioTrackProvider` 四参签名、`MediaCodecAudioRenderer` 带 `LoudnessCodecController` 参数）。
  naiwa-player 接入前需先升到 1.8.0（及 FFmpeg 解码扩展 1.8.0+1）。
- Kotlin：本仓用 Kotlin **2.1.20** 编译，保证只用 Kotlin 2.1 兼容语法（naiwa-player 2.1.x、naiwa-pili 2.4.x 均可消费）；
  JVM target **11**；`allWarningsAsErrors`。
- PICO Spatial SDK BOM 6.3.4；AGP 8.13.2；compileSdk 36 / minSdk 35。
- **FFmpeg 由宿主声明，不打包**：本仓不依赖任何 FFmpeg 构件，也不含 `.so` / `.aar` / `.jar` 二进制。

## 引入（git subtree）

```bash
git subtree add --prefix=naiwa-spatial-kit https://github.com/nwverse/naiwa-spatial-kit.git main --squash
# 更新 / 回推
git subtree pull --prefix=naiwa-spatial-kit https://github.com/nwverse/naiwa-spatial-kit.git main --squash
git subtree push --prefix=naiwa-spatial-kit https://github.com/nwverse/naiwa-spatial-kit.git <branch>
```

方式一：Gradle 模块（宿主 `settings.gradle.kts`，根 `build.gradle.kts` 需 `apply false` 声明
`com.android.library`、`org.jetbrains.kotlin.jvm`、`org.jetbrains.kotlin.plugin.compose`）：

```kotlin
include(":spatial-audio-logic", ":spatial-audio-android", ":spatial-stage-logic", ":spatial-stage-android")
project(":spatial-audio-logic").projectDir = file("naiwa-spatial-kit/spatial-audio-logic")
project(":spatial-audio-android").projectDir = file("naiwa-spatial-kit/spatial-audio-android")
project(":spatial-stage-logic").projectDir = file("naiwa-spatial-kit/spatial-stage-logic")
project(":spatial-stage-android").projectDir = file("naiwa-spatial-kit/spatial-stage-android")
```

方式二：源码目录（不新增 Gradle 模块）：

```kotlin
android.sourceSets["main"].java.srcDirs(
    "../naiwa-spatial-kit/spatial-audio-logic/src/main/kotlin",
    "../naiwa-spatial-kit/spatial-audio-android/src/main/kotlin",
    "../naiwa-spatial-kit/spatial-stage-logic/src/main/kotlin",
    "../naiwa-spatial-kit/spatial-stage-android/src/main/kotlin",
)
```

注意：subtree 目录不要放进宿主 `app/src/main` 守卫扫描路径内（pili 单文件行数 / `NaiwaMotion` 守卫）。

## 本地验证

```bash
./scripts/ci.sh   # OpenJDK 21：两 logic 模块单测 + 两 android 模块 assembleRelease，0 失败 / 0 警告
```

## 未纳入（后续阶段）

- player `StageHeadAnchorLogic` 的 rotate / lockButton / 躺姿 bezier 与 pili 头锚的完整合并、`CinemaStageRig`（入场推近 / reduce-motion）；
- `HeadsetWearPause`（两仓同源但未逐行比对）、`SpatialAudioPipeline` 宿主管线（AudioAttributes / LoudnessEnhancer 等）；
- 增益链统一（player 软膝处理器 vs pili `LoudnessEnhancer`）、系统混响替代 DSP、ContentType 改 UNKNOWN（需盲听）；
- 应用音量不写 `STREAM_MUSIC`（宿主 UI 改动）。

## 许可证

MIT（见 `LICENSE`，与 naiwa-pili 一致）。naiwa-player 仓目前没有 LICENSE 文件，其迁入代码以 MIT 发布需由维护者最终确认。
