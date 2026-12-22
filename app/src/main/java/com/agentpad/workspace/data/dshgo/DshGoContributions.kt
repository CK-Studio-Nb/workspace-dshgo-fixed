package com.agentpad.workspace.data.dshgo

import org.json.JSONArray
import org.json.JSONObject

/**
 * dsh-Go 贡献点协议解析 —— 对应源码
 * sdk/plugin-kit/schema/contributions.schema.json、manifest.schema.json 与 docs/plugins/slots.md。
 *
 * 贡献点响应：
 *   { "v": 1, "bridge": "...", "rev": "...", "bootRev": "...",
 *     "limits": {...},
 *     "plugins": [ { "pkg", "version", "title", "icon", "wants", "state", "native",
 *                    "contributes": { "composer.actions": [...], "message.actions": [...],
 *                                     "composer.strip": [...], "panels": [...], ... },
 *                    "issues": [...], "capabilities": [...] } ] }
 *
 * 四个原生插槽：composer.actions(每插件 2, label ≤10)、message.actions(每插件 2, label ≤12)、
 * composer.strip(每插件 1, text ≤24)、panels(每插件 4, title ≤16, placement, presentation=page|sheet)。
 * 另含 media / micro / overlays / composer.tools / session.actions / turn.note。
 */
object DshGoContributions {

    object Slots {
        const val COMPOSER_ACTIONS = "composer.actions"
        const val MESSAGE_ACTIONS = "message.actions"
        const val COMPOSER_STRIP = "composer.strip"
        const val PANELS = "panels"
        const val MEDIA = "media"
        const val MICRO = "micro"
        const val OVERLAYS = "overlays"
        const val COMPOSER_TOOLS = "composer.tools"
        const val SESSION_ACTIONS = "session.actions"
        const val TURN_NOTE = "turn.note"

        val ALL = listOf(
            COMPOSER_ACTIONS, MESSAGE_ACTIONS, COMPOSER_STRIP, PANELS,
            MEDIA, MICRO, OVERLAYS, COMPOSER_TOOLS, SESSION_ACTIONS, TURN_NOTE,
        )
        /** 四个 docs/plugins/slots.md 定义的原生插槽。 */
        val NATIVE = listOf(COMPOSER_ACTIONS, MESSAGE_ACTIONS, COMPOSER_STRIP, PANELS)
    }

