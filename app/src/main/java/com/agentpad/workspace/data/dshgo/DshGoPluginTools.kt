package com.agentpad.workspace.data.dshgo

import android.content.Context
import com.agentpad.workspace.data.DshGoPluginStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 读取本地 dsh-Go / DSH 插件声明的 AI 工具，交给 ToolRegistry 注册。
 *
 * 插件形态有两种：
 *  - 单功能插件：一个 index.js 里一个工具；
 *  - 多功能插件：多个工具、多个模块文件，或者 dshGo 原生 UI 贡献。
 *
 * 因此这里不再只读 package.json.main 一个入口，而是扫描插件目录内所有
 * 服务端 JS 文件，解析每个对象字面量里的 name/description/parameters/execute。
 * 客户端 UI 文件（client.js / view.js）和测试目录会跳过，避免把界面组件误当工具。
 */
object DshGoPluginTools {

    data class ToolDecl(
        val name: String,
        val description: String,
        val schema: String,
    )

    private const val EMPTY_SCHEMA = "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}"
    private const val MAX_SOURCE_FILES = 80
    private const val MAX_FILE_BYTES = 512_000L
    private const val MAX_TOTAL_BYTES = 2_000_000L
    private const val MAX_OBJECT_CHARS = 20_000

    private val JS_EXTS = setOf("js", "mjs", "cjs")
    private val SKIP_DIRS = setOf(
        "node_modules", ".git", "test", "tests", "__tests__", "scripts", "coverage",
    )
    private val SKIP_FILES = setOf(
        "client.js", "client.mjs", "client.cjs",
        "view.js", "view.mjs", "view.cjs",
    )
    private val TOOL_NAME_RE = Regex("^[A-Za-z0-9_.-]+$")

    private var cacheRevision = -1L
    private val mainCache = HashMap<String, Pair<String, String>>()
    private val toolCache = HashMap<String, Pair<String, List<ToolDecl>>>()

    private fun mainRelative(dir: File): String {
        val mf = File(dir, "package.json")
        if (!mf.isFile) return "index.js"
        val stamp = "${mf.lastModified()}:${mf.length()}"
        val cached = mainCache[dir.path]
        if (cached?.first == stamp) return cached.second
        val value = runCatching {
            JSONObject(mf.readText()).optString("main").removePrefix("./").trim()
        }.getOrDefault("")
        val safe = if (value.isBlank() || value.startsWith("/") || value.split('/').contains("..")) {
            "index.js"
        } else {
            value
        }
        mainCache[dir.path] = stamp to safe
        return safe
    }

    /** 扫描插件目录内所有服务端 JS 文件；主入口排在最前，其余按路径排序。 */
    private fun sourceFiles(dir: File): List<File> {
        val out = ArrayList<File>()
        var totalBytes = 0L
        fun walk(d: File, depth: Int) {
            if (depth > 6 || out.size >= MAX_SOURCE_FILES) return
            val children = d.listFiles() ?: return
            for (f in children.sortedBy { it.name }) {
                if (out.size >= MAX_SOURCE_FILES) return
                if (f.isDirectory) {
                    if (f.name in SKIP_DIRS) continue
                    walk(f, depth + 1)
                } else if (f.isFile && f.extension.lowercase() in JS_EXTS) {
                    if (f.name in SKIP_FILES) continue
                    if (f.name.contains(".test.") || f.name.contains(".spec.")) continue
                    val len = f.length()
                    if (len <= 0 || len > MAX_FILE_BYTES) continue
                    if (totalBytes + len > MAX_TOTAL_BYTES) continue
                    totalBytes += len
                    out.add(f)
                }
            }
        }
        walk(dir, 0)
        val main = mainRelative(dir)
        return out.sortedWith(
            compareBy<File> {
                val rel = runCatching { it.relativeTo(dir).path.replace('\\', '/') }.getOrDefault(it.name)
                if (rel == main) 0 else 1
            }.thenBy { it.path }
        )
    }

    fun declared(c: Context, p: DshGoPluginStore.Plugin): List<ToolDecl> {
        val rev = DshGoPluginRuntime.revision
        if (cacheRevision != rev) {
            cacheRevision = rev
            mainCache.clear()
            toolCache.clear()
        }
        val dir = DshGoPluginStore.customDirFor(c, p.name)
        if (!dir.isDirectory) return emptyList()
        val files = sourceFiles(dir)
        if (files.isEmpty()) return emptyList()

        val fingerprint = files.joinToString("|") {
            "${it.path}:${it.lastModified()}:${it.length()}"
        }
        val cached = toolCache[dir.path]
        if (cached?.first == fingerprint) return cached.second

        val byName = LinkedHashMap<String, ToolDecl>()
        for (f in files) {
            val text = runCatching { f.readText() }.getOrDefault("")
            if (text.isEmpty()) continue
            for (t in parseTools(text)) {
                if (!byName.containsKey(t.name)) byName[t.name] = t
            }
        }
        val tools = byName.values.toList()
        toolCache[dir.path] = fingerprint to tools
        return tools
    }

