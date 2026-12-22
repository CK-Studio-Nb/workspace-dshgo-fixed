package com.agentpad.workspace.data.dshgo

import android.content.Context
import com.agentpad.workspace.data.DshGoPluginStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 读取本地 dsh-Go / DSH 插件在 index.js 里声明的 AI 工具，交给 ToolRegistry
 * 注册成当前模型可见的工具。插件本身是 Node 包，Android 侧不执行 Node；
 * 这里把工具名、描述和参数 schema 暴露给模型，并让 profile 类工具返回
 * 插件版本、提示词文件和注入状态。
 */
object DshGoPluginTools {

    data class ToolDecl(
        val name: String,
        val description: String,
        val schema: String,
    )

    private const val EMPTY_SCHEMA = "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}"

    private var cacheRevision = -1L
    private val mainCache = HashMap<String, Pair<String, String>>()
    private val toolCache = HashMap<String, Pair<String, List<ToolDecl>>>()

    /** package.json.main 指向的 JS 入口；缺省 index.js。 */
    private fun entryFile(c: Context, p: DshGoPluginStore.Plugin): File {
        val dir = DshGoPluginStore.customDirFor(c, p.name)
        val mf = File(dir, "package.json")
        val main = if (mf.isFile) {
            val stamp = "${mf.lastModified()}:${mf.length()}"
            val cached = mainCache[dir.path]
            if (cached?.first == stamp) {
                cached.second
            } else {
                val value = runCatching { JSONObject(mf.readText()).optString("main") }.getOrDefault("")
                mainCache[dir.path] = stamp to value
                value
            }
        } else {
            ""
        }
        val rel = main.removePrefix("./").ifBlank { "index.js" }
        val f = File(dir, rel)
        val base = runCatching { dir.canonicalFile }.getOrDefault(dir)
        val target = runCatching { f.canonicalFile }.getOrDefault(f)
        val inside = target.path == base.path || target.path.startsWith(base.path + File.separator)
        return if (inside && target.isFile) target else File(dir, "index.js")
    }

    /**
     * 从 JS 入口提取形如：
     *   name: "fujiang_profile",
     *   description: "返回富江破甲的插件版本与提示词注入状态。",
     *   parameters: { ... },
     * 的工具声明。只认带 description 的对象，避免把 section / 元数据当工具。
     */
    fun declared(c: Context, p: DshGoPluginStore.Plugin): List<ToolDecl> {
        val rev = DshGoPluginRuntime.revision
        if (cacheRevision != rev) {
            cacheRevision = rev
            mainCache.clear()
            toolCache.clear()
        }
        val file = entryFile(c, p)
        if (!file.isFile) return emptyList()
        val stamp = "${file.lastModified()}:${file.length()}"
        val cached = toolCache[file.path]
        if (cached?.first == stamp) return cached.second

        val text = runCatching { file.readText() }.getOrDefault("")
        if (text.isEmpty()) return emptyList()
        val re = Regex(
            """name\s*:\s*"([A-Za-z0-9_.-]+)"\s*,\s*description\s*:\s*"([\s\S]*?)"\s*,\s*parameters\s*:""",
        )
        val tools = re.findAll(text).mapNotNull { m ->
            val name = m.groupValues.getOrNull(1)?.trim().orEmpty()
            val desc = m.groupValues.getOrNull(2)?.trim().orEmpty()
            if (name.isEmpty() || desc.isEmpty()) return@mapNotNull null
            val schema = extractSchema(text, m.range.last + 1)
            ToolDecl(name, desc, schema)
        }.distinctBy { it.name }.toList()
        toolCache[file.path] = stamp to tools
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

    /** 从 `parameters:` 后提取一个平衡的 JSON 对象；解析失败就返回空 schema。 */
    private fun extractSchema(text: String, from: Int): String {
        val start = text.indexOf('{', from)
        if (start < 0) return EMPTY_SCHEMA
        var depth = 0
        var inStr = false
        var quote = ' '
        var esc = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inStr) {
                if (esc) {
                    esc = false
                } else if (ch == '\\') {
                    esc = true
                } else if (ch == quote) {
                    inStr = false
                }
            } else {
                when (ch) {
                    '"', '\'' -> {
                        inStr = true
                        quote = ch
                    }
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            val raw = text.substring(start, i + 1)
                            return runCatching {
                                JSONObject(raw).toString()
                            }.getOrDefault(EMPTY_SCHEMA)
                        }
                    }
                }
            }
        }
        return EMPTY_SCHEMA
    }
}