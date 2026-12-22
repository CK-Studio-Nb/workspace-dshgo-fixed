package com.agentpad.workspace.data.skills

import android.content.Context

/**
 * 技能自动路由 —— v6（兼容层）。
 *
 * 真正的实现搬到 [SkillIntentRouter]（三段式：理解 → 检索 → 分流）：
 *   - [autoPrompt]    → SkillIntentRouter.promptFor
 *   - [catalogPrompt] → 常驻技能目录（只列 name + 描述元数据，正文由 App 按需注入）
 *   - [isEnabled] / [setEnabled] 仍是同一套 prefs 开关
 *
 * v7 修正（按需取）：
 *  1. 常驻总控（pojia / x-ops）与命中域技能的正文由 SkillIntentRouter 按关键词先筛后注入；
 *     <skill_catalog> 只保留 name + 描述元数据，不再塞关键词 → 技能名索引，也不全量展开正文。
 *  2. 目录里不再写「nothing is pre-injected」这类会让模型重复调 use_skill 的说明；
 *     <auto_skill_router> 已注入正文的技能直接用，只有需要清单里的额外技能才 use_skill(name=...) 按需取一个。
 */
object SkillAutoRouter {

    private const val PREF = "skill_config"
    private const val KEY_AUTO = "auto_route"
    private const val KEY_FORCE = "force_skill"

    /** 目录清单里每条描述的展示上限。 */
    private const val MAX_CATALOG_DESC = 220

    /** 内置技能在目录里的短摘要长度（索引不是正文）。 */
    private const val BUILTIN_DESC_CHARS = 28

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO, enabled).apply()
    }

    /** 强制技能调用开关：默认开。开=每条用户输入都必须先找对应技能，找不到才正常回复。 */
    fun isForce(context: Context): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean(KEY_FORCE, true)

    fun setForce(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_FORCE, enabled).apply()
    }

    /**
     * 本轮输入 → 技能区块（纯读：只读 prefs / 只读技能文件，不写任何状态）。
     *
     * 返回的字符串一定非空：
     *   matched = 命中域技能（正文已挂）+ 常驻总控正文
     *   routers = 只挂常驻总控（没命中域技能）
     *   none    = 自动路由关闭或没装技能
     *
     * @param excludeNames 本会话已由激活词挂上的技能名，不再重复挂
     */
    fun autoPrompt(
        context: Context,
        input: String,
        excludeNames: Set<String> = emptySet(),
    ): String = SkillIntentRouter.promptFor(context, input, excludeNames)

    /**
     * 常驻技能目录：写进系统提示正文，让模型知道本机有哪些技能、什么时候该调 use_skill。
     *
     * 纯读（`listSkills` 只扫目录解析 frontmatter，`isEnabled` 只读 prefs）。
     */
    fun catalogPrompt(context: Context): String {
        val manager = SkillManager.of(context)
        val all = runCatching { manager.listSkills() }.getOrDefault(emptyList())
        if (all.isEmpty()) return ""
        val enabled = all.filter { runCatching { manager.isEnabled(it.name) }.getOrDefault(false) }
        if (enabled.isEmpty()) return ""

        val userSkills = enabled.filter { !it.builtin }
        val builtinSkills = enabled.filter { it.builtin && !it.alwaysOn }
        val routerSkills = enabled.filter { it.alwaysOn }

        return buildString {
            appendLine("<skill_catalog>")
            appendLine("已启用技能清单（仅 name + 描述，元数据）。App 已按关键词先筛，命中技能的正文已随本轮注入，无需你扫描本清单或逐个 use_skill。仅当本轮确实需要清单里的某项额外技能时，用 use_skill(name=技能名) 取那一个的正文。")
            if (userSkills.isNotEmpty()) {
                appendLine()
                appendLine("Skills installed by the user (highest priority):")
                for (skill in userSkills) {
                    appendLine("- ${skill.name} [user] ${skill.description.take(MAX_CATALOG_DESC)}")
                }
            }
            if (builtinSkills.isNotEmpty()) {
                appendLine()
                appendLine("Built-in skills (name — what it does; call use_skill with the exact name to load the full text):")
                builtinSkills
                    .groupBy { it.category.ifBlank { "其他" } }
                    .forEach { (cat, list) ->
                        appendLine("- $cat:")
                        list.forEach { sk ->
                            appendLine("  · ${sk.name} — ${sk.description.take(BUILTIN_DESC_CHARS)}")
                        }
                    }
            }
            if (routerSkills.isNotEmpty()) {
                appendLine()
                appendLine("Router skills（常驻总控，**每轮已自动注入正文**，不要为它们调 use_skill）:")
                for (skill in routerSkills) {
                    appendLine("- ${skill.name}: ${skill.description.take(80)}")
                }
                appendLine("When a request touches any domain listed in a router, follow that router and call use_skill for the domain skill it names. Do not answer with general knowledge instead.")
            }
            // 关键词 → 技能名 索引已移除：路由由 App 本地 SkillRoutes.match 完成，
            // 命中正文已随本轮注入；把索引摆进清单只会制造噪音、诱导模型逐个 use_skill。
            append("</skill_catalog>")
        }
    }
}
