/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起新增；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.game.plugin.driver

import android.content.Context
import android.net.Uri
import android.os.Build
import com.google.gson.JsonParser
import com.zalith.pcl.path.PathManager
import com.zalith.pcl.ui.pcl2.pages.pclDisplayName
import com.zalith.pcl.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

private const val TAG = "LocalDriverManager"

/**
 * AdrenoTools 格式的自定义 Vulkan 驱动（本地导入）。
 *
 * 目录结构：
 * ```
 * files/vulkan_drivers/<导入名>/
 *     meta.json                 # 可选，AdrenoTools 驱动包自带
 *     libvulkan_freedreno.so    # 必需，原生层固定按这个名字加载
 *     liblinkerhook.so          # 由启动器从 APK 里补，原生层加载驱动前要 dlopen 它
 * ```
 *
 * 原生层（`driver_helper.c`）把 `DRIVER_PATH` 当作**链接器命名空间的搜索目录**，
 * 然后在其中 `dlopen("libvulkan_freedreno.so")`，因此这里必须把 so 摊平到目录根部，
 * 并补齐 `liblinkerhook.so`。
 */
object LocalDriverManager {
    const val ID_PREFIX = "local:"
    private const val DRIVER_LIB = "libvulkan_freedreno.so"
    private const val LINKER_HOOK = "liblinkerhook.so"

    private fun rootDir(): File? = runCatching { PathManager.DIR_VULKAN_DRIVERS }.getOrNull()

