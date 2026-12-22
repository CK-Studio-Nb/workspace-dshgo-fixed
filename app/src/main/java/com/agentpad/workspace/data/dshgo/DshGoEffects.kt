package com.agentpad.workspace.data.dshgo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * dsh-Go 效果白名单执行器 —— 对应源码 docs/plugins/actions.md、
 * sdk/plugin-kit/lib/bridge/effects.js 与 contributions.schema.json $defs.limits。
 *
 * 插件不能直接动 App：用户点按后插件只能返回「效果」，由 App 在白名单里执行。
 * 白名单 8 种：insert / command / open / link / toast / copy / refresh / patch。
 * 支持简写按 JSON 键顺序展开、静态效果限制、3 秒窗口、pending/deferred 延后效果。
 */
object DshGoEffects {

    enum class Kind { INSERT, COMMAND, OPEN, LINK, TOAST, COPY, REFRESH, PATCH }

    data class Effect(
        val kind: Kind,
        val text: String = "",
        val name: String = "",
        val args: String = "",
        val page: String = "",
        val url: String = "",
        val id: String = "",
        val data: JSONObject? = null,
    )

    /** 宿主回调：TOAST / COPY 由本执行器直接做，其余交给宿主。 */
    interface Host {
        fun onInsert(text: String)
        fun onCommand(name: String, args: String)
        fun onOpen(page: String)
        fun onLink(url: String)
        fun onRefresh(id: String)
        fun onPatch(id: String, data: JSONObject)
    }

    /** 清单里静态 effect 只能用前六种。 */
    val STATIC_KINDS = setOf(Kind.INSERT, Kind.COMMAND, Kind.OPEN, Kind.LINK, Kind.TOAST, Kind.COPY)
    /** 延后结果里只允许这四种。 */
    val DEFERRED_KINDS = setOf(Kind.INSERT, Kind.COPY, Kind.TOAST, Kind.PATCH)

