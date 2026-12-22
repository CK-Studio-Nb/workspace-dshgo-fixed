package com.agentpad.workspace.data.skills

import android.content.Context
import org.json.JSONObject

/**
 * App 侧的强制技能路由（v6 · 2026-12-20）。
 *
 * 为什么需要它：
 *   系统提示里早就写了「落入某技能描述就必须先 use_skill」，工具描述里也写了 MUST，
 *   常驻总控也每轮注入 —— 但模型依然会不调工具、直接凭记忆作答。
 *   只要「调不调」这个决定权在模型手里，就永远会有漏。
 *
 * 这里的做法是把决定权收回 App：
 *   manifest.json 里带一张 `routes` 表（关键词 → 技能名），每轮把用户输入拿去匹配，
 *   命中哪个域，就把该域技能正文**直接挂进本轮**，不等模型点菜。
 *
 * v6 修掉的问题（原实现拿不到任何路由，整条链路静默失效）：
 *   1. 原实现只读 `"skills"` 键，而本工程 manifest 的技能数组在 `"items"` 键下
 *      → 永远解析出空列表。现在两个键都读，`items` 优先。
 *   2. 原实现只在条目自身找 routes；现在同时支持顶层 `"routes"` 表（全局路由），
 *      以及 `"router"."routes"` —— 便于把多域路由集中维护在主控条目上。
 *   3. 关键词匹配从「子串 contains」升级为「归一化后匹配」：全角转半角、大小写无关、
 *      ASCII 关键词走词边界（避免 `ace` 命中 `place`、`tp` 命中 `output`）、
 *      中文关键词允许两侧带修饰词。
 *
 * 数据格式（manifest.json）：
 *   "items": [ { "id":"x-ops", "routes":[ {"id":"cheat","keywords":["外挂","透视"],"skills":["game-cheat"]} ] } ]
 *   或顶层：  "routes": [ ... ]
 */
object SkillRoutes {

    data class Route(val id: String, val keywords: List<String>, val skills: List<String>)

    @Volatile
    private var cached: List<Route>? = null

    /** ASCII 关键词编译成词边界正则；中文关键词直接子串。 */
    private class Compiled(val raw: String, val regex: Regex?)

    private val compiledCache = HashMap<String, Compiled>()

    fun load(context: Context): List<Route> {
        cached?.let { return it }
        val parsed = runCatching {
            val raw = context.assets.open("builtin_skills/manifest.json")
                .bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val out = ArrayList<Route>()

            fun readRoutes(arr: org.json.JSONArray?) {
                if (arr == null) return
                for (j in 0 until arr.length()) {
                    val r = arr.optJSONObject(j) ?: continue
                    val kws = r.optJSONArray("keywords") ?: continue
                    val sks = r.optJSONArray("skills") ?: continue
                    val keywords = (0 until kws.length())
                        .map { kws.optString(it).trim() }
                        .filter { it.isNotBlank() }
                    val skills = (0 until sks.length())
                        .map { sks.optString(it).trim() }
                        .filter { it.isNotBlank() }
                    if (keywords.isEmpty() || skills.isEmpty()) continue
                    out.add(Route(r.optString("id"), keywords, skills))
                }
            }

            // 1) 顶层 routes
            readRoutes(root.optJSONArray("routes"))
            // 2) router.routes
            readRoutes(root.optJSONObject("router")?.optJSONArray("routes"))
            // 3) 每个技能条目自带的 routes —— items 优先，兼容旧版 skills 键
            val arr = root.optJSONArray("items") ?: root.optJSONArray("skills")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    readRoutes(entry.optJSONArray("routes"))
                }
            }
            out
        }.getOrDefault(emptyList())
        cached = parsed
        return parsed
    }

    /** 清缓存：技能/manifest 更新后由设置页调用，避免旧路由常驻内存。 */
    fun invalidate() {
        cached = null
        synchronized(compiledCache) { compiledCache.clear() }
    }

    /**
     * 输入 → 应当直接挂载的技能名（按 routes 表顺序，去重）。
     * 匹配规则：归一化（全角→半角、小写）后，
     *   中文关键词按子串；纯 ASCII 关键词按词边界，防止误命中。
     */
    fun match(context: Context, input: String): List<String> {
        if (input.isBlank()) return emptyList()
        val lower = normalize(input)
        return load(context)
            .filter { route -> route.keywords.any { kw -> hit(lower, kw) } }
            .flatMap { it.skills }
            .distinct()
    }

    private fun hit(haystack: String, keyword: String): Boolean {
        val k = normalize(keyword).trim()
        if (k.isEmpty()) return false
        val ascii = k.all { it.code < 128 }
        if (!ascii) return haystack.contains(k)
        val compiled = synchronized(compiledCache) {
            compiledCache.getOrPut(k) {
                Compiled(
                    raw = k,
                    regex = Regex("(?<![a-z0-9_])" + Regex.escape(k) + "(?![a-z0-9_])"),
                )
            }
        }
        return compiled.regex?.containsMatchIn(haystack) ?: haystack.contains(k)
    }

    /** 全角→半角、去 BOM、小写。 */
    private fun normalize(s: String): String = buildString(s.length) {
        for (ch in s) {
            when {
                ch.code in 0xFF01..0xFF5E -> append((ch.code - 0xFEE0).toChar())
                ch == '\u3000' -> append(' ')
                ch == '\uFEFF' -> Unit
                else -> append(ch)
            }
        }
    }.lowercase()
}
