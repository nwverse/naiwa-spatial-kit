package com.nwverse.spatialkit.stage

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 共享仓源码守卫（覆盖两宿主架构守卫对迁入代码的约束）：
 * - 每个源文件 ≤ 800 行；
 * - `*-logic` 模块与所有 `*Logic.kt` 零 `android.*`、零 Regex；
 * - 不写死 Compose 动效（tween / spring / durationMillis），满足 naiwa-pili `NaiwaMotion` 守卫；
 * - 不出现本机绝对路径。
 */
class KitSourceGuardTest {

    private fun repoRoot(): File {
        var cur: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (cur != null) {
            if (File(cur, "settings.gradle.kts").isFile && File(cur, "spatial-audio-logic").isDirectory) return cur
            cur = cur.parentFile
        }
        error("repo root not found")
    }

    private fun sources(): List<File> = repoRoot().listFiles().orEmpty()
        .filter { it.isDirectory && it.name.startsWith("spatial-") }
        .flatMap { File(it, "src/main").walkTopDown().filter { f -> f.isFile && f.extension == "kt" }.toList() }

    private val regexMarkers = listOf("Regex(", ".toRegex(", "java.util.regex")
    private val motionMarkers = listOf("tween(", "spring(", "durationMillis")

    @Test
    fun everySourceFileIsAtMost800Lines() {
        val files = sources()
        assertTrue("expected kit sources", files.size >= 20)
        val tooLong = files.filter { it.readLines().size > 800 }
        assertTrue("over 800 lines: $tooLong", tooLong.isEmpty())
    }

    @Test
    fun logicCodeIsAndroidFreeAndRegexFree() {
        val logic = sources().filter { "-logic${File.separator}" in it.path || it.name.endsWith("Logic.kt") }
        assertTrue(logic.isNotEmpty())
        for (f in logic) {
            val text = f.readText()
            assertTrue("${f.name} imports android.*", "import android." !in text)
            regexMarkers.forEach { assertTrue("${f.name} uses $it", it !in text) }
        }
    }

    @Test
    fun noHardcodedComposeMotionAndNoLocalPaths() {
        for (f in sources()) {
            val text = f.readText()
            motionMarkers.forEach { assertTrue("${f.name} hardcodes $it", it !in text) }
            assertTrue("${f.name} contains a local path", "/Users/" !in text && "/home/" !in text)
        }
    }
}
