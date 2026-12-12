/*
 * ZPCL Launcher —— Zalith Launcher 2 的修改版（非官方）。
 * 上游版权：Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 * 本文件为新增文件（2026 年）；修改声明与名称/标识的处理见仓库根目录 NOTICE.md。
 *
 * 本程序为自由软件：你可以依据 GNU 通用公共许可证第 3 版（或更高版本）重新发布
 * 和/或修改它。分发时请保留本声明、上游版权与 LICENSE。
 */

package com.zalith.pcl.game.version.mod.compat

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.zalith.pcl.utils.logging.Logger
import java.io.File
import java.util.zip.ZipFile

private const val TAG = "ModVersionCompat"

/**
 * 判断一个本地 Mod 是否与当前 Minecraft 版本对得上。
 *
 * 数据来源就是 jar 自己声明的依赖区间 —— 不同加载器写法完全不同：
 *
 * | 加载器 | 文件 | 声明位置 |
 * |---|---|---|
 * | Fabric | `fabric.mod.json` | `depends.minecraft`（字符串或数组，数组是「同时满足」） |
 * | Quilt | `quilt.mod.json` | `quilt_loader.depends[]` 里 `id == "minecraft"` 的 `versions` |
 * | Forge / NeoForge | `META-INF/mods.toml`、`META-INF/neoforge.mods.toml` | `[[dependencies.x]]` 里 `modId="minecraft"` 的 `versionRange` |
 * | LiteLoader | `litemod.json` | `mcversion`（精确版本） |
 *
 * 判定原则：**只有能确定不兼容才报**。解析不出来、区间写法看不懂、版本号带快照后缀，
 * 一律返回 null（当作未知）。宁可漏报，也不要给用户一堆红字 —— 误报会让人不敢动列表。
 */
object ModVersionCompat {

