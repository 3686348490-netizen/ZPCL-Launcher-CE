/*
 * ZPCL Launcher CE —— 模组「一键更新」。
 *
 * 原版 PCL 的模组更新依赖模组平台接口（LocalMod.HasUpdate）。本项目本地模组只从 jar 里
 * 读到 id / name / version，没有远端信息，所以这里按 PCL 的思路补上真正的更新检测：
 *   本地模组名 → 平台搜索项目 → 取该项目兼容当前游戏版本+加载器的最新版本
 *   → 与本地版本号比较 → 有新版本就提交下载安装到当前实例 mods 目录，否则「已是最新版本」。
 *
 * 本程序为自由软件，依据 GNU GPL v3（或更高版本）发布，详见仓库根目录 LICENSE / NOTICE。
 */

package com.zalith.pcl.ui.pcl2.pages

import android.content.Context
import com.zalith.pcl.game.download.assets.downloadSingleForVersions
import com.zalith.pcl.game.download.assets.platform.Platform
import com.zalith.pcl.game.download.assets.platform.PlatformClasses
import com.zalith.pcl.game.download.assets.platform.PlatformSearchData
import com.zalith.pcl.game.download.assets.platform.PlatformSearchFilter
import com.zalith.pcl.game.download.assets.platform.PlatformSortField
import com.zalith.pcl.game.download.assets.platform.PlatformVersion
import com.zalith.pcl.game.download.assets.platform.getVersions
import com.zalith.pcl.game.download.assets.platform.searchAssets
import com.zalith.pcl.game.version.installed.Version
import com.zalith.pcl.game.version.installed.VersionFolders
import com.zalith.pcl.game.version.mod.LocalMod
import com.zalith.pcl.ui.screens.content.download.assets.elements.SearchAssetsState
import com.zalith.pcl.ui.toAndroidString
import com.zalith.pcl.utils.string.compareVersion
import com.zalith.pcl.viewmodel.ErrorViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 单个模组的更新检查结果。 */
internal sealed interface ModUpdateResult {
    /** 找到新版本，已提交下载安装任务。 */
    data class Updated(val name: String, val from: String?, val to: String) : ModUpdateResult

    /** 已是最新版本。 */
    data class UpToDate(val name: String, val version: String?) : ModUpdateResult

    /** 平台上没搜到对应项目（无法判断更新）。 */
    data class NotFound(val name: String) : ModUpdateResult

    /** 检查过程出错。 */
    data class Failed(val name: String, val reason: String) : ModUpdateResult
}

/** 097 与 0.9.7、v1.2 与 1.2 这类写法归一，用于项目名称模糊匹配。 */
private fun normalizeName(s: String): String =
    s.lowercase().replace(Regex("[^a-z0-9]"), "")

/** 从搜索结果里挑最像本地模组的那一个：完全相等 > 相互包含 > 取第一个。 */
private fun pickBest(items: List<PlatformSearchData>, mod: LocalMod): PlatformSearchData? {
    if (items.isEmpty()) return null
    val wanted = normalizeName(mod.name.ifBlank { mod.id })
    val byId = normalizeName(mod.id)
    fun score(p: PlatformSearchData): Int {
        val title = normalizeName(p.platformTitle())
        val id = normalizeName(p.platformId())
        return when {
            title == wanted || id == wanted || id == byId -> 3
            wanted.isNotEmpty() && (title.contains(wanted) || wanted.contains(title)) -> 2
            byId.isNotEmpty() && id.contains(byId) -> 2
            else -> 1
        }
    }
    return items.maxByOrNull { score(it) }
}

/** 取所有能搜到的项目（一次可能返回多条，交给 [pickBest] 挑）。 */
private suspend fun searchProjects(
    platform: Platform,
    keyword: String,
    context: Context,
): List<PlatformSearchData> = withContext(Dispatchers.IO) {
    val filter = PlatformSearchFilter(
        searchName = keyword,
        sortField = PlatformSortField.RELEVANCE,
        limit = 10,
    )
    val deferred = CompletableDeferred<List<PlatformSearchData>>()
    searchAssets(
        searchPlatform = platform,
        searchFilter = filter,
        platformClasses = PlatformClasses.MOD,
        onSuccess = { result ->
            deferred.complete(result.getAssetsPage(PlatformClasses.MOD).data.map { it.first })
        },
        onError = { state: SearchAssetsState.Error ->
            deferred.completeExceptionally(IllegalStateException(state.message.toAndroidString(context)))
        },
    )
    deferred.await()
}

/**
 * 在该项目的所有版本里，挑一个兼容 [gameVersion] 与本地加载器、且版本号最高的。
 * 初始化 `initFile` 后才能拿到下载地址/文件名（Volcano 等平台版本需额外请求）。
 */
