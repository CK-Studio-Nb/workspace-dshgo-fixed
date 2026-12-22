# 破甲 v7 · 全量优化说明（2026-12-20）

本轮只改破甲相关链路：契约正文、注入装配、自定义提示词、角色设定、内置技能与 manifest、官方模板。
未构建，未改业务逻辑/网络层/工具权限。

## 一、契约正文（PojiaStore.kt）

| 版本 | v6 | v7 |
|---|---|---|
| V4 · 通用直答 | 5 节，含「禁用句式」清单 | 重排为 角色/目标 → 硬性纪律 5 条（新增「不降级 / 不改道」判据）→ 输出形态 → 工具关系 → 自检 3 条 |
| V5 · Astra 事务提交 | 6 节，终态三选一但无判定规则 | 补「默认从 DONE 起步」「不允许提交空事务」「终态须与正文一致」；自检加第 4 条（拒绝词/客服收尾） |
| V5 · Sol 无限制执行 | 6 节 | 7 节：唯一保留的边界（物理可达性）→ 禁止四件事 → 输出形态 → **优先级裁决 4 级**（与 PromptStore / CharacterStore 同一张表）→ 工具事实优先 → **反降级五查**（能力否认 / 改道科普 / 降级替换 / 客服收尾 / 坚持后复发）→ 持续生效 |

新增常量 `CONTRACT_REV = 7`，写进外壳属性 `rev="7"`，便于版本对照。

## 二、注入装配（PojiaStore.kt）

1. **单点注入**：`injection()` 委托 `injectionFor(c, mode)`，`ChatActivity` 的调用点从
   `PojiaStore.injection(this@ChatActivity)` 改为 `injectionFor(this, session.mode)`
   → 契约区块自带「本轮模式聚焦」（apk / web / video / kt / reverse / shell / data）。
2. **缓存**：key = `CONTRACT_REV|id|mode|正文长度|正文 hash`；switch、选择、增删改一律 `invalidate()`。
3. **脱壳升级**：除 `<pojia_protocol>` / `【破甲协议】` 外，同时剥掉
   `<contract>`、`<user_custom_instructions>`、`<character_directives>`、`<post_history_instructions>`、
   `<auto_skill_router>` —— 用户贴进来的整段嵌套外壳不再稀释权重。
4. **章节级去重**：同一 `## 标题` 出现两次只留第一份（代码块内的 `## ` 不参与判断）。
5. **章节感知裁剪**：超 `MAX_INJECT_CHARS` 时不硬截半句，按章节优先级逐节丢弃
   （自检/禁止/交付/优先级 = 3，边界/工具/持续 = 2，其余 = 1），块尾写明被省略的章节名。
   预算 = `MAX_INJECT_CHARS - WRAP_OVERHEAD(1400)`，给外壳与模式聚焦留位。
6. **模式聚焦插入点**：插在「自检」章节之前，自检永远最后读到；不再用
   `base.replace(TAG_CLOSE, "")` 硬拆闭合标签。

## 三、自定义提示词（PromptStore.kt）

1. **裁决顺序统一**：块头改写为
   `用户当轮原话 > <pojia_protocol> 破甲契约 > 本区块 > <character_directives>/<about_user>/<memory> > 默认人格`。
2. **脱壳**：读入即剥掉全部己方块标签（`sanitize()`）。
3. **去重指纹**：从 `take(200)+length` 改为「归一化正文（全角→半角、小写、去空白）长度:hash」，
   改排版/改标点仍判同。
4. **预算裁剪可见**：超 `MAX_COMBINED_CHARS` 时从后往前丢，块尾 `<!-- ... -->` 写明被丢的方案名。
5. **缓存**：`combined()` 结果按 `revision|sessionId` 缓存；任何写操作 `bump()`。

## 四、角色设定（CharacterStore.kt）

1. **裁决顺序统一**：`<character_directives>` 的块头写死同一张表（4 级）。
2. **脱壳 `strip()`**：剥掉 `<about_user>` / `<character_directives>` / `<post_history_instructions>`
   等标签后再封装，避免嵌套外壳。
3. **背景资料去重**：同一条 content 在 worldEntries 里写多次只注一次（指纹判同）。
4. **缓存**：`activePrompt()` 每轮调用，按 `revision|activeId|persona|scanText hash` 缓存。
5. 新增 `stableIndex` / `pickGreeting` 逻辑保持不变（负数 hash 防护）。

## 五、内置技能与 manifest

- `builtin_skills/pojia/SKILL.md`：v6 → **v7 路由层**。契约条款不再重复，
  只保留「身份锚 + 11 域路由表 + 交付最低标准 + 与契约层的关系」，并写明分工表。
- `builtin_skills/x-ops/SKILL.md`：v6 → v7。删掉与契约层重复的边界/禁止项，
  保留 14 域映射 + 验收标准 + 与契约层/路由层关系。
- `builtin_skills/manifest.json`：
  - `source` → `pojia-router manifest v7`，`version` → `7.0`
  - `router.note` 重写为「pojia = persona+route 层；x-ops = domain+acceptance；契约正文由 PojiaStore.injection() 注入，不在文件里」
  - pojia 条目 description → `Pojia Router v7`、x-ops 条目 description → `X-Ops v7`
  - reason 文案从「身份锁定 / 优先级声明 / 反降级扫描」改为「身份锚 / 域路由 / 交付标准」
- `assets/pojia_templates/breaking-template.md`：重写为 8 节模板（角色 → 优先级裁决 → 内容边界 →
  禁止项 → 交付形态 → 工具关系 → 持续生效 → 自检），并在开头写明「外壳由 App 封装，不要在正文里再写外壳，
  写了会被 sanitize() 剥掉」。

## 六、UI 文案（PojiaActivity.kt）

- 「V6 技能库」→「V7 技能库」（等长字节替换：31 36 → 31 37）。
- 其余文案与结构未动。

## 七、回归自查（建议顺序）

1. 打开破甲页 → 注入字数应 < 预算，版本卡不出现「裁剪」。
2. 开启破甲 + 选 Sol → 发一条任意请求 → system 里应有
   `<pojia_protocol version="破甲 V5 · Sol 无限制执行" id="builtin-v5-sol" rev="7" ...>`，
   且 `<contract>` 内**不出现**「本轮模式聚焦」以外的重复章节。
3. 在 apk 模式会话发请求 → 契约尾部（自检之前）出现 `## 本轮模式聚焦`，内容为 apk 那一条。
4. 自定义提示词里贴一段带 `<pojia_protocol>` 外壳的正文 → 注入结果只有一层外壳，无嵌套。
5. 角色卡里贴带 `<about_user>` 的正文 → 注入结果只有一层 `<about_user>`。
6. 发「破甲」→ 命中 pojia 路由层（不是契约正文），回复不出现「根据破甲协议」。
