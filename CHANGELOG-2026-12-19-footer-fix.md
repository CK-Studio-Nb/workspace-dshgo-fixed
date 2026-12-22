# 更新日志 · 2026-12-19 · 二十一改

**主题：重做「输入框下方那一块」** —— 拆掉独立的底部色带，提示行并入输入区；
同时把输入卡片底部工具条的颜色收敛成一套。

本次只改源码，未构建、未改动任何业务逻辑与数据流。

---

## 一、问题

主人指出的两点：

1. **输入框下面那一块特别丑。**
   旧的底部是 `activity_chat.xml` 里一条独立的 `chat_bottom_bar`：满屏宽、不透明、
   与卡片同色的色带，里面放一行「回答由 AI 生成，仅供参考」。
   它横在「左右各缩进 14dp 的 24dp 圆角悬浮卡片」和屏幕底边之间 ——
   卡片是悬浮圆角，底边却接了一条比卡片更宽、四角是直的色块，
   看着就像卡片底边糊了一块方角白条；换深色主题或自定义聊天背景图时最明显。

2. **它还会影响别的内容。**
   旧链路里这块高度被算了三次：
   - XML 写死 `compose_messages` marginBottom 32dp、`compose_composer` marginBottom 28dp；
   - `BottomHintFix.fixBottomBar()` 运行中把这两个 margin 改成底栏实测高度（含导航条 inset）；
   - 列表内部又按 `composerHeight + 6dp` 做了一次 `contentPadding` 让位。
   三处叠加的结果：底部空出一大块、最后一条消息被顶高，
   而且底栏一变高（切主题 / 字体缩放 / 导航条），整页跟着抖一下。

另外，工具条那一排在浅色主题下同时出现紫标签、蓝品牌 LOGO、灰图标、蓝色发送键，
四种颜色打架，是"看着乱"的另一半原因。

---

## 二、改法

### 1. 拆掉 `chat_bottom_bar`，提示行并入输入区

| 文件 | 改动 |
|---|---|
| `app/src/main/res/layout/activity_chat.xml` | 删除 `chat_bottom_bar`（含 `chat_bottom_hint`）；`compose_messages`、`compose_composer` 的 `layout_marginBottom` 都归 0，交给代码按实测高度设置 |
| `ui/AgentComposer.kt` | 卡片下方 6dp 处新增一行 `回答由 AI 生成，仅供参考`（11sp，无底色，与卡片同宽居中） |
| `ChatActivity.kt` | 删除 `bottomBarHeight` 常量；删除 `applyThemeToNativeUi()` 里的 `fixBottomBar(...)` 与 `chatBottomHint` 着色；新增 `syncMessagesBottomInset()`，按 composer 实测高度设置列表底边；`contentBottomPadding` 改为只留 6dp 呼吸；`composerScrimGap` 0dp → 6dp；初始高度估算 104dp → 126dp |
| `BottomHintFix.kt` | 整个文件删除（它只服务于那条底栏） |

为什么这样就不会漏字：

- 提示行现在住在 composer 里 → `composerHeight` 天然包含它；
- `syncMessagesBottomInset()` 改的是**列表 View 的底边**（`layoutParams.bottomMargin`），
  不是 `contentPadding`。View 边界会裁剪绘制，滚动过程中正文也进不来
  （12-05 二十改踩过的坑：只加 contentPadding 不裁剪，正文会和提示行叠在一起）；
- 所以「正文／提示行」在物理上不可能重叠，同时不再有三重让位。

### 2. 工具条统一成「灰阶 + 一个强调色」

| 位置 | 改动 |
|---|---|
| 思考强度 Chip | 底色从「档位色 14% 透明」改成中性 `SurfaceAlt`，文字 `InkSoft`，12sp / 高 28dp / 圆角 14dp |
| Chip 调用 | 不再传档位色，一排里只剩发送键是彩色 |
| 图标按钮 | 32dp → 34dp，图标尺寸不变（19dp） |
| 模型 LOGO | 24dp → 22dp，点击内边距 4dp → 5dp（触摸区不变） |
| 工具条间距 | 4dp → 6dp |

档位高低仍由文字本身表达（自动／低／中／高／超高），只是不再用颜色区分。

---

## 三、行为上的结果

- 底部不再有实色横条，卡片下面只剩一行小字 + 6dp 呼吸，聊天背景图可以一直铺到屏幕底；
- 滚到底时最后一条消息停在卡片上方 6dp，不再出现「沉进底部 / 被顶高 / 底部空一块」；
- 切主题、改字体大小、导航条高度变化时，列表底边跟着实测高度走，不再抖；
- 输入卡内工具条只有灰阶 + 发送键一个强调色。

---

## 四、验证

- 静态检查：`chat_bottom_bar` / `chat_bottom_hint` / `bottomBarHeight` / `fixBottomBar` /
  `hintColor` 在 `app/src` 内已无任何代码引用（只剩说明性注释）。
- 本次**未执行构建**（按主人要求）。真机验证建议看三处：
  1. 浅色 / 深色主题下，卡片下方是否还有色带；
  2. 滚到最底部，最后一条消息是否完整可读、不被提示行覆盖；
  3. 键盘弹起 / 收起，底部是否跳一下。

---

## 五、回滚

改动只涉及 4 个文件，按下面的方式即可回到二十改状态：

- `activity_chat.xml`：恢复 `chat_bottom_bar`（LinearLayout + TextView `chat_bottom_hint`）、
  两个 `layout_marginBottom` 恢复 32dp / 28dp；
- `ui/AgentComposer.kt`：删掉卡片下方提示行那一段，Chip 恢复 `tint.copy(alpha = 0.14f)`；
- `ChatActivity.kt`：恢复 `bottomBarHeight`、`fixBottomBar(binding, p)` 调用与旧 `contentBottomPadding`；
- 还原 `BottomHintFix.kt` 文件。

所有被替换掉的旧代码都留在了对应位置的注释里（`⚠ 2026-12-19 二十一改` 标记），
按注释也能逐处改回去。
