package com.agentpad.workspace.data.dshgo

import android.content.Context
import android.content.SharedPreferences

/**
 * dsh-Go 座位系统（seams / slot / seat）—— 对应源码 app/lib/plugins/seams/：
 * slot_catalog.dart、seat_models.dart、seat_planner.dart、adapters 目录。
 *
 * 源码里一份插件通过 seam 声明它占据哪个座位（seat），座位按 slot_catalog 的
 * SlotKind / SlotScope / SeatPriority / SeatPolicy 映射到 native / island / webLink / hidden
 * 四种渲染模式。每个第三方占用者先试 native adapter（schema_config → cordis →
 * dsh_ui_panel → pet），其次 web island，最后 "open in DSH Web"，都没有则 hidden。
 * 无第三方占用者时不渲染，页面保持不变。
 */
object DshGoSeats {

    /** 源码 seat_models.dart / seat_planner.dart 的 SeatMode。 */
    enum class SeatMode { NATIVE, ISLAND, WEB_LINK, HIDDEN }

    /** 源码 slot_catalog.dart 的槽位基数。 */
    enum class SlotKind { SINGLE, LIST, KEYED, CHAIN, HOC }

    /** 源码 slot_catalog.dart 的组件作用域。 */
    enum class SlotScope { ROOT, SESSION, SESSION_MAYBE, MESSAGE }

    /** 源码 slot_catalog.dart 的优先级带。 */
    enum class SeatPriority { P0, P1, P2, MESSAGE, OTHER, NEVER }

    /** 源码 slot_catalog.dart 的岛形态。 */
    enum class IslandForm { PAGE, PANEL, OVERLAY, PROBE }

    /** 源码 ui.json 的用户覆盖。 */
    enum class SeatOverride { NATIVE, ISLAND, WEB, HIDDEN }

    /** 源码 seat_planner.dart 的原生覆盖度。 */
    enum class NativeCoverage { FULL, PARTIAL }

    /** 源码 slot_catalog.dart 的推断方式。 */
    enum class SlotInference { NONE, BUNDLE_CONFIG, ROW_CONFIG }

    /** 源码 slot_catalog.dart 的 SeatPolicy。 */
    data class SeatPolicy(
        val priority: SeatPriority,
        val islands: Set<IslandForm> = emptySet(),
        val needsOccupancy: Boolean = false,
        val masks: Boolean = true,
        val optIn: Boolean = false,
        val webLink: Boolean = true,
        val inference: SlotInference = SlotInference.NONE,
    ) {
        val seatable: Boolean get() = priority != SeatPriority.NEVER
        val masksOfficial: Boolean get() = needsOccupancy && masks

        companion object {
            val P0_PAGE = SeatPolicy(SeatPriority.P0, setOf(IslandForm.PAGE))
            val P0_BUNDLE_CONFIG = SeatPolicy(SeatPriority.P0, setOf(IslandForm.PAGE), inference = SlotInference.BUNDLE_CONFIG)
            val P0_ROW_CONFIG = SeatPolicy(SeatPriority.P0, setOf(IslandForm.PAGE), inference = SlotInference.ROW_CONFIG)
            val P0_ENTRY = SeatPolicy(SeatPriority.P0)
            val P1_PANEL = SeatPolicy(SeatPriority.P1, setOf(IslandForm.PANEL), needsOccupancy = true)
            val P1_MASKED_PAGE = SeatPolicy(SeatPriority.P1, setOf(IslandForm.PAGE), needsOccupancy = true)
            val P1_VIEW_PAGE = SeatPolicy(SeatPriority.P1, setOf(IslandForm.PAGE), needsOccupancy = true, masks = false)
            val P2_OVERLAY = SeatPolicy(SeatPriority.P2, setOf(IslandForm.OVERLAY), needsOccupancy = true, optIn = true)
            val P2_NATIVE = SeatPolicy(SeatPriority.P2, webLink = false)
            val MESSAGE = SeatPolicy(SeatPriority.MESSAGE)
            val OTHER = SeatPolicy(SeatPriority.OTHER)
            val NEVER = SeatPolicy(SeatPriority.NEVER, webLink = false)
        }
    }

