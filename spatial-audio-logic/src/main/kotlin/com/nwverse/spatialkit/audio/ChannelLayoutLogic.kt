package com.nwverse.spatialkit.audio

/**
 * 声道布局纯函数（零 `android.*`）：声道数 ↔ Android `AudioFormat.CHANNEL_OUT_*` 掩码。
 * 掩码常量与 Android SDK 数值一致（见单测），供 Spatializer 探针按真实布局询问 `canBeSpatialized`（C6）。
 */
object ChannelLayoutLogic {
    const val CHANNEL_OUT_MONO: Int = 0x4
    const val CHANNEL_OUT_STEREO: Int = 0xC
    const val CHANNEL_OUT_QUAD: Int = 0xCC
    const val CHANNEL_OUT_5POINT1: Int = 0xFC
    const val CHANNEL_OUT_7POINT1_SURROUND: Int = 0x18FC
    const val CHANNEL_OUT_5POINT1POINT2: Int = 0x3000FC
    const val CHANNEL_OUT_5POINT1POINT4: Int = 0xB40FC
    const val CHANNEL_OUT_7POINT1POINT2: Int = 0x3018FC
    const val CHANNEL_OUT_7POINT1POINT4: Int = 0xB58FC

    /**
     * 声道数 → 输出掩码。8 声道默认 7.1，[preferHeight] 为 true（码流声明含顶置声道）时映射 5.1.2；
     * 10 声道默认 7.1.2（[preferHeight] 时 5.1.4）；12 声道 7.1.4。未知布局回退立体声（与两仓原行为一致）。
     */
    fun channelMaskFor(channels: Int, preferHeight: Boolean = false): Int = when (channels) {
        1 -> CHANNEL_OUT_MONO
        4 -> CHANNEL_OUT_QUAD
        6 -> CHANNEL_OUT_5POINT1
        8 -> if (preferHeight) CHANNEL_OUT_5POINT1POINT2 else CHANNEL_OUT_7POINT1_SURROUND
        10 -> if (preferHeight) CHANNEL_OUT_5POINT1POINT4 else CHANNEL_OUT_7POINT1POINT2
        12 -> CHANNEL_OUT_7POINT1POINT4
        else -> CHANNEL_OUT_STEREO
    }

    /** `CHANNEL_OUT_*` 掩码中的扬声器位数（popcount）。 */
    fun channelCountFromMask(channelMask: Int): Int = Integer.bitCount(channelMask)

    /** 声道标签：1.0 / 2.0 / 5.1 / 7.1 / 5.1.2 / 7.1.4 ...；未知时返回 [unknown]。 */
    fun channelLabel(channels: Int, unknown: String = "未知"): String = when (channels) {
        1 -> "1.0"
        2 -> "2.0"
        6 -> "5.1"
        8 -> "7.1"
        10 -> "7.1.2"
        12 -> "7.1.4"
        else -> if (channels > 0) "${channels}ch" else unknown
    }
}
