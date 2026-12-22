# 更新日志

## 2026-12-06 · 二十四改 · SKILL 路由改为「理解 → 检索 → 未命中放行」三段式

对应反馈：技能目前是「无条件注入 / 靠关键词硬匹配」，要改成——
**先理解用户说的话 → 到 SKILL 里找对应的技能并据此回复 → 找不到就正常回复**。

### 新增文件

**`app/src/main/java/com/agentpad/workspace/data/skills/SkillIntentRouter.kt`**（新，23.5 KB）

三段式实现，全部纯读（只读 prefs 与技能文件，不写任何状态）：

| 段 | 函数 | 做什么 |
|---|---|---|
| ① 理解 | `understand(context, input)` → `Intent` | 全角→半角、转小写、去标点得 `compact`；中文 bigram + 英文词元分词（停用词表 60+ 条，剔掉「技能/可以/支持/分析」这类噪音）；口语别名展开（`脱壳/安装包/apk → apk-reverse`，`卡密 → crack-keygen`…共 110 组）；读 manifest 的 routes 表做关键词命中；判定纯寒暄（`你好/哈哈/嗯嗯`）为「无任务意图」 |
| ② 检索 | `match(context, intent, excludeNames)` → `List<Hit>` | 对每个**已启用**技能打分：别名命中 +10（多项最多 +20）、技能名整体出现 +8、目录名 +8、routes 表 +8、技能名分段命中 +4（最多 +8）、description 词重叠 +2/个（封顶 +12）、用户导入技能 +4；门槛 `SCORE_MIN = 6`，排序取前 2 |
| ③ 分流 | `promptFor(context, input, excludeNames)` → `String` | 命中 → `<auto_skill_router state="matched">` + `<understood>`（复述用户原话/意图 token/命中理由/得分）+ 命中技能 SKILL.md 正文（去 frontmatter，上限 6000 字符；alwaysOn 4500；pojia 32000）；未命中 → `<auto_skill_router state="none">` 短指令：**按自身能力正常回答、不要提技能、不要硬套、不要为找技能反复调 use_skill**。两种分支都返回非空串 |

别名匹配规则：ASCII 别名走词边界正则 `(?<![a-z0-9_])key(?![a-z0-9_])`，防止 `api` 命中 `rapid`、`ue` 命中 `blue`；中文别名走子串。

### 改动文件

**`app/src/main/java/com/agentpad/workspace/data/skills/SkillAutoRouter.kt`**（-19.3 KB → 7.5 KB）

- 保留对外签名 `isEnabled` / `setEnabled` / `autoPrompt(context, input, excludeNames)` / `catalogPrompt(context)`，`autoPrompt` 改为一行委托 `SkillIntentRouter.promptFor(...)` —— **ChatActivity.kt、SkillsActivity.kt 一行未动，直接编译即生效**。
- 删除第二版的三段行为：用户导入技能**无条件每轮注入**（与「找不到就正常回复」冲突，现改为命中才用、命中时 +4 优先）、`ROUTED_BODY_CHARS = 3000` 的强制路由挂载逻辑、`MAX_USER_INJECT / MAX_BUILTIN_INJECT / BUILTIN_MIN_SCORE` 等旧常量。
- `catalogPrompt()` 重写为「回答前必须做的三步」：`1. UNDERSTAND → 2. SEARCH（找到就 use_skill 取正文再答）→ 3. FALLBACK（找不到就正常回答）`；并说明出现 `state="matched"` 直接照做、`state="none"` 就是没找到。原有的用户技能分组、内置技能按分类的「名字 — ≤28 字用途」目录、always-on 总控、`<skill_routes>` 关键词索引全部保留。

### 行为对照

| 场景 | 改前 | 改后 |
|---|---|---|
| 用户导入的技能 | 每轮无条件注入（最多 2 个） | 命中才注入，且同等条件下 +4 优先 |
| 「你好」 | 照样拼技能目录/正文进去 | `state="none"`，明确「寒暄，正常回答」 |
| 「帮我把这个 apk 脱个壳」 | 依赖 bigram，可能命中 l-webrecon | `apk` 别名 → apk-reverse / mobile-reverse，`脱壳` → 同两只；`apk` 词元再叠 +4 分段分；命中 apk-reverse 概率极高 |
| 「帮我看看这个合同怎么写」 | 可能被「帮我」类 bigram 带偏 | `合同` 别名 → docx |
| 「今天天气不错」 | 挂目录 | `state="none"` 短指令，正常聊天 |
| 命中后注入长度 | 3000 字符（强制路由） | 6000 字符（pojia 32000 / alwaysOn 4500） |
| 命中技能数 | 1（路由）/ 3（总分） | 2（按分排序） |

### 日志与自检

- 每轮打一条 logcat：`adb logcat -s SkillIntentRouter` → `state=matched|none hits=apk-reverse:22 tokens=帮我/我把/apk/个壳 chars=6421`，用来区分「没命中」还是「命中了模型不理」。
- 设置 → 技能 → 技能自检：`autoPrompt(probe)` 仍返回含 `<auto_skill name="...">` 的区块，原有正则 `Regex("<auto_skill name=\"([^\"]+)\"")` 照旧可用；未命中时输出「将注入 = 无 ← 断点在这里」，语义变为「本轮不需要技能」。
- 编译点核对：`SkillMetadata` 的 `name / description / category / alwaysOn / builtin / skillDir / skillFile` 字段、`SkillManager.enabledSkills()`、`SkillRoutes.match()`、`SkillFrontmatterParser.extractBody()` —— 均按现有签名调用，未新增依赖，未改动 gradle。

### 回归自检（4 条）

1. 发「你好」→ logcat 应见 `state=none`，回复里不出现技能名。
2. 发「帮我把这个 apk 脱个壳」→ logcat `hits=` 应为 `apk-reverse`（次位 `mobile-reverse`），回复直接按技能流程给步骤。
3. 导入一个用户技能后发秋毫无关的话 → 不再无条件注入（与旧版对比确认行为已变）。
4. 设置里关掉「技能自动匹配」→ `state=none` 且文案为「开关已关闭」，回复正常。
