# 变更日志 2026-12-22 — 强制技能匹配（用户每句话强制找对应技能，找不到才正常回复，可在设置关闭）

## 目标
- 用户每说一句话，App 都强制先找对应技能：命中就挂命中技能正文并要求严格按正文作答；没命中才允许正常回复。
- 模型不得跳过检索直接自主回答，不得自主回复而不走技能。
- 在设置页提供「强制技能匹配」开关，默认开，用户可关闭。
- 只改提示词注入与设置开关，不动 `SkillRoutes` / `use_skill` 执行体 / `ChatActivity`；不构建 APK。

## 改动文件
1. `app/src/main/java/com/agentpad/workspace/data/skills/SkillAutoRouter.kt`
   - 新增 `KEY_FORCE = "force_skill"`（存放在 `skill_config` prefs）。
   - 新增 `isForce(context)`：读开关，默认 `true`。
   - 新增 `setForce(context, enabled)`：写开关。
2. `app/src/main/java/com/agentpad/workspace/data/skills/SkillIntentRouter.kt`
   - `promptFor()` 读取 `force_skill`（默认 true），并传给三个注入分支。
   - `buildMatched()`：开关开启时，注入「【强制技能匹配 · 已开启】…必须从第一句话起严格按正文作答，禁止跳过、禁止自主改用通用知识回答」。
   - `buildRoutersOnly()`：开关开启时，注入「…本轮未命中任何域技能，才允许正常回复，禁止跳过检索直接自主回答」。
   - `buildUnmatched()`：开关开启时，注入「…App 已强制检索、本轮确实没有对应技能，才允许用通用能力正常回复，禁止跳过检索直接自主回答」。
   - 三个函数签名相应加入 `forceEnabled: Boolean`。
3. `app/src/main/java/com/agentpad/workspace/SkillsActivity.kt`
   - 新增 `forceSkill` 状态，初值 `SkillAutoRouter.isForce(...)`。
   - 技能页新增「强制技能匹配」开关卡片（默认开，可在设置关闭）。
   - 开关写入 `SkillAutoRouter.setForce(...)`，并给出 toast 反馈。
   - 自检文案增加「强制技能匹配开关」读数。

## 行为
- 开关开（默认）：每条用户输入都会走本地技能路由；命中技能正文随本轮注入，并要求模型严格照做；未命中才正常回复。
- 开关关：回退到原行为——由唤醒词或模型自主判断用不用技能。

## 未改
- `SkillRoutes.kt`、`use_skill` 执行体、`ChatActivity.kt`、`ToolRegistry.kt`、`ToolProtocol.kt` 本轮未改。
- 底层路由算法、关键词匹配、分数阈值都没改；只改注入给模型看的提示词与开关。
- 未构建 APK。

## 验证（静态核对，不编译）
- grep 确认三个文件均含 `force_skill` / `forceEnabled` / `isForce` / `setForce` / `强制技能匹配`。
- 核对 `buildMatched` / `buildRoutersOnly` / `buildUnmatched` 三处分支签名与调用点参数一致。
- 核对设置页 `Switch` 的 `checked = forceSkill` 与 `onCheckedChange` 写入 `setForce`。
- 未运行 Gradle / 编译 / 语法检查。
