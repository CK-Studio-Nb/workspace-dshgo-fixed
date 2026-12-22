package com.agentpad.workspace.ai

import java.security.MessageDigest

/**
 * 系统提示词注入的统一底层策略。
 *
 * 所有用户侧区块（破甲契约、用户自定义、dsh-Go 插件、角色、记忆、技能）
 * 都先经过这里，再做一次：
 *   1. 清理 BOM / NUL / CRLF，去掉行尾空白；
 *   2. 按优先级稳定排序，高层级在前；
 *   3. 跨层去重，同文只保留一份；
 *   4. 单块预算截断；
 *   5. 总预算裁剪，放不下的低优先级块写进块尾注释。
 *
 * 这样插件提示词变长时不会把角色卡 / 记忆 / 技能悄悄挤掉，也不会
 * 让同一段提示词在多轮请求里反复膨胀。
 */
object InjectionPolicy {

    data class Block(
        val id: String,
        val priority: Int,
        val text: String,
        val maxChars: Int = 0,
    )

    fun assemble(blocks: List<Block>, maxTotal: Int): String {
        val budget = maxTotal.coerceAtLeast(0)
        val prepared = blocks.mapNotNull { b ->
            val text = clean(b.text)
            if (text.isEmpty()) null else b.copy(text = text)
        }.sortedWith(compareByDescending<Block> { it.priority })

        val seen = HashSet<String>()
        val kept = ArrayList<String>()
        val dropped = ArrayList<String>()
        var total = 0

        for (b in prepared) {
            val fp = fingerprint(b.text)
            if (!seen.add(fp)) continue

            // 整块丢弃，避免把 <user_custom_instructions> / <pojia_protocol>
            // 这类 XML 区块从中间截断，留下半截标签污染后续提示词。
            if (b.maxChars > 0 && b.text.length > b.maxChars) {
                dropped.add(b.id)
                continue
            }
            val separator = if (kept.isEmpty()) 0 else 2
            val remaining = budget - total - separator
            if (remaining <= 0 || b.text.length > remaining) {
                dropped.add(b.id)
                continue
            }

            kept.add(b.text)
            total += b.text.length + separator
        }

        if (kept.isEmpty()) return ""
        val out = kept.joinToString("\n\n")
        return if (dropped.isEmpty()) {
            out
        } else {
            out + "\n\n<!-- 注入预算 ${budget} 字已满，本轮未载入：" +
                dropped.joinToString("、") + " -->"
        }
    }

    fun clean(text: String): String {
        if (text.isEmpty()) return ""
        return text
            .replace("\u0000", "")
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .lineSequence()
            .joinToString("\n") { it.trimEnd() }
            .trim()
    }

    private fun fingerprint(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0f])
        }
        return sb.toString()
    }
}