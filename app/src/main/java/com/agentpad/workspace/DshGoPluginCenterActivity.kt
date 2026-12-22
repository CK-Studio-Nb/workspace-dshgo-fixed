package com.agentpad.workspace

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.agentpad.workspace.data.DshGoPluginStore
import com.agentpad.workspace.data.dshgo.DshGoMarketStats
import com.agentpad.workspace.data.dshgo.DshGoPluginPrompt
import com.agentpad.workspace.data.dshgo.DshGoPluginTools
import com.agentpad.workspace.data.dshgo.DshGoRuntime
import com.agentpad.workspace.ui.*
import java.io.File

/**
 * dsh-Go 插件中心 —— 与 dsh-Go 源码同构的插件体系，独立于「插件（JS 沙箱）」页。
 *
 * 完整链路（对应 dsh-Go 的 market -> install -> config -> contribution）：
 *   1. 市场：随包 113 个官方市场插件，搜索 + 分类筛选 + 详情。
 *   2. 安装：详情里安装 / 卸载，本地持久化安装状态。
 *   3. 启用：已安装插件启用 / 停用，本地持久化启用状态。
 *   4. 配置：每个插件的 key=value 配置，本地持久化（对应 schema 表单）。
 *   5. 贡献点：按插件标签推导会话内贡献位置（composer 条 / 消息菜单 / 面板 / 座岛）。
 *   6. 协议 / 示例：内置协议文档与示例插件原文浏览。
 *
 * 内置数据来自随包 assets/dshgo/；本地插件包导入到应用私有目录，离线可用。
 */
