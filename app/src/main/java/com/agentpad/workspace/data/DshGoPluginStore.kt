package com.agentpad.workspace.data

import android.content.Context
import android.content.SharedPreferences
import com.agentpad.workspace.data.dshgo.DshGoContributions
import com.agentpad.workspace.data.dshgo.DshGoPluginRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * dsh-Go 插件数据层：读取 assets 内的市场索引、文档、示例，
 * 并在本地持久化「安装 / 启用 / 配置」状态。对应 dsh-Go 的
 * market -> install -> config 链路，不引入新依赖。
 */
object DshGoPluginStore {

    data class Plugin(
        val name: String,
        val version: String,
        val title: String,
        val summary: String,
        val category: String,
        val tags: List<String>,
        val keywords: List<String>,
        val screenshots: List<String>,
        val homepage: String,
        val source: String = "market",
        val permissions: List<String> = emptyList(),
        val contributes: DshGoContributions.Decl = DshGoContributions.Decl(0),
    )

    data class Contribution(
        val slot: String,
        val view: String,
        val label: String,
    )

    data class ImportResult(
        val ok: Boolean,
        val message: String,
        val plugin: Plugin? = null,
    )

    private const val PREFS = "dshgo_plugins"
    private const val KEY_INSTALLED = "installed"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_CONFIG = "config_"
    private const val CUSTOM_DIR = "dshgo_custom_plugins"
    private const val MAX_IMPORT_BYTES = 64L * 1024L * 1024L
    private const val MAX_IMPORT_ENTRIES = 2000

    /** package.json 解析缓存：目录 -> (lastModified:length, Plugin)。 */
    private var customCacheRevision = -1L
    private val customCache = HashMap<String, Pair<String, Plugin>>()

    private fun prefs(c: Context): SharedPreferences =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun localText(v: Any?, lang: String = "zh"): String {
        if (v == null) return ""
        if (v is JSONObject) {
            return v.optString(lang, v.optString("en", ""))
        }
        return v.toString()
    }

    private fun strList(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        val out = ArrayList<String>(a.length())
        for (i in 0 until a.length()) out.add(a.optString(i))
        return out
    }

    /** 读取全部官方市场插件（assets/dshgo/market 目录内的 .json）+ 本地导入插件。 */
    fun loadPlugins(c: Context): List<Plugin> {
        val out = ArrayList<Plugin>()
        val am = c.assets
        val list = try { am.list("dshgo/market") ?: emptyArray() } catch (e: Exception) { emptyArray() }
        for (f in list.sorted()) {
            if (!f.endsWith(".json")) continue
            try {
                val text = am.open("dshgo/market/$f").bufferedReader().use { it.readText() }
                val o = JSONObject(text)
                out.add(
                    Plugin(
                        name = o.optString("name"),
                        version = o.optString("version"),
                        title = localText(o.opt("title")),
                        summary = localText(o.opt("summary")),
                        category = o.optString("category", "other"),
                        tags = strList(o.optJSONArray("tags")),
                        keywords = strList(o.optJSONArray("keywords")),
                        screenshots = strList(o.optJSONArray("screenshots")),
                        homepage = o.optString("homepage"),
                    )
                )
            } catch (_: Exception) {
            }
        }
        val merged = LinkedHashMap<String, Plugin>()
        out.forEach { merged[it.name] = it }
        loadCustomPlugins(c).forEach { merged[it.name] = it }
        return merged.values.toList()
    }

    /** 读取内置文档（协议 / 设计 / 整体理解总结）。 */
    fun loadDocs(c: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val am = c.assets
        val list = try { am.list("dshgo/docs") ?: emptyArray() } catch (e: Exception) { emptyArray() }
        for (f in list.sorted()) {
            if (!f.endsWith(".md")) continue
            try {
                val text = am.open("dshgo/docs/$f").bufferedReader().use { it.readText() }
                out.add(f to text)
            } catch (_: Exception) {
            }
        }
        return out
    }

    /** 读取内置示例源码。 */
    fun loadExamples(c: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        walkAssets(c, "dshgo/examples", out)
        return out
    }

