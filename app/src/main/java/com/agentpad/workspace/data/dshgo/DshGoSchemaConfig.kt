package com.agentpad.workspace.data.dshgo

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentpad.workspace.data.DshGoPluginStore
import com.agentpad.workspace.ui.AColors
import com.agentpad.workspace.ui.SectionLabel

/**
 * dsh-Go schema 动态配置表单 —— 对应源码 app/lib/ui/plugins/config/plugin_config_page.dart。
 *
 * 源码里配置页按插件 manifest 的 config.schema 逐字段生成控件（string / boolean /
 * integer / enum / array），保存后 reload 插件。市场 json 未内嵌 config schema，
 * 这里提供与源码同构的通用字段集 + 按类型生成控件，值仍走 DshGoPluginStore 的
 * loadConfig / saveConfig 持久化。
 */
object DshGoSchemaConfig {

    enum class FieldType { STRING, BOOLEAN, INTEGER, NUMBER, ENUM, ARRAY }

    data class Field(
        val key: String,
        val label: String,
        val type: FieldType,
        val default: String,
        val options: List<String> = emptyList(),
        val description: String = "",
    )

    /** 通用默认 schema：覆盖源码插件最常见的配置字段类型。 */
    val DEFAULT_FIELDS: List<Field> = listOf(
        Field("enabled", "默认启用", FieldType.BOOLEAN, "true", description = "安装后是否默认启用该插件"),
        Field("maxItems", "最大条数", FieldType.INTEGER, "20", description = "座位最多容纳的插件项数"),
        Field("timeout", "超时（毫秒）", FieldType.INTEGER, "15000", description = "网络能力调用超时"),
        Field("renderMode", "渲染模式", FieldType.ENUM, "native",
            listOf("native", "island", "webLink", "hidden"), "插件在会话内的呈现方式"),
        Field("seat", "会话座位", FieldType.ENUM, "composer.strip",
            listOf("composer.strip", "message.menu", "chat.panel", "settings.seat", "island.dock"),
            "插件落位到哪个座位"),
        Field("keywords", "关键字", FieldType.ARRAY, "", description = "逗号分隔的关键字列表"),
        Field("note", "备注", FieldType.STRING, "", description = "仅本地保存的备注"),
    )

    fun fieldsFor(pluginName: String): List<Field> = DEFAULT_FIELDS

    fun defaults(): Map<String, String> = DEFAULT_FIELDS.associate { it.key to it.default }
}

/**
 * 按 schema 字段类型生成配置控件。保存后写回 DshGoPluginStore。
 */
@Composable
fun DshGoSchemaForm(name: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val fields = remember(name) { DshGoSchemaConfig.fieldsFor(name) }
    val values = remember(name) {
        val saved = DshGoPluginStore.loadConfig(context, name)
        mutableStateMapOf<String, String>().apply {
            for (f in fields) this[f.key] = saved[f.key] ?: f.default
        }
    }
    var saved by remember(name) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        fields.forEach { f ->
            when (f.type) {
                DshGoSchemaConfig.FieldType.BOOLEAN -> {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(f.label, fontSize = 13.sp, color = AColors.Ink)
                            if (f.description.isNotBlank()) {
                                Text(f.description, fontSize = 11.sp, color = AColors.Muted)
                            }
                        }
                        Switch(
                            checked = values[f.key] == "true",
                            onCheckedChange = { v -> values[f.key] = v.toString(); saved = false },
                        )
                    }
                }
                DshGoSchemaConfig.FieldType.ENUM -> {
                    Text(f.label, fontSize = 13.sp, color = AColors.Ink,
                        modifier = Modifier.padding(top = 8.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        f.options.forEach { opt ->
                            FilterChip(
                                selected = values[f.key] == opt,
                                onClick = { values[f.key] = opt; saved = false },
                                label = { Text(opt, fontSize = 11.sp) },
                            )
                        }
                    }
                }
                DshGoSchemaConfig.FieldType.INTEGER,
                DshGoSchemaConfig.FieldType.NUMBER,
                DshGoSchemaConfig.FieldType.STRING,
                DshGoSchemaConfig.FieldType.ARRAY -> {
                    OutlinedTextField(
                        value = values[f.key] ?: "",
                        onValueChange = { values[f.key] = it; saved = false },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        singleLine = true,
                        label = { Text(f.label, fontSize = 12.sp) },
                        placeholder = { Text(f.description.ifBlank { f.default }, fontSize = 11.sp) },
                    )
                }
            }
        }
        Button(
            onClick = {
                DshGoPluginStore.saveConfig(context, name, values.toMap())
                saved = true
            },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        ) {
            Text(if (saved) "已保存并重载" else "保存配置")
        }
    }
}
