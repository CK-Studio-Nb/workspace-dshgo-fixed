# 更新日志

## 2026-12-06 · 十八改 · 底部「回答由 AI 生成，仅供参考」提示行修复

对应反馈：聊天页底部提示行文字被截断、看不清、与正文叠字（红圈两处）。

### 根因

| # | 现象 | 根因 | 位置 |
|---|---|---|---|
| 1 | 滚到底部的消息正文从底栏后面透出来，和提示文字叠在一起，看着像「字被切掉一半」 | 底栏背景既在 XML 里写死 `@android:color/transparent`，运行时又被 `setBackgroundColor(Color.TRANSPARENT)` 再覆盖一次，等于没有遮罩 | `res/layout/activity_chat.xml` → `chat_bottom_bar`；`ChatActivity.applyThemeToNativeUi()` |
| 2 | 文字灰得像不存在，深色主题下更糟 | 文字色用 `p.faint`（浅 `#A8AEBB` / 深 `#666E80`），对比度只有 2.23:1 / 3.55:1；XML 兜底还是 `#8A8A8A`（3.45:1）。均低于 4.5:1 可读线 | 同上 |
| 3 | 文字被输入卡片圆角压住 / 被底部手势条切掉 | 底栏写死 `32dp` + `paddingBottom=6dp`，不吃 `navigationBars` 安全区 | 同上 |
| 4 | 底栏与输入卡片底边错位，卡片圆角缺口露出杂色 | `compose_composer` 写死 `layout_marginBottom=28dp`，而底栏实际高 32dp | 同上 |

### 改动

**1. `res/layout/activity_chat.xml`**

- `chat_bottom_bar`：`layout_height` 32dp → `wrap_content`；`paddingBottom=6dp` → 上下各 `4dp`；背景 `@android:color/transparent` → `@color/surface`（不透明）；`gravity` 改 `center_horizontal`。
- `chat_bottom_hint`：`textSize` 11sp → 12sp；`textColor` `#8A8A8A` → `#6B7280`；新增 `android:includeFontPadding="false"`。
- 顶部注释补写十八改说明（保留十三 / 十五 / 十七改的历史记录）。

**2. 新增 `app/src/main/java/com/agentpad/workspace/BottomHintFix.kt`**

- `hintColor(p: APalette)`：浅色 `#6B7280`（白底 4.84:1），深色 `#9AA3B5`（`#171A21` 上 7.15:1）。
- `fixBottomBar(binding, p)`：
  - 每次主题变化刷一次底栏背景 = `p.surface`、文字色 = `hintColor(p)`；
  - 首帧一次性：底栏 `wrap_content` + 上下 4dp、文字去 `includeFontPadding`；
  - `ViewCompat.setOnApplyWindowInsetsListener` 吃 `navigationBars` inset，写进底栏下 padding（手势条 / 三键导航下文字都完整）；
  - `compose_composer` 与 `compose_messages` 的 `bottomMargin` 动态对齐底栏实测高度，底栏变高时一起上移，列表末行不再被底栏吃掉；
  - 用 `tag` 做幂等，重复调用只刷色不重建。

**3. `app/src/main/java/com/agentpad/workspace/ChatActivity.kt`**

- `applyThemeToNativeUi()` 内：
  - `binding.chatBottomBar.setBackgroundColor(android.graphics.Color.TRANSPARENT)` → `fixBottomBar(binding, p)`；
  - `binding.chatBottomHint.setTextColor(p.faint.toArgb())` → `binding.chatBottomHint.setTextColor(hintColor(p))`。

### 对比度实测

| 主题 | 改前 | 改后 |
|---|---|---|
| 浅色（底 `#FFFFFF`） | `#A8AEBB` 2.23:1 / XML `#8A8A8A` 3.45:1 | `#6B7280` **4.84:1** |
| 深色（底 `#171A21`） | `#666E80` 3.55:1 | `#9AA3B5` **7.15:1** |

### 回归自检

1. 抽屉/键盘收起状态下，消息列表滚到最底：正文在底栏上沿被硬切断，不透字。
2. 浅色 + 深色各看一次提示行，肉眼可读，无叠影。
3. 系统手势导航、三键导航各看一次，文字完整不贴屏底。
4. 字体缩放调到最大（1.3x+）与 320dp 窄屏：提示行不换行、不越界，输入卡片跟着上移。

---
