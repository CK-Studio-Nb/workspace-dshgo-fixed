# 本次改动说明（2026-12-19）

只看一个文件即可：`CHANGELOG-2026-12-19-footer-fix.md`

改动清单：

- `app/src/main/res/layout/activity_chat.xml` — 删除底部固定栏 `chat_bottom_bar` / `chat_bottom_hint`；
  `compose_messages`、`compose_composer` 的 `layout_marginBottom` 归 0（改由代码按实测高度设置）
- `app/src/main/java/com/agentpad/workspace/ui/AgentComposer.kt` — 卡片下方新增「回答由 AI 生成，仅供参考」提示行；
  工具条改为灰阶 + 发送键单强调色（Chip 中性底、图标按钮 34dp、LOGO 22dp、间距 6dp）
- `app/src/main/java/com/agentpad/workspace/ChatActivity.kt` — 删除 `bottomBarHeight` 与 `fixBottomBar(...)` 调用；
  新增 `syncMessagesBottomInset()`（列表底边按 composer 实测高度让位）；
  `contentBottomPadding` 改为 6dp 呼吸；`composerScrimGap` → 6dp；初始高度估算 104dp → 126dp
- `app/src/main/java/com/agentpad/workspace/BottomHintFix.kt` — 删除（只服务于已拆掉的底栏）

其余文件与上一版（2026-12-06 / 二十改）一致。
上一版说明见 `CHANGELOG-2026-12-06.md`、`CHANGELOG-2026-12-06-skills-v3.md`。

本次未构建（按主人要求），也未改动任何业务逻辑、数据流、网络层。
