package com.agentpad.workspace.data.dshgo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.agentpad.workspace.ui.AColors
import org.json.JSONArray
import org.json.JSONObject

/**
 * dsh-Go 插件视图组件树渲染器 —— 对应源码 docs/plugins/components.md 与
 * sdk/plugin-kit/schema/view.schema.json。
 *
 * 插件视图是一棵 JSON 组件树：每个节点 { "type": 组件名, …属性 }。
 * v1 共 16 个组件，v2 再加 26 个（输入、结构、空状态、图集）。
 * 本文件用 Compose 递归渲染整棵树，点按统一回调 onAction(id, args)，
 * 表单提交回调 onSubmit(values)。这是让插件"真正活起来"的运行时渲染核心。
 */
object DshGoViewRenderer {

    /** 点按动作回调：id + 求值后的 args。 */
    typealias ActionHandler = (String, JSONObject) -> Unit
    /** 表单提交回调：bind 路径 -> 值。 */
    typealias SubmitHandler = (Map<String, Any?>) -> Unit

    private val GOOD = Color(0xFF2E7D32)
    private val WARN = Color(0xFFEF6C00)
    private val BAD = Color(0xFFC62828)
    private val INFO = Color(0xFF2962FF)

    private fun tone(t: String?): Color = when (t) {
        "good" -> GOOD
        "warn" -> WARN
        "bad" -> BAD
        "info" -> INFO
        else -> AColors.Accent
    }

    private fun arr(o: JSONObject, key: String): List<JSONObject> {
        val a = o.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun nodes(o: JSONObject, key: String = "children"): List<JSONObject> {
        val a = o.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun portable(p: String): String = p.removePrefix("data.")

    private fun formatNum(v: Any?): String = when (v) {
        null -> ""
        is Number -> {
            val d = v.toDouble()
            if (d == d.toLong().toDouble() && kotlin.math.abs(d) < 1e15) {
                String.format(java.util.Locale.US, "%,d", d.toLong())
            } else {
                String.format(java.util.Locale.US, "%,.2f", d)
            }
        }
        else -> v.toString()
    }

    /** 顶层入口：渲染一棵视图树。 */
    @Composable
    fun Render(
        view: JSONObject,
        onAction: ActionHandler = { _, _ -> },
        onSubmit: SubmitHandler = { },
    ) {
        val draft = remember { mutableStateMapOf<String, Any?>() }
        Column(Modifier.fillMaxWidth()) {
            Node(view, draft, onAction, onSubmit, 0)
        }
    }

    private data class Ctx(
        val draft: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Any?>,
        val onAction: ActionHandler,
        val onSubmit: SubmitHandler,
    )

    @Composable
    private fun Node(o: JSONObject, draft: androidx.compose.runtime.snapshots.SnapshotStateMap<String, Any?>,
                     onAction: ActionHandler, onSubmit: SubmitHandler, depth: Int) {
        if (depth > 24) return
        val c = Ctx(draft, onAction, onSubmit)
        when (o.optString("type", "stack")) {
            "stack" -> StackNode(o, c, depth)
            "row" -> RowNode(o, c, depth)
            "grid" -> GridNode(o, c, depth)
            "text" -> TextNode(o)
            "callout" -> CalloutNode(o)
            "steps" -> StepsNode(o)
            "compare" -> CompareNode(o, c, depth)
            "metric" -> MetricNode(o)
            "chart" -> ChartNode(o)
            "progress" -> ProgressNode(o)
            "list" -> ListNode(o, c)
            "keyValue" -> KeyValueNode(o)
            "table" -> TableNode(o)
            "actions" -> ActionsNode(o, c)
            "image" -> ImageNode(o)
            "emptyState" -> EmptyStateNode(o, c)
            "gallery" -> GalleryNode(o, c)
            "options" -> OptionsNode(o, c)
            "confirm" -> ConfirmNode(o, c)
            "form" -> FormNode(o, c, depth)
            "divider" -> DividerNode()
            "textField", "number", "stepper", "toggle", "slider", "select", "segmented",
            "chips", "date", "time", "rating" -> InputNode(o, c)
            else -> TextNode(JSONObject().put("text", "[未知组件: ${o.optString("type")}]").put("tone", "muted"))
        }
    }

    @Composable
    private fun StackNode(o: JSONObject, c: Ctx, depth: Int) {
        val accent = o.optString("accent", "")
        val accentColor = if (accent.isNotBlank()) tone(accent) else AColors.Accent
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(AColors.Surface.copy(alpha = 0.5f))
                .then(Modifier.padding(10.dp)),
        ) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(accentColor))
            Spacer(Modifier.height(8.dp))
            for (n in nodes(o)) {
                Node(n, c.draft, c.onAction, c.onSubmit, depth + 1)
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    @Composable
    private fun RowNode(o: JSONObject, c: Ctx, depth: Int) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (n in nodes(o)) {
                Box(Modifier.widthIn(min = 80.dp, max = 220.dp)) {
                    Node(n, c.draft, c.onAction, c.onSubmit, depth + 1)
                }
            }
        }
    }

