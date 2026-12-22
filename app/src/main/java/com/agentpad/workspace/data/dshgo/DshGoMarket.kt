package com.agentpad.workspace.data.dshgo

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 社区市场源 —— 对应源码 app/lib/state/plugins/plugin_market.dart。
 *
 * 源码里两个预设源：dshMarketPro（主索引 + 三个镜像，按序故障转移）与 dshfind；
 * 用户选择通过 SharedPreferences 的 market.community.source 持久化，索引用 ETag 缓存。
 * 本文件用 Android SharedPreferences + HttpURLConnection 实现同等语义。
 */
object DshGoMarket {

    data class Source(
        val id: String,
        val storageKey: String,
        val urls: List<String>,
    ) {
        val canonicalUrl: String get() = urls.first()
        val alternate: Source get() = if (id == "dsh-market-pro") DshGoMarket.dshfind else DshGoMarket.dshMarketPro
    }

    /** 源码 CommunityMarketSource.dshMarketPro：主索引 + fastly / cdn / 官方站三个镜像。 */
    val dshMarketPro = Source(
        id = "dsh-market-pro",
        storageKey = "dsh-market-pro",
        urls = listOf(
            "[待确认: dshMarketProIndexUrl 实际值]",
            "https://fastly.jsdelivr.net/gh/bruc3van/awesome-dsh-plugin-pro@main/data/dsh-market-index.json",
            "https://cdn.jsdelivr.net/gh/bruc3van/awesome-dsh-plugin-pro@main/data/dsh-market-index.json",
            "https://bruc3van.com/dsh-plugins/index.json",
        ),
    )

    /** 源码 CommunityMarketSource.dshfind。 */
    val dshfind = Source(
        id = "dshfind",
        storageKey = "dshfind",
        urls = listOf("[待确认: dshfindIndexUrl 实际值]"),
    )

    val presets = listOf(dshMarketPro, dshfind)

    private const val PREFS = "dshgo_market"
    private const val KEY_SOURCE = "market.community.source"   // 源码 communityMarketSourceKey
    private const val KEY_INDEX = "index_"                     // index_<sourceId> = 缓存索引文本
    private const val KEY_ETAG = "etag_"                       // etag_<sourceId> = ETag

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun selected(c: Context): Source {
        val key = prefs(c).getString(KEY_SOURCE, "") ?: ""
        return presets.firstOrNull { it.storageKey == key } ?: dshMarketPro
    }

    fun select(c: Context, source: Source) {
        prefs(c).edit().putString(KEY_SOURCE, source.storageKey).apply()
    }

    /** 源码 fetchMarketFile(url, etag)：带 If-None-Match，304 时返回 null 表示缓存仍新。 */
    data class FetchResult(val text: String?, val etag: String?, val status: Int)

    fun fetch(c: Context, url: String, etag: String? = null): FetchResult {
        var conn: HttpURLConnection? = null
        try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "dsh-app")
            if (!etag.isNullOrEmpty()) conn.setRequestProperty("If-None-Match", etag)
            val status = conn.responseCode
            if (status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return FetchResult(null, etag, status)
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return FetchResult(body, conn.getHeaderField("ETag"), status)
        } catch (_: Exception) {
            return FetchResult(null, null, -1)
        } finally {
            conn?.disconnect()
        }
    }

    /** 源码 fetchMarketIndex：按 urls 顺序尝试，首个成功者写入缓存。 */
    fun refreshIndex(c: Context, source: Source): FetchResult {
        val cachedEtag = prefs(c).getString(KEY_ETAG + source.id, "") ?: ""
        for (url in source.urls) {
            if (url.startsWith("[")) continue     // 跳过未展开的常量占位
            val r = fetch(c, url, cachedEtag.ifEmpty { null })
            if (r.status == 200 && r.text != null) {
                prefs(c).edit()
                    .putString(KEY_INDEX + source.id, r.text)
                    .putString(KEY_ETAG + source.id, r.etag ?: "")
                    .apply()
                return r
            }
            if (r.status == 304) return r
        }
        return FetchResult(null, null, -1)
    }

    fun cachedIndex(c: Context, source: Source): String =
        prefs(c).getString(KEY_INDEX + source.id, "") ?: ""

    /** 解析社区索引：兼容 {plugins:[...]} 与顶层数组两种常见形态。 */
    fun parseIndex(text: String): List<JSONObject> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<JSONObject>()
        try {
            val o = JSONObject(text)
            val arr = o.optJSONArray("plugins") ?: o.optJSONArray("items") ?: JSONArray()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
        } catch (_: Exception) {
            try {
                val arr = JSONArray(text)
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(it) }
            } catch (_: Exception) {
            }
        }
        return out
    }

    data class CommunityPlugin(
        val name: String, val version: String, val title: String,
        val summary: String, val category: String, val homepage: String,
    )

    fun map(o: JSONObject): CommunityPlugin {
        fun txt(v: Any?): String = when (v) {
            is JSONObject -> v.optString("zh", v.optString("en", ""))
            else -> v?.toString() ?: ""
        }
        return CommunityPlugin(
            name = o.optString("name"),
            version = o.optString("version"),
            title = txt(o.opt("title")),
            summary = txt(o.opt("summary")),
            category = o.optString("category", "other"),
            homepage = o.optString("homepage"),
        )
    }
}
