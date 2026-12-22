package com.agentpad.workspace.data.dshgo

import android.content.Context
import android.content.SharedPreferences

/**
 * 市场统计 —— 对应源码 app/lib/state/plugins/market_stats.dart 与
 * ui/plugins/market/ 下的安装量/评分/分享入口。
 *
 * 源码里市场统计从社区源拉取安装量、评分，并在本地记录分享工作。这里用
 * SharedPreferences 维护本地统计镜像：安装量、评分、分享数，供插件中心与
 * 会话内 UI 展示。
 */
object DshGoMarketStats {

    data class Stats(
        val pluginName: String,
        val installs: Int,
        val rating: Int,
        val shares: Int,
    )

    private const val PREFS = "dshgo_market_stats"
    private const val PREFIX = "stat_"   // stat_<name> = "installs|rating|shares"

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun read(c: Context, name: String): Stats {
        val raw = prefs(c).getString(PREFIX + name, "") ?: ""
        val parts = raw.split("|")
        return Stats(
            pluginName = name,
            installs = parts.getOrNull(0)?.toIntOrNull() ?: 0,
            rating = parts.getOrNull(1)?.toIntOrNull() ?: 0,
            shares = parts.getOrNull(2)?.toIntOrNull() ?: 0,
        )
    }

    private fun write(c: Context, s: Stats) {
        prefs(c).edit().putString(PREFIX + s.pluginName, "${s.installs}|${s.rating}|${s.shares}").apply()
    }

    fun stats(c: Context, name: String): Stats = read(c, name)

    fun recordInstall(c: Context, name: String) {
        val s = read(c, name)
        write(c, s.copy(installs = s.installs + 1))
    }

    fun recordUninstall(c: Context, name: String) {
        val s = read(c, name)
        write(c, s.copy(installs = (s.installs - 1).coerceAtLeast(0)))
    }

    fun rate(c: Context, name: String, stars: Int) {
        val s = read(c, name)
        write(c, s.copy(rating = stars.coerceIn(0, 5)))
    }

    fun recordShare(c: Context, name: String) {
        val s = read(c, name)
        write(c, s.copy(shares = s.shares + 1))
    }

    /** 已安装插件的统计汇总，按安装量降序。 */
    fun installedSummary(c: Context, installed: List<String>): List<Stats> =
        installed.map { stats(c, it) }.sortedByDescending { it.installs }
}
