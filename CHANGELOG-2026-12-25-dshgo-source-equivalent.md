# CHANGELOG 2026-12-25 · dsh-Go 插件中心升级为源码同构功能

## 背景
用户纠偏：dsh-Go 要的是附件 `plugin_bundle.tar.gz` 源码对应的真实功能，不是只读展示页。
吃透源码后确认 dsh-Go 的插件体系是完整链路：`market -> install -> config -> contribution`，
即市场发现、安装启用、配置表单、会话内贡献点（composer 条 / 消息菜单 / 面板 / 岛 / 座位）。

## 源码依据
- `docs/design/native-plugins-protocol.md`：原生插件协议 v1（冻结稿）。
- `sdk/plugin-kit/schema/{manifest,contributions,stream,invoke}.schema.json`：插件声明结构。
- `market/schema/plugin.schema.json`：市场条目必填 `name/version/title/summary/category`，
  可选 `tags/keywords/screenshots/homepage`；随包 113 个官方插件。
- `app/lib/plugins/seams/seat_planner.dart`：`SlotAdapterRegistry` + `SeatMode`
  （native / island / webLink / hidden）决定插件落在哪个 UI 座位。
- `app/lib/ui/plugins/config/plugin_config_page.dart`：schema 表单配置 + 保存重载。
- `app/lib/ui/plugins/market/`：官方 / 社区市场、搜索、分类、标签筛选。

## 本次改动
### 1. `data/DshGoPluginStore.kt`（数据层，重写）
- 方法更名对齐语义：`market/docs/examples` → `loadPlugins/loadDocs/loadExamples`。
- 新增安装态持久化：`isInstalled/setInstalled/installedPlugins/installedCount`。
- 新增启用态持久化：`isEnabled/setEnabled/enabledPlugins`。
- 新增配置持久化：`loadConfig/saveConfig`（key=value，对应 schema 表单）。
- 新增 `Contribution` 数据类 + `contributionsFor()`：按插件 category/tags 推导
  会话内贡献点（composer.strip / message.menu / chat.panel / settings.seat）。

### 2. `DshGoPluginCenterActivity.kt`（UI，重写）
- 四个 Tab：市场 / 已安装 / 协议 / 示例（原三 Tab 只读页升级）。
- 市场：保留搜索 + 分类筛选，列表显示安装状态徽标。
- 已安装：列出已安装插件及启用 / 停用状态。
- 详情弹窗升级为操作面板：
  - 安装 / 卸载按钮（`setInstalled`）
  - 启用开关（`setEnabled`）
  - 配置编辑器（每行 key=value，保存走 `saveConfig`）
  - 会话内贡献点列表（`contributionsFor`）
- 用 `revision` 状态驱动安装 / 启用后列表即时刷新。

### 3. 入口与 Manifest（沿用，未改）
- `MainActivity.kt`：`ActionRow(Icons.Outlined.Storefront, AColors.Pink, "dsh-Go 插件中心", ...)`。
- `AndroidManifest.xml`：`.DshGoPluginCenterActivity` 已注册。

## 约束
- 未构建、未跑 Gradle、未做语法检查；仅静态核对 + 源码打包。
- 未改 `SkillRoutes` / `use_skill` 执行体 / `ChatActivity` / `ToolRegistry.kt` / `ToolProtocol.kt`。
- 数据全部来自随包 `assets/dshgo/`，离线可用，不引入新依赖。

## 验证
- `Workspace.zip` 内含 `DshGoPluginStore.kt`、`DshGoPluginCenterActivity.kt`、本 changelog。
- verify 脚本新增 marker：`contributionsFor`、`loadPlugins`、`loadDocs`、`loadExamples`、
  `installedPlugins`、`PluginDetail`、`ConfigEditor`、`setInstalled`、`setEnabled`、`Switch`。
- `market/*.json` 113 个、`docs/*.md` 7 篇、示例 31 个文件保持不变。