    /** 已导入的驱动。 */
    fun list(): List<Driver> {
        val root = rootDir() ?: return emptyList()
        if (!root.isDirectory) return emptyList()
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir -> runCatching { load(dir) }.getOrNull() }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }

    /** 删除一个已导入的驱动目录。 */
    fun remove(id: String): Result<Unit> = runCatching {
        val dirName = id.removePrefix(ID_PREFIX)
        val dir = File(rootDir() ?: error("应用目录尚未初始化"), dirName)
        if (!dir.exists()) error("驱动目录不存在")
        require(dir.deleteRecursively()) { "无法删除目录：${dir.absolutePath}" }
        Unit
    }

    /**
     * 导入 AdrenoTools 驱动包（ZIP）。
     *
     * 包内通常只有 `meta.json` + `libvulkan_freedreno.so`，也可能把它们放在
     * `lib/arm64-v8a/` 下 —— 这里统一摊平到驱动目录根部。
     */
    suspend fun install(context: Context, uri: Uri): Result<Driver> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = pclDisplayName(context, uri)
                ?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() }
                ?: "driver.zip"
            if (!displayName.endsWith(".zip", ignoreCase = true)) {
                error("驱动需要 AdrenoTools 格式的 ZIP（meta.json + libvulkan_freedreno.so）。")
            }

            val temp = File(context.cacheDir, "local_driver_import").apply { mkdirs() }
            val staging = File(temp, "staging_${System.currentTimeMillis()}").apply { mkdirs() }
            try {
                val archive = File(staging, "import.zip")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    archive.outputStream().use { output -> input.copyTo(output) }
                } ?: error("读不到所选文件，可能是文件管理器没有授予读取权限。")
                if (archive.length() <= 0L) error("所选压缩包为空。")

                val content = File(staging, "content").apply { mkdirs() }
                extractZip(archive, content)

                if (findDriverLibrary(content) == null) {
                    error("这不是 AdrenoTools 驱动包：没有找到 $DRIVER_LIB。")
                }
                val apiRequirement = readMinApi(content)
                if (apiRequirement != null && apiRequirement > Build.VERSION.SDK_INT) {
                    error("该驱动要求 Android API $apiRequirement，本机是 ${Build.VERSION.SDK_INT}。")
                }

                val meta = readMeta(content)
                val id = uniqueDirName(sanitize(meta.name ?: displayName.substringBeforeLast('.')))
                val target = File(rootDir() ?: error("应用目录尚未初始化"), id)
                target.parentFile?.mkdirs()
                if (!content.renameTo(target)) {
                    copyTree(content, target)
                    content.deleteRecursively()
                }

                // 摊平：主库与其他 so 放到根部，原生层按固定名字加载
                flattenLibraries(target)
                if (!File(target, DRIVER_LIB).isFile) error("驱动库摊平失败：$DRIVER_LIB")

                // 原生层加载驱动前会 dlopen liblinkerhook.so，它由启动器提供
                copyLinkerHook(context, target)

                val driver = load(target) ?: error("导入后读取驱动信息失败")
                Logger.info(TAG, "自定义 Vulkan 驱动已导入：${driver.name} → ${driver.path}")
                driver
            } finally {
                runCatching { staging.deleteRecursively() }
            }
        }
    }

    private data class Meta(
        val name: String? = null,
        val description: String? = null,
        val vendor: String? = null,
        val version: String? = null,
    )

    private fun load(dir: File): Driver? {
        if (!File(dir, DRIVER_LIB).isFile) return null
        val meta = readMeta(dir)
        val label = meta.name?.takeIf { it.isNotBlank() } ?: dir.name
        val summary = buildString {
            append("AdrenoTools · 本地导入")
            meta.vendor?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
            meta.version?.takeIf { it.isNotBlank() }?.let { append(' ').append(it) }
        }
        return Driver(
            id = ID_PREFIX + dir.name,
            appName = label,
            appVersion = meta.version.orEmpty(),
            name = label,
            summary = summary,
            path = dir.absolutePath,
            isLauncher = false,
        )
    }

    private fun readMeta(dir: File): Meta {
        val file = File(dir, "meta.json").takeIf { it.isFile } ?: return Meta()
        return runCatching {
            val obj = JsonParser.parseString(file.readText()).asJsonObject
            fun str(vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
                obj.get(key)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            }
            Meta(
                name = str("name", "driverName"),
                description = str("description"),
                vendor = str("vendor", "author"),
                version = str("driverVersion", "version"),
            )
        }.getOrElse {
            Logger.warning(TAG, "读取 meta.json 失败：${it.message}")
            Meta()
        }
    }

    private fun readMinApi(dir: File): Int? {
        val file = File(dir, "meta.json").takeIf { it.isFile } ?: return null
        return runCatching {
            JsonParser.parseString(file.readText()).asJsonObject
                .get("minApi")?.takeIf { it.isJsonPrimitive }?.asInt
        }.getOrNull()
    }

    /** 在解压结果里找驱动主库，优先当前 ABI 目录。 */
    private fun findDriverLibrary(content: File): File? {
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val found = content.walkTopDown()
            .filter { it.isFile && it.name.equals(DRIVER_LIB, ignoreCase = true) }
            .toList()
        if (found.isEmpty()) return null
        return found.maxByOrNull { file ->
            if (abi.isNotEmpty() && file.path.contains("/$abi/")) 1 else 0
        }
    }

    /**
     * 把驱动目录里的 `.so` 摊平到根部。
     *
     * `driver_helper.c` 在命名空间里按固定名字 `libvulkan_freedreno.so` 查找，
     * 所以 `lib/arm64-v8a/` 这种层级必须消掉。同名时优先当前 ABI 的那一份。
     */
    private fun flattenLibraries(target: File) {
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val candidates = target.walkTopDown()
            .filter { it.isFile && it.extension.equals("so", true) }
            .filter { it.parentFile != target }
            .groupBy { it.name.lowercase() }
        candidates.forEach { (_, files) ->
            val best = files.maxByOrNull { file ->
                if (abi.isNotEmpty() && file.path.contains("/$abi/")) 1 else 0
            } ?: return@forEach
            val dest = File(target, best.name)
            if (!dest.exists()) runCatching { best.copyTo(dest, overwrite = true) }
        }
    }

    private fun copyLinkerHook(context: Context, target: File) {
        val dest = File(target, LINKER_HOOK)
        if (dest.isFile && dest.length() > 0L) return
        val source = File(context.applicationInfo.nativeLibraryDir, LINKER_HOOK)
        if (!source.isFile) {
            Logger.warning(TAG, "APK 里没有 $LINKER_HOOK，自定义驱动可能加载失败")
            return
        }
        runCatching { source.copyTo(dest, overwrite = true) }
            .onFailure { Logger.warning(TAG, "复制 $LINKER_HOOK 失败：${it.message}") }
    }

    private fun extractZip(archive: File, targetDir: File) {
        val targetPath = targetDir.canonicalPath + File.separator
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetPath)) {
                    error("压缩包内含有非法路径：${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { output -> zip.copyTo(output) }
                }
                zip.closeEntry()
            }
        }
    }

    private fun copyTree(source: File, target: File) {
        if (source.isDirectory) {
            target.mkdirs()
            source.listFiles()?.forEach { child -> copyTree(child, File(target, child.name)) }
        } else {
            target.parentFile?.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }

    private fun sanitize(name: String): String {
        val cleaned = name.map { ch ->
            if (ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-') ch else '_'
        }.joinToString("").trim('.', ' ', '_')
        return cleaned.take(48).ifBlank { "driver" }
    }

    private fun uniqueDirName(base: String): String {
        val root = rootDir() ?: return base
        var name = base
        var index = 2
        while (File(root, name).exists()) {
            name = "${base}_$index"
            index++
        }
        return name
    }
}
