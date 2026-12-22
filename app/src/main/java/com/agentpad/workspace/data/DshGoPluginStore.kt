package com.agentpad.workspace.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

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
    )

    data class Contribution(
        val slot: String,
        val view: String,
        val label: String,
    )

    private const val PREFS = "dshgo_plugins"
    private const val KEY_INSTALLED = "installed"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_CONFIG = "config_"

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

    /** 读取全部官方市场插件（assets/dshgo/market 目录内的 .json）。 */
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
        return out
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
        if (installed) s.add(name) else s.remove(name)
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
}
