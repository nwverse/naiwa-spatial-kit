package com.nwverse.spatialkit.stage

/** naiwa-pili 的座位表与控制台尺寸常量（宿主数据，仅作测试夹具）。 */
internal val PILI_CINEMA_SEATS = listOf(
    CinemaSeatDistance("前排", 25.0f, 41.0f),
    CinemaSeatDistance("标准巨幕", 37.0f, 46.6f),
    CinemaSeatDistance("后排", 50.0f, 47.5f),
    CinemaSeatDistance("IMAX 仰视", 28.0f, 49.5f, elevationMeters = 5.0f),
)

internal object PiliDock {
    const val CONTROL_PANEL_SCALE = 0.64f
    const val DOCK_PANEL_HEIGHT_DP = 380f
    const val LOCK_PANEL_SIZE_DP = 76f
    const val DOCK_TO_LOCK_GAP_DP = 28f
    const val LOCK_TO_GRAB_GAP_DP = 36f
}
