package com.agentpad.workspace

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.agentpad.workspace.data.dshgo.*
import com.agentpad.workspace.ui.*

/**
 * dsh-Go 社区市场 —— 对应源码 app/lib/state/plugins/plugin_market.dart 与
 * ui/plugins/market/。官方/社区双源切换、ETag 索引缓存、镜像故障转移、
 * 社区插件详情 + schema 动态配置表单，全部落地。
 */
class DshGoCommunityMarketActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent { AgentTheme { Content() } }
    }

    @Composable
    private fun Content() {
        val context = LocalContext.current
        var source by remember { mutableStateOf(DshGoMarket.selected(context)) }
        var revision by remember { mutableIntStateOf(0) }
        var status by remember { mutableStateOf("") }
        var detail by remember { mutableStateOf<DshGoMarket.CommunityPlugin?>(null) }

        val plugins = remember(source, revision) {
            DshGoMarket.parseIndex(DshGoMarket.cachedIndex(context, source)).map { DshGoMarket.map(it) }
        }

        SubPage(
            title = "dsh-Go 社区市场",
            subtitle = "官方 / 社区双源 · ETag 缓存 · 镜像故障转移 · schema 配置",
            onBack = { finish() },
            scrollable = false,
        ) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Text("市场源", fontSize = 12.sp, color = AColors.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DshGoMarket.presets.forEach { s ->
                            FilterChip(
                                selected = s.id == source.id,
                                onClick = {
                                    DshGoMarket.select(context, s)
                                    source = s
                                    status = ""
                                },
                                label = { Text(if (s.id == "dsh-market-pro") "dshMarket Pro" else "dshfind", fontSize = 12.sp) },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                status = "正在刷新..."
                                Thread {
                                    val r = DshGoMarket.refreshIndex(context, source)
                                    Handler(Looper.getMainLooper()).post {
                                        status = when {
                                            r.status == 200 -> "刷新成功 · ${r.text?.length ?: 0} 字节"
                                            r.status == 304 -> "缓存未变化"
                                            else -> "网络不可用，展示本地缓存"
                                        }
                                        revision++
                                    }
                                }.start()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("刷新索引", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { status = "主源：${source.canonicalUrl}" },
                            modifier = Modifier.weight(1f),
                        ) { Text("查看源地址", fontSize = 12.sp) }
                    }
                    if (status.isNotBlank()) {
                        Text(status, fontSize = 11.sp, color = AColors.Muted,
                            modifier = Modifier.padding(top = 6.dp))
                    }
                }

                Box(Modifier.weight(1f)) {
                    if (plugins.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("点「刷新索引」拉取社区插件，或稍后重试", fontSize = 13.sp, color = AColors.Muted)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item { Text("${source.id} · 共 ${plugins.size} 个社区插件", fontSize = 12.sp, color = AColors.Muted) }
                            items(plugins) { p ->
                                AgentCard(onClick = { detail = p }) {
                                    Text(p.title.ifBlank { p.name }, fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold, color = AColors.Ink,
                                        maxLines = 1)
                                    Text("${p.name} · v${p.version} · ${p.category}",
                                        fontSize = 11.sp, color = AColors.Muted,
                                        modifier = Modifier.padding(top = 2.dp))
                                    Text(p.summary, fontSize = 12.sp, color = AColors.InkSoft,
                                        modifier = Modifier.padding(top = 4.dp), maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }
        }

        detail?.let { p ->
            Dialog(onDismissRequest = { detail = null }) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(AColors.Surface).padding(18.dp),
                ) {
                    Text(p.title.ifBlank { p.name }, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold, color = AColors.Ink)
                    Text("${p.name} · v${p.version}", fontSize = 12.sp,
                        color = AColors.Muted, modifier = Modifier.padding(top = 4.dp))
                    if (p.summary.isNotBlank()) {
                        SectionLabel("简介")
                        Text(p.summary, fontSize = 13.sp, color = AColors.InkSoft)
                    }
                    if (p.homepage.isNotBlank()) {
                        SectionLabel("主页")
                        Text(p.homepage, fontSize = 12.sp, color = AColors.Accent)
                    }
                    SectionLabel("schema 配置（按字段类型生成控件）")
                    DshGoSchemaForm(name = p.name)
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = { detail = null }, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
                }
            }
        }
    }
}
