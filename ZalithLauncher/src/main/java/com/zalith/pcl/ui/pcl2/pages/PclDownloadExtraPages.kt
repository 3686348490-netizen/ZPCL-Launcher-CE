/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起被修改；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

/*
 * 下载页新增的两张页面：
 *   · PclDownloadManualInstallPage —— 手动安装游戏：选本地 .zip/.mrpack 导入成版本。
 *   · PclDownloadFavoritePage       —— 收藏夹：列出 FavoriteProjectsRepository 里已收藏的资源。
 *
 * 两页都由 PclDownloadRight 按 leftIndex（6 / 7）分发。收藏功能复用上游已有的
 * FavoriteProjectsRepository（详情页「收藏」按钮已接入，这里只做展示与跳转）。
 */

package com.zalith.pcl.ui.pcl2.pages

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zalith.pcl.game.download.assets.favorites.FavoriteEntry
import com.zalith.pcl.game.download.assets.favorites.FavoriteProjectsRepository
import com.zalith.pcl.game.download.assets.favorites.FavoriteProject
import com.zalith.pcl.game.download.assets.platform.Platform
import com.zalith.pcl.game.download.assets.platform.PlatformClasses
import com.zalith.pcl.game.download.assets.platform.PlatformDisplayLabel
import com.zalith.pcl.game.download.assets.platform.PlatformFilterCode
import com.zalith.pcl.game.download.assets.platform.PlatformSearchData
import com.zalith.pcl.game.download.modpack.install.ModpackImporter
import com.zalith.pcl.game.addons.modloader.forgelike.forge.ForgeVersion
import com.zalith.pcl.game.addons.modloader.forgelike.forge.ForgeVersions
import com.zalith.pcl.game.addons.modloader.forgelike.neoforge.NeoForgeVersion
import com.zalith.pcl.game.addons.modloader.forgelike.neoforge.NeoForgeVersions
import com.zalith.pcl.game.addons.modloader.fabriclike.fabric.FabricVersion
import com.zalith.pcl.game.addons.modloader.fabriclike.fabric.FabricVersions
import com.zalith.pcl.game.addons.modloader.optifine.OptiFineVersion
import com.zalith.pcl.game.addons.modloader.optifine.OptiFineVersions
import com.zalith.pcl.game.versioninfo.MinecraftVersions
import com.zalith.pcl.path.GLOBAL_CLIENT
import com.zalith.pcl.ui.pcl2.PclContent
import com.zalith.pcl.ui.pcl2.PclHintHost
import com.zalith.pcl.ui.pcl2.PclNavController
import com.zalith.pcl.ui.pcl2.PclTitledTaskDialog
import com.zalith.pcl.ui.pcl2.components.PclButton
import com.zalith.pcl.ui.pcl2.components.PclCard
import com.zalith.pcl.ui.pcl2.components.PclColorState
import com.zalith.pcl.ui.pcl2.components.PclHintTheme
import com.zalith.pcl.ui.pcl2.components.PclLoadingCard
import com.zalith.pcl.ui.pcl2.components.PclResourceItem
import com.zalith.pcl.ui.pcl2.components.PclText
import com.zalith.pcl.ui.pcl2.components.PclTextButton
import com.zalith.pcl.ui.pcl2.data.LocalPclRuntime
import com.zalith.pcl.ui.pcl2.data.PclRuntime
import com.zalith.pcl.ui.pcl2.modpackImportErrorText
import com.zalith.pcl.ui.pcl2.pclAskVersionName
import com.zalith.pcl.ui.pcl2.pclResourceIconFor
import com.zalith.pcl.ui.pcl2.theme.pclPalette
import com.zalith.pcl.utils.network.downloadFile
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.io.File

/* ==========================================================================
 *  手动安装游戏
 * ==========================================================================*/

/**
 * 下载页「手动安装游戏」：选本地 .zip / .mrpack 文件，走 [ModpackImporter] 装成一个版本。
 *
 * 与版本页「导入整合包」是同一条链，只是入口搬到了下载页左栏，方便不进版本页就能装包。
 * 导入器挂在 Activity 的后台 scope 上，切版块不会中断；进度用 [PclTitledTaskDialog] 展示。
 */