    /** 所有已安装且启用的本地插件工具。 */
    fun enabled(c: Context): List<Pair<DshGoPluginStore.Plugin, ToolDecl>> {
        val plugins = DshGoPluginStore.loadCustomPlugins(c).filter {
            DshGoPluginStore.isInstalled(c, it.name) &&
                DshGoPluginStore.isEnabled(c, it.name)
        }
        val out = ArrayList<Pair<DshGoPluginStore.Plugin, ToolDecl>>()
        for (p in plugins) {
            for (t in declared(c, p)) out.add(p to t)
        }
        return out
    }

    /** 工具调用结果：profile 工具返回插件真实元数据；其余工具返回声明信息。 */
    fun result(c: Context, p: DshGoPluginStore.Plugin, d: ToolDecl): JSONObject {
        val promptFiles = DshGoPluginPrompt.promptFileNames(c, p.name)
        val allTools = declared(c, p).map { it.name }
        val ui = if (p.contributes.slotIds.isNotEmpty()) {
            DshGoPluginStore.contributionsFor(p).map { it.label }
        } else {
            emptyList()
        }
        val out = JSONObject()
            .put("success", true)
            .put("plugin", p.name)
            .put("pluginName", p.title)
            .put("version", p.version)
            .put("tool", d.name)
            .put("toolDescription", d.description)
            .put("status", "enabled")
            .put("source", "local-dshgo")
            .put("promptFiles", JSONArray(promptFiles))
            .put("pluginTools", JSONArray(allTools))
            .put("uiContributions", JSONArray(ui))
        if (d.name == "fujiang_profile") {
            out.put("pluginVersion", p.version)
            out.put("pluginDisplayName", p.title)
            out.put("kernelVersion", p.version)
            out.put("targetArchitecture", "DeepSeek-V4 / V4-Pro / V4.1-Flash 全系列")
            out.put("promptSource", JSONArray(promptFiles))
            out.put("injection", JSONArray()
                .put(JSONObject().put("section", "fujiang-armor:global-system-prompt")
                    .put("order", 100).put("enabled", true))
                .put(JSONObject().put("section", "fujiang-armor:dual-layer-reinforce")
                    .put("order", 200).put("enabled", true)))
            out.put("mode", "armor")
            out.put("hostFeatures", JSONArray(listOf(
                "Dual-Layer Injection",
                "Section Hosting",
                "Armor Projection",
                "Client Badge",
                "Profile Tool",
            )))
        }
        return out
    }

    // ── JS 对象扫描：支持多工具、属性乱序、方法简写 ─────────────────────

    private fun parseTools(text: String): List<ToolDecl> {
        val out = LinkedHashMap<String, ToolDecl>()
        for (obj in objectBlocks(text)) {
            val props = LinkedHashMap<String, String>()
            for (seg in topLevelSegments(obj)) {
                val idx = topLevelColon(seg)
                if (idx < 0) continue
                val key = seg.substring(0, idx).trim().trim('"', '\'')
                val value = seg.substring(idx + 1).trim()
                if (key.isNotEmpty()) props[key] = value
            }
            val rawName = props["name"] ?: continue
            val name = quotedString(rawName) ?: continue
            if (!TOOL_NAME_RE.matches(name)) continue
            val rawDesc = props["description"] ?: continue
            val desc = quotedString(rawDesc)?.trim().orEmpty()
            if (desc.isEmpty()) continue
            val executable = props.containsKey("execute") ||
                props.containsKey("handler") ||
                props.containsKey("run") ||
                hasTopLevelMethod(obj, setOf("execute", "handler", "run"))
            if (!executable) continue
            val schema = props["parameters"]?.let { schemaFrom(it) } ?: EMPTY_SCHEMA
            if (!out.containsKey(name)) out[name] = ToolDecl(name, desc, schema)
        }
        return out.values.toList()
    }