    /** 源码 slot_catalog.dart 的 SlotInfo + 本工程 UI 展示信息。 */
    data class Slot(
        val id: String,
        val label: String,
        val defaultMode: SeatMode,
        val maxItems: Int,
        val kind: SlotKind = SlotKind.SINGLE,
        val scope: SlotScope = SlotScope.SESSION,
        val policy: SeatPolicy = SeatPolicy.OTHER,
        val replacesShippedUi: Boolean = false,
        val wrapsOwnerContent: Boolean = false,
        val synthetic: Boolean = false,
    ) {
        val seatable: Boolean get() = policy.seatable
        val needsSession: Boolean get() = scope == SlotScope.SESSION
    }

    /** 源码 slot_catalog.dart 的 catalog release。 */
    const val CATALOG_RELEASE = "0.3.0-rc.2"

    /** 完整槽位目录：保留原有 8 项 id，补齐 kind / scope / policy。 */
    val SLOT_CATALOG: List<Slot> = listOf(
        Slot("composer.strip", "输入条插件按钮", SeatMode.NATIVE, 6,
            SlotKind.SINGLE, SlotScope.SESSION, SeatPolicy.P1_PANEL),
        Slot("composer.actions", "输入框上方胶囊行", SeatMode.NATIVE, 2,
            SlotKind.LIST, SlotScope.SESSION, SeatPolicy.P2_NATIVE),
        Slot("message.menu", "消息插件菜单", SeatMode.NATIVE, 8,
            SlotKind.LIST, SlotScope.MESSAGE, SeatPolicy.MESSAGE),
        Slot("message.actions", "消息菜单与选词工具栏", SeatMode.NATIVE, 2,
            SlotKind.LIST, SlotScope.MESSAGE, SeatPolicy.MESSAGE),
        Slot("chat.panel", "会话原生面板", SeatMode.NATIVE, 4,
            SlotKind.KEYED, SlotScope.SESSION, SeatPolicy.P1_VIEW_PAGE),
        Slot("panels", "对话详情插件页签", SeatMode.NATIVE, 4,
            SlotKind.KEYED, SlotScope.SESSION, SeatPolicy.P1_PANEL),
        Slot("settings.seat", "设置座位", SeatMode.ISLAND, 12,
            SlotKind.KEYED, SlotScope.ROOT, SeatPolicy.P0_BUNDLE_CONFIG),
        Slot("status.strip", "状态条", SeatMode.ISLAND, 4,
            SlotKind.CHAIN, SlotScope.ROOT, SeatPolicy.P2_OVERLAY),
        Slot("island.dock", "岛 / 常驻卡", SeatMode.ISLAND, 6,
            SlotKind.LIST, SlotScope.ROOT, SeatPolicy.P1_PANEL),
        Slot("web.shortcut", "网页快捷项", SeatMode.WEB_LINK, 12,
            SlotKind.LIST, SlotScope.ROOT, SeatPolicy.OTHER),
        Slot("pet.overlay", "桌宠悬浮窗", SeatMode.NATIVE, 1,
            SlotKind.SINGLE, SlotScope.ROOT, SeatPolicy.P2_OVERLAY),
    )

    fun slot(id: String): Slot? = SLOT_CATALOG.firstOrNull { it.id == id }

    /** 源码 seat_models.dart 的 SlotOccupant。 */
    data class SlotOccupant(
        val slot: String,
        val packageName: String,
        val cell: String = "",
        val order: Int = 0,
        val label: String? = null,
        val official: Boolean = false,
        val inferred: Boolean = false,
    )

    /** 源码 seat_models.dart 的 PluginClientInfo。 */
    data class PluginClientInfo(
        val packageName: String,
        val hasClient: Boolean = false,
        val rev: String? = null,
        val official: Boolean = false,
        val enabled: Boolean = false,
        val installed: Boolean = false,
        val version: String? = null,
        val rowIds: List<String> = emptyList(),
        val configNamespaces: List<String> = emptyList(),
        val fallbackNamespaces: List<String> = emptyList(),
        val panels: List<String> = emptyList(),
        val pet: String? = null,
    )

    /** 源码 seat_planner.dart 的 SeatItem。 */
    data class SeatItem(
        val occupant: SlotOccupant,
        val mode: SeatMode,
        val adapter: String? = null,
        val islandForm: IslandForm? = null,
        val configNamespace: String? = null,
        val override: SeatOverride? = null,
    )

    /** 源码 seat_planner.dart 的 IslandBudget。 */
    class IslandBudget(private val maxIslands: Int = 3) {
        private var used = 0
        fun canOpen(form: IslandForm): Boolean {
            if (form == IslandForm.PROBE) return false
            if (used >= maxIslands) return false
            used++
            return true
        }
        fun reset() { used = 0 }
    }