    /** contributions.schema.json $defs.limits 中的宿主上限。 */
    data class Limits(
        val textChars: Map<String, Int> = emptyMap(),
        val viewBytes: Int = 32768,
        val viewNodes: Int = 120,
        val viewDepth: Int = 8,
        val effectsPerInvoke: Int = 4,
        val insertChars: Int = 2000,
        val copyChars: Int = 8000,
        val commandArgsChars: Int = 500,
        val linkChars: Int = 2048,
        val viewTimeoutMs: Int = 3000,
        val pendingPerPlugin: Int = 2,
        val pendingDefaultMs: Int = 30000,
        val pendingMinMs: Int = 1000,
        val pendingMaxMs: Int = 60000,
        val pendingLabelChars: Int = 16,
        val pendingEarlyResultMs: Int = 5000,
    ) {
        companion object {
            val DEFAULT = Limits(
                textChars = mapOf(
                    "pluginTitle" to 24, "composerAction" to 10, "messageAction" to 12,
                    "panelTitle" to 16, "stripText" to 24, "toast" to 40,
                    "composerTool" to 8, "sessionAction" to 12, "turnNote" to 16,
                ),
            )
            fun parse(o: JSONObject?): Limits {
                if (o == null) return DEFAULT
                val texts = HashMap<String, Int>()
                o.optJSONObject("textChars")?.let { t ->
                    val it = t.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        texts[k] = t.optInt(k, DEFAULT.textChars[k] ?: 0)
                    }
                }
                return Limits(
                    textChars = if (texts.isEmpty()) DEFAULT.textChars else texts,
                    viewBytes = o.optInt("viewBytes", DEFAULT.viewBytes),
                    viewNodes = o.optInt("viewNodes", DEFAULT.viewNodes),
                    viewDepth = o.optInt("viewDepth", DEFAULT.viewDepth),
                    effectsPerInvoke = o.optInt("effectsPerInvoke", DEFAULT.effectsPerInvoke),
                    insertChars = o.optInt("insertChars", DEFAULT.insertChars),
                    copyChars = o.optInt("copyChars", DEFAULT.copyChars),
                    commandArgsChars = o.optInt("commandArgsChars", DEFAULT.commandArgsChars),
                    linkChars = o.optInt("linkChars", DEFAULT.linkChars),
                    viewTimeoutMs = o.optInt("viewTimeoutMs", DEFAULT.viewTimeoutMs),
                    pendingPerPlugin = o.optInt("pendingPerPlugin", DEFAULT.pendingPerPlugin),
                    pendingDefaultMs = o.optInt("pendingDefaultMs", DEFAULT.pendingDefaultMs),
                    pendingMinMs = o.optInt("pendingMinMs", DEFAULT.pendingMinMs),
                    pendingMaxMs = o.optInt("pendingMaxMs", DEFAULT.pendingMaxMs),
                    pendingLabelChars = o.optInt("pendingLabelChars", DEFAULT.pendingLabelChars),
                    pendingEarlyResultMs = o.optInt("pendingEarlyResultMs", DEFAULT.pendingEarlyResultMs),
                )
            }
        }
    }

    data class DeclAction(
        val id: String,
        val label: String,
        val icon: String,
        val effects: List<String>,
        val ready: Boolean,
        val requires: List<String>,
    )

    data class DeclStrip(
        val id: String,
        val icon: String,
        val text: String,
        val panel: String,
        val tappable: Boolean,
        val live: Boolean,
        val ready: Boolean,
    )

    data class DeclPanel(
        val id: String,
        val title: String,
        val icon: String,
        val placement: List<String>,
        val ready: Boolean,
        val live: Boolean,
        val presentation: String,
        val micro: Boolean = false,
    )

    data class DeclRef(
        val id: String,
        val channel: String = "",
        val text: String = "",
        val ready: Boolean = true,
    )

    /** 一个插件的全部贡献点（对齐 $defs.plugin.contributes）。 */
    data class Decl(
        val v: Int,
        val actions: List<DeclAction> = emptyList(),
        val messageActions: List<DeclAction> = emptyList(),
        val strips: List<DeclStrip> = emptyList(),
        val panels: List<DeclPanel> = emptyList(),
        val media: List<DeclRef> = emptyList(),
        val micro: List<DeclRef> = emptyList(),
        val overlays: List<DeclRef> = emptyList(),
        val composerTools: List<DeclAction> = emptyList(),
        val sessionActions: List<DeclAction> = emptyList(),
        val turnNotes: List<DeclRef> = emptyList(),
    ) {
        val slotIds: List<String>
            get() = LinkedHashSet<String>().apply {
                if (actions.isNotEmpty()) add(Slots.COMPOSER_ACTIONS)
                if (messageActions.isNotEmpty()) add(Slots.MESSAGE_ACTIONS)
                if (strips.isNotEmpty()) add(Slots.COMPOSER_STRIP)
                if (panels.isNotEmpty()) add(Slots.PANELS)
                if (media.isNotEmpty()) add(Slots.MEDIA)
                if (micro.isNotEmpty()) add(Slots.MICRO)
                if (overlays.isNotEmpty()) add(Slots.OVERLAYS)
                if (composerTools.isNotEmpty()) add(Slots.COMPOSER_TOOLS)
                if (sessionActions.isNotEmpty()) add(Slots.SESSION_ACTIONS)
                if (turnNotes.isNotEmpty()) add(Slots.TURN_NOTE)
            }.toList()
    }

    /** contributions 响应的单个插件条目（对齐 $defs.plugin）。 */
    data class PluginContribution(
        val pkg: String,
        val version: String,
        val title: String,
        val icon: String,
        val wants: List<String>,
        val state: String,
        val native: Boolean,
        val contributes: Decl,
        val issues: List<String>,
        val capabilities: List<String>,
    ) {
        val ready: Boolean get() = state == "ok" && native
    }

    data class ContributionsResponse(
        val v: Int,
        val bridge: String,
        val rev: String,
        val bootRev: String,
        val limits: Limits,
        val plugins: List<PluginContribution>,
    ) {
        val error: String? get() = null
    }

    private fun strList(v: Any?): List<String> = when (v) {
        is JSONArray -> (0 until v.length()).map { v.optString(it) }
        is String -> listOf(v)
        else -> emptyList()
    }

    private fun parseAction(o: JSONObject): DeclAction? {
        val id = o.optString("id")
        if (id.isEmpty()) return null
        return DeclAction(
            id = id,
            label = o.optString("label"),
            icon = o.optString("icon"),
            effects = strList(o.opt("effect")),
            ready = o.optBoolean("ready", true),
            requires = strList(o.opt("requires")),
        )
    }

    private fun parseActions(o: JSONObject?, key: String): List<DeclAction> {
        val arr = o?.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<DeclAction>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseAction(item)?.let { out.add(it) }
        }
        return out
    }

    private fun parseStrip(o: JSONObject): DeclStrip? {
        val id = o.optString("id")
        if (id.isEmpty()) return null
        return DeclStrip(
            id = id,
            icon = o.optString("icon"),
            text = o.optString("text"),
            panel = o.optString("panel"),
            tappable = o.optBoolean("tappable", false),
            live = o.optBoolean("live", false),
            ready = o.optBoolean("ready", true),
        )
    }

    private fun parseStrips(o: JSONObject?, key: String): List<DeclStrip> {
        val arr = o?.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<DeclStrip>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseStrip(item)?.let { out.add(it) }
        }
        return out
    }

    private fun parsePanel(o: JSONObject): DeclPanel? {
        val id = o.optString("id")
        if (id.isEmpty()) return null
        return DeclPanel(
            id = id,
            title = o.optString("title"),
            icon = o.optString("icon"),
            placement = strList(o.opt("placement")),
            ready = o.optBoolean("ready", true),
            live = o.optBoolean("live", false),
            presentation = o.optString("presentation", "page"),
            micro = o.optBoolean("micro", false),
        )
    }

    private fun parsePanels(o: JSONObject?, key: String): List<DeclPanel> {
        val arr = o?.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<DeclPanel>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parsePanel(item)?.let { out.add(it) }
        }
        return out
    }

    private fun parseRefs(o: JSONObject?, key: String): List<DeclRef> {
        val arr = o?.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<DeclRef>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id")
            if (id.isEmpty()) continue
            out.add(
                DeclRef(
                    id = id,
                    channel = item.optString("channel"),
                    text = item.optString("text"),
                    ready = item.optBoolean("ready", true),
                ),
            )
        }
        return out
    }

    /** 解析 contributes 对象（package.json 的 dshGo.contributes 或响应里的 contributes）。 */
    fun parseContributes(o: JSONObject?, v: Int = 1): Decl = Decl(
        v = v,
        actions = parseActions(o, Slots.COMPOSER_ACTIONS),
        messageActions = parseActions(o, Slots.MESSAGE_ACTIONS),
        strips = parseStrips(o, Slots.COMPOSER_STRIP),
        panels = parsePanels(o, Slots.PANELS),
        media = parseRefs(o, Slots.MEDIA),
        micro = parseRefs(o, Slots.MICRO),
        overlays = parseRefs(o, Slots.OVERLAYS),
        composerTools = parseActions(o, Slots.COMPOSER_TOOLS),
        sessionActions = parseActions(o, Slots.SESSION_ACTIONS),
        turnNotes = parseRefs(o, Slots.TURN_NOTE),
    )

    /** 解析 package.json 的 dshGo / dsh 清单对象。 */
    fun parseManifest(manifest: JSONObject): Decl {
        val d = manifest.optJSONObject("dshGo") ?: manifest.optJSONObject("dsh") ?: return Decl(0)
        val c = d.optJSONObject("contributes") ?: manifest.optJSONObject("contributes") ?: d
        return parseContributes(c, d.optInt("v", manifest.optInt("v", 1)))
    }

    /** 解析 contributions 响应里的单个 plugin 条目。 */
    fun parsePluginEntry(entry: JSONObject): PluginContribution {
        val c = entry.optJSONObject("contributes")
        return PluginContribution(
            pkg = entry.optString("pkg", entry.optString("name")),
            version = entry.optString("version"),
            title = entry.optString("title"),
            icon = entry.optString("icon"),
            wants = strList(entry.opt("wants")),
            state = entry.optString("state", "ok"),
            native = entry.optBoolean("native", true),
            contributes = parseContributes(c, 1),
            issues = strList(entry.opt("issues")),
            capabilities = strList(entry.opt("capabilities")),
        )
    }

    /** 解析 GET /dsh-go/v1/contributions 响应，返回完整贡献点表与 limits。 */
    fun parseResponse(response: JSONObject): ContributionsResponse {
        val arr = response.optJSONArray("plugins")
        val out = ArrayList<PluginContribution>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                out.add(parsePluginEntry(p))
            }
        }
        return ContributionsResponse(
            v = response.optInt("v", 1),
            bridge = response.optString("bridge"),
            rev = response.optString("rev"),
            bootRev = response.optString("bootRev"),
            limits = Limits.parse(response.optJSONObject("limits")),
            plugins = out,
        )
    }

    /** 兼容旧签名：只取各插件的 Decl 列表。 */
    fun parseContributions(response: JSONObject): List<Decl> =
        parseResponse(response).plugins.map { it.contributes }
}