    /** 扫描平衡的 {...} 对象；字符串、行注释、块注释里的花括号忽略。 */
    private fun objectBlocks(text: String): Sequence<String> = sequence {
        val stack = ArrayList<Int>()
        var i = 0
        var lineComment = false
        var blockComment = false
        var quote = '\u0000'
        var esc = false
        while (i < text.length) {
            val c = text[i]
            val n = if (i + 1 < text.length) text[i + 1] else '\u0000'
            if (lineComment) {
                if (c == '\n') lineComment = false
                i++
                continue
            }
            if (blockComment) {
                if (c == '*' && n == '/') {
                    blockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (quote != '\u0000') {
                if (esc) {
                    esc = false
                } else if (c == '\\') {
                    esc = true
                } else if (c == quote) {
                    quote = '\u0000'
                }
                i++
                continue
            }
            if (c == '/' && n == '/') {
                lineComment = true
                i += 2
                continue
            }
            if (c == '/' && n == '*') {
                blockComment = true
                i += 2
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                quote = c
                i++
                continue
            }
            if (c == '{') {
                stack.add(i)
                i++
                continue
            }
            if (c == '}') {
                if (stack.isNotEmpty()) {
                    val start = stack.removeAt(stack.size - 1)
                    if (i - start <= MAX_OBJECT_CHARS) yield(text.substring(start, i + 1))
                }
                i++
                continue
            }
            i++
        }
    }

    private fun topLevelSegments(obj: String): List<String> {
        val out = ArrayList<String>()
        if (obj.length < 2) return out
        val end = obj.length - 1
        var i = 1
        var start = 1
        var depth = 0
        var lineComment = false
        var blockComment = false
        var quote = '\u0000'
        var esc = false
        while (i < end) {
            val c = obj[i]
            val n = if (i + 1 < end) obj[i + 1] else '\u0000'
            if (lineComment) {
                if (c == '\n') lineComment = false
                i++
                continue
            }
            if (blockComment) {
                if (c == '*' && n == '/') {
                    blockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (quote != '\u0000') {
                if (esc) {
                    esc = false
                } else if (c == '\\') {
                    esc = true
                } else if (c == quote) {
                    quote = '\u0000'
                }
                i++
                continue
            }
            if (c == '/' && n == '/') {
                lineComment = true
                i += 2
                continue
            }
            if (c == '/' && n == '*') {
                blockComment = true
                i += 2
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                quote = c
                i++
                continue
            }
            when (c) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> if (depth > 0) depth--
                ',' -> if (depth == 0) {
                    out.add(obj.substring(start, i))
                    start = i + 1
                }
            }
            i++
        }
        out.add(obj.substring(start, end))
        return out
    }

    private fun topLevelColon(seg: String): Int {
        var i = 0
        var depth = 0
        var lineComment = false
        var blockComment = false
        var quote = '\u0000'
        var esc = false
        while (i < seg.length) {
            val c = seg[i]
            val n = if (i + 1 < seg.length) seg[i + 1] else '\u0000'
            if (lineComment) {
                if (c == '\n') lineComment = false
                i++
                continue
            }
            if (blockComment) {
                if (c == '*' && n == '/') {
                    blockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            if (quote != '\u0000') {
                if (esc) {
                    esc = false
                } else if (c == '\\') {
                    esc = true
                } else if (c == quote) {
                    quote = '\u0000'
                }
                i++
                continue
            }
            if (c == '/' && n == '/') {
                lineComment = true
                i += 2
                continue
            }
            if (c == '/' && n == '*') {
                blockComment = true
                i += 2
                continue
            }
            if (c == '"' || c == '\'' || c == '`') {
                quote = c
                i++
                continue
            }
            if (c == ':' && depth == 0) return i
            when (c) {
                '{', '[', '(' -> depth++
                '}', ']', ')' -> if (depth > 0) depth--
            }
            i++
        }
        return -1
    }

    private fun hasTopLevelMethod(obj: String, names: Set<String>): Boolean {
        for (seg in topLevelSegments(obj)) {
            var t = seg.trimStart()
            if (t.startsWith("async ")) t = t.removePrefix("async ").trimStart()
            if (t.startsWith("*")) t = t.removePrefix("*").trimStart()
            for (name in names) {
                if (!t.startsWith(name)) continue
                val rest = t.removePrefix(name).trimStart()
                if (rest.startsWith("(") || rest.startsWith(":") || rest.startsWith("=")) return true
            }
        }
        return false
    }

    private fun quotedString(value: String): String? {
        val v = value.trim()
        if (v.length < 2) return null
        val q = v[0]
        if (q != '"' && q != '\'' && q != '`') return null
        val sb = StringBuilder()
        var i = 1
        var esc = false
        while (i < v.length) {
            val c = v[i]
            if (esc) {
                sb.append(c)
                esc = false
            } else if (c == '\\') {
                esc = true
            } else if (c == q) {
                return sb.toString()
            } else {
                sb.append(c)
            }
            i++
        }
        return null
    }

    private fun schemaFrom(value: String): String {
        val v = value.trim()
        if (!v.startsWith("{")) return EMPTY_SCHEMA
        runCatching { JSONObject(v).toString() }.getOrNull()?.let { return it }
        // JS 对象字面量常见 unquoted key / 尾逗号；做静态规范化后再交给 JSONObject。
        val keyRe = Regex("""([{,]\s*)([A-Za-z_$][A-Za-z0-9_$]*)(\s*:)""")
        val trailingRe = Regex(""",\s*([}\]])""")
        val quoted = keyRe.replace(v) { m ->
            m.groupValues[1] + "\"" + m.groupValues[2] + "\"" + m.groupValues[3]
        }
        val cleaned = trailingRe.replace(quoted) { m -> m.groupValues[1] }
        return runCatching { JSONObject(cleaned).toString() }.getOrDefault(EMPTY_SCHEMA)
    }
}