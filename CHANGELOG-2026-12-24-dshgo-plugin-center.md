# CHANGELOG 2026-12-24 · 新增 dsh-Go 插件中心（独立页面）

## 目标
新增一个 App 内独立页面「dsh-Go 插件中心」，与现有「插件（JS 沙箱）」页完全分开，展示 dsh-Go 2.1.2 的完整插件体系：原生插件协议、113 个市场插件、内置示例。入口放在设置页，与其他设置入口同款。

## 数据来源
附件 `plugin_bundle.tar.gz`（dsh-Go 2.1.2 完整插件体系）中提取到 `app/src/main/assets/dshgo/`：
- `market/*.json` —— 113 个市场插件清单（名称 / 版本 / 中英标题摘要 / 分类 / 标签 / 关键字 / 主页）
- `docs/*.md` —— 7 篇协议与设计文档（含整体理解总结；原生插件协议 v1 冻结稿、视图协议、插件配置、seams、quickstart、组件等）
- `examples/**` —— 31 个内置示例插件的 JSON / MD 原文

## 改动文件
- 新增 `app/src/main/java/com/agentpad/workspace/data/DshGoPluginStore.kt`
  - 纯 `org.json` 解析，零新依赖；市场搜索 / 分类筛选 / 文档读取 / 示例读取；单条解析失败跳过不影响整页。
- 新增 `app/src/main/java/com/agentpad/workspace/DshGoPluginCenterActivity.kt`
  - 全新 Compose UI，三个 Tab：协议 / 市场 / 示例；市场带搜索框 + 分类 chips + 详情弹窗；文档与示例全文浏览。
  - 复用 `AgentTheme / SubPage / AgentCard / SectionLabel / AColors`，不复用 `PluginManagerActivity`。
- 改 `app/src/main/java/com/agentpad/workspace/MainActivity.kt`
  - 「技能与扩展」分区、JS 沙箱「插件」入口之后新增 `ActionRow(Icons.Outlined.Storefront, AColors.Pink, "dsh-Go 插件中心", ...)`，跳转 `DshGoPluginCenterActivity`。
- 改 `app/src/main/AndroidManifest.xml`
  - 新增 `.DshGoPluginCenterActivity` 注册（portrait / exported=false）。

## 未改项
- 不动 `SkillRoutes`、`use_skill` 执行体、`ChatActivity`、`ToolRegistry.kt`、`ToolProtocol.kt`。
- 不动强制技能匹配相关代码与开关。
- 不复用 / 不修改现有 JS 沙箱插件管理器 `PluginManagerActivity`。
- 不引入任何第三方依赖。

## 静态验证
- 市场 JSON 提取数 = 113；文档 = 8；示例文件 = 31；整体理解总结 = 1。
- 类名唯一：`DshGoPluginCenterActivity` 定义一次、Manifest 注册一次、MainActivity 引用一次。
- 不构建 APK、不运行 Gradle 或任何语法检查命令。
