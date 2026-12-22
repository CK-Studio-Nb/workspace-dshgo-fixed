package com.agentpad.workspace

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentpad.workspace.data.PojiaStore
import com.agentpad.workspace.ui.AColors
import com.agentpad.workspace.ui.AgentCard
import com.agentpad.workspace.ui.AgentTheme
import com.agentpad.workspace.ui.ActionRow
import com.agentpad.workspace.ui.SectionLabel
import com.agentpad.workspace.ui.SubPage

/**
 * 「破甲」页：版本切换 + 开关 + 新建/导入 + 注入预算显示 + 技能库状态。
 *
 * v6 的三处可见变化：
 *   · 主卡片显示「注入 N 字 / 预算 M 字」—— 旧版看不到实际注入量，超预算也不知道；
 *   · 版本卡显示该版本正文的字数与是否被裁剪（> MAX_INJECT_CHARS 时标「剪辑」）；
 *   · 新增「复制官方模板」入口（读 assets/pojia_templates/breaking-template.md），
 *     旧版只有「新建版本」空白框和「从 .md 导入」，用户没有起手式；
 *   · 导入 .md 时先过 PojiaStore.sanitize() 去套娃外壳，再存盘。
 *
 * 数据全部走 PojiaStore：本页只负责呈现与调用，不自己持有持久状态。
 */
