package com.nwverse.spatialkit.audio

/**
 * 日志注入点：共享仓不写死日志 TAG。宿主提供实现（例如包装 `android.util.Log` 与各自的 TAG），
 * 默认 [NONE] 静默。
 */
interface KitLogger {
    fun i(message: String)

    fun w(message: String)

    companion object {
        val NONE: KitLogger = object : KitLogger {
            override fun i(message: String) = Unit

            override fun w(message: String) = Unit
        }
    }
}