    private fun walkAssets(c: Context, path: String, out: MutableList<Pair<String, String>>) {
        val am = c.assets
        val children = try { am.list(path) ?: emptyArray() } catch (e: Exception) { emptyArray() }
        for (child in children) {
            val p = "$path/$child"
            val isDir = try { am.list(p)?.isNotEmpty() == true } catch (e: Exception) { false }
            if (isDir) {
                walkAssets(c, p, out)
            } else {
                try {
                    val text = am.open(p).bufferedReader().use { it.readText() }
                    out.add(p.removePrefix("dshgo/examples/") to text)
                } catch (_: Exception) {
                }
            }
        }
    }

    // ── 安装 / 启用状态（本地持久化） ────────────────────────────────

    private fun readSet(c: Context, key: String): Set<String> =
        prefs(c).getStringSet(key, emptySet()) ?: emptySet()

    fun isInstalled(c: Context, name: String): Boolean = name in readSet(c, KEY_INSTALLED)

    fun setInstalled(c: Context, name: String, installed: Boolean) {
        val s = readSet(c, KEY_INSTALLED).toMutableSet()
        if (installed) {
            s.add(name)
        } else {
            s.remove(name)
            setEnabled(c, name, false)
            prefs(c).edit().remove(KEY_CONFIG + name).apply()
            if (name.isNotBlank()) {
                customDirFor(c, name).takeIf { it.exists() }?.deleteRecursively()
            }
            DshGoPluginRuntime.invalidate()
        }
        prefs(c).edit().putStringSet(KEY_INSTALLED, s).apply()
    }

    fun isEnabled(c: Context, name: String): Boolean = name in readSet(c, KEY_ENABLED)

    fun setEnabled(c: Context, name: String, enabled: Boolean) {
        val s = readSet(c, KEY_ENABLED).toMutableSet()
        if (enabled) s.add(name) else s.remove(name)
        prefs(c).edit().putStringSet(KEY_ENABLED, s).apply()
    }

    fun installedCount(c: Context): Int = readSet(c, KEY_INSTALLED).size

    fun enabledPlugins(c: Context): List<String> = readSet(c, KEY_ENABLED).toList().sorted()

    fun installedPlugins(c: Context): List<String> = readSet(c, KEY_INSTALLED).toList().sorted()

    // ── 插件配置（schema 表单的本地键值） ─────────────────────────────