    /** 源码 seat_planner.dart 的 NativeSlotAdapter 协议。 */
    interface NativeSlotAdapter {
        val id: String
        val slots: Set<String>
        fun canRender(o: SlotOccupant, info: PluginClientInfo): Boolean
        fun coverage(o: SlotOccupant): NativeCoverage = NativeCoverage.FULL
    }

    /** 源码 adapters/ 下的四类适配器标识与规则。 */
    object Adapters {
        const val SCHEMA_CONFIG = "schema_config"
        const val CORDIS = "cordis"
        const val DSH_UI_PANEL = "dsh_ui_panel"
        const val PET = "pet"

        val ALL = listOf(SCHEMA_CONFIG, CORDIS, DSH_UI_PANEL, PET)
    }

    /** 源码 SlotAdapterRegistry.standard() 顺序：schema_config → cordis → dsh_ui_panel → pet。 */
    class SlotAdapterRegistry(adapters: Iterable<NativeSlotAdapter> = emptyList()) {
        private val _adapters = ArrayList<NativeSlotAdapter>()
        val adapters: List<NativeSlotAdapter> get() = _adapters

        init { adapters.forEach { register(it) } }

        fun register(adapter: NativeSlotAdapter) {
            val at = _adapters.indexOfFirst { it.id == adapter.id }
            if (at < 0) _adapters.add(adapter) else _adapters[at] = adapter
        }

        fun adapterFor(o: SlotOccupant, info: PluginClientInfo): NativeSlotAdapter? =
            _adapters.firstOrNull { o.slot in it.slots && it.canRender(o, info) }

        companion object {
            fun standard(): SlotAdapterRegistry = SlotAdapterRegistry(
                listOf(
                    object : NativeSlotAdapter {
                        override val id = Adapters.SCHEMA_CONFIG
                        override val slots = setOf("settings.seat", "plugins.bundle.config", "plugins.row.config")
                        override fun canRender(o: SlotOccupant, info: PluginClientInfo) =
                            info.configNamespaces.isNotEmpty() || info.fallbackNamespaces.isNotEmpty()
                    },
                    object : NativeSlotAdapter {
                        override val id = Adapters.CORDIS
                        override val slots = setOf("composer.strip", "message.menu", "status.strip", "settings.seat")
                        override fun canRender(o: SlotOccupant, info: PluginClientInfo) =
                            info.hasClient && o.cell.isNotEmpty()
                        override fun coverage(o: SlotOccupant) = NativeCoverage.PARTIAL
                    },
                    object : NativeSlotAdapter {
                        override val id = Adapters.DSH_UI_PANEL
                        override val slots = setOf("chat.panel", "panels")
                        override fun canRender(o: SlotOccupant, info: PluginClientInfo) =
                            info.panels.isNotEmpty() || o.cell.startsWith("panel:")
                    },
                    object : NativeSlotAdapter {
                        override val id = Adapters.PET
                        override val slots = setOf("pet.overlay")
                        override fun canRender(o: SlotOccupant, info: PluginClientInfo) =
                            info.pet != null || o.cell in setOf("codex", "linxin")
                    },
                ),
            )
        }
    }

    /** 源码 seat_models.dart 的 SeatPlacement：一个插件在某个槽位的落位。 */
    data class SeatPlacement(
        val pluginName: String,
        val slotId: String,
        val mode: SeatMode,
        val adapter: String,
        val priority: SeatPriority = SeatPriority.OTHER,
        val islandForm: IslandForm? = null,
        val override: SeatOverride? = null,
    )

    private const val PREFS = "dshgo_seats"
    private const val KEY_MODE = "mode_"
    private const val KEY_HIDDEN = "hidden"
    private const val KEY_ADAPTER = "adapter_"
    private const val KEY_OVERRIDE = "override_"

    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun modeFor(c: Context, slotId: String): SeatMode {
        val saved = prefs(c).getString(KEY_MODE + slotId, "") ?: ""
        if (saved.isNotEmpty()) {
            runCatching { return SeatMode.valueOf(saved) }
        }
        return slot(slotId)?.defaultMode ?: SeatMode.HIDDEN
    }

    fun setMode(c: Context, slotId: String, mode: SeatMode) {
        prefs(c).edit().putString(KEY_MODE + slotId, mode.name).apply()
    }

    fun isHidden(c: Context, pluginName: String): Boolean =
        pluginName in (prefs(c).getStringSet(KEY_HIDDEN, emptySet()) ?: emptySet())