class DshGoPluginCenterActivity : ComponentActivity() {

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent {
            AgentTheme {
                Content()
            }
        }
    }

    @Composable
    private fun Content() {
        val context = LocalContext.current
        var revision by remember { mutableIntStateOf(0) }
        val plugins = remember(revision) { DshGoPluginStore.loadPlugins(context) }
        val docs = remember { DshGoPluginStore.loadDocs(context) }
        val examples = remember { DshGoPluginStore.loadExamples(context) }
        val categories = remember(plugins) { plugins.map { it.category }.distinct().sorted() }

        // revision 变化时强制重读安装/启用状态，保证安装、导入、卸载后列表即时刷新
        val installed = remember(revision) { DshGoPluginStore.installedCount(context) }
        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            Thread {
                val tmp = File(context.cacheDir, "dshgo_plugin_${System.currentTimeMillis()}.zip")
                val copied = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    } != null
                }.getOrDefault(false)
                val result = if (copied) {
                    DshGoPluginStore.installFromZip(context, tmp)
                } else {
                    DshGoPluginStore.ImportResult(false, "读取插件包失败")
                }
                tmp.delete()
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
                    if (result.ok) revision++
                }
            }.start()
        }

        var tab by remember { mutableIntStateOf(0) } // 0 市场 1 已安装 2 协议 3 示例
        var query by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("") }
        var detail by remember { mutableStateOf<DshGoPluginStore.Plugin?>(null) }
        var docDetail by remember { mutableStateOf<Pair<String, String>?>(null) }
        var exampleDetail by remember { mutableStateOf<Pair<String, String>?>(null) }

        SubPage(
            title = "dsh-Go 插件中心",
            subtitle = "市场 · 安装 · 配置 · 贡献点 —— 一份插件同跑在内核 / App / 网页端",
            onBack = { finish() },
            scrollable = false,
        ) {
            Column(Modifier.fillMaxSize()) {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("市场") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("已安装 $installed") })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("协议") })
                    Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("示例") })
                }
                Box(Modifier.weight(1f)) {
                    when (tab) {
                        0 -> MarketTab(plugins, categories, query, category,
                            onQuery = { query = it }, onCategory = { category = it },
                            onDetail = { detail = it },
                            onImport = {
                                importLauncher.launch(
                                    arrayOf("application/zip", "application/octet-stream", "*/*"),
                                )
                            })
                        1 -> InstalledTab(plugins, revision,
                            onDetail = { detail = it })
                        2 -> DocsTab(docs) { docDetail = it }
                        3 -> ExamplesTab(examples) { exampleDetail = it }
                    }
                }
            }
        }

        detail?.let { p ->
            PluginDetail(
                plugin = p,
                revision = revision,
                onChanged = { revision++ },
                onClose = { detail = null },
            )
        }
        docDetail?.let { TextDetail(it.first, it.second) { docDetail = null } }
        exampleDetail?.let { TextDetail(it.first, it.second) { exampleDetail = null } }
    }

    // ---------------- 市场 ----------------
    @Composable
    private fun MarketTab(
        plugins: List<DshGoPluginStore.Plugin>,
        categories: List<String>,
        query: String,
        category: String,
        onQuery: (String) -> Unit,
        onCategory: (String) -> Unit,
        onDetail: (DshGoPluginStore.Plugin) -> Unit,
        onImport: () -> Unit,
    ) {
        val q = query.trim()
        val filtered = plugins.filter { p ->
            (category.isBlank() || p.category == category) &&
                (q.isBlank() ||
                    p.title.contains(q, true) ||
                    p.name.contains(q, true) ||
                    p.summary.contains(q, true) ||
                    p.keywords.any { it.contains(q, true) })
        }
        Column(Modifier.fillMaxSize()) {
            AgentCard(padding = 14.dp, onClick = onImport) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                            .background(AColors.Accent.copy(alpha = .13f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Extension,
                            contentDescription = null,
                            tint = AColors.Accent,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("添加本地 dsh-Go 插件", fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                        Text("选择 zip 包：package.json 内含 dshGo 或 dsh 清单",
                            fontSize = 12.sp, color = AColors.Muted,
                            modifier = Modifier.padding(top = 3.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                singleLine = true,
                placeholder = { Text("搜索插件名称 / 关键字 / 简介", fontSize = 13.sp) },
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CategoryChip("全部", category.isEmpty()) { onCategory("") }
                categories.forEach { c ->
                    CategoryChip(c, category == c) { onCategory(c) }
                }
            }
            Text(
                "官方市场 · 共 ${filtered.size} / ${plugins.size} 个插件",
                fontSize = 12.sp, color = AColors.Muted,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered) { p -> PluginRow(p) { onDetail(p) } }
            }
        }
    }

    @Composable
    private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
        Box(
            Modifier.clip(RoundedCornerShape(16.dp))
                .background(if (selected) AColors.Accent else AColors.SurfaceAlt)
                .clickable { onClick() }
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text(
                label, fontSize = 12.sp,
                color = if (selected) androidx.compose.ui.graphics.Color.White else AColors.InkSoft,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }

    @Composable
    private fun PluginRow(p: DshGoPluginStore.Plugin, onDetail: () -> Unit) {
        val context = LocalContext.current
        val installed by remember { mutableStateOf(DshGoPluginStore.isInstalled(context, p.name)) }
        AgentCard(onClick = onDetail) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.title.ifBlank { p.name }, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold, color = AColors.Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.name} · v${p.version}", fontSize = 11.sp,
                        color = AColors.Muted, modifier = Modifier.padding(top = 2.dp))
                    Text(p.summary, fontSize = 12.sp, color = AColors.InkSoft,
                        modifier = Modifier.padding(top = 4.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (p.source == "local") {
                    Text("本地", fontSize = 10.sp, color = AColors.Violet,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(end = 6.dp))
                }
                StatusBadge(installed)
            }
        }
    }

    @Composable
    private fun StatusBadge(installed: Boolean) {
        Box(
            Modifier.clip(RoundedCornerShape(10.dp))
                .background(if (installed) AColors.Accent.copy(alpha = 0.14f) else AColors.SurfaceAlt)
                .padding(horizontal = 9.dp, vertical = 4.dp),
        ) {
            Text(if (installed) "已安装" else "未安装", fontSize = 11.sp,
                color = if (installed) AColors.Accent else AColors.Muted,
                fontWeight = FontWeight.Medium)
        }
    }

    // ---------------- 已安装 ----------------
    @Composable
    private fun InstalledTab(
        plugins: List<DshGoPluginStore.Plugin>,
        revision: Int,
        onDetail: (DshGoPluginStore.Plugin) -> Unit,
    ) {
        val context = LocalContext.current
        val installed = remember(revision) {
            val names = DshGoPluginStore.installedPlugins(context)
            plugins.filter { it.name in names }
        }
        if (installed.isEmpty()) {
            EmptyHint("还没有安装插件，去「市场」安装一个")
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text("已安装 · 共 ${installed.size} 个插件", fontSize = 12.sp, color = AColors.Muted)
            }
            items(installed) { p ->
                val enabled by remember(revision) {
                    mutableStateOf(DshGoPluginStore.isEnabled(context, p.name))
                }
                AgentCard(onClick = { onDetail(p) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.title.ifBlank { p.name }, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                            Text(p.category, fontSize = 11.sp, color = AColors.Muted,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        Text(if (enabled) "已启用" else "已停用", fontSize = 11.sp,
                            color = if (enabled) AColors.Accent else AColors.Muted)
                    }
                }
            }
        }
    }

    // ---------------- 协议 ----------------
    @Composable
    private fun DocsTab(docs: List<Pair<String, String>>, onDetail: (Pair<String, String>) -> Unit) {
        if (docs.isEmpty()) {
            EmptyHint("未找到协议文档")
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text("原生插件协议 v1（冻结稿）· 共 ${docs.size} 篇", fontSize = 12.sp, color = AColors.Muted)
            }
            items(docs) { doc ->
                AgentCard(onClick = { onDetail(doc) }) {
                    Text(doc.first, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AColors.Ink)
                    Text(
                        doc.second.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) ?: "",
                        fontSize = 12.sp, color = AColors.Muted, modifier = Modifier.padding(top = 4.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    // ---------------- 示例 ----------------
    @Composable
    private fun ExamplesTab(examples: List<Pair<String, String>>, onDetail: (Pair<String, String>) -> Unit) {
        if (examples.isEmpty()) {
            EmptyHint("未找到示例插件")
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Text("内置示例 · 共 ${examples.size} 个文件", fontSize = 12.sp, color = AColors.Muted) }
            items(examples) { ex ->
                AgentCard(onClick = { onDetail(ex) }) {
                    Text(ex.first, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = AColors.Ink,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ex.second.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) ?: "",
                        fontSize = 11.sp, color = AColors.Muted, modifier = Modifier.padding(top = 4.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    @Composable
    private fun EmptyHint(text: String) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 13.sp, color = AColors.Muted)
        }
    }

    // ---------------- 插件详情：安装 / 启用 / 配置 / 贡献点 ----------------
    @Composable
    private fun PluginDetail(
        plugin: DshGoPluginStore.Plugin,
        revision: Int,
        onChanged: () -> Unit,
        onClose: () -> Unit,
    ) {
        val context = LocalContext.current
        var installed by remember(plugin.name) {
            mutableStateOf(DshGoPluginStore.isInstalled(context, plugin.name))
        }
        var enabled by remember(plugin.name, revision) {
            mutableStateOf(DshGoPluginStore.isEnabled(context, plugin.name))
        }
        var showConfig by remember(plugin.name) { mutableStateOf(false) }
        val contributions = remember(plugin.name) { DshGoPluginStore.contributionsFor(plugin) }
        val promptFiles = remember(plugin.name) {
            if (plugin.source == "local") DshGoPluginPrompt.promptFileNames(context, plugin.name) else emptyList()
        }
        val declaredTools = remember(plugin.name) {
            if (plugin.source == "local") DshGoPluginTools.declared(context, plugin) else emptyList()
        }

        Dialog(onDismissRequest = onClose) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(AColors.Surface).padding(18.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(plugin.title.ifBlank { plugin.name }, fontSize = 18.sp,
                    fontWeight = FontWeight.Bold, color = AColors.Ink)
                Text("${plugin.name} · v${plugin.version}", fontSize = 12.sp,
                    color = AColors.Muted, modifier = Modifier.padding(top = 4.dp))

                if (plugin.summary.isNotBlank()) {
                    SectionLabel("简介")
                    Text(plugin.summary, fontSize = 13.sp, color = AColors.InkSoft, lineHeight = 19.sp)
                }
                if (plugin.source == "local") {
                    SectionLabel("来源")
                    Text("本地导入插件 · 文件已解包到应用私有目录", fontSize = 13.sp,
                        color = AColors.InkSoft)
                }
                if (plugin.permissions.isNotEmpty()) {
                    SectionLabel("权限")
                    Text(plugin.permissions.joinToString(" · "), fontSize = 13.sp,
                        color = AColors.InkSoft)
                }
                if (promptFiles.isNotEmpty()) {
                    SectionLabel("AI 提示词")
                    Text(promptFiles.joinToString(" · "), fontSize = 13.sp,
                        color = AColors.InkSoft)
                    Text("插件启用后进入系统上下文。", fontSize = 12.sp,
                        color = AColors.Muted, modifier = Modifier.padding(top = 2.dp))
                }
                if (declaredTools.isNotEmpty()) {
                    SectionLabel("AI 工具")
                    Text(declaredTools.joinToString(" · ") { it.name }, fontSize = 13.sp,
                        color = AColors.InkSoft)
                    Text("插件启用后注册到工具列表。", fontSize = 12.sp,
                        color = AColors.Muted, modifier = Modifier.padding(top = 2.dp))
                }
                if (plugin.category.isNotBlank()) {
                    SectionLabel("分类")
                    Text(plugin.category, fontSize = 13.sp, color = AColors.InkSoft)
                }
                if (plugin.tags.isNotEmpty()) {
                    SectionLabel("标签")
                    Text(plugin.tags.joinToString(" · "), fontSize = 13.sp, color = AColors.InkSoft)
                }
                if (plugin.keywords.isNotEmpty()) {
                    SectionLabel("关键字")
                    Text(plugin.keywords.joinToString(" · "), fontSize = 13.sp, color = AColors.InkSoft)
                }
                if (plugin.screenshots.isNotEmpty()) {
                    SectionLabel("截图（${plugin.screenshots.size}）")
                    plugin.screenshots.forEach { shot ->
                        Text(
                            shot, fontSize = 11.sp, color = AColors.Accent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { DshGoRuntime.openUrl(context, shot) },
                        )
                    }
                }
                if (plugin.homepage.isNotBlank()) {
                    SectionLabel("主页")
                    Text(
                        plugin.homepage, fontSize = 12.sp, color = AColors.Accent,
                        modifier = Modifier.clickable { DshGoRuntime.openUrl(context, plugin.homepage) },
                    )
                }

                SectionLabel("社区评分")
                val myRating = remember(plugin.name) {
                    mutableIntStateOf(DshGoMarketStats.stats(context, plugin.name).rating)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { star ->
                        Text(
                            if (star <= myRating.intValue) "★" else "☆",
                            fontSize = 22.sp,
                            color = if (star <= myRating.intValue) AColors.Amber else AColors.Faint,
                            modifier = Modifier.clickable {
                                DshGoMarketStats.rate(context, plugin.name, star)
                                myRating.intValue = star
                            },
                        )
                    }
                }

                SectionLabel("会话内贡献点")
                contributions.forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("●", fontSize = 9.sp, color = AColors.Accent)
                        Text("${c.label}  ·  ${c.slot}  ·  ${c.view}", fontSize = 12.sp,
                            color = AColors.InkSoft, modifier = Modifier.padding(start = 6.dp))
                    }
                }

                if (installed) {
                    SectionLabel("启用")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("启用该插件", fontSize = 13.sp, color = AColors.InkSoft,
                            modifier = Modifier.weight(1f))
                        Switch(
                            checked = enabled,
                            onCheckedChange = { v ->
                                DshGoPluginStore.setEnabled(context, plugin.name, v)
                                enabled = v
                                onChanged()
                            },
                        )
                    }
                }

                if (showConfig && installed) {
                    SectionLabel("配置（每行 key=value）")
                    ConfigEditor(name = plugin.name)
                }

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val next = !installed
                            DshGoPluginStore.setInstalled(context, plugin.name, next)
                            if (next) {
                                DshGoMarketStats.recordInstall(context, plugin.name)
                            } else {
                                DshGoMarketStats.recordUninstall(context, plugin.name)
                                DshGoPluginStore.setEnabled(context, plugin.name, false)
                                enabled = false
                                showConfig = false
                            }
                            installed = next
                            onChanged()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (installed) "卸载" else "安装")
                    }
                    if (installed) {
                        OutlinedButton(
                            onClick = { showConfig = !showConfig },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (showConfig) "收起配置" else "配置")
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }

    @Composable
    private fun ConfigEditor(name: String) {
        val context = LocalContext.current
        val initial = remember(name) {
            val cfg = DshGoPluginStore.loadConfig(context, name)
            if (cfg.isEmpty()) "" else cfg.entries.joinToString("\n") { "${it.key}=${it.value}" }
        }
        var text by remember(name) { mutableStateOf(initial) }
        var saved by remember(name) { mutableStateOf(false) }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; saved = false },
            modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
            placeholder = { Text("例如：\nenabled=true\nmaxItems=20", fontSize = 12.sp) },
        )
        Button(
            onClick = {
                val cfg = LinkedHashMap<String, String>()
                text.lineSequence().map { it.trim() }.filter { it.isNotBlank() && '=' in it }
                    .forEach { line ->
                        val i = line.indexOf('=')
                        cfg[line.substring(0, i).trim()] = line.substring(i + 1).trim()
                    }
                DshGoPluginStore.saveConfig(context, name, cfg)
                saved = true
            },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        ) {
            Text(if (saved) "已保存" else "保存配置")
        }
    }

    @Composable
    private fun TextDetail(title: String, content: String, onClose: () -> Unit) {
        Dialog(onDismissRequest = onClose) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(AColors.Surface).padding(18.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = AColors.Ink)
                Spacer(Modifier.height(8.dp))
                Text(content, fontSize = 12.sp, color = AColors.InkSoft, lineHeight = 18.sp)
                Spacer(Modifier.height(14.dp))
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }
}
