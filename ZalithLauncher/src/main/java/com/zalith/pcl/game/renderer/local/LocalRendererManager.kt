/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起新增；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.game.renderer.local

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import com.google.gson.Gson
import com.zalith.pcl.game.renderer.Renderers
import com.zalith.pcl.path.PathManager
import com.zalith.pcl.ui.pcl2.pages.pclDisplayName
import com.zalith.pcl.utils.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

private const val TAG = "LocalRendererManager"
private const val META_FILE = "renderer.json"

/**
 * 本地渲染器（从文件导入）的存放与注册。
 *
 * 目录结构：
 * ```
 * files/local_renderers/<导入名>/
 *     renderer.json          # 显示名、GL/EGL 相对路径、rendererId、环境变量
 *     lib/arm64-v8a/libxxx.so
 * ```
 *
 * 导入入口支持 `.so`、包含 `.so` 的 `.zip`、以及目录（整棵复制）。
 * 库文件落在应用私有目录，加载走 `LD_LIBRARY_PATH` 与绝对路径 dlopen，
 * 和 APK 插件渲染器是同一套路径（见 `Launcher.getLibraryPath`）。
 */
object LocalRendererManager {
    private val gson = Gson()

    /** 写入 `renderer.json` 的元数据。 */
    private data class Meta(
        val name: String? = null,
        val summary: String? = null,
        val gl: String,
        val egl: String? = null,
        val rendererId: String = "opengles3",
        val env: Map<String, String> = emptyMap(),
    )

    private fun rootDir(): File? = runCatching { PathManager.DIR_LOCAL_RENDERERS }.getOrNull()

