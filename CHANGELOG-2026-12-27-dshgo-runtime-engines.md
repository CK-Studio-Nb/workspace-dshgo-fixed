# 2026-12-27 · dsh-Go 插件运行时核心引擎补齐

本轮把 dsh-Go 原版插件运行时从「市场元数据 + 只读展示」推进到「贡献点协议 + 效果白名单 + JSON 组件树 + 座位规划」四引擎齐全，对照 `attachments/dsh-Go-2.1.2.tar.gz` 内的 `sdk/plugin-kit/schema/contributions.schema.json`、`manifest.schema.json`、`docs/plugins/{slots,actions,components,inputs}.md`、`app/lib/plugins/seams/*` 与 `sdk/plugin-kit/lib/bridge/effects.js` 落地 Compose/Kotlin 等价实现。

## 一、贡献点协议解析 · `data/dshgo/DshGoContributions.kt`（356 行）
- 顶层结构对齐 `v / bridge / rev / bootRev / limits / plugins`。
- 插件条目解析 `pkg / version / title / icon / wants / state / native / contributes / issues / capabilities`。
- 四个原生插槽 `composer.actions`（每插件 2、label ≤10）、`message.actions`（每插件 2、label ≤12）、`composer.strip`（每插件 1、text ≤24）、`panels`（每插件 4、title ≤16、placement、presentation=page|sheet）；扩展贡献点 `media / micro / overlays / composer.tools / session.actions / turn.note`。
- `Limits.parse()` 映射 `contributions.schema.json $defs.limits` 全部宿主上限（textChars、viewBytes、viewNodes、viewDepth、effectsPerInvoke、insertChars、copyChars、commandArgsChars、linkChars、viewTimeoutMs、pendingPerPlugin、pendingDefaultMs、pendingMinMs、pendingMaxMs、pendingLabelChars、pendingEarlyResultMs）。
- 新增 `parseResponse()` 供 `DshGoSeatsActivity.ViewEffectsTab` 做协议自检。

## 二、效果白名单执行器 · `data/dshgo/DshGoEffects.kt`（350 行）
- 白名单 8 种：`insert / command / open / link / toast / copy / refresh / patch`；静态清单只允许前六种。
- 支持 `type` 显式对象、效果数组、按 JSON 键顺序展开的简写对象（如 `{copy, toast}`）。
- `check()` 按 `Limits` 校验数量、长度、https、panel 白名单、patch ≤16 KiB、action id/参数 ≤1 KiB。
- `withinWindow()` / `executeWithinWindow()` 落实用户点按后 3 秒窗口，迟到效果丢弃。
- `checkDeferred()` + `PendingTracker`：pending 标签 ≤16 字、timeout 1–60 秒、每插件同时最多 `pendingPerPlugin` 个；延后结果只放行 `insert / copy / toast / patch`；完成 / 超时 / 取消 / 断开先到先算，只结算一次。
- `Host` 回调：`onInsert / onCommand / onOpen / onLink / onRefresh / onPatch`；`TOAST / COPY` 执行器直接做。

## 三、JSON 组件树渲染器 · `data/dshgo/DshGoViewRenderer.kt`
- 保留既有 861 行 Compose 渲染器：v1 的 16 个组件与 v2 关键组件、表单输入、图表、progress、formula、`Canvas`、`SpanStyle`、`LinearProgressIndicator`。
- 函数签名 `Render(view, onAction, onSubmit)`，其中 `ActionHandler = (String, JSONObject) -> Unit`、`SubmitHandler = (Map<String, Any?>) -> Unit`。
- 与 `DshGoEffects.check()` / `execute()` 联动：组件点按返回效果，由宿主白名单执行。

## 四、座位系统对齐原版 seams · `data/dshgo/DshGoSeats.kt`（453 行）
- 枚举对齐 `seat_models.dart` / `seat_planner.dart` / `slot_catalog.dart`：`SeatMode {NATIVE, ISLAND, WEB_LINK, HIDDEN}`、`SlotKind {SINGLE, LIST, KEYED, CHAIN, HOC}`、`SlotScope {ROOT, SESSION, SESSION_MAYBE}`、`SeatPriority {P0, P1, P2, MESSAGE, OTHER, NEVER}`、`IslandForm {PAGE, PANEL, OVERLAY, PROBE}`、`SeatOverride`、`NativeCoverage`、`SlotInference`。
- `SeatPolicy` + `Slot` 目录标注 `catalog release = 0.3.0-rc.2`、`needsSession = scope == SlotScope.SESSION`。
- 适配器优先级：`schema_config → cordis → dsh_ui_panel → pet`（native adapter）→ web island → DSH Web → hidden；无第三方占用者时不渲染。
- 保留旧 API 兼容 `DshGoSeatsActivity`：`slot()`、`planSlot()`、`SeatPlacement`、`SeatStrip`、`modeLabel()`、`priorityLabel()`。

## 五、座位页视图 / 效果 Tab · `DshGoSeatsActivity.kt`（415 行）
- 座位 Tab 展示 `SlotKind/SlotScope/SeatPriority + 四适配器` 与每槽 `SeatStrip` 规划结果。
- `ViewEffectsTab` 含四段：实时组件树预览（SAMPLE_VIEW 渲染 + 点按动作）、效果白名单自检、`贡献点协议自检（contributions.schema.json）`、`pending / 3 秒窗口自检`、执行日志。
- `DshGoEffects.Host` 回调与 `DshGoContributions.parseResponse()`、`DshGoEffects.PendingTracker` 调用签名一致。

## 六、验证脚本与静态核对
- `verify_lfstudio.py` 更新至 86 行：28 个文件 key（含 3 个新引擎与本 changelog）、19 个 marker（含 `SlotKind`、`PendingTracker`、`parseResponse`、`fun Render`）、12 项 `DSHUI_OK`、3 个 MainActivity 入口 + 3 个 Manifest 注册、`FIX_OK`、`RUNTIME_CHANNELS 24 / RUNTIME_DSH 24`、`BAD_ENTRIES`。
- `statcheck_lex.py` 逐字符词法扫描（跳过块注释、行注释、三引号串、普通字符串、字符字面量）：上述五个 Kotlin 文件 `curly=0 paren=0 neg=[] OK`。
- `NO_BUILD_RESIDUE True`：`src_project/最新/local.properties` 不存在。
- 本轮未执行 Gradle / `compileDebugKotlin` / `assemble` 或任何构建、语法检查命令；交付为 `Workspace.zip` 源码包，不含 APK。
