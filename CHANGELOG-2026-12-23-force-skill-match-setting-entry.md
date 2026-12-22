# 变更日志 2026-12-23 — 设置页「强制技能匹配」入口 + 两处冲突修复

## 目标
- 在设置页（MainActivity 的设置列表）加入「强制技能匹配」独立设置页入口。
- 修复上一版引入的两处冲突：①入口图标/颜色与「技能」项撞车；②同一个开关有两个可操作入口。
- 只改 UI 与开关归属，不改提示词注入、不改路由算法、不动 `SkillRoutes` / `use_skill` 执行体 / `ChatActivity`；不构建 APK。

## 改动文件
1. `app/src/main/java/com/agentpad/workspace/MainActivity.kt`
   - 「技能与扩展」分区，「强制技能匹配」入口图标由 `Icons.Outlined.Checklist` 改为 `Icons.Outlined.Security`，颜色由 `AColors.Amber` 改为 `AColors.Violet`。
   - 修复与相邻「技能」项（`Checklist` / `Amber`）图标、颜色完全撞车的问题；三项现在是 `Checklist/Amber`(技能) / `Security/Violet`(强制技能匹配) / `Extension/Accent`(插件)，互不相同。
   - `trailingText` 仍跟随 `refreshTick` 显示「已开启 / 已关闭」，点击跳转 `ForceSkillMatchActivity`。
2. `app/src/main/java/com/agentpad/workspace/SkillsActivity.kt`
   - 删除技能页内「强制技能匹配」Switch 卡片、`forceSkill` 状态变量及其写入逻辑。
   - 修复「同一开关两个入口」的冲突：强制技能匹配的开关入口现在只剩设置页的 `ForceSkillMatchActivity` 一处。
   - 保留「自动匹配总开关」(`autoRoute`) 及其 Switch，技能页原有功能不受影响。
   - 诊断区「强制技能匹配开关 = ...」读数保留（直接读 `SkillAutoRouter.isForce`），仍可自检。
3. `app/src/main/java/com/agentpad/workspace/ForceSkillMatchActivity.kt`
   - 文件头注释与说明区文案更新：从「与技能页同名开关共用、改一处两处同步」改为「App 内唯一开关入口，设置保存在本地，重启后保持」。
   - 读写逻辑不变：`onCreate` 读 `isForce`，`onBack` / `onPause` 写 `setForce`。
4. `app/src/main/AndroidManifest.xml`
   - `ForceSkillMatchActivity` 声明不变（本轮未改）。
5. `verify_lfstudio.py`
   - `SkillsActivity.kt` 的标记核对由 `setForce` 改为 `isForce`（诊断区仍读），`ForceSkillMatchActivity.kt` 标记核对保留 `setForce`。

## 行为
- 强制技能匹配：唯一开关入口在设置页 →「强制技能匹配」。开（默认）：每句话先走本地技能路由，命中挂正文严格作答，未命中才正常回复；关：回退到唤醒词 / 模型自主判断。
- 技能页不再有第二个强制匹配开关，`force_skill` prefs 只由 `ForceSkillMatchActivity` 写入。

## 未改
- `SkillAutoRouter.kt`、`SkillIntentRouter.kt`、`SkillRoutes.kt` 本轮未改。
- `ToolRegistry.kt`、`ToolProtocol.kt`、`ChatActivity.kt` 本轮未改。
- 未构建 APK。

## 验证（静态核对，不编译）
- grep 确认 MainActivity 三项入口图标/颜色互不相同。
- grep 确认 SkillsActivity 内 `forceSkill` / `setForce` 零残留，`autoRoute` 开关仍在。
- grep 确认 ForceSkillMatchActivity 仍读写 `isForce` / `setForce`，Manifest 含对应声明。
- 打包后 `verify_lfstudio.py` 全部 `OK` / `MARK_OK`，`BAD_ENTRIES 0`。
- 未运行 Gradle / 编译 / 语法检查。