@Composable
fun PclDownloadManualInstallPage(nav: PclNavController) {
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current
    val p = pclPalette
    var importer by remember { mutableStateOf<ModpackImporter?>(null) }

    // 与版本页一致：OpenDocument + */*，否则 .mrpack 在多数文件管理器里会被藏起来。
    val packPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val newImporter = ModpackImporter(
                context = context,
                uri = uri,
                scope = runtime.backgroundScope,
                waitForVersionName = { packName -> pclAskVersionName(packName, title = "设置版本名称") },
                waitForConfirmMobileData = { true },
            )
            importer = newImporter
            val importId = runtime.trackModpackImport("手动安装游戏", importer = newImporter)
            PclHintHost.push("开始安装游戏。", PclHintTheme.Blue)
            runtime.backgroundScope.launch {
                runtime.modpackInstallLock.withLock {
                    delay(400)
                    if (!runtime.isModpackImportTracked(importId)) return@withLock
                    newImporter.startImport(
                        onFinished = { name ->
                            importer = null
                            runtime.clearModpackImport(importId)
                            PclHintHost.push("游戏「$name」安装完成。", PclHintTheme.Green)
                            runtime.refreshVersions()
                        },
                        onCancelled = {
                            importer = null
                            runtime.clearModpackImport(importId)
                            if (pclDiscardIncompleteVersion(newImporter.resolvedVersionNameOrNull())) {
                                runtime.refreshVersions()
                            }
                        },
                        onError = { th ->
                            importer = null
                            runtime.clearModpackImport(importId)
                            if (th !is CancellationException) {
                                if (pclDiscardIncompleteVersion(newImporter.resolvedVersionNameOrNull())) {
                                    runtime.refreshVersions()
                                }
                                runtime.submitErrorText("手动安装失败", modpackImportErrorText(th))
                            }
                        },
                    )
                    runtime.modpackTaskIds.first { importId !in it }
                }
            }
        }.onFailure { th ->
            importer = null
            runtime.submitErrorText("手动安装失败", modpackImportErrorText(th))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        PclCard(title = "手动安装游戏") {
            PclText(text = "从本机选择一个游戏压缩包（.zip / .mrpack），导入并安装成一个独立的游戏版本。", color = p.color4)
            Spacer(Modifier.height(8.dp))
            PclText(text = "安装前会让你确认版本名称；安装进度可在「下载管理」里查看。", color = p.color4)
            Spacer(Modifier.height(16.dp))
            PclButton(
                text = "选择本地文件…",
                colorState = PclColorState.Highlight,
                onClick = { packPicker.launch(arrayOf("*/*")) },
            )
        }
        PclCard(title = "支持的文件") {
            PclText(text = "· .zip —— 整合包 / 游戏压缩包", color = p.color4)
            Spacer(Modifier.height(6.dp))
            PclText(text = "· .mrpack —— Modrinth 整合包", color = p.color4)
        }
    }

    importer?.let { imp ->
        PclTitledTaskDialog(
            title = "正在安装游戏",
            tasks = imp.taskFlow,
            onCancel = {
                runtime.modpackImportIdOf(imp)?.let { runtime.cancelModpackImport(it) }
                    ?: runCatching { imp.cancel() }
                importer = null
            },
            onDismiss = { importer = null },
        )
    }
}

/* ==========================================================================
 *  收藏夹
 * ==========================================================================*/

/**
 * 下载页「收藏夹」：列出 [FavoriteProjectsRepository] 里已收藏的资源。
 * 收藏按钮在资源详情页（PclResourceDetailPage），这里只做展示 + 跳转 + 取消收藏。
 */