    /** 读到的原始区间文本，给调试版展示用 */
    private val rawCache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean =
            size > 512
    }

    /** 结果缓存；key 带大小与修改时间，文件被替换后自然失效 */
    private val cache = object : LinkedHashMap<String, String?>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>): Boolean =
            size > 512
    }

    /**
     * @return 不兼容的原因（用于界面提示）；兼容或无法判断时返回 null
     */
    fun check(modFile: File, mcVersion: String): String? {
        val target = parseVersion(mcVersion) ?: return null
        val key = "${modFile.absolutePath}|${modFile.length()}|${modFile.lastModified()}|$mcVersion"
        synchronized(cache) { cache[key]?.let { return it } }

        val constraint = runCatching { readConstraint(modFile) }
            .onFailure { Logger.warning(TAG, "读取 Mod 版本约束失败：${modFile.name}", it) }
            .getOrNull()
        synchronized(rawCache) {
            rawCache["${modFile.absolutePath}|${modFile.length()}|${modFile.lastModified()}"] =
                constraint?.raw ?: ""
        }

        val reason = if (constraint == null || constraint.isUnknown()) {
            null
        } else {
            val ok = runCatching { constraint.matches(target) }.getOrDefault(true)
            if (ok) null else "声明支持 ${constraint.raw}，当前是 $mcVersion"
        }
        synchronized(cache) { cache[key] = reason }
        return reason
    }

    /**
     * 只做「区间 + 版本号」的判定，不碰文件 —— 给单元测试用，也方便排查某个写法为什么判错。
     * @return true 兼容 / false 不兼容 / null 判断不了
     */
    internal fun evaluate(constraintText: String, mcVersion: String): Boolean? {
        val target = parseVersion(mcVersion) ?: return null
        val constraint = Constraint(listOf(constraintText), constraintText)
        if (constraint.isUnknown()) return null
        return constraint.matches(target)
    }

    /**
     * 调试版用：这个 jar 到底声明了什么区间？`null` 表示没读到任何声明。
     * 不做判定，纯粹把中间结果露出来 —— 排「该红没红」时先看这里。
     */
    fun describe(modFile: File): String? {
        val key = "${modFile.absolutePath}|${modFile.length()}|${modFile.lastModified()}"
        synchronized(rawCache) { rawCache[key] }?.let { return it.ifEmpty { null } }
        val raw = runCatching { readConstraint(modFile)?.raw }.getOrNull()
        synchronized(rawCache) { rawCache[key] = raw ?: "" }
        return raw
    }

    /** 清缓存（列表整批刷新时用不到，留着给「装完新模组」之类的场景） */
    fun invalidate() {
        synchronized(cache) { cache.clear() }
    }

    // ---------------------------------------------------------------- 读取声明

    /**
     * 文件名里的 MC 标记：`Sodium-0.6.9+mc1.21.1.jar`、`xxx-mc1.20.1-forge.jar` 这类。
     * 不少模组（尤其 Sodium / Iris 这种）把支持版本只写在文件名里，
     * `fabric.mod.json` 里反而不写 `depends.minecraft` —— 只读元数据会「什么都读不到」。
     */
    private fun filenameConstraint(jar: File): Constraint? {
        val m = Regex("""(?i)mc[\s_-]?(\d+\.\d+(?:\.\d+)?)""").find(jar.name) ?: return null
        val version = m.groupValues[1]
        return Constraint(listOf(version), "文件名 mc$version")
    }

    private fun readConstraint(jar: File): Constraint? {
        if (!jar.isFile) return null
        val fromMeta = readMetadataConstraint(jar)
        return fromMeta ?: filenameConstraint(jar)
    }

    

    private fun readMetadataConstraint(jar: File): Constraint? {
        ZipFile(jar).use { zip ->
            zip.getEntry("fabric.mod.json")?.let { entry ->
                val json = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                return fabricConstraint(json)
            }
            zip.getEntry("quilt.mod.json")?.let { entry ->
                val json = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                return quiltConstraint(json)
            }
            // NeoForge 1.21 起把文件改名了，两个都看
            for (name in arrayOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml")) {
                zip.getEntry(name)?.let { entry ->
                    val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    tomlConstraint(text)?.let { return it }
                }
            }
            zip.getEntry("litemod.json")?.let { entry ->
                val json = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                val mc = JsonParser.parseString(json).asJsonObject
                    .get("mcversion")?.asString?.trim()
                if (!mc.isNullOrEmpty()) return Constraint(listOf(mc), mc)
            }
        }
        return null
    }

    private fun fabricConstraint(json: String): Constraint? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        val depends = root.getAsJsonObject("depends") ?: return null
        val mc = depends.get("minecraft") ?: return null
        val terms = mutableListOf<String>()
        when {
            mc.isJsonPrimitive -> terms += mc.asString
            mc.isJsonArray -> (mc as JsonArray).forEach { terms += it.asString }
        }
        terms.removeAll { it.isBlank() }
        if (terms.isEmpty()) return null
        return Constraint(terms, terms.joinToString(" "))
    }

    private fun quiltConstraint(json: String): Constraint? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        val loader = root.getAsJsonObject("quilt_loader") ?: root
        val depends = loader.getAsJsonArray("depends") ?: return null
        for (element in depends) {
            val obj = element as? JsonObject ?: continue
            if (obj.get("id")?.asString != "minecraft") continue
            val versions = obj.get("versions") ?: return null
            val terms = mutableListOf<String>()
            when {
                versions.isJsonPrimitive -> terms += versions.asString
                versions.isJsonArray -> (versions as JsonArray).forEach { terms += it.asString }
            }
            terms.removeAll { it.isBlank() }
            if (terms.isEmpty()) return null
            return Constraint(terms, terms.joinToString(" "))
        }
        return null
    }

    /** 只认 `[[dependencies.*]]` 里 `modId = "minecraft"` 的块 —— 别的依赖与我们无关 */
    private fun tomlConstraint(text: String): Constraint? {
        var inBlock = false
        var modId: String? = null
        var range: String? = null

        fun flush(): Constraint? {
            if (modId == "minecraft" && !range.isNullOrBlank()) {
                return Constraint(listOf(range!!), range!!)
            }
            return null
        }

        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.startsWith("[[dependencies")) {
                flush()?.let { return it }
                inBlock = true
                modId = null
                range = null
                continue
            }
            if (line.startsWith("[[")) {
                flush()?.let { return it }
                inBlock = false
                continue
            }
            if (!inBlock) continue
            val key = line.substringBefore('=', "").trim()
            val value = line.substringAfter('=', "").trim().trim('"')
            when (key) {
                "modId" -> modId = value
                "versionRange" -> range = value
            }
        }
        return flush()
    }

    // ---------------------------------------------------------------- 区间匹配

    /**
     * 一组条件（数组里多个字符串表示同时满足）。
     * 每个字符串可能是 Maven 区间 `[1.20,1.21)`，也可能是 Fabric 的 `>=1.20 <1.21`、
     * `~1.20`、`^1.20`、`1.20.x`。
     */
    private class Constraint(val terms: List<String>, val raw: String) {
        fun isUnknown(): Boolean = terms.isEmpty() || terms.any { it == "*" || it.contains('$') }

        fun matches(version: IntVersion): Boolean = terms.all { matchTerm(it, version) }
    }

    private fun matchTerm(term: String, v: IntVersion): Boolean {
        val t = term.trim()
        if (t.isEmpty() || t == "*") return true
        // Maven 风格：[1.20,1.21) / [1.20.1] / [1.20,)
        if (t.startsWith("[") || t.startsWith("(")) return matchMaven(t, v)
        // 复合条件用空格分隔
        if (t.contains(' ')) return t.split(' ').filter { it.isNotBlank() }.all { matchTerm(it, v) }
        return when {
            t.startsWith(">=") -> cmp(v, t.drop(2)) >= 0
            t.startsWith("<=") -> cmp(v, t.drop(2)) <= 0
            t.startsWith(">") -> cmp(v, t.drop(1)) > 0
            t.startsWith("<") -> cmp(v, t.drop(1)) < 0
            t.startsWith("=") -> cmp(v, t.drop(1)) == 0
            // `~1.20` / `^1.20` 按「大版本内的任意小版本」理解，避免 1.20.1 被 1.20 判死
            t.startsWith("~") || t.startsWith("^") -> {
                val base = parseVersion(t.drop(1)) ?: return true
                v.major == base.major && v.minor == base.minor
            }
            // `1.20.x` / `1.20.*`：前缀匹配
            t.endsWith(".x") || t.endsWith(".*") -> {
                val base = parseVersion(t.dropLast(2)) ?: return true
                v.major == base.major && v.minor == base.minor
            }
            else -> {
                // 裸版本号：`1.20` 当「1.20 这一系」，其余按精确比较
                val base = parseVersion(t) ?: return true
                if (base.patch == null) {
                    v.major == base.major && v.minor == base.minor
                } else {
                    v == base
                }
            }
        }
    }

    private fun matchMaven(range: String, v: IntVersion): Boolean {
        val body = range.removePrefix("[").removePrefix("(").removeSuffix("]").removeSuffix(")")
        val lowerInclusive = range.startsWith("[")
        val upperInclusive = range.endsWith("]")
        val parts = body.split(',')
        if (parts.size == 1) {
            // [1.20.1] 精确；单元素带圆括号时按前缀理解
            val one = parseVersion(parts[0]) ?: return true
            return if (lowerInclusive && upperInclusive) v == one else v.major == one.major && v.minor == one.minor
        }
        val low = parts[0].trim()
        val high = parts.getOrNull(1)?.trim().orEmpty()
        if (low.isNotEmpty()) {
            val c = cmp(v, low)
            if (c < 0 || (c == 0 && !lowerInclusive)) return false
        }
        if (high.isNotEmpty()) {
            val c = cmp(v, high)
            if (c > 0 || (c == 0 && !upperInclusive)) return false
        }
        return true
    }

    private fun cmp(v: IntVersion, other: String): Int {
        val o = parseVersion(other) ?: return 0
        return v.compareTo(o)
    }

    // ---------------------------------------------------------------- 版本号

    /** `1.21.1` / `1.20` / `1.21.1-rc1` 都取前三段数字，取不到返回 null */
    private fun parseVersion(text: String): IntVersion? {
        val m = Regex("""(\d+)\.(\d+)(?:\.(\d+))?""").find(text) ?: return null
        return IntVersion(
            major = m.groupValues[1].toInt(),
            minor = m.groupValues[2].toInt(),
            patch = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt(),
        )
    }

    private data class IntVersion(val major: Int, val minor: Int, val patch: Int?) :
        Comparable<IntVersion> {
        override fun compareTo(other: IntVersion): Int {
            if (major != other.major) return major - other.major
            if (minor != other.minor) return minor - other.minor
            return (patch ?: 0) - (other.patch ?: 0)
        }
    }
}