    private val SHORTHAND_KEYS = setOf("insert", "toast", "copy", "link", "open", "command", "refresh", "patch")
    const val MAX_EFFECTS = 4
    const val WINDOW_MS = 3000L
    const val MAX_PATCH_BYTES = 16384
    const val MAX_ACTION_ARGS = 1024
    private val ACTION_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._:-]{0,63}$")

    /** 解析单个效果对象、效果数组或简写对象，统一展开成 Effect 列表。 */
    fun parse(value: Any?): List<Effect> {
        val arr = when (value) {
            is JSONArray -> value
            is JSONObject -> JSONArray().put(value)
            else -> return emptyList()
        }
        val out = ArrayList<Effect>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.addAll(parseOne(o))
        }
        return out
    }

    private fun parseOne(o: JSONObject): List<Effect> {
        val type = o.optString("type", "")
        if (type.isNotBlank()) {
            val e = parseTyped(type, o) ?: return emptyList()
            return listOf(e)
        }
        // 简写按 JSON 键顺序展开：{ copy: md, toast: '已复制' } 先复制再提示
        val out = ArrayList<Effect>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in SHORTHAND_KEYS) continue
            parseShorthand(key, o.opt(key))?.let { out.add(it) }
        }
        return out
    }

    private fun parseTyped(type: String, o: JSONObject): Effect? = when (type.lowercase()) {
        "insert" -> Effect(Kind.INSERT, text = o.optString("text"))
        "command" -> Effect(Kind.COMMAND, name = o.optString("name"), args = o.optString("args"))
        "open" -> Effect(Kind.OPEN, page = o.optString("page"))
        "link" -> Effect(Kind.LINK, url = o.optString("url"))
        "toast" -> Effect(Kind.TOAST, text = o.optString("text"))
        "copy" -> Effect(Kind.COPY, text = o.optString("text"))
        "refresh" -> Effect(Kind.REFRESH, id = o.optString("id"))
        "patch" -> Effect(Kind.PATCH, data = o.optJSONObject("data"), id = o.optString("id"))
        else -> null
    }

    private fun parseShorthand(key: String, v: Any?): Effect? = when (key) {
        "insert" -> Effect(Kind.INSERT, text = v as? String ?: "")
        "toast" -> Effect(Kind.TOAST, text = v as? String ?: "")
        "copy" -> Effect(Kind.COPY, text = v as? String ?: "")
        "link" -> Effect(Kind.LINK, url = v as? String ?: "")
        "open" -> Effect(Kind.OPEN, page = v as? String ?: "")
        "refresh" -> when (v) {
            is String -> Effect(Kind.REFRESH, id = v)
            is Boolean -> if (v) Effect(Kind.REFRESH) else null
            else -> null
        }
        "command" -> when (v) {
            is String -> Effect(Kind.COMMAND, name = v)
            is JSONObject -> Effect(Kind.COMMAND, name = v.optString("name"), args = v.optString("args"))
            else -> null
        }
        "patch" -> if (v is JSONObject) Effect(Kind.PATCH, data = v) else null
        else -> null
    }

    data class CheckResult(val effects: List<Effect>, val issues: List<String>, val violation: Boolean)

    /**
     * 校验：最多 limits.effectsPerInvoke(4) 个；staticOnly 只允许前六种；
     * link 仅 https 且 ≤ limits.linkChars；insert/copy/command/toast 按 limits 收紧；
     * patch ≤ 16 KiB；open 为 App 页面 id 或 panel:<本插件面板 id>。
     */
    fun check(
        value: Any?,
        staticOnly: Boolean = false,
        limits: DshGoContributions.Limits = DshGoContributions.Limits.DEFAULT,
        panels: Set<String> = emptySet(),
    ): CheckResult {
        val parsed = parse(value)
        val issues = ArrayList<String>()
        var violation = false
        if (parsed.size > limits.effectsPerInvoke) {
            issues.add("too many effects (max ${limits.effectsPerInvoke})")
            violation = true
        }
        val normalized = ArrayList<Effect>()
        val toastMax = limits.textChars["toast"] ?: 40
        for (e in parsed) {
            if (staticOnly && e.kind !in STATIC_KINDS) {
                issues.add("effect ${e.kind.name} not allowed in static manifest")
                violation = true
            }
            when (e.kind) {
                Kind.INSERT -> {
                    if (e.text.length !in 1..limits.insertChars) {
                        issues.add("insert length 1..${limits.insertChars}")
                        violation = true
                    }
                    normalized.add(e)
                }
                Kind.TOAST -> {
                    val t = if (e.text.length > toastMax) {
                        issues.add("toast truncated to $toastMax")
                        e.text.take(toastMax)
                    } else e.text
                    normalized.add(e.copy(text = t))
                }
                Kind.COPY -> {
                    if (e.text.length !in 1..limits.copyChars) {
                        issues.add("copy length 1..${limits.copyChars}")
                        violation = true
                    }
                    normalized.add(e)
                }
                Kind.LINK -> {
                    if (!e.url.startsWith("https://") || e.url.length > limits.linkChars) {
                        issues.add("link must be https and <=${limits.linkChars}")
                        violation = true
                    }
                    normalized.add(e)
                }
                Kind.COMMAND -> {
                    if (e.name.isEmpty() || e.name.contains("/") || e.args.length > limits.commandArgsChars) {
                        issues.add("bad command name/args")
                        violation = true
                    }
                    normalized.add(e)
                }
                Kind.OPEN -> {
                    val valid = e.page.isNotEmpty() && (
                        panels.isEmpty() || !e.page.startsWith("panel:") ||
                            e.page.removePrefix("panel:") in panels
                        )
                    if (!valid) { issues.add("bad open page"); violation = true }
                    normalized.add(e)
                }
                Kind.REFRESH -> normalized.add(e)
                Kind.PATCH -> {
                    val bytes = e.data?.toString()?.toByteArray()?.size ?: 0
                    if (e.data == null || bytes > MAX_PATCH_BYTES) {
                        issues.add("patch data <= $MAX_PATCH_BYTES bytes")
                        violation = true
                    }
                    normalized.add(e)
                }
            }
        }
        return CheckResult(normalized.take(limits.effectsPerInvoke), issues, violation)
    }

    /** 视图点按动作 id 与 args 约束（actions.md）。 */
    fun checkAction(id: String, args: JSONObject): List<String> {
        val issues = ArrayList<String>()
        if (!ACTION_ID.matches(id)) issues.add("bad action id: $id")
        if (args.toString().toByteArray().size > MAX_ACTION_ARGS) issues.add("action args > 1 KiB")
        return issues
    }

    /** 从真实点按时间算起 3 秒（limits.viewTimeoutMs）窗口内才执行效果。 */
    fun withinWindow(
        tapTimeMs: Long,
        limits: DshGoContributions.Limits = DshGoContributions.Limits.DEFAULT,
    ): Boolean = System.currentTimeMillis() - tapTimeMs <= limits.viewTimeoutMs

    /** 执行：TOAST / COPY 直接做，其余转给宿主。返回执行日志。 */
    fun execute(c: Context, effects: List<Effect>, host: Host): List<String> {
        val log = ArrayList<String>()
        for (e in effects) {
            when (e.kind) {
                Kind.TOAST -> {
                    Toast.makeText(c, e.text, Toast.LENGTH_SHORT).show()
                    log.add("toast: ${e.text}")
                }
                Kind.COPY -> {
                    val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("dsh-go", e.text))
                    log.add("copy: ${e.text.take(24)}")
                }
                Kind.INSERT -> { host.onInsert(e.text); log.add("insert: ${e.text.take(24)}") }
                Kind.COMMAND -> { host.onCommand(e.name, e.args); log.add("command: ${e.name}") }
                Kind.OPEN -> { host.onOpen(e.page); log.add("open: ${e.page}") }
                Kind.LINK -> { host.onLink(e.url); log.add("link: ${e.url.take(48)}") }
                Kind.REFRESH -> { host.onRefresh(e.id); log.add("refresh: ${e.id}") }
                Kind.PATCH -> {
                    if (e.data != null) host.onPatch(e.id, e.data)
                    log.add("patch: ${e.id}")
                }
            }
        }
        return log
    }

    /** 3 秒窗口版执行：迟到效果静默丢弃并返回 "late"。 */
    fun executeWithinWindow(
        c: Context,
        effects: List<Effect>,
        host: Host,
        tapTimeMs: Long,
        limits: DshGoContributions.Limits = DshGoContributions.Limits.DEFAULT,
    ): List<String> = if (withinWindow(tapTimeMs, limits)) execute(c, effects, host) else listOf("late: dropped")

    data class Pending(val label: String, val timeoutMs: Int)
    data class Deferred(val pending: Pending, val ok: Boolean, val issues: List<String>)

    /**
     * 解析 pending / result 声明。延后结果里只允许 insert / copy / toast / patch。
     * pending.label ≤16 字，timeoutMs 1–60 秒（缺省 30 秒，超出按边界算）。
     */
    fun checkDeferred(
        o: JSONObject,
        limits: DshGoContributions.Limits = DshGoContributions.Limits.DEFAULT,
    ): Deferred {
        val issues = ArrayList<String>()
        val p = o.opt("pending")
        val pending = when (p) {
            is Boolean -> Pending("", if (p) limits.pendingDefaultMs else 0)
            is JSONObject -> Pending(
                p.optString("label").take(limits.pendingLabelChars),
                p.optInt("timeoutMs", limits.pendingDefaultMs)
                    .coerceIn(limits.pendingMinMs, limits.pendingMaxMs),
            )
            else -> Pending("", limits.pendingDefaultMs)
        }
        var ok = true
        val resultVal = o.opt("result")
        if (resultVal is JSONObject || resultVal is JSONArray) {
            val r = check(resultVal, limits = limits)
            for (e in r.effects) {
                if (e.kind !in DEFERRED_KINDS) {
                    issues.add("deferred ${e.kind.name} not allowed")
                    ok = false
                }
            }
        }
        return Deferred(pending, ok, issues)
    }

    /**
     * pending 结算器：每插件同时最多 limits.pendingPerPlugin(2) 个；
     * 完成 / 超时 / 取消 / 断开四者先到先算，只结算一次，迟到结果丢弃。
     */
    class PendingTracker(private val limits: DshGoContributions.Limits = DshGoContributions.Limits.DEFAULT) {
        private data class Entry(
            val pkg: String,
            val token: String,
            val startMs: Long,
            val timeoutMs: Int,
            val listener: (String) -> Unit,
        )

        private val active = LinkedHashMap<String, Entry>()

        fun activeCount(pkg: String): Int = active.values.count { it.pkg == pkg }

        fun begin(pkg: String, pending: Pending, listener: (String) -> Unit): String? {
            if (activeCount(pkg) >= limits.pendingPerPlugin) return null
            val token = "$pkg#${System.nanoTime()}"
            active[token] = Entry(pkg, token, System.currentTimeMillis(), pending.timeoutMs, listener)
            return token
        }

        /** 结算：reason = done | timeout | cancel | disconnect；只首次生效。 */
        fun settle(token: String, reason: String, effects: List<Effect> = emptyList(), host: Host? = null, c: Context? = null) {
            val e = active.remove(token) ?: return
            e.listener(reason)
            if (reason == "done" && c != null && host != null) {
                val allowed = effects.filter { it.kind in DEFERRED_KINDS }
                val checked = check(JSONArray().apply { allowed.forEach { put(it.toJson()) } }, limits = limits)
                execute(c, checked.effects, host)
            }
        }

        /** 清理所有已超时项，返回超时 token 列表。 */
        fun reap(): List<String> {
            val now = System.currentTimeMillis()
            val expired = active.values.filter { now - it.startMs > it.timeoutMs }.map { it.token }
            expired.forEach { settle(it, "timeout") }
            return expired
        }

        fun cancelAll(reason: String = "disconnect"): List<String> {
            val tokens = active.keys.toList()
            tokens.forEach { settle(it, reason) }
            return tokens
        }

        private fun Effect.toJson(): JSONObject = JSONObject().apply {
            put("type", kind.name.lowercase())
            when (kind) {
                Kind.INSERT, Kind.COPY, Kind.TOAST -> put("text", text)
                Kind.PATCH -> { put("id", id); data?.let { put("data", it) } }
                else -> Unit
            }
        }
    }
}
