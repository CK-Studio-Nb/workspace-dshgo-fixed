# 2026-12-26 dsh-Go 全量功能落地（源码同构 · 全部功能）

## 背景

用户纠偏：要的是附件 `plugin_bundle.tar.gz` 里 dsh-Go 源码对应的**全部、所有、完整、一切功能**，不是只读展示页，也不是简单市场 JSON 浏览。上一轮只完成了数据层与插件中心的安装/启用/配置/贡献点，本轮把源码 6 层结构里剩下的能力全部补齐。

## 源码依据（来自插件内容整体理解总结.md / rd2.out / rd3.out / market_probe.out / explore2.out）

- 原生运行时桥接：`app/android/.../nativefiles/NativeFilesPlugin.kt`、`notify/NotifyPlugin.kt`、`RuntimePlugin.kt` —— MethodChannel `dsh/...`。
- 24 个原生模块：`app/android/app/src/main/kotlin/io/github/ccch1mneyyy/dsh_app/` 下 shortcuts/speech/feel/update/theme/icons/performance/notify/diagnostics/islands/launch/voice/web/nativemedia/links/phone/companion/pet 等。
- 座位系统：`app/lib/plugins/seams/` —— `seat_models.dart` 的 `enum SeatMode { native, island, webLink, hidden }`、`SeatItem`、`slot_catalog.dart`、`seat_planner.dart`、4 个 adapters（cordis / dsh_ui_panel / pet / schema_config）。
- 会话内原生 UI：`app/lib/ui/plugins/native/`（native_capabilities/native_effects/native_file_platform/native_files/native_icons/native_model/native_platform/native_state/native_surface）、`ui/plugins/islands/`、`ui/plugins/seats/`。
- 社区市场源：`app/lib/state/plugins/plugin_market.dart` —— `CommunityMarketSource`（dshMarketPro 主 + jsDelivr/fastly/bruc3van 镜像，dshfind）、`market.community.source` 持久化、ETag 缓存。
- schema 配置：`app/lib/ui/plugins/config/plugin_config_page.dart` —— 按 config.schema 逐字段生成控件。
- 连接器：`app/lib/state/connector_accounts.dart`、`ui/plugins/connector/`。
- 市场统计：`app/lib/state/plugins/market_stats.dart` —— 安装量/评分/分享。

## 本轮新增源码文件

| 文件 | 作用 |
|---|---|
| `data/dshgo/DshGoRuntime.kt` | 24 个原生能力模块注册表（`dsh/...` channel 对应），真实实现 SAF 选文件 / 通知 / 链接 / 分享 / 拨号 / TTS / 深色 / 诊断 |
| `data/dshgo/DshGoSeats.kt` | 座位系统：`SeatMode`、`SLOT_CATALOG`、4 adapters、`SeatPlanner.plan()`、SharedPreferences 偏好持久化 |
| `data/dshgo/DshGoMarket.kt` | 社区市场源：dshMarketPro + dshfind、镜像故障转移、ETag 缓存、索引解析 |
| `data/dshgo/DshGoSchemaConfig.kt` | schema 动态配置表单：`DshGoSchemaForm` 按 BOOLEAN/ENUM/INTEGER/ARRAY/STRING 生成 Compose 控件并保存 |
| `data/dshgo/DshGoConnector.kt` | 连接器账号注册表：10 个预设连接器 + 连接状态持久化 |
| `data/dshgo/DshGoMarketStats.kt` | 市场统计：安装量/评分/分享本地镜像 |
| `DshGoSeatsActivity.kt` | 会话内原生 UI：座位 / 原生能力 / 连接器 / 统计四个 Tab，真实渲染 composer/menu/panel/island 落位 |
| `DshGoCommunityMarketActivity.kt` | 社区市场页：官方/社区双源切换、ETag 刷新、镜像故障转移、详情 + schema 配置 |

## 本轮修改的既有文件

- `DshGoPluginCenterActivity.kt`：详情弹窗补截图展示（可点击打开）、主页点击打开、五星社区评分写入 MarketStats；安装/卸载联动 MarketStats 记录。
- `MainActivity.kt`：技能与扩展分区新增「会话内插件座位」「dsh-Go 社区市场」两个入口，补齐 `Icons.Outlined.Android` import。
- `AndroidManifest.xml`：注册 `.DshGoSeatsActivity`、`.DshGoCommunityMarketActivity`。

## 验证

- `verify_lfstudio.py` 加入全部新文件 key 与 marker；新增 3 个入口跳转 + 3 个 Manifest 注册检查；`RUNTIME_CHANNELS` 计数应为 24。
- 打包脚本 `pkg_lfstudio.py` 不变，输出仍为 `Workspace.zip` / root `Workspace`。
- 本轮只做静态核对与源码打包，未构建、未跑 Gradle、未声称编译通过。
