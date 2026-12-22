package com.agentpad.workspace.data.dshgo

import android.content.Context
import android.content.SharedPreferences

/**
 * 连接器账号 —— 对应源码 app/lib/state/connector_accounts.dart 与
 * app/lib/ui/plugins/connector/ 下的账号/页面/互动组件。
 *
 * 源码里连接器是"外部服务账号"：每个 connector 有稳定 id、展示名、所需 scope、
 * 连接/断开状态。这里用 SharedPreferences 实现同构的账号注册表与连接状态，
 * 供会话内 UI 的"连接器"区块展示与切换。
 */
object DshGoConnector {

    data class Connector(
        val id: String,
        val name: String,
        val description: String,
        val glyph: String,
        val scopes: List<String>,
    )

    /** 预设连接器清单，覆盖源码常见的 IM / 存储 / 开发 / 模型服务。 */
    val PRESETS: List<Connector> = listOf(
        Connector("github", "GitHub", "代码仓库与 Issue", "GH",
            listOf("repo", "read:user")),
        Connector("gdrive", "Google Drive", "云端文档与文件", "GD",
            listOf("drive.file")),
        Connector("dropbox", "Dropbox", "云端文件同步", "DB",
            listOf("files.content.write")),
        Connector("notion", "Notion", "知识库与数据库", "NO",
            listOf("read_content", "write_content")),
        Connector("telegram", "Telegram", "消息与频道", "TG",
            listOf("send", "read")),
        Connector("wecom", "企业微信", "企业消息与通讯录", "WC",
            listOf("message", "contact")),
        Connector("feishu", "飞书", "文档与即时消息", "FS",
            listOf("im:message", "docx")),
        Connector("openai", "OpenAI", "模型 API 密钥", "AI",
            listOf("models", "chat")),
        Connector("anthropic", "Anthropic", "Claude 模型 API", "AN",
            listOf("messages")),
        Connector("custom", "自定义 MCP", "自托管 MCP 服务", "MC",
            listOf("tools", "resources")),
    )

    private const val PREFS = "dshgo_connectors"
    private const val KEY = "connected"

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isConnected(c: Context, id: String): Boolean =
        id in (prefs(c).getStringSet(KEY, emptySet()) ?: emptySet())

    fun setConnected(c: Context, id: String, connected: Boolean) {
        val s = (prefs(c).getStringSet(KEY, emptySet()) ?: emptySet()).toMutableSet()
        if (connected) s.add(id) else s.remove(id)
        prefs(c).edit().putStringSet(KEY, s).apply()
    }

    fun connectedCount(c: Context): Int = (prefs(c).getStringSet(KEY, emptySet()) ?: emptySet()).size

    fun byId(id: String): Connector? = PRESETS.firstOrNull { it.id == id }
}
