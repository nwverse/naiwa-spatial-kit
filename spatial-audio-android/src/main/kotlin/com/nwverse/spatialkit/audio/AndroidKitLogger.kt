package com.nwverse.spatialkit.audio

import android.util.Log

/** [KitLogger] 的 `android.util.Log` 实现；[tag] 由宿主给（例如 naiwa-player / naiwa-pili 各自现有 TAG）。 */
class AndroidKitLogger(private val tag: String) : KitLogger {
    override fun i(message: String) {
        Log.i(tag, message)
    }

    override fun w(message: String) {
        Log.w(tag, message)
    }
}