private suspend fun pickLatestCompatibleVersion(
    projectId: String,
    platform: Platform,
    gameVersion: String,
    loaderNames: Set<String>,
): PlatformVersion? {
    val all = getVersions(projectID = projectId, platform = platform)
    val compatible = all.filter { v ->
        val gameOk = gameVersion.isBlank() ||
            v.platformGameVersion().any { it == gameVersion || it.pclBigVersionMatch(gameVersion) }
        val loaderOk = loaderNames.isEmpty() ||
            v.platformLoaders().any { normalizeName(it.getDisplayName()) in loaderNames }
        gameOk && loaderOk
    }.ifEmpty { all } // 没有严格兼容项时退回全部版本，至少能给出一个候选

    return compatible
        .mapNotNull { v ->
            val ok = try {
                v.initFile(projectId)
            } catch (_: Throwable) {
                false
            }
            v.takeIf { ok }
        }
        .maxByOrNull { runCatching { it.platformVersion().compareVersion("0") }.getOrDefault(0) }
}

/** 主版本匹配："" 视为匹配；"1.20" 与 "1.20.1" 归为同一大版本。 */
private fun String.pclBigVersionMatch(other: String): Boolean {
    if (isBlank() || other.isBlank()) return true
    fun big(v: String) = v.split('.').take(2).joinToString(".")
    return big(this) == big(other)
}

/**
 * 检查并（若有新版本）更新一个本地模组。
 *
 * @param mod 本地模组
 * @param targetVersion 要把新版本装进的实例
 * @param gameVersion 该实例的 Minecraft 版本（用于筛选兼容版本）
 * @param context 用于把平台错误消息转成可显示的文案
 * @param submitError 下载任务出错时的上报回调（接到 PclRuntime::submitError）
 */
internal suspend fun checkAndUpdateMod(
    mod: LocalMod,
    targetVersion: Version,
    gameVersion: String,
    context: Context,
    submitError: (ErrorViewModel.ThrowableMessage) -> Unit,
): ModUpdateResult = withContext(Dispatchers.IO) {
    val name = mod.name.ifBlank { mod.id }
    if (mod.notMod || name.isBlank()) return@withContext ModUpdateResult.NotFound(name)

    val loaderNames = buildSet {
        when (mod.loader.displayName) {
            "Forge" -> { add("forge"); add("forgejavafml") }
            "NeoForge" -> { add("neoforge") }
            "Fabric", "Quilt", "Legacy Fabric" -> { add("fabric"); add("quilt"); add("fabricfabric") }
            else -> add(normalizeName(mod.loader.displayName))
        }
    }

    // Modrinth 无需 API key，优先；失败再退 CurseForge（debug 走 MCIM 镜像）。
    val platforms = listOf(Platform.MODRINTH, Platform.CURSEFORGE)
    var candidates: List<PlatformSearchData> = emptyList()
    var lastError: Throwable? = null
    for (platform in platforms) {
        val found = runCatching { searchProjects(platform, name, context) }
            .onFailure { lastError = it }
            .getOrDefault(emptyList())
        if (found.isNotEmpty()) {
            candidates = found
            break
        }
    }
    val project = pickBest(candidates, mod)
        ?: return@withContext ModUpdateResult.NotFound(name)

    // 项目所属平台即搜到它时用的平台，重新确认一次（search data 自带 platform()）。
    val platform = project.platform()
    val projectId = project.platformId()
    val remote = try {
        pickLatestCompatibleVersion(projectId, platform, gameVersion, loaderNames)
    } catch (e: Throwable) {
        return@withContext ModUpdateResult.Failed(name, e.message ?: e.javaClass.simpleName)
    } ?: return@withContext ModUpdateResult.NotFound(name)

    val remoteVer = runCatching { remote.platformVersion() }.getOrDefault("")
    val localVer = mod.version
    val hasUpdate = if (localVer.isNullOrBlank()) {
        true // 读不到本地版本：当作有更新，交给用户下载最新
    } else {
        runCatching { remoteVer.compareVersion(localVer) > 0 }.getOrDefault(true)
    }

    if (!hasUpdate) {
        return@withContext ModUpdateResult.UpToDate(name, localVer)
    }

    // 提交下载安装：downloadSingleForVersions 会把文件复制进 <实例>/mods/。
    downloadSingleForVersions(
        version = remote,
        versions = listOf(targetVersion),
        folder = VersionFolders.MOD.folderName,
        submitError = submitError,
    )
    ModUpdateResult.Updated(name, localVer, remoteVer)
}