    @Composable
    private fun GridNode(o: JSONObject, c: Ctx, depth: Int) {
        val columns = o.optInt("columns", 2).coerceIn(1, 4)
        val chunks = nodes(o).chunked(columns)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (chunk in chunks) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in chunk) {
                        Box(Modifier.weight(1f)) {
                            Node(n, c.draft, c.onAction, c.onSubmit, depth + 1)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TextNode(o: JSONObject) {
        val text = renderRich(o.optString("text"))
        val muted = o.optString("tone") == "muted"
        Text(
            text,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = if (muted) AColors.Muted else AColors.Ink,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    /** 只保留段落、换行、**粗体**、`代码`；链接只显示文字。 */
    private fun renderRich(raw: String): androidx.compose.ui.text.AnnotatedString {
        val s = raw.replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
        return androidx.compose.ui.text.buildAnnotatedString {
            val pattern = Regex("\\*\\*([^*]+)\\*\\*|`([^`]+)`")
            var last = 0
            for (m in pattern.findAll(s)) {
                append(s.substring(last, m.range.first))
                val bold = m.groupValues[1]
                val code = m.groupValues[2]
                if (bold.isNotEmpty()) {
                    withStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
                } else if (code.isNotEmpty()) {
                    withStyle(androidx.compose.ui.text.SpanStyle(
                        fontWeight = FontWeight.Medium,
                        background = AColors.SurfaceAlt,
                        color = AColors.Accent,
                    )) { append(code) }
                }
                last = m.range.last + 1
            }
            append(s.substring(last))
        }
    }

    @Composable
    private fun CalloutNode(o: JSONObject) {
        val col = tone(o.optString("tone", "info"))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(col.copy(alpha = 0.10f)).padding(10.dp),
        ) {
            Box(Modifier.width(3.dp).height(36.dp).background(col))
            Spacer(Modifier.width(9.dp))
            Text(renderRich(o.optString("text")), fontSize = 13.sp, color = AColors.Ink, lineHeight = 18.sp)
        }
    }

    @Composable
    private fun StepsNode(o: JSONObject) {
        Column(Modifier.fillMaxWidth()) {
            val items = arr(o, "items").take(12)
            items.forEachIndexed { i, it ->
                val status = it.optString("status", "todo")
                val col = when (status) {
                    "done" -> GOOD
                    "current" -> INFO
                    "failed" -> BAD
                    else -> AColors.Faint
                }
                val mark = when (status) {
                    "done" -> "✓"; "failed" -> "✕"; "current" -> "●"; else -> "○"
                }
                Row(verticalAlignment = Alignment.Top) {
                    Text(mark, color = col, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(it.optString("label"), fontSize = 13.sp,
                            color = if (status == "todo") AColors.Muted else AColors.Ink,
                            fontWeight = if (status == "current") FontWeight.SemiBold else FontWeight.Normal)
                        val detail = it.optString("detail")
                        if (detail.isNotBlank()) {
                            Text(detail, fontSize = 11.sp, color = AColors.Muted, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                if (i < items.size - 1) Box(Modifier.height(10.dp))
            }
        }
    }

    @Composable
    private fun CompareNode(o: JSONObject, c: Ctx, depth: Int) {
        val items = arr(o, "items").take(4)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (it in items) {
                Column(Modifier.width(160.dp).clip(RoundedCornerShape(10.dp))
                    .background(AColors.SurfaceAlt).padding(10.dp)) {
                    Text(it.optString("title"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AColors.Ink)
                    val badge = it.optString("badge")
                    if (badge.isNotBlank()) Text(badge, fontSize = 10.sp, color = AColors.Accent,
                        modifier = Modifier.padding(top = 2.dp))
                    Spacer(Modifier.height(6.dp))
                    val rows = it.optJSONArray("rows")
                    if (rows != null) {
                        for (r in 0 until rows.length()) {
                            val row = rows.optJSONArray(r) ?: continue
                            Text("${row.optString(0)} : ${row.optString(1)}", fontSize = 11.sp,
                                color = AColors.InkSoft, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun MetricNode(o: JSONObject) {
        Column(Modifier.clip(RoundedCornerShape(10.dp)).background(AColors.SurfaceAlt).padding(10.dp)) {
            val col = tone(o.optString("tone", "info"))
            Text(o.optString("label"), fontSize = 11.sp, color = AColors.Muted)
            val value = o.opt("value")
            val resolved = if (value is JSONObject && value.has("=")) {
                evaluateFormula(value.optString("="))
            } else value
            Text(formatNum(resolved), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = col,
                modifier = Modifier.padding(top = 2.dp))
            val caption = o.optString("caption")
            if (caption.isNotBlank()) Text(caption, fontSize = 10.sp, color = AColors.Muted)
            val trend = o.optJSONArray("trend")
            if (trend != null && trend.length() >= 2) TrendLine(trend, col)
        }
    }

    /** 极简公式求值：只支持 + - * / 与括号，用于 metric 的 { '=': 'a*b' }。 */
    private fun evaluateFormula(expr: String): String {
        return try {
            // 变量占位：非数字标识符按 0 处理（真实值由宿主在数据层带入）
            val safe = Regex("[A-Za-z_][A-Za-z0-9_.]*").replace(expr) { "0" }
            val allowed = "0123456789+-*/(). "
            if (!safe.all { it in allowed }) return expr
            val result = evalArithmetic(safe)
            if (result == result.toLong().toDouble()) result.toLong().toString()
            else String.format(java.util.Locale.US, "%.2f", result)
        } catch (_: Exception) {
            expr
        }
    }

    private fun evalArithmetic(s: String): Double = ArithmeticParser(s).parse()

    private class ArithmeticParser(private val s: String) {
        private var pos = 0

        fun parse(): Double = expr()

        private fun expr(): Double {
            var v = term()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]; val r = term()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        private fun term(): Double {
            var v = factor()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                val op = s[pos++]; val r = factor()
                v = if (op == '*') v * r else if (r != 0.0) v / r else 0.0
            }
            return v
        }

        private fun factor(): Double {
            while (pos < s.length && s[pos] == ' ') pos++
            if (pos < s.length && s[pos] == '(') {
                pos++
                val v = expr()
                if (pos < s.length && s[pos] == ')') pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            return s.substring(start, pos).toDoubleOrNull() ?: 0.0
        }
    }

    @Composable
    private fun TrendLine(a: JSONArray, col: Color) {
        val vals = (0 until a.length()).map { if (a.isNull(it)) null else a.optDouble(it) }
        Canvas(Modifier.fillMaxWidth().height(24.dp).padding(top = 4.dp)) {
            val pts = vals.mapIndexedNotNull { i, v -> if (v != null) i to v.toFloat() else null }
            if (pts.size >= 2) {
                val max = pts.maxOf { it.second }; val min = pts.minOf { it.second }
                val range = (max - min).coerceAtLeast(0.001f)
                val stepX = size.width / (pts.size - 1).coerceAtLeast(1)
                for (i in 0 until pts.size - 1) {
                    val (_, y1v) = pts[i]; val (_, y2v) = pts[i + 1]
                    val y1 = size.height - ((y1v - min) / range * size.height * 0.9f)
                    val y2 = size.height - ((y2v - min) / range * size.height * 0.9f)
                    drawLine(col, Offset(i * stepX, y1), Offset((i + 1) * stepX, y2),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
                val last = pts.last()
                drawCircle(col, radius = 3.dp.toPx(),
                    center = Offset((pts.size - 1) * stepX,
                        size.height - ((last.second - min) / range * size.height * 0.9f)))
            }
        }
    }

    @Composable
    private fun ChartNode(o: JSONObject) {
        val kind = o.optString("kind", "bar")
        val categories = o.optJSONArray("categories")
        val series = o.optJSONArray("series")
        val first = series?.optJSONObject(0)
        val values = first?.optJSONArray("values")
        val col = tone(o.optString("tone", "info"))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(AColors.SurfaceAlt).padding(10.dp)) {
            Text(when (kind) { "hbar" -> "条形图"; "line" -> "折线图"; "donut" -> "环形图"; else -> "柱状图" },
                fontSize = 11.sp, color = AColors.Muted)
            Spacer(Modifier.height(8.dp))
            val nums = (0 until (values?.length() ?: 0)).map { values?.optDouble(it) ?: 0.0 }
            when (kind) {
                "donut" -> DonutChart(nums.firstOrNull()?.toFloat() ?: 0f, col)
                "line" -> LineChart(nums.map { it.toFloat() }, col)
                "hbar" -> HBarChart(nums.map { it.toFloat() }, col)
                else -> BarChart(nums.map { it.toFloat() }, col)
            }
            val caption = o.optString("caption")
            if (caption.isNotBlank()) Text(caption, fontSize = 10.sp, color = AColors.Muted,
                modifier = Modifier.padding(top = 6.dp))
            if (categories != null && categories.length() > 0 && kind != "donut") {
                Text((0 until categories.length()).joinToString(" · ") { categories.optString(it) },
                    fontSize = 9.sp, color = AColors.Faint, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }

    @Composable
    private fun BarChart(vals: List<Float>, col: Color) {
        if (vals.isEmpty()) return
        val max = vals.maxOrNull() ?: 1f
        Row(Modifier.fillMaxWidth().height(90.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom) {
            for (v in vals) {
                Box(Modifier.weight(1f).fillMaxHeight((v / max).coerceIn(0.01f, 1f))
                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(col))
            }
        }
    }

    @Composable
    private fun HBarChart(vals: List<Float>, col: Color) {
        if (vals.isEmpty()) return
        val max = vals.maxOrNull() ?: 1f
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for (v in vals) {
                Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(AColors.LineSoft)) {
                    Box(Modifier.fillMaxWidth((v / max).coerceIn(0f, 1f)).height(12.dp)
                        .clip(RoundedCornerShape(6.dp)).background(col))
                }
            }
        }
    }

    @Composable
    private fun LineChart(vals: List<Float>, col: Color) {
        if (vals.size < 2) return
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val max = vals.maxOrNull() ?: 1f; val min = vals.minOrNull() ?: 0f
            val range = (max - min).coerceAtLeast(0.001f)
            val stepX = size.width / (vals.size - 1)
            for (i in 0 until vals.size - 1) {
                val y1 = size.height - ((vals[i] - min) / range * size.height * 0.9f)
                val y2 = size.height - ((vals[i + 1] - min) / range * size.height * 0.9f)
                drawLine(col, Offset(i * stepX, y1), Offset((i + 1) * stepX, y2),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }

    @Composable
    private fun DonutChart(value: Float, col: Color) {
        val sweep = ((value % 100) / 100f) * 360f
        Canvas(Modifier.size(72.dp)) {
            drawArc(AColors.LineSoft, 0f, 360f, useCenter = false, style = Stroke(6.dp.toPx()))
            drawArc(col, -90f, sweep, useCenter = false, style = Stroke(6.dp.toPx()))
        }
    }

    @Composable
    private fun ProgressNode(o: JSONObject) {
        val max = o.optDouble("max", 100.0).takeIf { it > 0 } ?: 100.0
        val value = o.optDouble("value", 0.0)
        val frac = (value / max).coerceIn(0.0, 1.0).toFloat()
        val col = tone(o.optString("tone", "info"))
        val label = o.optString("label")
        val caption = o.optString("caption", "${(frac * 100).toInt()}%")
        if (o.optString("shape", "bar") == "ring") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                DonutChart(frac * 100, col)
                Text(caption, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = col)
                if (label.isNotBlank()) Text(label, fontSize = 10.sp, color = AColors.Muted)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (label.isNotBlank()) Text(label, fontSize = 11.sp, color = AColors.InkSoft)
                    Text(caption, fontSize = 11.sp, color = col, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(6.dp)
                    .clip(RoundedCornerShape(3.dp)), color = col, trackColor = AColors.LineSoft)
            }
        }
    }

    @Composable
    private fun ListNode(o: JSONObject, c: Ctx) {
        val items = arr(o, "items").take(50)
        Column(Modifier.fillMaxWidth()) {
            items.forEach { it ->
                val action = it.opt("action")
                val clickable = action != null
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(AColors.Surface).padding(10.dp)
                        .then(if (clickable) Modifier.clickable {
                            fireAction(action, c)
                        } else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tone = tone(it.optString("tone", "info"))
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(tone))
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(it.optString("title"), fontSize = 13.sp, color = AColors.Ink,
                            fontWeight = FontWeight.Medium)
                        val sub = it.optString("subtitle")
                        if (sub.isNotBlank()) Text(sub, fontSize = 11.sp, color = AColors.Muted,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                    val trailing = it.opt("trailing")
                    if (trailing != null) Text(formatNum(trailing), fontSize = 12.sp, color = AColors.InkSoft)
                    if (clickable) Text("›", fontSize = 16.sp, color = AColors.Faint,
                        modifier = Modifier.padding(start = 6.dp))
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }

    @Composable
    private fun KeyValueNode(o: JSONObject) {
        val items = o.optJSONArray("items") ?: return
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(AColors.Surface).padding(10.dp)) {
            for (i in 0 until items.length()) {
                val it = items.opt(i)
                var k = ""; var v: Any? = null; var t = ""
                when (it) {
                    is JSONArray -> { k = it.optString(0); v = it.opt(1) }
                    is JSONObject -> { k = it.optString("label"); v = it.opt("value"); t = it.optString("tone") }
                    else -> k = it?.toString() ?: ""
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(k, fontSize = 12.sp, color = AColors.Muted, modifier = Modifier.weight(1f))
                    Text(formatNum(v), fontSize = 12.sp, color = if (t.isNotBlank()) tone(t) else AColors.Ink,
                        fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    @Composable
    private fun TableNode(o: JSONObject) {
        val cols = o.optJSONArray("columns") ?: return
        val rows = o.optJSONArray("rows") ?: return
        val headers = (0 until cols.length()).map {
            val cv = cols.opt(it); if (cv is JSONObject) cv.optString("label") else cv?.toString() ?: ""
        }
        Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Row(Modifier.background(AColors.SurfaceAlt).padding(8.dp)) {
                for (h in headers) Text(h, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AColors.InkSoft,
                    modifier = Modifier.widthIn(min = 80.dp))
            }
            for (r in 0 until rows.length()) {
                val row = rows.optJSONArray(r) ?: continue
                Row(Modifier.padding(8.dp)) {
                    for (cI in 0 until cols.length()) {
                        Text(formatNum(row.opt(cI)), fontSize = 11.sp, color = AColors.Ink,
                            modifier = Modifier.widthIn(min = 80.dp))
                    }
                }
            }
        }
    }

    @Composable
    private fun ActionsNode(o: JSONObject, c: Ctx) {
        val items = arr(o, "items").take(4)
        if (items.size <= 2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (it in items) ActionButton(it, c, Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (it in items) ActionButton(it, c, Modifier.fillMaxWidth())
            }
        }
    }

    @Composable
    private fun ActionButton(it: JSONObject, c: Ctx, mod: Modifier) {
        val primary = it.optString("style", "plain") == "primary"
        val label = it.optString("label")
        val onClick = { fireAction(it.opt("action"), c) }
        if (primary) {
            Button(onClick = onClick, modifier = mod) { Text(label, fontSize = 12.sp) }
        } else {
            OutlinedButton(onClick = onClick, modifier = mod) { Text(label, fontSize = 12.sp) }
        }
    }

    @Composable
    private fun ImageNode(o: JSONObject) {
        val alt = o.optString("alt", "图片")
        val caption = o.optString("caption")
        val aspect = o.optDouble("aspect", 1.6).coerceIn(0.25, 4.0)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(AColors.SurfaceAlt)
            .padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height((160 / aspect).dp.coerceIn(60.dp, 240.dp))
                .clip(RoundedCornerShape(8.dp)).background(AColors.LineSoft),
                contentAlignment = Alignment.Center) {
                Text("▧  $alt", fontSize = 12.sp, color = AColors.Muted)
            }
            if (caption.isNotBlank()) Text(caption, fontSize = 10.sp, color = AColors.Muted,
                modifier = Modifier.padding(top = 6.dp))
        }
    }

    @Composable
    private fun EmptyStateNode(o: JSONObject, c: Ctx) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(24.dp)).background(AColors.Accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center) {
                Text("◇", fontSize = 22.sp, color = AColors.Accent)
            }
            Text(o.optString("title"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AColors.Ink,
                modifier = Modifier.padding(top = 10.dp))
            val msg = o.optString("message")
            if (msg.isNotBlank()) Text(msg, fontSize = 12.sp, color = AColors.Muted,
                modifier = Modifier.padding(top = 4.dp))
            val action = o.optJSONObject("action")
            if (action != null) {
                OutlinedButton(onClick = { fireAction(action.opt("action"), c) },
                    modifier = Modifier.padding(top = 12.dp)) {
                    Text(action.optString("label"), fontSize = 12.sp)
                }
            }
        }
    }

    @Composable
    private fun GalleryNode(o: JSONObject, c: Ctx) {
        val items = arr(o, "items").take(24)
        val columns = o.optInt("columns", if (items.size >= 3) 3 else 2).coerceIn(2, 4)
        val chunks = items.chunked(columns)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (chunk in chunks) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (it in chunk) {
                        val clickable = it.has("action")
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(AColors.SurfaceAlt)
                            .padding(8.dp)
                            .then(if (clickable) Modifier.clickable { fireAction(it.opt("action"), c) } else Modifier),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(6.dp))
                                .background(AColors.LineSoft), contentAlignment = Alignment.Center) {
                                Text(it.optString("alt", "▧"), fontSize = 11.sp, color = AColors.Muted)
                            }
                            val cap = it.optString("caption")
                            if (cap.isNotBlank()) Text(cap, fontSize = 9.sp, color = AColors.Muted,
                                modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun OptionsNode(o: JSONObject, c: Ctx) {
        val id = o.optString("id")
        val options = arr(o, "options").take(8)
        val multi = o.optBoolean("multi", false)
        val key = portable(id)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (opt in options) {
                val value = if (opt.has("value")) opt.optString("value") else opt.optString("label")
                val selected = if (multi) {
                    @Suppress("UNCHECKED_CAST")
                    (c.draft[key] as? List<String>)?.contains(value) == true
                } else {
                    c.draft[key] == value
                }
                FilterChip(
                    selected = selected,
                    onClick = {
                        if (multi) {
                            @Suppress("UNCHECKED_CAST")
                            val cur = (c.draft[key] as? List<String>) ?: emptyList()
                            c.draft[key] = if (value in cur) cur - value else cur + value
                        } else {
                            c.draft[key] = value
                        }
                        val evt = JSONObject().put(if (multi) "values" else "value",
                            if (multi) JSONArray((c.draft[key] as? List<*>) ?: emptyList<Any?>()) else value)
                        c.onAction(id, evt)
                    },
                    label = { Text(opt.optString("label"), fontSize = 11.sp) },
                )
            }
        }
    }

    @Composable
    private fun ConfirmNode(o: JSONObject, c: Ctx) {
        val id = o.optString("id")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { c.onAction(id, JSONObject().put("confirmed", false)) },
                modifier = Modifier.weight(1f)) {
                Text(o.optString("cancelLabel", "取消"), fontSize = 12.sp)
            }
            Button(onClick = { c.onAction(id, JSONObject().put("confirmed", true)) },
                modifier = Modifier.weight(1f)) {
                Text(o.optString("confirmLabel", "确认"), fontSize = 12.sp)
            }
        }
    }

    @Composable
    private fun FormNode(o: JSONObject, c: Ctx, depth: Int) {
        Column(Modifier.fillMaxWidth()) {
            for (n in nodes(o)) {
                Node(n, c.draft, c.onAction, c.onSubmit, depth + 1)
                Spacer(Modifier.height(8.dp))
            }
            val submit = o.optString("submit", "")
            if (submit.isNotBlank()) {
                Button(onClick = {
                    c.onSubmit(c.draft.toMap())
                    c.onAction(submit, JSONObject().put("values", JSONObject(c.draft.toMap().mapValues {
                        it.value ?: JSONObject.NULL
                    })))
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(o.optString("submitLabel", "提交"), fontSize = 12.sp)
                }
            }
        }
    }

    @Composable
    private fun DividerNode() {
        Box(Modifier.fillMaxWidth().height(1.dp).background(AColors.LineSoft))
    }

    @Composable
    private fun InputNode(o: JSONObject, c: Ctx) {
        val type = o.optString("type")
        val label = o.optString("label")
        val bind = o.optString("bind")
        val key = portable(bind)
        val readOnly = o.optBoolean("readOnly", false) || bind.isEmpty()
        when (type) {
            "textField" -> {
                val value = (c.draft[key] as? String) ?: o.optString("value")
                OutlinedTextField(
                    value = value,
                    onValueChange = { if (!readOnly) c.draft[key] = it },
                    label = { Text(label, fontSize = 12.sp) },
                    placeholder = { Text(o.optString("placeholder"), fontSize = 12.sp, color = AColors.Faint) },
                    singleLine = !o.optBoolean("multiline", false),
                    maxLines = if (o.optBoolean("multiline", false)) o.optInt("maxLines", 4).coerceIn(1, 8) else 1,
                    enabled = !readOnly,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            "number" -> {
                val value = (c.draft[key]?.toString()) ?: o.optString("value")
                OutlinedTextField(
                    value = value,
                    onValueChange = { if (!readOnly && (it.isEmpty() || it.toDoubleOrNull() != null)) c.draft[key] = it },
                    label = { Text(label, fontSize = 12.sp) },
                    singleLine = true,
                    enabled = !readOnly,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            "stepper" -> {
                var v = (c.draft[key] as? Number)?.toDouble() ?: o.optDouble("value", 0.0)
                val min = o.optDouble("min", -1e9); val max = o.optDouble("max", 1e9)
                val step = o.optDouble("step", 1.0)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontSize = 12.sp, color = AColors.InkSoft, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { if (!readOnly) { v = (v - step).coerceIn(min, max); c.draft[key] = v } }) {
                        Text("−")
                    }
                    Text(formatNum(v), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp))
                    OutlinedButton(onClick = { if (!readOnly) { v = (v + step).coerceIn(min, max); c.draft[key] = v } }) {
                        Text("+")
                    }
                }
            }
            "toggle" -> {
                var checked = (c.draft[key] as? Boolean) ?: o.optBoolean("value", false)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontSize = 12.sp, color = AColors.InkSoft, modifier = Modifier.weight(1f))
                    Switch(checked = checked, enabled = !readOnly, onCheckedChange = {
                        checked = it; c.draft[key] = it
                    })
                }
            }
            "slider" -> {
                val min = o.optDouble("min", 0.0).toFloat(); val max = o.optDouble("max", 100.0).toFloat()
                var v = (c.draft[key] as? Number)?.toFloat() ?: o.optDouble("value", min.toDouble()).toFloat()
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, fontSize = 12.sp, color = AColors.InkSoft)
                        Text(formatNum(v), fontSize = 12.sp, color = AColors.Accent)
                    }
                    Slider(value = v.coerceIn(min, max), onValueChange = {
                        if (!readOnly) { v = it; c.draft[key] = it }
                    }, valueRange = min..max, enabled = !readOnly)
                }
            }
            "select", "segmented", "chips" -> {
                val options = arr(o, "options").take(24)
                val multi = type == "chips" && o.optBoolean("multi", false)
                Column(Modifier.fillMaxWidth()) {
                    Text(label, fontSize = 12.sp, color = AColors.InkSoft)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (opt in options) {
                            val value = if (opt.has("value")) opt.optString("value") else opt.optString("label")
                            val selected = if (multi) {
                                @Suppress("UNCHECKED_CAST")
                                (c.draft[key] as? List<String>)?.contains(value) == true
                            } else c.draft[key] == value
                            FilterChip(selected = selected, enabled = !readOnly, onClick = {
                                if (multi) {
                                    @Suppress("UNCHECKED_CAST")
                                    val cur = (c.draft[key] as? List<String>) ?: emptyList()
                                    c.draft[key] = if (value in cur) cur - value else cur + value
                                } else c.draft[key] = value
                            }, label = { Text(opt.optString("label"), fontSize = 11.sp) })
                        }
                    }
                }
            }
            "date", "time" -> {
                val value = (c.draft[key] as? String) ?: o.optString("value")
                OutlinedTextField(
                    value = value,
                    onValueChange = { if (!readOnly) c.draft[key] = it },
                    label = { Text(if (type == "date") "$label（YYYY-MM-DD）" else "$label（HH:mm）", fontSize = 12.sp) },
                    singleLine = true,
                    enabled = !readOnly,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            "rating" -> {
                val max = o.optInt("max", 5).coerceIn(1, 10)
                var v = (c.draft[key] as? Number)?.toInt() ?: 0
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, fontSize = 12.sp, color = AColors.InkSoft, modifier = Modifier.weight(1f))
                    for (i in 1..max) {
                        Text(if (i <= v) "★" else "☆", fontSize = 18.sp, color = if (i <= v) WARN else AColors.Faint,
                            modifier = Modifier.clickable(enabled = !readOnly) { v = i; c.draft[key] = i })
                    }
                }
            }
        }
    }

    /** 把 action（字符串 id 或 {id,args}）求值后交给宿主。 */
    private fun fireAction(action: Any?, c: Ctx) {
        when (action) {
            is String -> c.onAction(action, JSONObject())
            is JSONObject -> c.onAction(action.optString("id"), action.optJSONObject("args") ?: JSONObject())
        }
    }
}
