/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起被修改；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

/*
 * ZPCL Launcher — 主页预设清单的联网更新仓库。
 *
 * PCL 官方的预设清单是写死在程序里的，作者新增/改网址只能靠发新版。ZPCL CE 在这里
 * 增加「联网更新预设清单」：启动器从官网（默认 https://zpcl.fun/home_presets.json）
 * 拉一份 JSON 清单，覆盖内置的 [PclHomePresets]。这样主页作者在清单里加了新主页、
 * 或换了网址，用户点一下「更新预设清单」或启动器自动更新就能看到，不用重装 APK。
 *
 * 设计要点：
 *  - 内置清单永远兜底：联网失败 / 断网 / 清单格式错，一律退回内置，界面不会出现空列表；
 *  - 清单缓存到 MMKV：断网时也能用上一次成功拉到的清单；
 *  - 清单地址可自定义（存在 MMKV），官网没部署这个接口时用户可填自己的地址；
 *  - 本地预设（你知道吗 / 回声洞，id 0/1）不允许被网络清单删掉——它们是应用内置功能。
 *
 * JSON 格式（数组）：
 *   [
 *     {"id": 2, "name": "Minecraft 新闻（作者：最亮的信标）", "url": "https://mcnews.meloong.com"},
 *     {"id": 4, "name": "简单主页（作者：MFn233）", "url": "https://…/Custom.xaml"}
 *   ]
 *  `url` 为 null 或省略 = 本地预设；id 0/1 无论如何都保留内置的。
 */

package com.zalith.pcl.ui.pcl2.data

import com.zalith.pcl.setting.launcherMMKV
import com.zalith.pcl.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

private const val LOG_TAG = "PclHomePresetRepo"

/** 更新结果，给设置页弹提示用。 */
sealed class PresetRefreshResult {
    data class Success(val count: Int) : PresetRefreshResult()
    data class Failure(val message: String) : PresetRefreshResult()
}

object PclHomePresetRepo {

    /** 默认清单地址（官网）。可在设置里改成自己的地址。 */
    const val DEFAULT_URL = "https://zpcl.fun/home_presets.json"

    private const val KEY_URL = "pcl_home_preset_url"
    private const val KEY_CACHE = "pcl_home_preset_cache"

    private const val TIMEOUT_MS = 8000

    /** 当前使用的清单地址。 */
    fun currentUrl(): String =
        launcherMMKV().getString(KEY_URL, DEFAULT_URL)?.takeIf { it.isNotBlank() } ?: DEFAULT_URL

    fun setUrl(url: String) {
        launcherMMKV().putString(KEY_URL, url.trim())
    }

    fun resetUrl() {
        launcherMMKV().remove(KEY_URL)
    }

    /** 读取磁盘缓存的清单；没有缓存/解析失败返回空。 */
    fun readCached(): List<PclHomePresetEntry> {
        val raw = launcherMMKV().getString(KEY_CACHE, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return parse(raw)
    }

    /**
     * 联网拉取并解析清单，成功则写入缓存返回条数；失败返回失败原因（不改动缓存）。
     * 本地预设（id 0/1）始终用内置版本，不允许网络清单覆盖。
     */
    suspend fun refresh(): PresetRefreshResult = withContext(Dispatchers.IO) {
        val url = currentUrl()
        val body = try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "ZPCL/2")
            conn.setRequestProperty("Accept", "application/json")
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                error("HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Logger.warning(LOG_TAG, "拉取预设清单失败：${e.javaClass.simpleName}: ${e.message}")
            return@withContext PresetRefreshResult.Failure("连接失败：${e.message ?: e.javaClass.simpleName}")
        }

        val list = parse(body)
        if (list.isEmpty()) {
            return@withContext PresetRefreshResult.Failure("清单为空或格式不正确")
        }
        launcherMMKV().putString(KEY_CACHE, body)
        PresetRefreshResult.Success(list.size)
    }

    /** 解析 JSON；任何异常都返回空列表（由调用方回退内置）。 */
    private fun parse(body: String): List<PclHomePresetEntry> = try {
        val arr = JSONArray(body)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optInt("id", -1)
                if (id < 0) continue
                // 本地预设用内置版本，防止网络清单写错 url 破坏功能。
                if (id == 0 || id == 1) {
                    PclHomePresets.builtinOf(id)?.let(::add)
                    continue
                }
                val name = obj.optString("name").trim().ifEmpty { "主页 $id" }
                var url: String? = obj.optString("url").trim().ifEmpty { null }
                if (url != null && !url.startsWith("http", ignoreCase = true)) url = null
                add(PclHomePresetEntry(id, name, url))
            }
        }.distinctBy { it.id }.sortedBy { it.id }
    } catch (e: Exception) {
        Logger.warning(LOG_TAG, "解析预设清单失败：${e.javaClass.simpleName}: ${e.message}")
        emptyList()
    }
}