class PojiaActivity : ComponentActivity() {

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent {
            AgentTheme {
                Content()
            }
        }
    }

    /** 查系统提供的真实文件名；拿不到就返回空串，交给扩展名校验去拒绝。 */
    private fun queryDisplayName(uri: Uri): String {
        var name = ""
        runCatching {
            val cols = arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)
            contentResolver.query(uri, cols, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx).orEmpty()
            }
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
        }
        return name
    }

    /** 读 assets 里的官方模板；读不到返回空串。 */
    private fun readTemplate(): String = runCatching {
        assets.open("pojia_templates/breaking-template.md")
            .bufferedReader().use { it.readText() }
    }.getOrDefault("")

    @Composable
    private fun Content() {
        val ctx = this
        // 每次改动后 bump 一次，驱动整页重读 PojiaStore —— 比让每个子组件各自订阅更简单。
        var revision by remember { mutableStateOf(0) }

        val enabled = remember(revision) { PojiaStore.enabled(ctx) }
        val versions = remember(revision) { PojiaStore.versions(ctx) }
        val selectedId = remember(revision) { PojiaStore.selectedId(ctx) }
        val current = remember(revision) { PojiaStore.selected(ctx) }
        val skillStat = remember(revision) { PojiaStore.skillStat(ctx) }
        val injectedChars = remember(revision) { PojiaStore.injectedChars(ctx) }

        // 新建版本对话框状态
        var showNew by remember { mutableStateOf(false) }
        var newName by remember { mutableStateOf("") }
        var newDesc by remember { mutableStateOf("") }
        var newContent by remember { mutableStateOf("") }

        // .md 导入：只认 Markdown。
        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult

            val fileName = queryDisplayName(uri)
            val lower = fileName.lowercase()
            val ext = lower.substringAfterLast('.', "")
            val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull().orEmpty()

            val KNOWN_OTHER = listOf(
                "txt", "apk", "zip", "7z", "rar", "tar", "gz", "tgz", "pdf",
                "png", "jpg", "jpeg", "webp", "gif", "mp4", "mp3", "json", "xml", "html",
            )
            val byName = ext == "md" || ext == "markdown"
            val byMime = mime == "text/markdown" || mime == "text/x-markdown"
            val looksOther = ext.isNotBlank() && ext in KNOWN_OTHER
            if (!byName && !byMime && looksOther) {
                Toast.makeText(ctx, "这是 .$ext 文件，请选 .md（$fileName）", Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }

            val bytes = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            val raw = bytes.getOrNull()
            if (raw == null || raw.isEmpty()) {
                val why = bytes.exceptionOrNull()?.javaClass?.simpleName ?: "空文件"
                Toast.makeText(ctx, "读取失败：$why（$fileName）", Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }

            // v6：导入即脱壳（去掉旧版 <pojia_protocol> / 【破甲协议】 外壳），并裁掉 BOM 与 \r
            val text = PojiaStore.sanitize(raw.toString(Charsets.UTF_8))

            val name = when {
                fileName.isBlank() -> "导入的破甲.md"
                byName -> fileName
                else -> fileName + ".md"
            }
            PojiaStore.upsert(
                ctx,
                PojiaStore.Version(
                    id = PojiaStore.newId(),
                    name = name,
                    tag = "",
                    desc = "从 .md 文件导入 · " + (if (mime.isBlank()) "类型未知" else mime),
                    content = text,
                    builtin = false,
                ),
            )
            Toast.makeText(ctx, "已导入 ${text.length} 字", Toast.LENGTH_SHORT).show()
            revision++
        }

        SubPage(
            title = "破甲",
            subtitle = "系统提示词增强 · 只影响开启后的对话",
            onBack = { finish() },
        ) {
            // ============ 主卡片 ============
            AgentCard(padding = 18.dp) {
                Text(
                    "破甲提示词",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = AColors.Ink,
                )
                Text(
                    "把契约区块加到当前模型的系统提示中。开启后才会生效。",
                    fontSize = 12.sp,
                    color = AColors.Muted,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    Modifier.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .background(
                                if (enabled) AColors.Success else AColors.Faint,
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (enabled) "已启用" else "未启用",
                        fontSize = 11.sp,
                        color = if (enabled) AColors.Success else AColors.Muted,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "当前版本：${current?.name ?: "未选择"}",
                        fontSize = 11.sp,
                        color = AColors.Muted,
                    )
                }
                // v6：注入预算可见
                Text(
                    if (enabled) "注入 $injectedChars 字 / 预算 ${PojiaStore.MAX_INJECT_CHARS} 字"
                    else "当前注入 0 字（未启用）",
                    fontSize = 11.sp,
                    color = if (injectedChars > PojiaStore.MAX_INJECT_CHARS) AColors.Danger else AColors.Muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Row(
                    Modifier.padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PojiaButton(
                        text = if (enabled) "关闭" else "开启",
                        primary = true,
                        modifier = Modifier.weight(1f),
                    ) {
                        PojiaStore.setEnabled(ctx, !enabled)
                        revision++
                    }
                    PojiaButton(
                        text = "恢复默认",
                        primary = false,
                        modifier = Modifier.weight(1f),
                    ) {
                        PojiaStore.resetToDefault(ctx)
                        revision++
                    }
                }
            }

            // ============ 版本 ============
            SectionLabel("版本", action = {
                Text("● 共 ${versions.size} 个", fontSize = 11.sp, color = AColors.Muted)
            })
            versions.forEach { v ->
                VersionCard(
                    version = v,
                    selected = v.id == selectedId,
                    onSelect = {
                        PojiaStore.select(ctx, v.id)
                        revision++
                    },
                    onDelete = if (v.builtin) null else {
                        {
                            PojiaStore.delete(ctx, v.id)
                            revision++
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
            }

            // ============ 管理 ============
            SectionLabel("管理")
            ActionRow(
                icon = Icons.Outlined.Add,
                iconTint = AColors.Accent,
                title = "新建版本",
                subtitle = "粘贴 Markdown 或从文件导入。",
            ) {
                newName = ""
                newDesc = ""
                newContent = ""
                showNew = true
            }
            Spacer(Modifier.height(8.dp))
            ActionRow(
                icon = Icons.Outlined.Description,
                iconTint = AColors.Violet,
                title = "从 .md 文件导入",
                subtitle = "选 .md 文件 · 版本名沿用文件名（xxx.md）。",
            ) {
                importLauncher.launch(
                    arrayOf(
                        "text/markdown",
                        "text/x-markdown",
                        "text/plain",
                        "application/octet-stream",
                    ),
                )
            }
            Spacer(Modifier.height(8.dp))
            // v6：官方模板一键起手
            ActionRow(
                icon = Icons.Outlined.Extension,
                iconTint = AColors.Teal,
                title = "用官方模板新建",
                subtitle = "载入内置模板（角色 / 优先级 / 交付标准 / 自检）。",
            ) {
                newName = "自定义破甲"
                newDesc = "基于官方模板"
                newContent = readTemplate()
                showNew = true
            }

            // ============ 技能库 ============
            SectionLabel("技能库")
            AgentCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.Extension,
                        contentDescription = null,
                        tint = AColors.Teal,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "V7 技能库",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AColors.Ink,
                        )
                        Row(
                            Modifier.padding(top = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .background(
                                        if (skillStat.first > 0) AColors.Success else AColors.Faint,
                                        CircleShape,
                                    ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (skillStat.second == 0) "未安装技能"
                                else "已就绪 ${skillStat.first}/${skillStat.second}",
                                fontSize = 11.sp,
                                color = AColors.Muted,
                            )
                        }
                    }
                }
            }

            Text(
                "只影响开启后开始的对话。自定义版本保存在本机。",
                fontSize = 11.sp,
                color = AColors.Faint,
                modifier = Modifier.padding(top = 14.dp, bottom = 12.dp),
            )
        }

        // ============ 新建版本对话框 ============
        if (showNew) {
            AlertDialog(
                onDismissRequest = { showNew = false },
                title = { Text("新建版本", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text("名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = newDesc,
                            onValueChange = { newDesc = it },
                            label = { Text("一行说明（可选）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = newContent,
                            onValueChange = { newContent = it },
                            label = { Text("正文（Markdown）") },
                            minLines = 6,
                            maxLines = 12,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "已填 ${newContent.length} 字（软上限 ${PojiaStore.MAX_INJECT_CHARS} 字，超出按章节边界裁剪）",
                            fontSize = 10.sp,
                            color = AColors.Muted,
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (newName.isNotBlank() && newContent.isNotBlank()) {
                                val id = PojiaStore.newId()
                                PojiaStore.upsert(
                                    ctx,
                                    PojiaStore.Version(
                                        id = id,
                                        name = newName.trim(),
                                        tag = "",
                                        desc = newDesc.trim().ifBlank { "自定义版本" },
                                        content = PojiaStore.sanitize(newContent),
                                        builtin = false,
                                    ),
                                )
                                PojiaStore.select(ctx, id)
                                PojiaStore.setEnabled(ctx, true)
                                revision++
                            }
                            showNew = false
                        },
                    ) { Text("保存并启用") }
                },
                dismissButton = {
                    TextButton(onClick = { showNew = false }) { Text("取消") }
                },
            )
        }
    }

    /** 版本卡：选中态描边用 Accent，未选中用默认细线；左侧 RadioButton。 */
    @Composable
    private fun VersionCard(
        version: PojiaStore.Version,
        selected: Boolean,
        onSelect: () -> Unit,
        onDelete: (() -> Unit)?,
    ) {
        val border = if (selected) AColors.Accent else AColors.LineSoft
        val chars = remember(version.id, version.content.length) { version.content.length }
        val clipped = chars > PojiaStore.MAX_INJECT_CHARS
        AgentCard(
            padding = 12.dp,
            border = border,
            onClick = onSelect,
            onLongClick = onDelete,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onSelect)
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            version.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AColors.Ink,
                        )
                        if (version.tag.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                version.tag,
                                fontSize = 9.sp,
                                color = AColors.Muted,
                                modifier = Modifier
                                    .background(AColors.SurfaceAlt, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        if (clipped) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "裁剪",
                                fontSize = 9.sp,
                                color = AColors.Danger,
                                modifier = Modifier
                                    .background(AColors.SurfaceAlt, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        version.desc,
                        fontSize = 11.sp,
                        color = AColors.Muted,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                    Text(
                        "$chars 字",
                        fontSize = 10.sp,
                        color = AColors.Faint,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }

    @Composable
    private fun PojiaButton(
        text: String,
        primary: Boolean,
        modifier: Modifier = Modifier,
        onClick: () -> Unit,
    ) {
        Box(
            modifier
                .height(42.dp)
                .background(
                    if (primary) AColors.Accent else AColors.SurfaceAlt,
                    RoundedCornerShape(12.dp),
                )
                .clickable { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (primary) Color.White else AColors.Ink,
            )
        }
    }
}
