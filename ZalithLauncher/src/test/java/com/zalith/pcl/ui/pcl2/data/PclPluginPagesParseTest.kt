/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件为新增文件（2026 年）；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.ui.pcl2.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用「体检助手」这个示例插件的 pages.json 反过来验证解析器。
 *
 * 为什么值得这么测：`pages.json` 里写错一个 `type` 时，解析器只会**静默跳过**那一块，
 * 页面上表现为「少了一段」，很难发现。这里逐块断言类型，写错就会红。
 */
class PclPluginPagesParseTest {

    private fun load(): List<PclPluginPageSpec> {
        val text = checkNotNull(javaClass.classLoader?.getResourceAsStream("plugin-demo/pages.json"))
            .bufferedReader().use { it.readText() }
        return parsePclPluginPages(text, "com.zpcl.plugin.health")
    }

    @Test
    fun `示例插件整份能解析`() {
        val pages = load()
        assertEquals(2, pages.size)
        assertEquals("home", pages[0].id)
        assertEquals("packs", pages[1].id)
    }

    @Test
    fun `首屏用到了全部新增积木`() {
        val home = load().first { it.id == "home" }
        val kinds = home.blocks.map { it::class.simpleName }.toSet()

        listOf(
            "Notice", "Subtitle", "Steps", "Quote", "BulletList", "LabelledDivider",
            "KeyValue", "Badge", "Table", "Link", "Checkbox", "Status", "Input",
        ).forEach { name ->
            assertTrue("缺少积木 $name（实际：$kinds）", kinds.contains(name))
        }
    }

    @Test
    fun `版本列表页能认出 collection 与代码块`() {
        val packs = load().first { it.id == "packs" }
        val kinds = packs.blocks.map { it::class.simpleName }.toSet()
        assertTrue("缺少 version_collection（实际：$kinds）", kinds.contains("VersionCollection"))
        assertTrue("缺少 code（实际：$kinds）", kinds.contains("Code"))
    }

    @Test
    fun `动作能解析成对应类型`() {
        val home = load().first { it.id == "home" }
        // row / card 里的积木要展开，否则「一排两个按钮」那种写法会被漏掉
        fun flatten(blocks: List<PclPluginBlock>): List<PclPluginBlock> = blocks.flatMap { block ->
            when (block) {
                is PclPluginBlock.Row -> flatten(block.blocks)
                is PclPluginBlock.Card -> flatten(block.blocks)
                else -> listOf(block)
            }
        }

        val names = flatten(home.blocks).mapNotNull { block ->
            (block as? PclPluginBlock.Button)?.action
                ?: (block as? PclPluginBlock.Link)?.action
                ?: (block as? PclPluginBlock.Checkbox)?.action
        }.map { it::class.simpleName }.toSet()

        listOf("Call", "SystemSettings", "Share", "Search", "Mail", "Submit", "Confirm").forEach { name ->
            assertTrue("缺少 $name 动作（实际：$names）", names.contains(name))
        }
    }
}
