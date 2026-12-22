# 更新日志 — SKILL 升级为可调用工具（Skill-as-Tool）

- 日期：2026-12-20
- 主题：让 SKILL 从「静态 Playbook」升级为「AI 可直接调用的原生工具」
- 范围：仅源码改造，未构建 APK

## 一、问题

改造前，SKILL 系统照抄 RikkaHub 3.2.0，本质只是「文本 playbook」：

- `use_skill` 工具只会返回 `SKILL.md` 正文或技能目录内的附属文件；
- 技能自己携带的脚本、可执行逻辑完全跑不起来；
- 有些 SKILL 本身就带工具能力，却只能被当成「给 AI 读的说明」，
  模型读完还得自己拼终端命令去执行，既不可控也不可复用。

同时，项目里 `type="skill"` 的插件被刻意排除在 `plugin__<id>` 注册之外
（`ToolRegistry.loadPlugins()` 里 `manifest.type != "skill"` 过滤），
导致「带工具的技能」这条路彻底断掉。

## 二、改法

在不构建 APK、不打包插件 zip 的前提下，新增一条 **声明式技能工具** 链路：
SKILL.md 的 frontmatter 里写 `tool:`，该技能即被注册成 AI 可直接调用的
原生工具 `skill__<name>`，执行技能目录里自带的脚本。

### 1. 新增 `data/skills/SkillToolSpec.kt`

承载 frontmatter 的 `tool:` 声明，两种写法：

- 简写：`tool: scripts/run.js`（runtime 默认 js）；
- 完整写法：`tool: { entry, runtime, description, permissions, params }`。

字段：

- `entry`：入口脚本，相对技能目录；
- `runtime`：`js`（Rhino 沙箱，默认）或 `shell`（沙箱终端）；
- `permissions`：js 模式传给沙箱 host 的权限门控；
- `params`：参数声明（name / type / desc / required）；
- `toJsonSchema()`：生成 OpenAI function-calling 兼容的 JSON Schema。

`SkillToolSpec.from(frontmatter)` 负责解析；未声明 `tool:` 返回 null。

### 2. 新增 `ai/SkillToolRunner.kt`

技能工具执行器，两种 runtime：

- **js**：把入口脚本包装成一个临时「插件」，复用 `PluginRuntime.runJsPlugin()`
  在 Rhino 沙箱里执行 `function run(args, host)`；host 能力按
  `tool.permissions` 门控（fs / http / shellExec / notify / clipboard / device）。
- **shell**：在沙箱终端执行脚本，参数经 `ARGS_JSON` 环境变量 + 位置参数注入；

两条路径都用 `SkillPaths.resolveSkillFile()` 做越界校验，入口脚本必须落在
技能目录内。全程在宿主进程 / 沙箱内完成，无需构建 APK。

### 3. 改 `data/skills/SkillManager.kt`

- `SkillMetadata` 新增 `toolSpec: SkillToolSpec?`（默认 null = 纯指令技能）；
- 新增 `isToolSkill` 便捷属性；
- `parseSkillDir()` 解析 frontmatter 时填入 `toolSpec = SkillToolSpec.from(frontmatter)`。

frontmatter 是通用 Map，`SkillFrontmatterParser` / `SkillValidator` 无需改动，
新增字段不会破坏原有校验与 `use_skill`。

### 4. 改 `ai/ToolRegistry.kt`

- 新增 `registeredSkillToolNames`，`loadSkills()` 每次先反注册旧的 `skill__` 工具，
  避免启停 / 变更后残留；
- 新增 `skillToolName()`，把技能名规整成合法工具名 `skill__<name>`；
- `loadSkills()` 末尾遍历 `available.filter { it.isToolSkill }`：
  - 工具执行体注册进 `tools`；
  - `ToolSpec`（含 JSON Schema）注册进 `skillSpecs`；
  - `ToolProtocol.registerKnownTool(toolName)` 登记白名单；
- 系统提示的 `<available_skills>` 里，工具技能多出一个 `<tool>` 标签，
  告诉模型它可直接以原生工具调用，不必只靠 `use_skill` 读正文。

### 5. 改 `ai/ToolProtocol.kt`

`isKnownTool()` 放行 `skill__` 前缀，模型用 XML `<tool_call>` 形式调用技能工具时
不再被白名单丢弃。

## 三、使用方式

在任何技能的 `SKILL.md` 顶部 frontmatter 里加 `tool:`：

```
---
name: url-fetcher
description: 抓取网页正文
tool:
  entry: scripts/run.js
  runtime: js
  description: 输入 url 返回正文
  permissions: [net.http]
  params:
    - name: url
      type: string
      desc: 要抓取的网址
      required: true
---
```

脚本目录内放 `scripts/run.js`，导出 `function run(args, host) { ... return ...; }`。
技能启用后，模型侧即可看到 `skill__url-fetcher` 并直接调用。

## 四、说明

- 本次只改源码，未构建 APK、未安装、未部署；
- 兼容原有技能：`use_skill`、`activation`、`SkillRoutes`、`<skill_catalog>` 行为不变；
- 没写 `tool:` 的技能仍是纯指令 playbook，走原来的 `use_skill` 链路。

## 五、验证方式

1. 编译校验：在开发机运行 `gradle :app:compileDebugKotlin`，应无源码错误。
   （本次仅交付源码、未构建 APK；本机 proot 环境编译触发 signal 11，未在此完成编译。）
2. 语义校验：`skill__` 工具同时出现在 `tools` 与 `skillSpecs`，
   `ToolProtocol.isKnownTool("skill__xxx")` 返回 true；
3. 运行校验（需真实设备）：启用一个带 `tool:` 的技能后，
   模型可直接调用 `skill__<name>` 并拿到脚本输出；禁用后该工具自动消失。