    /** 已导入的渲染器（只读，不会做扫描缓存之外的副作用）。 */
    fun list(): List<LocalRenderer> {
        val root = rootDir() ?: return emptyList()
        if (!root.isDirectory) return emptyList()
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir -> runCatching { load(dir) }.getOrNull() }
            ?.sortedBy { it.getRendererName().lowercase() }
            .orEmpty()
    }

    /**
     * 把磁盘上已有的本地渲染器注册进 [Renderers]。
     * `Renderers.addRenderer` 会按唯一标识去重，所以重复调用是安全的。
     */
    fun registerAll() {
        list().forEach { renderer ->
            Renderers.addRenderer(renderer)
        }
    }

    /** 当前选中的渲染器如果是本地导入的，返回它的库目录（供 `LD_LIBRARY_PATH` 使用）。 */
    fun activeLibraryDir(): String? {
        val current = runCatching { Renderers.getCurrentRenderer() }.getOrNull() as? LocalRenderer
        return current?.getLibraryDir()
    }

    /** 移除一个本地渲染器：删目录并从 [Renderers] 注销。 */
    fun remove(id: String): Result<Unit> = runCatching {
        val dir = File(rootDir() ?: error("应用目录尚未初始化"), id)
        if (!dir.exists()) error("渲染器目录不存在")
        require(dir.deleteRecursively()) { "无法删除目录：${dir.absolutePath}" }
        Renderers.removeRenderer(LocalRenderer.ID_PREFIX + id)
        Unit
    }

    private fun load(dir: File): LocalRenderer? {
        val metaFile = File(dir, META_FILE)
        val meta = runCatching {
            gson.fromJson(metaFile.readText(), Meta::class.java)
        }.getOrNull() ?: return null
        if (!File(dir, meta.gl).isFile) return null
        return LocalRenderer(
            id = dir.name,
            displayName = meta.name?.takeIf { it.isNotBlank() } ?: dir.name,
            summary = meta.summary,
            glRelativePath = meta.gl,
            eglRelativePath = meta.egl,
            rendererId = meta.rendererId,
            dir = dir,
            env = meta.env,
        )
    }

    /**
     * 从 `.so` 或 `.zip` 导入渲染器。
     *
     * zip 里常见的布局是 `lib/arm64-v8a/libmobileglues.so`，也接受直接放在根目录的 `.so`。
     */
    suspend fun importFromUri(context: Context, uri: Uri): Result<LocalRenderer> =
        withContext(Dispatchers.IO) {
            runCatching {
                val displayName = pclDisplayName(context, uri)
                    ?.substringAfterLast('/')
                    ?.takeIf { it.isNotBlank() }
                    ?: "imported_renderer"
                val temp = File(context.cacheDir, "local_renderer_import").apply { mkdirs() }
                val staging = File(temp, "staging_${System.currentTimeMillis()}").apply { mkdirs() }
                try {
                    val sourceName = displayName.lowercase()
                    when {
                        sourceName.endsWith(".zip") -> {
                            val archive = File(staging, "import.zip")
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                archive.outputStream().use { output -> input.copyTo(output) }
                            } ?: error("读不到所选文件，可能是文件管理器没有授予读取权限。")
                            val extracted = File(staging, "content").apply { mkdirs() }
                            extractZip(archive, extracted)
                            archive.delete()
                            finishImport(extracted, displayName)
                        }

                        sourceName.endsWith(".so") -> {
                            val content = File(staging, "content").apply { mkdirs() }
                            val target = File(content, displayName.substringAfterLast('/'))
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                target.outputStream().use { output -> input.copyTo(output) }
                            } ?: error("读不到所选文件，可能是文件管理器没有授予读取权限。")
                            if (target.length() <= 0L) error("所选文件为空。")
                            finishImport(content, displayName)
                        }

                        else -> error("只支持 .so 文件或包含 .so 的 .zip 压缩包。")
                    }
                } finally {
                    runCatching { staging.deleteRecursively() }
                }
            }
        }

    /** 从目录导入：整棵复制后在其中找 `.so`。 */
    suspend fun importFromTree(context: Context, treeUri: Uri): Result<LocalRenderer> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tree = DocumentFile.fromTreeUri(context, treeUri)
                    ?: error("无法读取所选目录。")
                val name = tree.name?.takeIf { it.isNotBlank() } ?: "imported_renderer"
                val temp = File(context.cacheDir, "local_renderer_import").apply { mkdirs() }
                val staging = File(temp, "staging_${System.currentTimeMillis()}").apply { mkdirs() }
                try {
                    val content = File(staging, "content").apply { mkdirs() }
                    copyDocumentTree(context, tree, content)
                    finishImport(content, name)
                } finally {
                    runCatching { staging.deleteRecursively() }
                }
            }
        }

    /**
     * 把找到的库搬进正式目录并注册。
     * @param content 已解压/复制好的目录内容
     */
    private fun finishImport(content: File, displayName: String): LocalRenderer {
        val glFile = pickRendererLibrary(content)
            ?: error("没有找到可用的 .so。zip 里通常应是 lib/arm64-v8a/libmobileglues.so。")
        val glRelative = glFile.relativeTo(content).path.replace(File.separatorChar, '/')
        val eglFile = glFile.parentFile?.listFiles()
            ?.firstOrNull { it.isFile && it.name.startsWith("libEGL", ignoreCase = true) && it.extension == "so" }
        val eglRelative = eglFile?.relativeTo(content)?.path?.replace(File.separatorChar, '/')

        val baseName = glFile.name.removePrefix("lib").removeSuffix(".so")
            .ifBlank { displayName.substringBeforeLast('.') }
        val id = uniqueId(sanitize(baseName))
        val target = File(rootDir() ?: error("应用目录尚未初始化"), id)
        if (target.exists()) require(target.deleteRecursively()) { "无法覆盖同名目录" }
        target.parentFile?.mkdirs()
        if (!content.renameTo(target)) {
            copyTree(content, target)
            content.deleteRecursively()
        }

        val meta = buildMeta(displayName.substringBeforeLast('.').ifBlank { baseName }, glFile.name, eglFile?.name, glRelative, eglRelative)
        File(target, META_FILE).writeText(gson.toJson(meta))

        val renderer = load(target) ?: error("导入后读取渲染器信息失败")
        Renderers.addRenderer(renderer)
        Logger.info(TAG, "本地渲染器已导入：${renderer.getRendererName()} → ${renderer.getRendererLibrary()}")
        return renderer
    }

    private fun buildMeta(
        displayName: String,
        glName: String,
        eglName: String?,
        glRelative: String,
        eglRelative: String?,
    ): Meta {
        val lower = glName.lowercase()
        val gl4es = lower.contains("gl4es")
        val glues = lower.contains("glues") || lower.contains("mobilegl")
        val rendererId = if (gl4es) "opengles2" else "opengles3"
        val env = buildMap {
            put("LIBGL_ES", if (gl4es) "2" else "3")
            if (gl4es) {
                put("LIBGL_MIPMAP", "3")
                put("LIBGL_NOERROR", "1")
                put("LIBGL_NOINTOVLHACK", "1")
                put("LIBGL_NORMALIZE", "1")
            }
            if (glues) {
                // MobileGlues 系列：EGL 就是同一个 so，配置目录与内置渲染器保持一致
                put("LIBGL_EGL", glName)
                runCatching { PathManager.DIR_FILES_PRIVATE }.getOrNull()?.let { filesDir ->
                    put("MG_DIR_PATH", File(filesDir, "mobileglues").absolutePath)
                }
            }
        }
        return Meta(
            name = displayName,
            summary = "本地导入 · $glName",
            gl = glRelative,
            egl = eglRelative,
            rendererId = rendererId,
            env = env,
        )
    }

    /**
     * 在目录里挑一个渲染器库。
     *
     * 优先级：当前设备 ABI 目录下的 > 名字像 MobileGlues 的 > 体积大的。
     * `libEGL*.so` / `libvulkan*.so` 只作为 EGL 候选，不会被当成 GL 主库。
     */
    private fun pickRendererLibrary(content: File): File? {
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val candidates = content.walkTopDown()
            .filter { it.isFile && it.extension.equals("so", ignoreCase = true) }
            .filterNot { it.name.startsWith("libEGL", ignoreCase = true) }
            .filterNot { it.name.startsWith("libvulkan", ignoreCase = true) }
            .toList()
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull(
            compareBy<File> { file ->
                val path = file.path.lowercase()
                val name = file.name.lowercase()
                var score = 0
                if (abi.isNotEmpty() && path.contains("/$abi/")) score += 8
                if (name.contains("mobileglues") || name.contains("glues")) score += 6
                if (name.contains("mobilegl")) score += 4
                if (name.contains("gl4es")) score += 2
                score
            }.thenBy { it.length() }
        )
    }

    /** 解压 zip，拒绝目录穿越条目。 */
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

    private fun copyDocumentTree(context: Context, source: DocumentFile, targetDir: File) {
        targetDir.mkdirs()
        source.listFiles().forEach { child ->
            val name = child.name?.takeIf { it.isNotBlank() } ?: return@forEach
            if (name.contains('/') || name.contains('\\')) return@forEach
            val target = File(targetDir, name)
            if (child.isDirectory) {
                copyDocumentTree(context, child, target)
            } else if (child.isFile) {
                context.contentResolver.openInputStream(child.uri)?.use { input ->
                    target.parentFile?.mkdirs()
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: Logger.warning(TAG, "读不到目录内的文件：$name")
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
        return cleaned.take(48).ifBlank { "renderer" }
    }

    private fun uniqueId(base: String): String {
        val root = rootDir() ?: return base
        var id = base
        var index = 2
        while (File(root, id).exists()) {
            id = "${base}_$index"
            index++
        }
        return id
    }
}