    fun setHidden(c: Context, pluginName: String, hidden: Boolean) {
        val s = (prefs(c).getStringSet(KEY_HIDDEN, emptySet()) ?: emptySet()).toMutableSet()
        if (hidden) s.add(pluginName) else s.remove(pluginName)
        prefs(c).edit().putStringSet(KEY_HIDDEN, s).apply()
    }

    fun adapterFor(c: Context, pluginName: String): String =
        prefs(c).getString(KEY_ADAPTER + pluginName, Adapters.CORDIS) ?: Adapters.CORDIS

    fun setAdapter(c: Context, pluginName: String, adapter: String) {
        prefs(c).edit().putString(KEY_ADAPTER + pluginName, adapter).apply()
    }

    /** ui.json 的每槽位覆盖：override_<slot>|<pkg> = NATIVE|ISLAND|WEB|HIDDEN。 */
    class SeatOverrides(private val map: Map<String, SeatOverride>) {
        fun lookup(slot: String, pkg: String): SeatOverride? = map["$slot|$pkg"]
        companion object {
            fun load(c: Context): SeatOverrides {
                val p = prefs(c)
                val out = HashMap<String, SeatOverride>()
                for (k in p.all.keys) {
                    if (!k.startsWith(KEY_OVERRIDE)) continue
                    runCatching {
                        val v = p.getString(k, "") ?: ""
                        if (v.isNotEmpty()) out[k.removePrefix(KEY_OVERRIDE)] = SeatOverride.valueOf(v)
                    }
                }
                return SeatOverrides(out)
            }
            fun set(c: Context, slot: String, pkg: String, override: SeatOverride?) {
                val key = KEY_OVERRIDE + "$slot|$pkg"
                if (override == null) prefs(c).edit().remove(key).apply()
                else prefs(c).edit().putString(key, override.name).apply()
            }
        }
    }

    fun infoOf(p: com.agentpad.workspace.data.DshGoPluginStore.Plugin): PluginClientInfo {
        return PluginClientInfo(
            packageName = p.name,
            hasClient = true,
            enabled = true,
            installed = true,
            version = p.version,
            configNamespaces = listOf(p.name),
            panels = listOf(p.name),
            pet = if ("pet" in p.tags) "codex" else null,
        )
    }

    /**
     * 源码 seat_planner.dart 的完整规划：
     * 过滤 official 与重复 cell、按 order 排序、ui.json override → native adapter →
     * island(受 IslandBudget 与 optIn 约束) → webLink → hidden。
     * 无第三方占用者或 slot 不可落位时返回空列表（页面保持不变）。
     */
    fun planSlot(
        slotId: String,
        occupants: List<SlotOccupant>,
        overrides: SeatOverrides = SeatOverrides(emptyMap()),
        budget: IslandBudget = IslandBudget(),
        registry: SlotAdapterRegistry = SlotAdapterRegistry.standard(),
        webAvailable: Boolean = true,
        inventoryOfficial: Set<String> = emptySet(),
        sessionId: String? = null,
    ): List<SeatItem> {
        val s = slot(slotId) ?: return emptyList()
        val policy = s.policy
        if (!policy.seatable) return emptyList()
        if (s.needsSession && sessionId == null && s.scope == SlotScope.SESSION) return emptyList()

        val seen = HashSet<Pair<String, String>>()
        val ordered = occupants.mapIndexed { index, o -> index to o }
            .filter { (_, o) -> o.slot == slotId && !o.official && o.packageName !in inventoryOfficial }
            .filter { (_, o) -> seen.add(o.packageName to o.cell) }
            .sortedWith(compareBy<Pair<Int, SlotOccupant>> { it.second.order }.thenBy { it.first })

        val nativeCellPackages = ordered.filter { (_, o) ->
            o.cell.startsWith("panel:") || o.cell == "schema" || o.cell == "pet"
        }.map { it.second.packageName }.toSet()

        val items = ArrayList<SeatItem>()
        for ((_, o) in ordered) {
            val override = overrides.lookup(slotId, o.packageName)
            if (override == SeatOverride.HIDDEN || isHiddenName(o.packageName)) {
                items.add(SeatItem(o, SeatMode.HIDDEN, override = override))
                continue
            }
            val adapter = if (override == null || override == SeatOverride.NATIVE) {
                registry.adapterFor(o, PluginClientInfo(o.packageName, hasClient = true, enabled = true, panels = listOf(o.cell)))
            } else null
            if (adapter != null) {
                items.add(SeatItem(o, SeatMode.NATIVE, adapter = adapter.id, override = override))
                if (override == null && adapter.coverage(o) == NativeCoverage.PARTIAL) {
                    val rest = webItem(s, policy, o, budget, webAvailable, override)
                    if (rest != null) items.add(rest)
                }
                continue
            }
            if (o.packageName in nativeCellPackages && override != SeatOverride.WEB) {
                items.add(SeatItem(o, SeatMode.HIDDEN, override = override))
                continue
            }
            items.add(webItem(s, policy, o, budget, webAvailable, override) ?: SeatItem(o, SeatMode.HIDDEN, override = override))
        }
        return items
    }