@Composable
fun PclDownloadFavoritePage(nav: PclNavController) {
    val p = pclPalette
    var items by remember { mutableStateOf<List<FavoriteEntry>>(emptyList()) }

    // 每次进入都重新装载 + 刷新远端数据（与原生收藏夹页一致）
    LaunchedEffect(Unit) {
        FavoriteProjectsRepository.reload()
        runCatching { FavoriteProjectsRepository.refreshRemote() }
        items = FavoriteProjectsRepository.projects.values.toList()
            .sortedByDescending { it.project.followTime }
    }

    // 空状态 / 加载中：卡片「整体向右移到中间」——水平 + 垂直都落在右栏正中；
    // 有收藏项：从顶部正常排列、撑满宽度，避免内容超出一屏时被 Center 裁掉顶部。
    val showCenter = items.isEmpty() || !FavoriteProjectsRepository.initialized
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = if (showCenter) Alignment.Center else Alignment.TopStart,
    ) {
        PclCard(
            title = "收藏夹",
            modifier = if (showCenter) Modifier.widthIn(max = 560.dp) else Modifier.fillMaxWidth(),
        ) {
            when {
                !FavoriteProjectsRepository.initialized -> {
                    PclLoadingCard(text = "正在读取收藏…")
                }
                items.isEmpty() -> {
                    PclText(
                        text = "还没有收藏的资源。打开任意资源的详情页，点「收藏」按钮即可收藏到这里。",
                        color = p.color4,
                    )
                }
                else -> {
                    items.forEach { entry ->
                        val project = entry.project
                        val classes = project.classes
                        val platform = platformOf(project)
                        PclResourceItem(
                            title = project.title,
                            subtitle = project.authors.joinToString("、"),
                            description = project.description,
                            iconUrl = entry.remote?.platformIconUrl() ?: project.iconUrl,
                            iconFallback = pclResourceIconFor(classes),
                            sourceText = when (platform) {
                                Platform.CURSEFORGE -> "CurseForge"
                                Platform.MODRINTH -> "Modrinth"
                            },
                            onClick = {
                                // 收藏项跳转详情页：用本地缓存适配器（详情页会用 platformId 重拉版本与地址）
                                nav.push(
                                    pclResourceDetailPage(
                                        data = FavoriteSearchData(project, platform),
                                        mcmod = null,
                                        classes = classes,
                                    )
                                )
                            },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            PclTextButton(
                                text = "取消收藏",
                                onClick = {
                                    FavoriteProjectsRepository.unfavorite(platform, project.projectId)
                                    items = items.filterNot { it.project.projectId == project.projectId }
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
    }
}

/* ==========================================================================
 *  下载 OptiFine / 下载 Forge（PCL2「手动安装包」风格独立下载页）
 * ==========================================================================*/

/**
 * 打开外部浏览器。PCL2 的「打开中文网 / 打开官网」按钮在 Android 上等价于此。
 */
private fun openUrl(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        PclHintHost.push("无法打开浏览器：${it.message ?: "没有可用的浏览器"}", PclHintTheme.Red)
    }
}

/** 公共 Download 目录，拿不到时退到应用外部文件目录。 */
private fun visibleDownloadDir(context: android.content.Context): File =
    runCatching {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            .takeIf { it.isDirectory || it.mkdirs() }
    }.getOrNull() ?: context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ?: context.filesDir

/**
 * 把某个加载器版本按 Minecraft 版本归并后的分组。
 * @param title 分组标题（如「快照版本」「1.18」）
 * @param versions 该分组下的加载器版本
 */
private data class PclLoaderVersionGroup<T>(
    val title: String,
    val versions: List<T>,
)

/** 把 "1.18.2" / "1.21.5-rc1" 这样的字符串拆成可比较的数字序列。 */
private fun mcVersionParts(v: String): List<Int> =
    Regex("\\d+").findAll(v).map { it.value.toIntOrNull() ?: 0 }.toList()

/** MC 版本降序比较（按数字段逐位比较，长度长者更新）。 */
private fun compareMcDesc(a: String, b: String): Int {
    val pa = mcVersionParts(a)
    val pb = mcVersionParts(b)
    for (i in 0 until minOf(pa.size, pb.size)) {
        if (pa[i] != pb[i]) return pb[i].compareTo(pa[i])
    }
    return pb.size.compareTo(pa.size)
}

/** 是否快照版本（含 pre / rc / snapshot / 周版本 wxxy 等，或非标准 x.y[.z] 形式）。 */
private fun isSnapshotMcVersion(v: String): Boolean {
    val lower = v.lowercase()
    if (listOf("pre", "rc", "snapshot", "snapshot", "-").any { lower.contains(it) }) return true
    // 形如 25w02a 的周快照
    if (Regex("^\\d{2}w\\d{2}[a-z]$").matches(v)) return true
    // 正式版应为「数字.数字」或「数字.数字.数字」，其余归到快照
    return !Regex("^\\d+\\.\\d+(\\.\\d+)?$").matches(v)
}

/**
 * 下载 OptiFine installer  installer 到公共 Download 目录。
 * 下载地址 = OptiFine 官方 adloadx 解析出的官方直链。
 */
private fun downloadOptiFineInstaller(
    context: android.content.Context,
    runtime: PclRuntime,
    version: OptiFineVersion,
) {
    val dir = visibleDownloadDir(context)
    val fileName = version.fileName.ifBlank { "OptiFine-${version.version}.jar" }
    PclHintHost.push("正在从 OptiFine 官方获取下载地址…", PclHintTheme.Blue)
    runtime.backgroundScope.launch {
        runCatching {
            val url = OptiFineVersions.fetchOptiFineDownloadUrl(version.fileName)
                ?: throw IllegalStateException("未能从 OptiFine 官方解析出下载地址")
            val out = File(dir, fileName)
            downloadFile(url = url, outputFile = out)
            out
        }.onSuccess { out ->
            PclHintHost.push("OptiFine 安装包已下载到：${out.absolutePath}", PclHintTheme.Green)
        }.onFailure { th ->
            PclHintHost.push("下载 OptiFine 失败：${th.message ?: th.javaClass.simpleName}", PclHintTheme.Red)
        }
    }
}

/**
 * 下载 Forge installer 到公共 Download 目录。下载地址 = Forge 官方 maven 直链。
 */
private fun downloadForgeInstaller(
    context: android.content.Context,
    runtime: PclRuntime,
    version: ForgeVersion,
) {
    val dir = visibleDownloadDir(context)
    val fileName = "forge-${version.inherit}-${version.fileVersion}-${version.category}.${version.fileExtension}"
    PclHintHost.push("正在从 Forge 官方下载安装包…", PclHintTheme.Blue)
    runtime.backgroundScope.launch {
        runCatching {
            val url = ForgeVersions.getDownloadUrl(version)
            val out = File(dir, fileName)
            downloadFile(url = url, outputFile = out)
            out
        }.onSuccess { out ->
            PclHintHost.push("Forge 安装包已下载到：${out.absolutePath}", PclHintTheme.Green)
        }.onFailure { th ->
            PclHintHost.push("下载 Forge 失败：${th.message ?: th.javaClass.simpleName}", PclHintTheme.Red)
        }
    }
}

/**
 * 下载 OptiFine 的独立页（PCL2「手动安装包」风格）。
 *
 * 布局：顶部「OptiFine 简介」卡片（打开中文网 / 官网按钮）+ 按 Minecraft 版本分组的
 * 可折叠版本列表；点任意版本即从 OptiFine 官方下载对应 installer，不安装游戏本体。
 */
@Composable
fun PclDownloadOptiFinePage(nav: PclNavController) {
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current
    val p = pclPalette
    var all by remember { mutableStateOf<List<OptiFineVersion>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        loading = true
        error = null
        runCatching { OptiFineVersions.fetchAllOptiFineList(force = false) }
            .onSuccess { all = it.orEmpty() }
            .onFailure { error = it.message ?: it.javaClass.simpleName }
        loading = false
    }

    // 按 MC 版本分组：快照版本置顶，其余按版本号降序。
    val groups = remember(all) {
        val byMc = all.groupBy { it.inherit }
        val snapshot = mutableListOf<OptiFineVersion>()
        val release = mutableListOf<Pair<String, List<OptiFineVersion>>>()
        byMc.forEach { (mc, versions) ->
            if (isSnapshotMcVersion(mc)) {
                snapshot.addAll(versions)
            } else {
                release += mc to versions
            }
        }
        buildList {
            if (snapshot.isNotEmpty()) add(PclLoaderVersionGroup("快照版本 (${snapshot.size})", snapshot.sortedByDescending { it.releaseDate }))
            release.sortedWith { a, b -> compareMcDesc(a.first, b.first) }
                .forEach { (mc, versions) ->
                    add(PclLoaderVersionGroup("$mc (${versions.size})", versions.sortedByDescending { it.releaseDate }))
                }
        }
    }

    PclContent {
        PclCard(title = "OptiFine 简介", modifier = Modifier.fillMaxWidth()) {
            PclText(text = "OptiFine 又名高清修复，让你可以安装光影、使用高清材质，并且可以大幅提高游戏性能。", color = p.color4)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PclButton(text = "打开中文网", onClick = { openUrl(context, "https://optifine.net/") })
                PclButton(text = "打开官网", onClick = { openUrl(context, "https://optifine.net/downloads") })
            }
        }
        Spacer(Modifier.height(15.dp))

        when {
            loading -> PclCard(modifier = Modifier.fillMaxWidth()) { PclLoadingCard(text = "正在从 OptiFine 官方获取最新版本…") }
            error != null -> PclCard(modifier = Modifier.fillMaxWidth()) { PclText(text = "获取版本列表失败：$error\n请检查网络后重试。", color = p.color4) }
            groups.isEmpty() -> PclCard(modifier = Modifier.fillMaxWidth()) { PclText(text = "暂时没有可用的版本。", color = p.color4) }
            else -> groups.forEach { g ->
                PclCard(title = g.title, collapsible = true, initiallyCollapsed = true, modifier = Modifier.fillMaxWidth()) {
                    g.versions.forEach { v ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                PclText(text = v.realVersion, color = p.color1)
                                if (v.releaseDate.isNotBlank()) {
                                    PclText(text = "发布于 ${v.releaseDate}", color = p.gray3, fontSize = 11)
                                }
                            }
                            PclTextButton(text = "下载", onClick = { downloadOptiFineInstaller(context, runtime, v) })
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/**
 * 下载 Forge 的独立页（PCL2「手动安装包」风格）。
 *
 * 布局与 OptiFine 页一致；版本列表来自 Minecraft 版本清单，按 MC 版本分组，
 * 展开某组时按需从 Forge 官方源拉取该版本的 Forge 列表，点版本即下载 installer。
 */
@Composable
fun PclDownloadForgePage(nav: PclNavController) {
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current
    val p = pclPalette
    var mcVersions by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        loading = true
        runCatching {
            com.zalith.pcl.game.versioninfo.MinecraftVersions.refreshVersions(force = false)
            com.zalith.pcl.game.versioninfo.MinecraftVersions.allVersions.value
                .map { it.version.id }
                .filter { !it.contains("unobfuscated", ignoreCase = true) }
                .distinct()
        }.onSuccess { mcVersions = it }
        loading = false
    }

    val groups = remember(mcVersions) {
        val snapshot = mcVersions.filter { isSnapshotMcVersion(it) }
        val release = mcVersions.filterNot { isSnapshotMcVersion(it) }
            .sortedWith { a, b -> compareMcDesc(a, b) }
        buildList {
            if (snapshot.isNotEmpty()) add(PclLoaderVersionGroup("快照版本 (${snapshot.size})", snapshot))
            release.forEach { add(PclLoaderVersionGroup("$it", listOf(it))) }
        }
    }

    PclContent {
        PclCard(title = "Forge 简介", modifier = Modifier.fillMaxWidth()) {
            PclText(text = "Forge 是最常用的 Minecraft 模组加载器，安装后即可加载绝大多数模组。", color = p.color4)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PclButton(text = "打开官网", onClick = { openUrl(context, "https://files.minecraftforge.net/") })
            }
        }
        Spacer(Modifier.height(15.dp))

        when {
            loading -> PclCard(modifier = Modifier.fillMaxWidth()) { PclLoadingCard(text = "正在获取 Minecraft 版本列表…") }
            groups.isEmpty() -> PclCard(modifier = Modifier.fillMaxWidth()) { PclText(text = "暂时没有可用的版本。", color = p.color4) }
            else -> groups.forEach { g ->
                PclCard(title = g.title, collapsible = true, initiallyCollapsed = true, modifier = Modifier.fillMaxWidth()) {
                    ForgeGroupContent(context = context, runtime = runtime, mcVersions = g.versions)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** 展开某个 MC 版本分组时，按需从 Forge 官方源加载该版本的 Forge 列表。 */
@Composable
private fun ForgeGroupContent(context: android.content.Context, runtime: PclRuntime, mcVersions: List<String>) {
    val p = pclPalette
    var items by remember { mutableStateOf<List<ForgeVersion>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(mcVersions) {
        loading = true
        error = null
        val all = mutableListOf<ForgeVersion>()
        mcVersions.forEach { mc ->
            runCatching { ForgeVersions.fetchForgeListOfficial(mc) }
                .onSuccess { all.addAll(it.orEmpty()) }
                .onFailure { error = it.message ?: it.javaClass.simpleName }
        }
        items = all
        loading = false
    }

    when {
        loading -> PclLoadingCard(text = "正在从 Forge 官方获取版本…")
        error != null && items.isEmpty() -> PclText(text = "获取失败：$error", color = p.color4)
        items.isEmpty() -> PclText(text = "该版本暂无 Forge。", color = p.color4)
        else -> items.forEach { v ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    PclText(text = v.versionName, color = p.color1)
                    PclText(text = "发布于 ${v.releaseTime}", color = p.gray3, fontSize = 11)
                }
                PclTextButton(text = "下载", onClick = { downloadForgeInstaller(context, runtime, v) })
            }
        }
    }
}

/* ==========================================================================
 *  NeoForge / Fabric / LiteLoader 独立下载页（PCL2「手动安装包」风格）
 *  结构：简介卡片（官网按钮）+ 按 MC 版本分组的可折叠列表，展开按需拉取，
 *  点版本即下载 installer 到公共 Download 目录，不安装游戏本体。
 * ==========================================================================*/

/** 一行版本：显示名 + 下载按钮回调。 */
private data class LoaderRow(val label: String, val info: String, val download: () -> Unit)

/**
 * 三个加载器共用的「按 MC 版本分组」下载页骨架。
 * [loadRows] 在展开某个 MC 版本分组时被调用（懒加载，复刻 PCL 按需拉取）。
 */
@Composable
private fun McVersionLoaderPage(
    nav: PclNavController,
    introTitle: String,
    introText: String,
    buttons: @Composable () -> Unit,
    loadRows: suspend (mcVersion: String) -> List<LoaderRow>,
) {
    val context = LocalContext.current
    val p = pclPalette
    var mcVersions by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        loading = true
        runCatching {
            MinecraftVersions.refreshVersions(force = false)
            MinecraftVersions.allVersions.value
                .map { it.version.id }
                .filterNot { it.contains("unobfuscated", ignoreCase = true) }
                .distinct()
        }.onSuccess { mcVersions = it }
        loading = false
    }

    // NeoForge / Fabric 只支持较新的 MC 版本；LiteLoader 有自己的离线清单，
    // 这里统一按版本降序展示全部正式版，去掉过老的 1.1 之前的极远古版以缩短列表。
    val groups = remember(mcVersions) {
        // 【ZPCL CE 崩溃修复】快照版本原本整组塞进一个 group：展开时对组内每一个
        // MC 版本都串行发一次网络请求（几十上百次），再把所有结果一次性塞进非懒加载
        // 的 Column 组合，导致「加载一会卡死然后闪退」。这里只保留最近的若干个快照，
        // 且 LoaderGroupContent 内另有行数上限，双保险防止卡死 / OOM。
        val snapshotAll = mcVersions.filter { isSnapshotMcVersion(it) }
        val snapshotLimit = 12
        val snapshot = snapshotAll.take(snapshotLimit)
        val snapshotSuffix = if (snapshotAll.size > snapshotLimit)
            "（最近 $snapshotLimit 个，共 ${snapshotAll.size} 个）"
        else ""
        val release = mcVersions.filterNot { isSnapshotMcVersion(it) }
            .sortedWith { a, b -> compareMcDesc(a, b) }
        buildList {
            if (snapshot.isNotEmpty()) add(
                PclLoaderVersionGroup("快照版本${snapshotSuffix}", snapshot)
            )
            release.forEach { add(PclLoaderVersionGroup(it, listOf(it))) }
        }
    }

    PclContent {
        PclCard(title = introTitle, modifier = Modifier.fillMaxWidth()) {
            PclText(text = introText, color = p.color4)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { buttons() }
        }
        Spacer(Modifier.height(15.dp))

        when {
            loading -> PclCard(modifier = Modifier.fillMaxWidth()) { PclLoadingCard(text = "正在获取 Minecraft 版本列表…") }
            groups.isEmpty() -> PclCard(modifier = Modifier.fillMaxWidth()) { PclText(text = "暂时没有可用的版本。", color = p.color4) }
            else -> groups.forEach { g ->
                PclCard(title = g.title, collapsible = true, initiallyCollapsed = true, modifier = Modifier.fillMaxWidth()) {
                    LoaderGroupContent(mcVersions = g.versions, loadRows = loadRows)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** 展开某个 MC 版本分组时懒加载该分组的版本行。 */
@Composable
private fun LoaderGroupContent(
    mcVersions: List<String>,
    loadRows: suspend (String) -> List<LoaderRow>,
) {
    val p = pclPalette
    var rows by remember { mutableStateOf<List<LoaderRow>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(mcVersions) {
        loading = true
        error = null
        val all = mutableListOf<LoaderRow>()
        // 【ZPCL CE 崩溃修复】限制单次展开累积的行数：即使组内版本较多，也只保留
        // 前若干条，避免非懒加载的 Column 一次性组合上千行导致内存暴涨 / 闪退。
        val maxRows = 150
        for (mc in mcVersions) {
            if (all.size >= maxRows) break
            runCatching { loadRows(mc) }
                .onSuccess { loaded -> all.addAll(loaded.take(maxRows - all.size)) }
                .onFailure { error = it.message ?: it.javaClass.simpleName }
        }
        rows = all
        loading = false
    }

    when {
        loading -> PclLoadingCard(text = "正在从官方获取版本…")
        error != null && rows.isEmpty() -> PclText(text = "获取失败：$error", color = p.color4)
        rows.isEmpty() -> PclText(text = "该版本暂无可用安装包。", color = p.color4)
        else -> rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    PclText(text = row.label, color = p.color1)
                    if (row.info.isNotBlank()) PclText(text = row.info, color = p.gray3, fontSize = 11)
                }
                PclTextButton(text = "下载", onClick = row.download)
            }
        }
    }
}

/** 下载 NeoForge 的独立页。 */
@Composable
fun PclDownloadNeoForgePage(nav: PclNavController) {
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current
    McVersionLoaderPage(
        nav = nav,
        introTitle = "NeoForge 简介",
        introText = "NeoForge 是 Forge 的独立分支，为现代 Minecraft 提供模组加载支持。",
        buttons = {
            PclButton(text = "打开官网", onClick = { openUrl(context, "https://neoforged.net/") })
        },
        loadRows = { mc ->
            NeoForgeVersions.fetchNeoForgeList(force = false, gameVersion = mc).orEmpty()
                .map { v ->
                    LoaderRow(
                        label = v.versionName,
                        info = if (v.isBeta) "测试版" else "正式版",
                        download = { downloadLoaderInstaller(context, runtime, "NeoForge", "neoforge-${v.versionName}-installer.jar") { NeoForgeVersions.getDownloadUrl(v) } },
                    )
                }
        },
    )
}

/** 下载 Fabric 的独立页。Fabric installer 不区分 MC 版本，统一下载官方通用 installer。 */
@Composable
fun PclDownloadFabricPage(nav: PclNavController) {
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current
    val installerUrl = "https://maven.fabricmc.net/net/fabricmc/fabric-installer/1.1.2/fabric-installer-1.1.2.jar"
    McVersionLoaderPage(
        nav = nav,
        introTitle = "Fabric 简介",
        introText = "Fabric 是轻量、快速的 Minecraft 模组加载器，支持最新的游戏版本。",
        buttons = {
            PclButton(text = "打开官网", onClick = { openUrl(context, "https://fabricmc.net/use/installer/") })
        },
        loadRows = { mc ->
            FabricVersions.fetchFabricLoaderList(mcVersion = mc, force = false).orEmpty()
                .map { v: FabricVersion ->
                    LoaderRow(
                        label = "Fabric Loader ${v.version}",
                        info = if (v.stable) "正式版" else "测试版",
                        download = { downloadLoaderInstaller(context, runtime, "Fabric", "fabric-installer-1.1.2.jar") { installerUrl } },
                    )
                }
        },
    )
}

/** 下载 LiteLoader 的独立页。LiteLoader 已停更，仅支持 1.12.2 及更早版本，走 BMCLAPI 镜像。 */
@Composable
fun PclDownloadLiteLoaderPage(nav: PclNavController) {
    val context = LocalContext.current
    val runtime = LocalPclRuntime.current
    McVersionLoaderPage(
        nav = nav,
        introTitle = "LiteLoader 简介",
        introText = "LiteLoader 是轻量级模组加载器（已停止更新，仅支持 1.12.2 及更早版本），安装包从 BMCLAPI 镜像获取。",
        buttons = {
            PclButton(text = "打开官网", onClick = { openUrl(context, "https://liteloader.com/") })
        },
        loadRows = { mc -> liteloaderRows(mc, context, runtime) },
    )
}

/** 通用 installer 下载：把 [url] 下载到公共 Download 目录并提示。 */
private fun downloadLoaderInstaller(
    context: android.content.Context,
    runtime: PclRuntime,
    name: String,
    fileName: String,
    url: () -> String,
) {
    val dir = visibleDownloadDir(context)
    PclHintHost.push("正在从官方下载 $name 安装包…", PclHintTheme.Blue)
    runtime.backgroundScope.launch {
        runCatching {
            val out = File(dir, fileName)
            downloadFile(url = url(), outputFile = out)
            out
        }.onSuccess { out ->
            PclHintHost.push("$name 安装包已下载到：${out.absolutePath}", PclHintTheme.Green)
        }.onFailure { th ->
            PclHintHost.push("下载 $name 失败：${th.message ?: th.javaClass.simpleName}", PclHintTheme.Red)
        }
    }
}

/**
 * 从 BMCLAPI 的 LiteLoader versions.json 中解析出某 MC 版本可用的安装包版本。
 * versions.json 结构：{ versions: { "1.12.2": { snapshots|artefacts: { "com.mumfrey:liteloader": { hash|latest: {version:...} } } } } }
 * 安装包直链：{BMCLAPI}/maven/com/mumfrey/liteloader/{version}/liteloader-{version}.jar
 */
private suspend fun liteloaderRows(
    mc: String,
    context: android.content.Context,
    runtime: PclRuntime,
): List<LoaderRow> {
    val json = GLOBAL_CLIENT.get("https://bmclapi2.bangbang93.com/maven/com/mumfrey/liteloader/versions.json").bodyAsText()
    val root = org.json.JSONObject(json)
    val versions = root.optJSONObject("versions") ?: return emptyList()
    val mcNode = versions.optJSONObject(mc) ?: return emptyList()
    // 收集 snapshots / artefacts 下 com.mumfrey:liteloader 的各条 version（去重）
    val found = LinkedHashMap<String, String>() // version -> 标记
    for (channel in listOf("snapshots", "artefacts")) {
        val chNode = mcNode.optJSONObject(channel) ?: continue
        val loaderNode = chNode.optJSONObject("com.mumfrey:liteloader") ?: continue
        val iter = loaderNode.keys()
        while (iter.hasNext()) {
            val entry = loaderNode.optJSONObject(iter.next()) ?: continue
            val ver = entry.optString("version").takeIf { it.isNotBlank() } ?: continue
            val stream = entry.optString("stream")
            if (!found.containsKey(ver)) found[ver] = stream
        }
    }
    if (found.isEmpty()) return emptyList()
    val base = "https://bmclapi2.bangbang93.com/maven/com/mumfrey/liteloader"
    return found.map { (ver, stream) ->
        LoaderRow(
            label = "LiteLoader $ver",
            info = if (stream.equals("SNAPSHOT", ignoreCase = true)) "快照版" else "正式版",
            download = {
                downloadLoaderInstaller(context, runtime, "LiteLoader", "liteloader-$ver.jar") {
                    "$base/$ver/liteloader-$ver.jar"
                }
            },
        )
    }
}

/** 从仓库的键反查收藏项所属平台（FavoriteProject 本身不带 platform），失败时退回 MODRINTH。 */
private fun platformOf(project: FavoriteProject): Platform =
    FavoriteProjectsRepository.projects.entries
        .firstOrNull { it.value.project.projectId == project.projectId }?.key?.platform
        ?: Platform.MODRINTH

/**
 * 把本地收藏缓存包装成 [PlatformSearchData]，供详情页使用。
 * 详情页里真正联网的部分（版本列表、下载地址）会用 platformId() 重新拉取，
 * 因此这里只需要提供展示用的本地字段即可。
 */
private class FavoriteSearchData(
    private val project: FavoriteProject,
    private val platform: Platform,
) : PlatformSearchData {
    override fun platform(): Platform = platform
    override fun platformId(): String = project.projectId
    override fun platformTitle(): String = project.title
    override fun platformDescription(): String = project.description
    override fun platformAuthor(): String = project.authors.firstOrNull().orEmpty()
    override fun platformAuthors(): List<String> = project.authors
    override fun platformIconUrl(): String? = project.iconUrl
    override fun platformDownloadCount(): Long = 0L
    override fun platformFollows(): Long? = null
    override fun platformModLoaders(): List<PlatformDisplayLabel>? = null
    override fun platformCategories(classes: PlatformClasses): List<PlatformFilterCode>? = null
}
