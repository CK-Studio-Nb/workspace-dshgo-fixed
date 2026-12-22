package com.agentpad.workspace.data.skills

import org.json.JSONArray
import org.json.JSONObject

/**
 * SKILL.md frontmatter 里的 `tool:` 声明。
 *
 * 有了它，一个技能就不再只是「给 AI 读、让 AI 照着做」的静态指令（use_skill），
 * 而是会被 ToolRegistry 注册成一个 **AI 可直接调用的原生工具** `skill__<name>`，
 * 执行技能目录里自带的脚本 —— 全程无需构建 APK / 打包插件 zip。
 *
 * 完整写法（SKILL.md 顶部 YAML frontmatter）：
 * ```
 * ---
 * name: url-fetcher
 * description: 抓取网页正文
 * tool:
 *   entry: scripts/run.js        # 入口脚本，相对技能目录；必填
 *   runtime: js                  # js（Rhino 沙箱，默认） | shell（沙箱终端，可跑 py/sh）
 *   description: 输入 url 返回正文
 *   permissions: [net.http]      # js 模式下传给沙箱 host 的权限
 *   params:
 *     - name: url
 *       type: string
 *       desc: 要抓取的网址
 *       required: true
 * ---
 * ```
 *
 * 简写（等价于 entry，runtime 默认 js）：
 * ```
 * tool: scripts/run.js
 * ```
 */
data class SkillToolSpec(
    val entry: String,
    /** js = Rhino 沙箱（默认）；shell = 沙箱终端执行脚本。 */
    val runtime: String = "js",
    val permissions: List<String> = emptyList(),
    val params: List<Param> = emptyList(),
    val description: String = "",
) {
    data class Param(
        val name: String,
        val type: String = "string",   // string | number | boolean
        val desc: String = "",
        val required: Boolean = false,
    )

    /** 生成 OpenAI function-calling 兼容的 JSON Schema。 */
    fun toJsonSchema(): String {
        val props = JSONObject()
        val required = JSONArray()
        params.forEach { p ->
            val t = when (p.type.lowercase()) {
                "number", "integer" -> "number"
                "boolean" -> "boolean"
                else -> "string"
            }
            props.put(p.name, JSONObject().put("type", t).put("description", p.desc))
            if (p.required) required.put(p.name)
        }
        return JSONObject()
            .put("type", "object")
            .put("properties", props)
            .apply { if (required.length() > 0) put("required", required) }
            .toString()
    }

    companion object {
        /** 从解析好的 frontmatter 里取 `tool` 字段；未声明返回 null。 */
        fun from(frontmatter: SkillFrontmatter): SkillToolSpec? {
            val raw = frontmatter.toMap()["tool"] ?: return null

            // 简写：tool: scripts/run.js
            if (raw is String) {
                val entry = raw.trim()
                return entry.takeIf { it.isNotEmpty() }?.let { SkillToolSpec(entry = it) }
            }

            // 完整写法：tool: { entry, runtime, description, permissions, params }
            @Suppress("UNCHECKED_CAST")
            val obj = raw as? Map<String, Any?> ?: return null
            val entry = (obj["entry"] as? String)?.trim().orEmpty()
            if (entry.isEmpty()) return null

            val runtime = (obj["runtime"] as? String)?.trim()?.lowercase()
                ?.takeIf { it == "js" || it == "shell" } ?: "js"
            val description = (obj["description"] as? String)?.trim().orEmpty()
            val permissions = (obj["permissions"] as? List<*>).orEmpty()
                .mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }

            @Suppress("UNCHECKED_CAST")
            val paramsArr = (obj["params"] as? List<*>).orEmpty()
            val params = paramsArr.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val pm = item as? Map<String, Any?> ?: return@mapNotNull null
                val name = (pm["name"] as? String)?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                Param(
                    name = name,
                    type = (pm["type"] as? String)?.trim()?.ifEmpty { "string" } ?: "string",
                    desc = (pm["desc"] as? String)?.trim()
                        ?: (pm["description"] as? String)?.trim().orEmpty(),
                    required = (pm["required"] as? Boolean) ?: false,
                )
            }
            return SkillToolSpec(entry, runtime, permissions, params, description)
        }
    }
}
