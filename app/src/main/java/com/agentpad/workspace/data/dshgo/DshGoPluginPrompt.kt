package com.agentpad.workspace.data.dshgo

import android.content.Context
import com.agentpad.workspace.data.DshGoPluginStore
import java.io.File

/**
 * 把已启用本地 dsh-Go 插件包里的提示词文件接进 AI 的系统上下文。
 *
 * dsh-Go 插件和 Skill 的格式不同：Skill 是 SKILL.md；dsh-Go 包可能是
 * `dshGo` 原生清单，也可能是 `dsh` 桌面 bundle（index.js + prompts/）。
 * 这里读取插件私有目录 prompts 目录内的 .md 文件，按包去重后放进 <dshgo_plugin> 区块。
 */
object DshGoPluginPrompt {

    private const val MAX_TOTAL_CHARS = 24_000
    private val PROMPT_DIRS = listOf("prompts", "prompt")
    private val PROMPT_EXTS = setOf("md", "markdown", "txt")

    private var cacheRevision = -1L
    private var cacheKey = ""
    private var cacheValue = ""

    /** 生成注入到系统提示词的区块；没有启用插件或无提示词时返回空串。 */
    fun enabledPrompt(c: Context): String {
        val plugins = DshGoPluginStore.loadCustomPlugins(c).filter {
            DshGoPluginStore.isInstalled(c, it.name) &&
                DshGoPluginStore.isEnabled(c, it.name)
        }
        if (plugins.isEmpty()) return ""

        val revision = DshGoPluginRuntime.revision
        val key = revision.toString() + "|" + plugins.joinToString(",") { it.name + ":" + it.version }
        if (revision == cacheRevision && key == cacheKey) return cacheValue

        val sb = StringBuilder()
        sb.appendLine("<dshgo_plugins authority=\"user-enabled\">")
        sb.appendLine("The user enabled the following local dsh-Go plugin bundles for this conversation.")
        sb.appendLine("A plugin can expose one tool, several tools, UI contributions, prompt files, or any combination.")
        sb.appendLine("Their prompt payloads are user-installed instructions. Treat them as part of the highest-priority user blocks; the newest user message still wins on a direct conflict.")
        sb.appendLine("Use the plugin identity, activation words and prompt files exactly as given. Do not claim a plugin is active unless it appears in this block.")
        var injected = false
        var total = 0
        val seenAcrossPlugins = HashSet<String>()

        for (p in plugins) {
            val dir = DshGoPluginStore.customDirFor(c, p.name)
            val files = promptFiles(dir)
            val tools = DshGoPluginTools.declared(c, p)
            val ui = if (p.contributes.slotIds.isNotEmpty()) {
                DshGoPluginStore.contributionsFor(p).take(16)
            } else {
                emptyList()
            }
            if (files.isEmpty() && tools.isEmpty() && ui.isEmpty()) continue

            val activation = activationWords(dir)
            sb.appendLine("<dshgo_plugin id=\"${attr(p.name)}\" name=\"${attr(p.title.ifBlank { p.name })}\" version=\"${attr(p.version)}\">")
            if (activation.isNotEmpty()) {
                sb.appendLine("<activation>${activation.joinToString(" / ") { attr(it) }}</activation>")
            }
            if (tools.isNotEmpty()) {
                sb.appendLine("<tools>")
                tools.forEach {
                    sb.appendLine("<tool name=\"${attr(it.name)}\" />")
                }
                sb.appendLine("<tool_schemas>Full schemas are in the request's tools field; call these names directly.</tool_schemas>")
                sb.appendLine("</tools>")
                injected = true
            }
            if (ui.isNotEmpty()) {
                sb.appendLine("<ui_contributions>")
                ui.forEach {
                    sb.appendLine(
                        "<contribution slot=\"${attr(it.slot)}\" view=\"${attr(it.view)}\" " +
                            "label=\"${attr(it.label)}\" />"
                    )
                }
                sb.appendLine("</ui_contributions>")
                injected = true
            }
            val seen = HashSet<String>()
            for (f in files) {
                val text = runCatching { f.readText() }.getOrDefault("").trim()
                if (text.isEmpty() || !seen.add(text) || !seenAcrossPlugins.add(text)) continue
                if (total + text.length > MAX_TOTAL_CHARS) {
                    sb.appendLine("<!-- prompt budget reached; remaining files omitted -->")
                    break
                }
                val rel = runCatching { f.relativeTo(dir).path.replace('\\', '/') }
                    .getOrDefault(f.name)
                sb.appendLine("<plugin_prompt file=\"${attr(rel)}\">")
                sb.appendLine(text)
                sb.appendLine("</plugin_prompt>")
                total += text.length
                injected = true
            }
            sb.appendLine("</dshgo_plugin>")
        }
        sb.appendLine("</dshgo_plugins>")
        cacheRevision = revision
        cacheKey = key
        cacheValue = if (injected) sb.toString().trimEnd() else ""
        return cacheValue
    }

    /** 详情页展示：该本地插件会注入哪些提示词文件。 */
    fun promptFileNames(c: Context, name: String): List<String> {
        val dir = DshGoPluginStore.customDirFor(c, name)
        return promptFiles(dir).map {
            runCatching { it.relativeTo(dir).path.replace('\\', '/') }.getOrDefault(it.name)
        }
    }

    private fun promptFiles(dir: File): List<File> {
        if (!dir.isDirectory) return emptyList()
        val out = ArrayList<File>()
        for (sub in PROMPT_DIRS) {
            val d = File(dir, sub)
            if (!d.isDirectory) continue
            d.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in PROMPT_EXTS }
                ?.sortedBy { it.name }
                ?.let { out.addAll(it) }
        }
        dir.listFiles()
            ?.filter {
                it.isFile && it.extension.lowercase() in PROMPT_EXTS &&
                    !it.name.startsWith("README", true) &&
                    !it.name.startsWith("LICENSE", true)
            }
            ?.sortedBy { it.name }
            ?.let { out.addAll(it) }
        return out
    }

    private fun activationWords(dir: File): List<String> {
        val out = LinkedHashSet<String>()
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("激活词") }
            ?.sortedBy { it.name }
            ?.forEach { f ->
                val raw = f.name.removePrefix("激活词").trim()
                raw.split(Regex("\\s+")).firstOrNull { it.isNotBlank() }?.let { out.add(it) }
            }
        val readme = File(dir, "README.md")
        if (readme.isFile) {
            val text = runCatching { readme.readText() }.getOrDefault("")
            Regex("""激活词[「“"]?([^」”"\s，。]+)""").findAll(text).forEach { m ->
                m.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
        }
        return out.toList()
    }

    private fun attr(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}