    fun loadConfig(c: Context, name: String): Map<String, String> {
        val raw = prefs(c).getString(KEY_CONFIG + name, "") ?: ""
        if (raw.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        try {
            val o = JSONObject(raw)
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = o.optString(k)
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun saveConfig(c: Context, name: String, cfg: Map<String, String>) {
        val o = JSONObject()
        for ((k, v) in cfg) o.put(k, v)
        prefs(c).edit().putString(KEY_CONFIG + name, o.toString()).apply()
    }

    /** 该插件在会话内的贡献点（composer 条 / 消息菜单 / 面板 / 岛 / 座位）。 */
    fun contributionsFor(p: Plugin): List<Contribution> {
        val out = ArrayList<Contribution>()
        val decl = p.contributes
        if (decl.slotIds.isNotEmpty()) {
            decl.actions.forEach {
                out.add(Contribution("composer.strip", "native", it.label.ifBlank { it.id }))
            }
            decl.messageActions.forEach {
                out.add(Contribution("message.menu", "native", it.label.ifBlank { it.id }))
            }
            decl.strips.forEach {
                out.add(Contribution("composer.strip", "strip", it.text.ifBlank { it.id }))
            }
            decl.panels.forEach {
                out.add(Contribution("chat.panel", "panel", it.title.ifBlank { it.id }))
            }
            decl.media.forEach {
                out.add(Contribution("chat.panel", "media", it.text.ifBlank { it.id }))
            }
            decl.micro.forEach {
                out.add(Contribution("chat.panel", "micro", it.text.ifBlank { it.id }))
            }
            decl.overlays.forEach {
                out.add(Contribution("settings.seat", "overlay", it.text.ifBlank { it.id }))
            }
            decl.composerTools.forEach {
                out.add(Contribution("composer.strip", "tool", it.label.ifBlank { it.id }))
            }
            decl.sessionActions.forEach {
                out.add(Contribution("session.actions", "native", it.label.ifBlank { it.id }))
            }
            decl.turnNotes.forEach {
                out.add(Contribution("turn.note", "ref", it.text.ifBlank { it.id }))
            }
            return out
        }
        if ("android" in p.tags || p.category == "tools") {
            out.add(Contribution("composer.strip", "native", "输入条插件按钮"))
            out.add(Contribution("message.menu", "native", "消息插件菜单"))
        }
        if ("image" in p.tags || "video" in p.tags || "voice" in p.tags) {
            out.add(Contribution("chat.panel", "panel", "会话原生面板"))
        }
        if ("mcp" in p.tags || "provider" in p.tags) {
            out.add(Contribution("settings.seat", "island", "设置座位 / 状态岛"))
        }
        if (out.isEmpty()) {
            out.add(Contribution("settings.seat", "webLink", "在 DSH Web 打开"))
        }
        return out
    }

    // ── 本地自定义插件包（zip -> 私有目录） ─────────────────────────────

    private fun customRoot(c: Context): File = File(c.filesDir, CUSTOM_DIR).apply { mkdirs() }

    private fun safeId(name: String): String {
        val raw = name.trim()
        if (raw.isEmpty()) return ""
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (cleaned.startsWith(".")) "p$cleaned" else cleaned
    }

    fun customDirFor(c: Context, name: String): File = File(customRoot(c), safeId(name))

    fun isCustom(c: Context, name: String): Boolean = customDirFor(c, name).isDirectory

    fun loadCustomPlugins(c: Context): List<Plugin> {
        val rev = DshGoPluginRuntime.revision
        if (customCacheRevision != rev) {
            customCache.clear()
            customCacheRevision = rev
        }
        val dirs = customRoot(c).listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val mf = File(dir, "package.json")
            if (!mf.isFile) return@mapNotNull null
            val stamp = "${mf.lastModified()}:${mf.length()}"
            val cached = customCache[dir.path]
            val parsed = if (cached?.first == stamp) {
                cached.second
            } else {
                runCatching { parseCustomManifest(JSONObject(mf.readText())) }.getOrNull()
            }
            if (parsed != null) customCache[dir.path] = stamp to parsed
            parsed
        }.sortedBy { it.title.lowercase() }
    }

    private fun parseCustomManifest(o: JSONObject): Plugin? {
        val dshGo = o.optJSONObject("dshGo")
        val dsh = o.optJSONObject("dsh")
        if (dshGo == null && dsh == null) return null

        val pkgName = o.optString("name").trim()
            .ifBlank { dshGo?.optString("id").orEmpty() }
            .ifBlank { dsh?.optString("id").orEmpty() }
            .trim()
        if (pkgName.isEmpty()) return null

        val title = dshGo?.let { localText(it.opt("title")).ifBlank { localText(it.opt("name")) } }
            .orEmpty()
            .ifBlank { dsh?.optString("name").orEmpty() }
            .ifBlank { o.optString("title") }
            .ifBlank { pkgName }
        val summary = dshGo?.let { localText(it.opt("summary")) }
            .orEmpty()
            .ifBlank { o.optString("description") }
            .ifBlank { dsh?.optString("description").orEmpty() }
            .ifBlank { "本地 dsh-Go 插件" }
        val version = dshGo?.optString("version").orEmpty()
            .ifBlank { dsh?.optString("version").orEmpty() }
            .ifBlank { o.optString("version") }
            .ifBlank { "0.0.0" }
        val category = dshGo?.optString("category").orEmpty().ifBlank { "custom" }
        val tags = buildList {
            if (dshGo != null) add("native") else add("desktop")
            add("local")
            dshGo?.optJSONArray("tags")?.let { addAll(strList(it)) }
        }.distinct()
        val keywords = dshGo?.optJSONArray("keywords")?.let { strList(it) }
            ?.ifEmpty { listOf(title, pkgName) } ?: listOf(title, pkgName)
        val screenshots = dshGo?.optJSONArray("screenshots")?.let { strList(it) } ?: emptyList()
        val homepage = dshGo?.optString("homepage").orEmpty()
            .ifBlank { o.optString("homepage") }
            .ifBlank { o.optJSONObject("repository")?.optString("url").orEmpty() }
        val permissions = permissionsOf(dsh?.opt("permissions"))
        val contributes = DshGoContributions.parseManifest(o)

        return Plugin(
            name = pkgName,
            version = version,
            title = title,
            summary = summary,
            category = category,
            tags = tags,
            keywords = keywords,
            screenshots = screenshots,
            homepage = homepage,
            source = "local",
            permissions = permissions,
            contributes = contributes,
        )
    }

    private fun permissionsOf(v: Any?): List<String> = when (v) {
        is JSONArray -> (0 until v.length()).mapNotNull { v.optString(it).ifBlank { null } }
        is String -> v.split(',', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }
        else -> emptyList()
    }

    /**
     * 从 zip 导入 dsh-Go / DSH 插件包。
     *
     * 支持两种清单：
     *  - package.json -> dshGo：原生插件协议（contributes / 视图）
     *  - package.json -> dsh：DSH 桌面插件（bundle / client / permissions）
     *
     * zip 可以带一层顶层目录；解包前先定位最短路径的 package.json，
     * 再按同一前缀安全写入应用私有目录。
     */
    fun installFromZip(c: Context, zipFile: File): ImportResult {
        if (!zipFile.isFile) return ImportResult(false, "插件包读取失败")
        val temp = File(c.cacheDir, "dshgo_import_${System.currentTimeMillis()}")
        if (temp.exists()) temp.deleteRecursively()
        try {
            ZipFile(zipFile).use { zf ->
                val entries = ArrayList<ZipEntry>()
                val en = zf.entries()
                while (en.hasMoreElements()) {
                    val e = en.nextElement()
                    if (!e.isDirectory) entries.add(e)
                }
                if (entries.size > MAX_IMPORT_ENTRIES) {
                    return ImportResult(false, "插件包文件数量超出限制")
                }
                var total = 0L
                for (e in entries) {
                    val sz = e.size
                    if (sz > 0) total += sz
                    if (total > MAX_IMPORT_BYTES) {
                        return ImportResult(false, "插件包体积超出限制")
                    }
                }
                val manifestEntry = entries
                    .filter {
                        it.name.replace('\\', '/').endsWith("package.json") &&
                            !it.name.contains("node_modules")
                    }
                    .minByOrNull { it.name.count { ch -> ch == '/' } }
                    ?: return ImportResult(false, "插件包缺少 package.json")
                val manifestText = zf.getInputStream(manifestEntry).bufferedReader().use { it.readText() }
                val manifest = runCatching { JSONObject(manifestText) }.getOrNull()
                    ?: return ImportResult(false, "package.json 格式错误")
                val plugin = parseCustomManifest(manifest)
                    ?: return ImportResult(false, "package.json 缺少 dshGo 或 dsh 清单")
                val safe = safeId(plugin.name)
                if (safe.isEmpty()) return ImportResult(false, "插件名称为空")

                val prefix = manifestEntry.name.replace('\\', '/').removeSuffix("package.json")
                temp.mkdirs()
                for (e in entries) {
                    val raw = e.name.replace('\\', '/')
                    if (!raw.startsWith(prefix)) continue
                    val rel = raw.removePrefix(prefix)
                    if (rel.isBlank()) continue
                    if (rel.startsWith("/") || rel.split('/').any { it == ".." || it == "." }) continue
                    val out = File(temp, rel)
                    if (out.canonicalPath != temp.canonicalPath &&
                        !out.canonicalPath.startsWith(temp.canonicalPath + File.separator)
                    ) {
                        continue
                    }
                    out.parentFile?.mkdirs()
                    zf.getInputStream(e).use { input -> out.outputStream().use { input.copyTo(it) } }
                }
                if (!File(temp, "package.json").isFile) {
                    return ImportResult(false, "插件包缺少根 package.json")
                }
                val dest = File(customRoot(c), safe)
                if (dest.exists()) dest.deleteRecursively()
                if (!temp.renameTo(dest)) {
                    temp.copyRecursively(dest, overwrite = true)
                }
                temp.deleteRecursively()
                DshGoPluginRuntime.invalidate()
                setInstalled(c, plugin.name, true)
                setEnabled(c, plugin.name, true)
                return ImportResult(true, "插件「${plugin.title}」已导入并启用", plugin)
            }
        } catch (e: Exception) {
            return ImportResult(false, "导入失败：${e.message ?: "未知错误"}")
        } finally {
            temp.deleteRecursively()
        }
    }
}