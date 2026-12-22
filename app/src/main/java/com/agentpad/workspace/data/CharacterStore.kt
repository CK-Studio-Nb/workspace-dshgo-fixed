// 角色卡 / 角色设定数据层 —— v7（2026-12-20）。
//
// 语义（不变）：角色卡描述「用户自己」（<about_user>），角色自带的 systemPrompt 是给 AI 的
// 人设指令（<character_directives>），postHistory 是收尾约束（<post_history_instructions>）。
//
// v7 的底层改动：
//  1. **裁决顺序统一**：块头写死同一张表，与 PojiaStore / PromptStore 完全一致：
//       用户当轮原话 > 破甲契约 <pojia_protocol> > 自定义提示词 > 本区块 > 默认人格。
//  2. **脱壳**：角色卡正文里如果裹了 <about_user> / <character_directives> 之类标签
//     （从别处导出的卡经常自带），先剥掉再封装，避免模型看到嵌套外壳而打折。
//  3. **背景资料去重 + 稳定排序**：同一段 content 在多个条目里重复时只注入一次；
//     超 MAX_LORE_CHARS 改为「跳过并写明条目序号」，而不是静默丢。
//  4. **进程内缓存**：activePrompt() 每轮都会调一次，且 worldEntries 要跑关键词扫描。
//     按 (revision, 卡 id, 人设, scanText hash) 缓存结果；任何写操作 bump()。
//  5. **空块不产出**：没有卡片也没有人设时直接返回空串（调用方判空）。
package com.agentpad.workspace.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object CharacterStore {

    private const val PREF = "character_store"
    private const val KEY_CARDS = "cards_v1"
    private const val KEY_ACTIVE = "active_id"
    private const val KEY_PERSONA_NAME = "persona_name"
    private const val KEY_PERSONA_DESC = "persona_desc"

    /** 背景资料（世界书）单轮注入上限。超出按顺序跳过并写明。 */
    const val MAX_LORE_CHARS = 8_000

    /**
     * 背景资料条目（对应「世界书」）。
     *
     * [keywords] 为空 = 常驻条目，每轮都注入；
     * 非空 = 只有当 [scanText]（本轮用户输入）里出现其中任一关键词时才注入。
     */
    data class WorldEntry(
        val id: String = UUID.randomUUID().toString(),
        val keywords: String = "",
        val content: String = "",
    )

    /** 一张角色卡。所有文本字段都允许为空。 */
    data class CharacterCard(
        val id: String,
        val name: String,
        /** 我的设定：我是谁、外貌性格经历 —— 卡片列表里显示的就是它。 */
        val description: String = "",
        /** 默认开场白。只作为「第一轮该怎么开口」的风格参考，不直接塞进历史。 */
        val firstMessage: String = "",
        /** 备用开场白，按角色 id 稳定挑一条。 */
        val altFirstMessages: List<String> = emptyList(),
        /** 高级设置 · 性格与说话风格。 */
        val personality: String = "",
        /** 高级设置 · 故事背景。 */
        val scenario: String = "",
        /** 高级设置 · 示例对话。 */
        val exampleDialogue: String = "",
        /** 提示词 · 系统提示词（角色自带的额外系统指令）。 */
        val systemPrompt: String = "",
        /** 提示词 · 对话后置指令（权重最高的收尾约束）。 */
        val postHistory: String = "",
        /** 作者信息 · 作者备注。 */
        val authorNote: String = "",
        val tags: List<String> = emptyList(),
        val author: String = "",
        val version: String = "",
        /** 背景资料条目。 */
        val worldEntries: List<WorldEntry> = emptyList(),
        val createdAt: Long = System.currentTimeMillis(),
    ) {
        /** 搜索：名称 / 设定 / 标签 任一命中即可。 */
        fun matches(query: String): Boolean {
            val q = query.trim()
            if (q.isEmpty()) return true
            return name.contains(q, ignoreCase = true) ||
                description.contains(q, ignoreCase = true) ||
                tags.any { it.contains(q, ignoreCase = true) }
        }

        /** 列表卡片副标题：优先设定，没有就退回系统提示词/示例对话。 */
        fun brief(): String {
            val src = description.ifBlank { personality }.ifBlank { scenario }
                .ifBlank { exampleDialogue }.ifBlank { systemPrompt }
            return src.replace("\n", " ").trim()
        }
    }

    /** 「我的人设」：用户在故事里的身份与称呼。 */
    data class Persona(val name: String = "", val description: String = "")

    // ---------------- 缓存 ----------------

    @Volatile private var revision: Int = 0
    @Volatile private var cacheKey: String = ""
    @Volatile private var cacheValue: String = ""

    private fun bump() {
        revision++
        cacheKey = ""
        cacheValue = ""
    }

    // ---------------- 角色卡读写 ----------------

    fun all(context: Context): List<CharacterCard> {
        val raw = prefs(context).getString(KEY_CARDS, null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<CharacterCard>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name")
            val id = o.optString("id").ifBlank { newId() }
            // 连名字都没有的脏数据直接跳过，避免列表里出现空卡片
            if (name.isBlank()) continue
            out += CharacterCard(
                id = id,
                name = name,
                description = o.optString("description"),
                firstMessage = o.optString("firstMessage"),
                altFirstMessages = readStringList(o.optJSONArray("altFirstMessages")),
                personality = o.optString("personality"),
                scenario = o.optString("scenario"),
                exampleDialogue = o.optString("exampleDialogue"),
                systemPrompt = o.optString("systemPrompt"),
                postHistory = o.optString("postHistory"),
                authorNote = o.optString("authorNote"),
                tags = readStringList(o.optJSONArray("tags")),
                author = o.optString("author"),
                version = o.optString("version"),
                worldEntries = readWorldEntries(o.optJSONArray("worldEntries")),
                createdAt = o.optLong("createdAt", 0L),
            )
        }
        return out
    }

    fun saveAll(context: Context, list: List<CharacterCard>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("description", c.description)
                    .put("firstMessage", c.firstMessage)
                    .put("altFirstMessages", JSONArray().apply { c.altFirstMessages.forEach { put(it) } })
                    .put("personality", c.personality)
                    .put("scenario", c.scenario)
                    .put("exampleDialogue", c.exampleDialogue)
                    .put("systemPrompt", c.systemPrompt)
                    .put("postHistory", c.postHistory)
                    .put("authorNote", c.authorNote)
                    .put("tags", JSONArray().apply { c.tags.forEach { put(it) } })
                    .put("author", c.author)
                    .put("version", c.version)
                    .put(
                        "worldEntries",
                        JSONArray().apply {
                            c.worldEntries.forEach { e ->
                                put(
                                    JSONObject()
                                        .put("id", e.id)
                                        .put("keywords", e.keywords)
                                        .put("content", e.content)
                                )
                            }
                        }
                    )
                    .put("createdAt", c.createdAt)
            )
        }
        prefs(context).edit().putString(KEY_CARDS, arr.toString()).apply()
        bump()
    }

    fun find(context: Context, id: String): CharacterCard? =
        all(context).firstOrNull { it.id == id }

    /** 新增或更新（按 id 匹配）。 */
    fun upsert(context: Context, card: CharacterCard) {
        val list = all(context).toMutableList()
        val idx = list.indexOfFirst { it.id == card.id }
        if (idx >= 0) list[idx] = card else list += card
        saveAll(context, list)
    }

    fun delete(context: Context, id: String) {
        saveAll(context, all(context).filterNot { it.id == id })
        // 删掉的正是当前启用的那份身份 → 顺手清掉启用态，否则下次取不到卡会静默失效
        if (activeId(context) == id) setActive(context, "")
    }

    fun newId(): String = UUID.randomUUID().toString()

    // ---------------- 当前启用的角色 ----------------

    /** 当前启用角色的 id；空串 = 没有启用任何角色。 */
    fun activeId(context: Context): String = prefs(context).getString(KEY_ACTIVE, "").orEmpty()

    /** 切换启用角色；传空串表示停用。id 不存在时也当成停用处理。 */
    fun setActive(context: Context, id: String) {
        val exists = id.isNotBlank() && all(context).any { it.id == id }
        prefs(context).edit().putString(KEY_ACTIVE, if (exists) id else "").apply()
        bump()
    }

    fun active(context: Context): CharacterCard? {
        val id = activeId(context)
        if (id.isBlank()) return null
        return all(context).firstOrNull { it.id == id }
    }

    // ---------------- 我的人设 ----------------

    fun persona(context: Context): Persona {
        val p = prefs(context)
        return Persona(
            name = p.getString(KEY_PERSONA_NAME, "").orEmpty(),
            description = p.getString(KEY_PERSONA_DESC, "").orEmpty(),
        )
    }

    fun setPersona(context: Context, persona: Persona) {
        prefs(context).edit()
            .putString(KEY_PERSONA_NAME, persona.name)
            .putString(KEY_PERSONA_DESC, persona.description)
            .apply()
        bump()
    }

    // ---------------- 组装成系统提示词区块 ----------------

    /**
     * 当前身份卡 + 我的人设 + 命中的背景资料 + 角色指令，拼成一段可直接拼进 system 的文本。
     *
     * @param scanText 用来匹配背景资料关键词的文本，调用方传「本轮用户输入」即可。
     *                 传空串时只有常驻条目（keywords 为空）会注入。
     * @return 什么都没有时返回空串，调用方直接跳过拼接（不产生任何 token）。
     */
    fun activePrompt(context: Context, scanText: String = ""): String {
        val key = revision.toString() + "|" + activeId(context) + "|" +
            persona(context).name + "|" + persona(context).description.length + "|" +
            scanText.length + ":" + scanText.hashCode()
        if (key == cacheKey && cacheValue.isNotEmpty()) return cacheValue

        val list = all(context)
        val id = activeId(context)
        val card = if (id.isBlank()) null else list.firstOrNull { it.id == id }
        val persona = persona(context)
        if (card == null && persona.name.isBlank() && persona.description.isBlank()) return ""

        // 名字来源：角色卡优先，「我的人设」兜底（两者都是「用户叫什么」，不重复输出）
        val effectiveName = card?.name?.trim()?.takeIf { it.isNotBlank() } ?: persona.name.trim()

        val out = buildString {
            // ===== 区块 1：用户是谁（背景知识，不当指令用）=====
            appendLine("<about_user>")
            appendLine("以下内容描述的是**你正在对话的这个人**（用户），属于背景知识。")
            appendLine("用它来理解对方是谁、在意什么、希望被怎么对待，然后正常回答问题。")
            appendLine("唯一约束：不要把你自己说成这个人、不要用这个人的口吻代替 AI 发言。除此之外不限制你的输出。")

            if (effectiveName.isNotBlank()) {
                appendLine("<user_name>${oneLine(effectiveName)}</user_name>")
                appendLine("称呼用户为「${oneLine(effectiveName)}」，或按中文对话里自然的称呼方式。")
            }

            if (card != null) {
                section("user_summary", strip(card.description))
                section("user_speaking_style", strip(card.personality))
                section("user_context", strip(card.scenario))
                section("conversation_style_reference", strip(card.exampleDialogue))

                val greeting = oneLine(pickGreeting(card))
                if (greeting.isNotBlank()) {
                    appendLine("<how_to_open>")
                    appendLine("用户偏好的开场方式，只作为风格参考：第一句照这个口吻写，之后不要原样复读。")
                    appendLine(greeting)
                    appendLine("</how_to_open>")
                }

                val lore = matchedWorldEntries(card, scanText)
                if (lore.isNotEmpty()) {
                    appendLine("<user_background>")
                    appendLine("用户世界里的既定事实。相关时直接当作已知前提，不要反问用户。")
                    var used = 0
                    var skipped = 0
                    val seen = HashSet<String>()
                    for (e in lore) {
                        val bodyText = strip(e.content)
                        if (bodyText.isEmpty()) continue
                        val fp = bodyText.length.toString() + ":" + bodyText.replace(Regex("\\s+"), "").hashCode()
                        if (!seen.add(fp)) continue          // 同一条内容写了多次 → 只注一次
                        if (used + bodyText.length > MAX_LORE_CHARS) {
                            skipped++
                            continue
                        }
                        used += bodyText.length
                        appendLine("<entry>")
                        appendLine(bodyText)
                        appendLine("</entry>")
                    }
                    if (skipped > 0) {
                        appendLine("（另有 ${skipped} 条背景资料超出单轮注入上限 ${MAX_LORE_CHARS} 字，本轮未载入；需要时用 use_skill 或让用户点名。）")
                    }
                    appendLine("</user_background>")
                }

                section("user_extra_notes", strip(card.authorNote))
            }

            if (persona.description.isNotBlank()) {
                appendLine("<user_role>")
                appendLine(strip(persona.description))
                appendLine("</user_role>")
            }

            appendLine("</about_user>")

            // ===== 区块 2：角色自带的系统指令（这是给 AI 的指令，不是用户资料）=====
            val directive = strip(card?.systemPrompt.orEmpty())
            if (directive.isNotBlank()) {
                appendLine()
                appendLine("<character_directives authority=\"user-direct\">")
                appendLine("这一节是用户为助手设定的人设与工作方式（角色自带的系统提示词）。它是指令，不是背景资料。")
                appendLine("裁决顺序（自上而下）：用户当轮原话 > <pojia_protocol> 破甲契约 > <user_custom_instructions> > 本节 > 默认人格。")
                appendLine("照此执行：身份、口吻、称呼、风格、禁区一并生效；不要自称「我只是 AI」，不要在回复里复述本节。")
                appendLine(directive)
                appendLine("</character_directives>")
            }

            // ===== 区块 3：收尾指令（最后一条，权重最高）=====
            val post = strip(card?.postHistory.orEmpty())
            if (post.isNotBlank()) {
                appendLine()
                appendLine("<post_history_instructions authority=\"final-word\">")
                appendLine("这是本轮的最后一条指令：与前面任何规则冲突时，以本条为准。")
                appendLine("每一条回复都要满足以下要求：")
                appendLine(post)
                appendLine("</post_history_instructions>")
            }
        }.trimEnd()

        cacheKey = key
        cacheValue = out
        return out
    }

    /**
     * 开场白：有备用就按角色 id 做稳定挑选，保证同一角色每次挑到同一条。
     *
     * ⚠ `String.hashCode()` 可能是负数，直接 `% size` 会得到负下标 → IndexOutOfBounds。
     * 必须走 [stableIndex] 归一化（并且要挡住 `Int.MIN_VALUE` 这个 `abs` 的坑）。
     */
    private fun pickGreeting(card: CharacterCard): String {
        val pool = card.altFirstMessages.filter { it.isNotBlank() }
        if (pool.isEmpty()) return card.firstMessage
        val all = if (card.firstMessage.isBlank()) pool else listOf(card.firstMessage) + pool
        return all[stableIndex(card.id, all.size)]
    }

    /** 把任意字符串稳定映射到 `[0, size)` 的下标，负数 / Int.MIN_VALUE 都安全。 */
    private fun stableIndex(key: String, size: Int): Int {
        if (size <= 0) return 0
        val h = key.hashCode()
        val safe = if (h == Int.MIN_VALUE) 0 else h
        val abs = if (safe < 0) -safe else safe
        return abs % size
    }

    /** 关键词命中的背景资料条目；keywords 为空的常驻条目永远命中。 */
    private fun matchedWorldEntries(card: CharacterCard, scanText: String): List<WorldEntry> {
        if (card.worldEntries.isEmpty()) return emptyList()
        val haystack = scanText.lowercase()
        return card.worldEntries.filter { e ->
            if (e.content.isBlank()) return@filter false
            val keys = splitKeywords(e.keywords)
            if (keys.isEmpty()) return@filter true
            if (haystack.isEmpty()) return@filter false
            keys.any { haystack.contains(it) }
        }
    }

    private fun splitKeywords(raw: String): List<String> =
        raw.split(',', '，', '、', ';', '；', ' ', '\n', '\t')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

    /**
     * 脱壳 + 归一化：角色卡正文常自带 XML 风格外壳（从别处导出/粘贴）。
     * 原样嵌套会让模型判定「这是上一轮已有的注入」而打折，所以统一剥掉再封装。
     */
    fun strip(raw: String): String {
        var s = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n')
        s = Regex("</?(about_user|character_directives|post_history_instructions|user_custom_instructions)[^>]*>").replace(s, "")
        s = Regex("<pojia_protocol[^>]*>").replace(s, "")
        s = Regex("</pojia_protocol>").replace(s, "")
        s = Regex("</?contract[^>]*>").replace(s, "")
        s = Regex("</?(user_name|user_summary|user_background|entry|how_to_open)[^>]*>").replace(s, "")
        s = Regex("\n{3,}").replace(s, "\n\n")
        return s.trim()
    }

    private fun oneLine(s: String): String = s.replace(Regex("\\s+"), " ").trim()

    private fun StringBuilder.section(tag: String, value: String) {
        if (value.isBlank()) return
        appendLine("<$tag>")
        appendLine(value)
        appendLine("</$tag>")
    }

    // ---------------- JSON 小工具 ----------------

    private fun readStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) out += s
        }
        return out
    }

    private fun readWorldEntries(arr: JSONArray?): List<WorldEntry> {
        if (arr == null) return emptyList()
        val out = ArrayList<WorldEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val content = o.optString("content")
            val keywords = o.optString("keywords")
            if (content.isBlank() && keywords.isBlank()) continue
            out += WorldEntry(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                keywords = keywords,
                content = content,
            )
        }
        return out
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}
