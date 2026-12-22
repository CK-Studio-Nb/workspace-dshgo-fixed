# 变更日志 2026-12-21 — 技能按需取（路由先筛，use_skill 只取命中项）

## 目标
把技能注入从「每轮全量铺开正文 + 强制 use_skill 扫描」改为「清单仅元数据，正文只挂命中项，use_skill 只取指定的那一个」。其他逻辑不动，不构建 APK。

## 改动文件

### 1. app/src/main/java/com/agentpad/workspace/data/skills/SkillAutoRouter.kt
- `catalogPrompt()`：删除 `<skill_catalog>` 内的「回答前三步 UNDERSTAND / SEARCH / FALLBACK」硬说明与 `<auto_skill_router>` 状态解释，改为：清单仅 name + 描述元数据、路由由 App 本地按 SkillRoutes 关键词先筛、不要遍历清单、不要全量展开正文。
- 移除 `<skill_routes>` 关键词 → 技能名索引段，避免目录里再塞关键词选择噪音。

### 2. app/src/main/java/com/agentpad/workspace/ai/ToolRegistry.kt
- `loadSkills()` 中 `use_skill` 工具的 systemPrompt：由「回答前先扫清单一次 / 匹配描述就 MUST call use_skill / <available_skills> 大段说明」改为「按需取一个：`<auto_skill_router>` 已注入的正文直接用、不要重复取；清单只是元数据、不要逐条扫描；只有需要额外技能且正文不在上下文时才 `use_skill(name=...)` 取那一个」。执行逻辑未改。

### 3. app/src/main/java/com/agentpad/workspace/ai/ToolProtocol.kt
- `userPriorityHeader()`：`<skill_catalog>` 描述改为「仅 name + 描述元数据，正文由 App 按需注入」；硬性规则第 4 条由「落入描述范围第一步必须 use_skill 取正文」改为「按需取、不遍历、不重复取已注入正文」。
- SKILLS 段落（约第 82 行）：消除「when the user's task matches its description, call use_skill first」这类全量扫描/强制调用措辞，改为 App 先路由、只取未注入的那一个。

## 未改动（确认保持原样）
- `SkillRoutes.kt`：关键词路由实现（items/skills/routes/router.routes、归一化、ASCII 词边界、中文子串）未改。
- `SkillIntentRouter.kt`：SCORE_MIN=6 / MAX_SKILLS=2、match() 取前 2、常驻总控注入、buildMatched() 未改。
- `use_skill` 执行逻辑（按 name/path 取单个技能、去 frontmatter）未改。
- `ChatActivity.kt` 系统提示拼装点未改。

## 验证方式
- 每轮 `<skill_catalog>` 只有 name + 描述，无正文、无 `<skill_routes>` 段。
- 正文只来自 `<auto_skill_router>` 命中项。
- 全项目 grep 无「scan the skill list once」「call use_skill first」等全量扫描措辞。
- 四处改动均为字符串文案替换，已静态核对 Kotlin 字符串拼接完整、引号闭合、标签闭合，无残留全量扫描措辞；按用户要求不构建 APK。

## 交付
完整源码打包，不构建 APK。
