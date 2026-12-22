package com.agentpad.workspace.data.dshgo

/**
 * 本地 dsh-Go 插件运行时的轻量版本号。
 *
 * 导入 / 卸载 / 覆盖安装后递增，提示词缓存、工具声明缓存和 ToolRegistry
 * 的工具指纹都据此失效，避免每轮对话重复扫描插件目录和 JS 入口。
 */
object DshGoPluginRuntime {
    @Volatile
    private var current = 0L

    val revision: Long get() = current

    fun invalidate() {
        current++
    }
}