/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件自 2026 年起新增；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.game.renderer.local

import com.zalith.pcl.game.plugin.Plugin
import com.zalith.pcl.game.renderer.RendererInterface
import java.io.File

/**
 * 用户从文件导入的渲染器。
 *
 * 与内置渲染器、APK 插件渲染器的区别只有一处：库文件不在 APK 的
 * `nativeLibraryDir`，而在应用私有目录下的导入目录里，所以所有路径都必须用绝对路径。
 *
 * 这个类同时实现 [Plugin]，是为了让 `setRendererEnv` 里的
 * `renderer is Plugin` 分支取到导入目录，拼出正确的 `SDL_EGL_LIBRARY`。
 */
class LocalRenderer(
    /** 导入目录名，也是唯一标识的一部分。 */
    val id: String,
    private val displayName: String,
    private val summary: String?,
    /** GL 库相对导入目录的路径，例如 `lib/arm64-v8a/libmobileglues.so`。 */
    private val glRelativePath: String,
    /** EGL 库相对导入目录的路径；为空表示与 GL 库同一个文件。 */
    private val eglRelativePath: String?,
    private val rendererId: String,
    val dir: File,
    private val env: Map<String, String>,
) : RendererInterface, Plugin {

    companion object {
        const val ID_PREFIX = "local:"
    }

    override fun getIdentifier(): String = id

    override fun getNativeLibPath(): String = dir.absolutePath

    override fun getRendererId(): String = rendererId

    override fun getUniqueIdentifier(): String = ID_PREFIX + id

    override fun getRendererName(): String = displayName

    override fun getRendererSummary(): String? = summary

    override fun getRendererEnv(): Lazy<Map<String, String>> = lazy { env }

    override fun getDlopenLibrary(): Lazy<List<String>> = lazy { listOf(getRendererLibrary()) }

    override fun getRendererLibrary(): String = File(dir, glRelativePath).absolutePath

    override fun getRendererEGL(): String? = (eglRelativePath ?: glRelativePath).substringAfterLast('/')

    /** 该渲染器的库所在目录，供 `LD_LIBRARY_PATH` 使用。 */
    fun getLibraryDir(): String = File(dir, glRelativePath).parentFile?.absolutePath ?: dir.absolutePath
}
