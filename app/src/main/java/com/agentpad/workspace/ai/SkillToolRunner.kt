package com.agentpad.workspace.ai

import android.content.Context
import com.agentpad.workspace.data.PluginStore
import com.agentpad.workspace.data.skills.SkillMetadata
import com.agentpad.workspace.data.skills.SkillPaths
import com.agentpad.workspace.data.skills.SkillToolSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 技能工具执行器 —— 让 SKILL.md 声明的 `tool:` 真正跑起来。
 *
 * 两种 runtime：
 *  - **js**：把技能的入口脚本当成 Rhino 插件跑，复用 [PluginRuntime] 的受限 `host` API
 *    （fs / http / shellExec / notify / clipboard / device 等，按 tool.permissions 门控）。
 *    脚本约定 `function run(args, host) { ... return ...; }`。
 *  - **shell**：在沙箱终端里执行技能目录里的脚本（.sh / .py / 任意可执行文件）。
 *    AI 传入的参数按顺序作为命令行参数附加；args 全文通过 stdin 的 JSON 无法保证，
 *    因此改用 `ARGS_JSON=<json>` 环境变量注入，脚本自行读取。
 *
 * 全程在宿主进程 / 沙箱内完成，不构建 APK、不打包插件 zip。
 */
object SkillToolRunner {

    data class RunResult(val ok: Boolean, val output: String)

    /**
     * 执行一个「工具技能」。
     * @param skill 技能元数据（含 toolSpec）
     * @param args AI 传入的参数
     * @param workspace 当前会话工作区（host.fs 根 / shell cwd）
     */
    fun run(
        context: Context,
        skill: SkillMetadata,
        args: JSONObject,
        workspace: File,
    ): RunResult {
        val spec = skill.toolSpec
            ?: return RunResult(false, "技能「${skill.name}」没有声明 tool:")

        // 入口脚本必须在技能目录内，防越界
        val entryFile = SkillPaths.resolveSkillFile(skill.skillDir, spec.entry)
            ?: return RunResult(false, "非法入口路径：${spec.entry}")
        if (!entryFile.isFile) {
            return RunResult(false, "入口脚本不存在：${spec.entry}（技能目录：${skill.skillDir.absolutePath}）")
        }

        return when (spec.runtime.lowercase()) {
            "shell" -> runShell(context, skill, spec, entryFile, args, workspace)
            else -> runJs(context, skill, spec, entryFile, args, workspace)
        }
    }

    /** js 模式：把入口脚本包装成一个临时「插件」丢给 Rhino 沙箱执行。 */
    private fun runJs(
        context: Context,
        skill: SkillMetadata,
        spec: SkillToolSpec,
        entryFile: File,
        args: JSONObject,
        workspace: File,
    ): RunResult {
        val params = JSONArray().apply {
            spec.params.forEach { p ->
                put(JSONObject()
                    .put("name", p.name)
                    .put("type", p.type)
                    .put("desc", p.desc)
                    .put("required", p.required))
            }
        }
        val manifestJson = JSONObject()
            .put("format", "agentpad-plugin")
            .put("version", 1)
            .put("id", "skill_${skill.name}")
            .put("name", skill.name)
            .put("type", "js")
            .put("entry", spec.entry)
            .put("params", params)
            .put("permissions", JSONArray().apply { spec.permissions.forEach { put(it) } })
            .toString()

        val manifest = PluginStore.parseManifest(manifestJson)
            ?: return RunResult(false, "技能工具清单构造失败")
        val pseudoPlugin = PluginStore.Installed(
            manifest = manifest,
            dir = skill.skillDir,
            enabled = true,
        )
        val source = runCatching { entryFile.readText() }.getOrElse {
            return RunResult(false, "读取入口脚本失败：${it.message}")
        }
        val res = PluginRuntime.runJsPlugin(context, pseudoPlugin, source, args, workspace)
        return RunResult(res.ok, res.output)
    }

    /** shell 模式：沙箱终端执行脚本，参数以 `ARGS_JSON` 环境变量 + 位置参数注入。 */
    private fun runShell(
        context: Context,
        skill: SkillMetadata,
        spec: SkillToolSpec,
        entryFile: File,
        args: JSONObject,
        workspace: File,
    ): RunResult {
        val ordered = spec.params.mapNotNull { p ->
            if (!args.has(p.name)) null
            else shellQuote(args.get(p.name).toString())
        }
        val argsJson = shellQuote(args.toString())
        val script = shellQuote(entryFile.absolutePath)
        val command = buildString {
            append("ARGS_JSON=").append(argsJson).append(" ")
            append("bash ").append(script)
            ordered.forEach { append(" ").append(it) }
        }
        val out = SandboxRunner.runOnceBlocking(context, command, workspace)
            ?: return RunResult(false, "脚本无输出（可能执行失败）")
        return RunResult(true, out)
    }

    /** POSIX shell 单引号转义。 */
    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
