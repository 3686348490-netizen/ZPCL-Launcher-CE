/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件为新增文件（2026 年）；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.game.version.mod.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 版本区间判定的回归测试。
 *
 * 这些写法都是从真实的模组 jar 里抄出来的：Fabric 的 `>=1.20 <1.21`、
 * Forge 的 `[1.20,1.21)`、以及各种 `~` / `x` 前缀。判断错的代价是给用户
 * 一堆假红字，所以宁可多写几条用例。
 */
class ModVersionCompatTest {

    private fun ok(constraint: String, version: String) =
        assertEquals("$constraint 应支持 $version", true, ModVersionCompat.evaluate(constraint, version))

    private fun no(constraint: String, version: String) =
        assertEquals("$constraint 不应支持 $version", false, ModVersionCompat.evaluate(constraint, version))

    @Test
    fun `maven 区间`() {
        ok("[1.20,1.21)", "1.20.1")
        ok("[1.20,1.21)", "1.20")
        no("[1.20,1.21)", "1.21")
        no("[1.20,1.21)", "1.19.4")
        ok("[1.20.1]", "1.20.1")
        no("[1.20.1]", "1.20.2")
        ok("[1.20,)", "1.99.9")
        no("(,1.21)", "1.21")
        ok("(,1.21)", "1.20.6")
    }

    @Test
    fun `fabric 比较符`() {
        ok(">=1.20 <1.21", "1.20.4")
        no(">=1.20 <1.21", "1.21")
        no(">=1.20 <1.21", "1.19.2")
        ok(">=1.20.1", "1.21.1")
        no("<1.20", "1.20.1")
        ok("=1.20.1", "1.20.1")
        no("=1.20.1", "1.20.2")
    }

    @Test
    fun `波浪号与通配符`() {
        ok("~1.20", "1.20.6")
        no("~1.20", "1.21")
        ok("^1.20", "1.20.1")
        ok("1.20.x", "1.20.4")
        no("1.20.x", "1.21")
        ok("1.20.*", "1.20.1")
    }

    @Test
    fun `裸版本号当前缀用`() {
        // 不少模组直接写 "1.20"，实际意思是整个 1.20 系
        ok("1.20", "1.20.1")
        no("1.20", "1.21")
        ok("1.20.1", "1.20.1")
        no("1.20.1", "1.20.2")
    }

    @Test
    fun `判断不了时返回 null`() {
        assertNull(ModVersionCompat.evaluate("*", "1.20.1"))
        assertNull(ModVersionCompat.evaluate("${'$'}{file.jarVersion}", "1.20.1"))
        assertNull(ModVersionCompat.evaluate(">=1.20", "24w14a"))
    }

    /** 端到端：真的造一个 jar，验证从元数据到判定的整条链路 */
    @Test
    fun `从 fabric mod json 读取区间`() {
        val jar = buildJar(
            "fabric.mod.json" to """{"id":"sodium","depends":{"minecraft":">=26.2 <26.3"}}"""
        )
        assertEquals("声明支持 >=26.2 <26.3，当前是 1.21.1", ModVersionCompat.check(jar, "1.21.1"))
        assertNull(ModVersionCompat.check(jar, "26.2"))
        jar.delete()
    }

    @Test
    fun `fabric 数组形式的 depends 取交集`() {
        val jar = buildJar(
            "fabric.mod.json" to """{"id":"iris","depends":{"minecraft":[">=26.2","<26.3"]}}"""
        )
        assertNull(ModVersionCompat.check(jar, "26.2"))
        assertEquals("声明支持 >=26.2 <26.3，当前是 26.3", ModVersionCompat.check(jar, "26.3"))
        jar.delete()
    }

    @Test
    fun `从 forge mods toml 读取区间`() {
        val toml = """
            modLoader="javafml"
            [[mods]]
            modId="examplemod"
            version="1.0"
            [[dependencies.examplemod]]
            modId="minecraft"
            mandatory=true
            versionRange="[1.20,1.21)"
            ordering="NONE"
            side="BOTH"
        """.trimIndent()
        val jar = buildJar("META-INF/mods.toml" to toml)
        assertNull(ModVersionCompat.check(jar, "1.20.4"))
        assertEquals("声明支持 [1.20,1.21)，当前是 1.21", ModVersionCompat.check(jar, "1.21"))
        jar.delete()
    }

    @Test
    fun `没有版本声明的 jar 不报`() {
        val jar = buildJar("fabric.mod.json" to """{"id":"x"}""")
        assertNull(ModVersionCompat.check(jar, "1.21"))
        jar.delete()
    }

    private fun buildJar(vararg entries: Pair<String, String>): java.io.File {
        val file = java.io.File.createTempFile("modcompat", ".jar")
        java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    /** 元数据没写 minecraft 时，退回文件名里的 `+mc1.21.1` 标记 */
    @Test
    fun `文件名里的 mc 标记兜底`() {
        // 不能用 createTempFile：它会在名字后面追加随机数字，"mc26.3" 会变成 "mc26.32675..."
        val dir = kotlin.io.path.createTempDirectory("modcompat").toFile()
        val jar = java.io.File(dir, "Sodium-0.9.2+mc26.3.jar")
        java.util.zip.ZipOutputStream(jar.outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("fabric.mod.json"))
            zip.write("""{"id":"sodium"}""".toByteArray())
            zip.closeEntry()
        }
        assertEquals("声明支持 文件名 mc26.3，当前是 26.2", ModVersionCompat.check(jar, "26.2"))
        assertNull(ModVersionCompat.check(jar, "26.3"))
        jar.delete()
        dir.delete()
    }

    /** 元数据优先：文件名的 mc 标记只在读不到 depends 时才用 */
    @Test
    fun `元数据优先于文件名`() {
        val jar = java.io.File.createTempFile("mod+mc1.20", ".jar")
        java.util.zip.ZipOutputStream(jar.outputStream()).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("fabric.mod.json"))
            zip.write("""{"id":"x","depends":{"minecraft":">=1.21"}}""".toByteArray())
            zip.closeEntry()
        }
        assertNull(ModVersionCompat.check(jar, "1.21.1"))
        jar.delete()
    }
}