    private fun webItem(
        s: Slot,
        policy: SeatPolicy,
        o: SlotOccupant,
        budget: IslandBudget,
        webAvailable: Boolean,
        override: SeatOverride?,
    ): SeatItem? {
        val placementForm = when (s.id) {
            "chat.panel", "panels", "settings.seat" -> IslandForm.PAGE
            "island.dock", "status.strip" -> IslandForm.PANEL
            "pet.overlay" -> IslandForm.OVERLAY
            else -> null
        }
        if (placementForm != null && placementForm in policy.islands &&
            override != SeatOverride.WEB &&
            (!policy.optIn || override == SeatOverride.ISLAND) &&
            webAvailable && budget.canOpen(placementForm)
        ) {
            return SeatItem(o, SeatMode.ISLAND, islandForm = placementForm, override = override)
        }
        if (webAvailable && policy.webLink) return SeatItem(o, SeatMode.WEB_LINK, override = override)
        return null
    }

    /** 会话内隐藏偏好（按库名匹配，兼容旧签名）。 */
    private fun isHiddenName(pkg: String): Boolean = pkg in hiddenPackageNames
    private var hiddenPackageNames: Set<String> = emptySet()

    /** 从 SharedPreferences 同步隐藏集合，供 planSlot 使用。 */
    fun syncHidden(c: Context): Set<String> {
        hiddenPackageNames = prefs(c).getStringSet(KEY_HIDDEN, emptySet()) ?: emptySet()
        return hiddenPackageNames
    }

    /**
     * 源码 seat_planner.dart 的规划兼容入口：给定插件的候选槽位，按优先级 + 用户偏好 +
     * 容量得出最终落位。HIDDEN 的插件、不可落位的槽位、超出 maxItems 的直接跳过。
     */
    fun plan(c: Context, pluginName: String, candidateSlotIds: List<String>): List<SeatPlacement> {
        syncHidden(c)
        val overrides = SeatOverrides.load(c)
        val used = HashMap<String, Int>()
        val out = ArrayList<SeatPlacement>()
        for (sid in candidateSlotIds) {
            val s = slot(sid) ?: continue
            if (!s.seatable) continue
            val n = used[sid] ?: 0
            if (n >= s.maxItems) continue
            val occ = SlotOccupant(sid, pluginName, cell = pluginName, order = n)
            val items = planSlot(sid, listOf(occ), overrides, IslandBudget(1), webAvailable = true)
            val best = items.firstOrNull { it.mode != SeatMode.HIDDEN } ?: continue
            val mode = if (modeFor(c, sid) == SeatMode.HIDDEN) best.mode else modeFor(c, sid)
            if (mode == SeatMode.HIDDEN) continue
            val adapter = best.adapter ?: adapterFor(c, pluginName)
            out.add(SeatPlacement(pluginName, sid, mode, adapter, s.policy.priority, best.islandForm, best.override))
            used[sid] = n + 1
        }
        return out
    }

    /** 槽位 → 落在该槽位的插件模式名（供 UI 快速显示）。 */
    fun modeLabel(mode: SeatMode): String = when (mode) {
        SeatMode.NATIVE -> "原生"
        SeatMode.ISLAND -> "岛"
        SeatMode.WEB_LINK -> "网页"
        SeatMode.HIDDEN -> "隐藏"
    }

    fun priorityLabel(p: SeatPriority): String = when (p) {
        SeatPriority.P0 -> "P0"
        SeatPriority.P1 -> "P1"
        SeatPriority.P2 -> "P2"
        SeatPriority.MESSAGE -> "消息"
        SeatPriority.OTHER -> "其他"
        SeatPriority.NEVER -> "不落位"
    }
}
