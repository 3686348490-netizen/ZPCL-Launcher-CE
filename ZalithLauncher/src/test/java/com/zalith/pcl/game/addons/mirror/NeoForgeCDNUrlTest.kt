/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025-2026 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起被修改；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.game.addons.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 镜像域名替换的回归测试。
 *
 * 只测**纯函数** `mirrorUrlFor()`：它只做前缀替换，不读设置、不看网络位置。
 *
 * 原来的用例测的是 `mapBMCLMirrorUrls(mainland = …, priority = …)`，但那套参数在
 * 改成「按设置 + 实测最快源决定顺序」之后已经不存在了，导致这个测试文件长期编不过、
 * 连带整个单测任务失败。现在收敛到真正稳定的那层映射关系上。
 */
class NeoForgeCDNUrlTest {

    private val installerUrl =
        "https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.215/neoforge-21.1.215-installer.jar"

    @Test
    fun mavenSourceMapsToBMCLAPI() {
        assertEquals(
            "https://bmclapi2.bangbang93.com/maven/net/neoforged/neoforge/21.1.215/neoforge-21.1.215-installer.jar",
            installerUrl.mirrorUrlFor()
        )
    }

    /** `neoforged.forgecdn.net` 目前不在映射表里，保持直连（写死在 OFFICIAL 候选里） */
    @Test
    fun forgeCdnIsNotRewritten() {
        val cdn =
            "https://neoforged.forgecdn.net/releases/net/neoforged/neoforge/21.1.215/neoforge-21.1.215-installer.jar"
        assertNull(cdn.mirrorUrlFor())
    }

    /** 原版元数据走 BMCLAPI 根路径 */
    @Test
    fun pistonMetaMapsToBMCLAPIRoot() {
        assertEquals(
            "https://bmclapi2.bangbang93.com/mc/game/version_manifest_v2.json",
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json".mirrorUrlFor()
        )
    }

    @Test
    fun unknownHostIsNotRewritten() {
        assertNull("https://example.com/file.jar".mirrorUrlFor())
    }
}
