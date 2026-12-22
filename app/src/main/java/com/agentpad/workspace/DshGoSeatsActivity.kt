package com.agentpad.workspace

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentpad.workspace.data.DshGoPluginStore
import com.agentpad.workspace.data.dshgo.*
import com.agentpad.workspace.ui.*

/**
 * dsh-Go 会话内原生 UI —— 对应源码 app/lib/ui/plugins/native/ 与
 * app/lib/ui/plugins/islands/ / seats/。
 *
 * 源码里插件通过 seam 落位到五个会话座位：
 *   composer.strip  输入条插件按钮
 *   message.menu    消息插件菜单
 *   chat.panel      会话原生面板
 *   settings.seat   设置座位 / 状态岛
 *   island.dock     岛 / 常驻卡
 * 本页用 DshGoSeats.plan() 规划已安装插件的落位，把每个座位真实渲染出来，
 * 并接入 24 个原生能力桥接、连接器账号、市场统计。
 */
class DshGoSeatsActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent { AgentTheme { Content() } }
    }

    @Composable
    private fun Content() {
        val context = LocalContext.current
        val all = remember { DshGoPluginStore.loadPlugins(context) }
        var revision by remember { mutableIntStateOf(0) }
        val installedNames = remember(revision) { DshGoPluginStore.installedPlugins(context) }
        val enabledNames = remember(revision) { DshGoPluginStore.enabledPlugins(context) }
        val installed = remember(revision) { all.filter { it.name in installedNames && it.name in enabledNames } }

        var tab by remember { mutableIntStateOf(0) } // 0 座位 1 原生能力 2 连接器 3 统计

        SubPage(
            title = "会话内插件座位",
            subtitle = "composer · menu · panel · island —— 一份插件落在会话的每个位置",
            onBack = { finish() },
            scrollable = false,
        ) {
            Column(Modifier.fillMaxSize()) {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("座位") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("原生能力") })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("连接器") })
                    Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("统计") })
                    Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text("视图/效果") })
                }
                Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    when (tab) {
                        0 -> SeatsTab(context, installed)
                        1 -> CapabilitiesTab(context)
                        2 -> ConnectorsTab(context)
                        3 -> StatsTab(context, installedNames)
                        4 -> ViewEffectsTab(context)
                    }
                }
            }
        }
    }

    // ---------------- 座位：composer / menu / panel / island ----------------
    @Composable
    private fun SeatsTab(context: android.content.Context, installed: List<DshGoPluginStore.Plugin>) {
        val seatIds = listOf("composer.strip", "message.menu", "chat.panel", "settings.seat", "island.dock")
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("已启用 ${installed.size} 个插件 · catalog ${DshGoSeats.CATALOG_RELEASE} · SlotKind/SlotScope/SeatPriority + 四适配器",
                fontSize = 12.sp, color = AColors.Muted)
            if (installed.isEmpty()) {
                EmptyHint("去 dsh-Go 插件中心安装并启用插件，座位会自动出现")
                return@Column
            }
            for (seatId in seatIds) {
                val slot = DshGoSeats.slot(seatId) ?: continue
                val overrides = DshGoSeats.SeatOverrides.load(context)
                val occupants = installed.mapIndexed { idx, p ->
                    DshGoSeats.SlotOccupant(seatId, p.name, cell = p.category, order = idx, label = p.title)
                }
                val items = DshGoSeats.planSlot(
                    seatId, occupants, overrides, DshGoSeats.IslandBudget(),
                    DshGoSeats.SlotAdapterRegistry.standard(), webAvailable = true, sessionId = "active",
                ).filter { it.mode != DshGoSeats.SeatMode.HIDDEN }
                val byName = installed.associateBy { it.name }
                val placements = items.mapNotNull { item ->
                    val p = byName[item.occupant.packageName] ?: return@mapNotNull null
                    val place = DshGoSeats.SeatPlacement(
                        p.name, seatId, item.mode, item.adapter ?: DshGoSeats.Adapters.CORDIS,
                        slot.policy.priority, item.islandForm, item.override,
                    )
                    place to p
                }
                SectionLabel("${slot.label}  ·  ${slot.id}  ·  ${slot.kind}/${slot.scope}/${DshGoSeats.priorityLabel(slot.policy.priority)}")
                SeatStrip(placements)
            }
        }
    }

    @Composable
    private fun SeatStrip(items: List<Pair<DshGoSeats.SeatPlacement, DshGoPluginStore.Plugin>>) {
        if (items.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(AColors.SurfaceAlt).padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("（空座位）", fontSize = 12.sp, color = AColors.Muted)
            }
            return
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { (place, p) ->
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp))
                        .background(AColors.Surface).padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column {
                        Text(p.title.ifBlank { p.name }, fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                        Text("${DshGoSeats.modeLabel(place.mode)} · ${place.adapter}",
                            fontSize = 10.sp, color = AColors.Muted,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }

    // ---------------- 原生能力桥接 ----------------
    @Composable
    private fun CapabilitiesTab(context: android.content.Context) {
        val (total, done) = DshGoRuntime.summary()
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("原生模块 $done / $total · 每个模块对应源码一条 MethodChannel `dsh/...`",
                fontSize = 12.sp, color = AColors.Muted)
            SectionLabel("真实能力测试")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniButton("打开链接") { DshGoRuntime.openUrl(context, "https://go.chimneys.ai") }
                MiniButton("分享文本") { DshGoRuntime.shareText(context, "来自 dsh-Go 插件中心") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniButton("通知") { DshGoRuntime.showNotification(context, "dsh-Go", "原生能力桥接正常") }
                MiniButton("语音") { DshGoRuntime.speak(context, "dsh-Go 原生能力已就绪") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniButton("选文件") { DshGoRuntime.pickFile(context) }
                MiniButton("拨号") { DshGoRuntime.dial(context, "10086") }
            }
            SectionLabel("模块清单")
            DshGoRuntime.CAPABILITIES.forEach { cap ->
                AgentCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(cap.module, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                            Text(cap.channel, fontSize = 11.sp, color = AColors.Accent,
                                modifier = Modifier.padding(top = 2.dp))
                            Text(cap.description, fontSize = 11.sp, color = AColors.Muted,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        Text("✓", fontSize = 14.sp, color = AColors.Accent)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            SectionLabel("诊断快照")
            val diag = remember { DshGoRuntime.diagnostics(context) }
            AgentCard {
                diag.forEach { (k, v) ->
                    Text("$k : $v", fontSize = 11.sp, color = AColors.InkSoft)
                }
            }
        }
    }

    @Composable
    private fun MiniButton(label: String, onClick: () -> Unit) {
        OutlinedButton(onClick = onClick) {
            Text(label, fontSize = 12.sp)
        }
    }

    // ---------------- 视图组件树 + 效果白名单 ----------------
    @Composable
    private fun ViewEffectsTab(context: android.content.Context) {
        var preview by remember { mutableStateOf(SAMPLE_VIEW) }
        var log by remember { mutableStateOf("点组件按钮 / 选项 / 提交，效果会在这里执行并记录") }
        val onLog: (String) -> Unit = { msg -> log = msg }
        val onPreview: (String) -> Unit = { value ->
            try { preview = org.json.JSONObject(SAMPLE_VIEW).apply {
                val kv = getJSONArray("children").optJSONObject(0)
                kv?.put("value", value)
            }.toString() } catch (_: Exception) {}
        }
        val host = remember(context, onLog, onPreview) {
            object : DshGoEffects.Host {
                override fun onInsert(text: String) { onLog("insert → 放进输入框：$text") }
                override fun onCommand(name: String, args: String) { onLog("command → $name($args)") }
                override fun onOpen(page: String) { onLog("open → $page") }
                override fun onLink(url: String) {
                    onLog("link → $url")
                    DshGoRuntime.openUrl(context, url)
                }
                override fun onRefresh(id: String) { onLog("refresh → ${id.ifBlank { "本面板" }}") }
                override fun onPatch(id: String, data: org.json.JSONObject) {
                    onLog("patch → $data")
                    onPreview(data.optString("value", ""))
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(14.dp).verticalScroll(rememberScrollState())) {
            Text("插件视图 = JSON 组件树；点按返回效果，由 App 在白名单执行",
                fontSize = 12.sp, color = AColors.Muted)
            Text("效果白名单：insert · command · open · link · toast · copy · refresh · patch",
                fontSize = 11.sp, color = AColors.Faint, modifier = Modifier.padding(top = 2.dp))
            SectionLabel("实时组件树预览")
            val parsedView = remember(preview) {
                try { org.json.JSONObject(preview) } catch (_: Exception) { null }
            }
            AgentCard {
                if (parsedView != null) {
                    DshGoViewRenderer.Render(
                        view = parsedView,
                        onAction = { id, args ->
                            val effObj = org.json.JSONObject().put("type", "toast")
                                .put("text", "动作 $id 已触发")
                            val checked = DshGoEffects.check(effObj)
                            DshGoEffects.execute(context, checked.effects, host)
                            log = "action $id · args=$args · 效果 ${checked.effects.size} 个"
                        },
                        onSubmit = { values -> log = "form.submit → $values" },
                    )
                } else {
                    Text("视图 JSON 解析失败", fontSize = 12.sp, color = AColors.Muted)
                }
            }
            SectionLabel("效果白名单自检")
            val checks = remember {
                listOf(
                    "insert(正常)" to DshGoEffects.check(org.json.JSONObject().put("insert", "填入输入框")),
                    "copy+toast(简写)" to DshGoEffects.check(org.json.JSONObject()
                        .put("copy", "复制文本").put("toast", "已复制")),
                    "link(http 违规)" to DshGoEffects.check(org.json.JSONObject()
                        .put("type", "link").put("url", "http://x.com")),
                    "静态含 patch(违规)" to DshGoEffects.check(org.json.JSONObject()
                        .put("type", "patch").put("data", org.json.JSONObject()), staticOnly = true),
                )
            }
            checks.forEach { (name, r) ->
                AgentCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (r.violation) "✕" else "✓", fontSize = 14.sp,
                            color = if (r.violation) AColors.Pink else AColors.Accent,
                            modifier = Modifier.padding(end = 8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name, fontSize = 12.sp, color = AColors.Ink)
                            if (r.issues.isNotEmpty()) {
                                Text(r.issues.joinToString(" · "), fontSize = 10.sp,
                                    color = AColors.Muted, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
            SectionLabel("贡献点协议自检（contributions.schema.json）")
            val contrib = remember { DshGoContributions.parseResponse(org.json.JSONObject(SAMPLE_CONTRIBUTIONS)) }
            AgentCard {
                Text("v=${contrib.v} · bridge=${contrib.bridge} · rev=${contrib.rev} · limits: effects=${contrib.limits.effectsPerInvoke}, viewTimeoutMs=${contrib.limits.viewTimeoutMs}, pendingPerPlugin=${contrib.limits.pendingPerPlugin}",
                    fontSize = 11.sp, color = AColors.InkSoft)
                Text("plugins=${contrib.plugins.size} · 四原生插槽: ${DshGoContributions.Slots.NATIVE.joinToString(" / ")}",
                    fontSize = 11.sp, color = AColors.Muted, modifier = Modifier.padding(top = 4.dp))
                contrib.plugins.firstOrNull()?.let { pc ->
                    Text("${pc.pkg} state=${pc.state} native=${pc.native} · actions=${pc.contributes.actions.size} messageActions=${pc.contributes.messageActions.size} strips=${pc.contributes.strips.size} panels=${pc.contributes.panels.size}",
                        fontSize = 11.sp, color = AColors.Accent, modifier = Modifier.padding(top = 4.dp))
                    pc.contributes.actions.forEach { a ->
                        Text("  action ${a.id} [${a.label}] effect=${a.effects.joinToString(",")} ready=${a.ready}",
                            fontSize = 10.sp, color = AColors.Muted)
                    }
                    pc.contributes.panels.forEach { pn ->
                        Text("  panel ${pn.id} [${pn.title}] placement=${pn.placement.joinToString(",")} presentation=${pn.presentation}",
                            fontSize = 10.sp, color = AColors.Muted)
                    }
                }
            }
            SectionLabel("pending / 3 秒窗口自检")
            val deferred = remember { DshGoEffects.checkDeferred(org.json.JSONObject().put("pending", org.json.JSONObject().put("label", "正在翻译").put("timeoutMs", 60000)).put("result", org.json.JSONObject().put("insert", "延后结果")), contrib.limits) }
            val tracker = remember { DshGoEffects.PendingTracker(contrib.limits) }
            val token = remember { tracker.begin("demo", deferred.pending) {} }
            AgentCard {
                Text("pending label=${deferred.pending.label} timeoutMs=${deferred.pending.timeoutMs} ok=${deferred.ok} issues=${deferred.issues}",
                    fontSize = 11.sp, color = AColors.InkSoft)
                Text("activePerPlugin=${tracker.activeCount("demo")} · window(0ms)=${DshGoEffects.withinWindow(System.currentTimeMillis(), contrib.limits)} · window(4000ms前)=${DshGoEffects.withinWindow(System.currentTimeMillis() - 4000, contrib.limits)}",
                    fontSize = 11.sp, color = AColors.Muted, modifier = Modifier.padding(top = 4.dp))
                Text("延后结果只允许 insert/copy/toast/patch；每插件同时最多 ${contrib.limits.pendingPerPlugin} 个；完成/超时/取消/断开先到先算",
                    fontSize = 10.sp, color = AColors.Faint, modifier = Modifier.padding(top = 4.dp))
                if (token != null) {
                    Text("tracker token=$token（点击「结算」完成一次）", fontSize = 10.sp, color = AColors.Faint,
                        modifier = Modifier.padding(top = 4.dp))
                    MiniButton("结算") {
                        tracker.settle(token, "done", listOf(DshGoEffects.Effect(DshGoEffects.Kind.TOAST, text = "延后结果已到达")), host, context)
                        log = "pending settled → done · active=${tracker.activeCount("demo")}"
                    }
                }
            }
            SectionLabel("执行日志")
            AgentCard { Text(log, fontSize = 12.sp, color = AColors.InkSoft) }
        }
    }

    companion object {
        private const val SAMPLE_VIEW = "{\"v\":2,\"type\":\"stack\",\"accent\":\"app\",\"children\":[" +
            "{\"type\":\"metric\",\"label\":\"示例指标\",\"value\":12345,\"tone\":\"good\"}," +
            "{\"type\":\"progress\",\"label\":\"完成度\",\"value\":72,\"shape\":\"bar\"}," +
            "{\"type\":\"actions\",\"items\":[" +
            "{\"label\":\"放进输入框\",\"action\":\"doInsert\",\"style\":\"primary\"}," +
            "{\"label\":\"复制\",\"action\":\"doCopy\"}]}," +
            "{\"type\":\"options\",\"id\":\"range\",\"options\":[\"今天\",\"本周\",\"本月\"]}," +
            "{\"type\":\"callout\",\"tone\":\"info\",\"text\":\"这是一段 **粗体** 与 `代码` 的提示\"}]}"

        private const val SAMPLE_CONTRIBUTIONS = """{"v":1,"bridge":"dshgo","rev":"demo","bootRev":"demo","limits":{"effectsPerInvoke":4,"viewTimeoutMs":3000,"pendingPerPlugin":2},"plugins":[{"pkg":"demo.plugin","version":"1.0.0","title":"示例插件","icon":"","wants":[],"state":"ok","native":true,"contributes":{"composer.actions":[{"id":"demo.insert","label":"插入","icon":"","effect":["insert"],"ready":true,"requires":[]}],"message.actions":[],"composer.strip":[],"panels":[{"id":"demo.panel","title":"示例面板","icon":"","placement":["chat.panel"],"ready":true,"live":false,"presentation":"page","micro":false}],"media":[],"micro":[],"overlays":[],"composer.tools":[],"session.actions":[],"turn.note":[]},"issues":[],"capabilities":["insert","panel"]}]}"""
    }

    // ---------------- 连接器 ----------------
    @Composable
    private fun ConnectorsTab(context: android.content.Context) {
        var revision by remember { mutableIntStateOf(0) }
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            val connected = remember(revision) { DshGoConnector.connectedCount(context) }
            Text("已连接 $connected / ${DshGoConnector.PRESETS.size} 个外部服务",
                fontSize = 12.sp, color = AColors.Muted)
            DshGoConnector.PRESETS.forEach { c ->
                var on by remember(revision, c.id) { mutableStateOf(DshGoConnector.isConnected(context, c.id)) }
                AgentCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                                .background(AColors.Accent.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(c.glyph, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AColors.Accent)
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                            Text(c.description, fontSize = 11.sp, color = AColors.Muted,
                                modifier = Modifier.padding(top = 2.dp))
                            Text("scope: ${c.scopes.joinToString(", ")}", fontSize = 10.sp,
                                color = AColors.Faint, modifier = Modifier.padding(top = 2.dp))
                        }
                        Switch(
                            checked = on,
                            onCheckedChange = { v ->
                                DshGoConnector.setConnected(context, c.id, v)
                                on = v
                                revision++
                            },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    // ---------------- 市场统计 ----------------
    @Composable
    private fun StatsTab(context: android.content.Context, installed: List<String>) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            val stats = remember(installed) { DshGoMarketStats.installedSummary(context, installed) }
            if (stats.isEmpty()) {
                EmptyHint("还没有安装插件，统计为空")
                return@Column
            }
            Text("本地统计镜像 · 安装量 / 评分 / 分享", fontSize = 12.sp, color = AColors.Muted)
            stats.forEach { s ->
                AgentCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.pluginName, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                            Text("安装 ${s.installs} · 评分 ${s.rating}/5 · 分享 ${s.shares}",
                                fontSize = 11.sp, color = AColors.Muted,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    @Composable
    private fun EmptyHint(text: String) {
        Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 13.sp, color = AColors.Muted)
        }
    }
}
