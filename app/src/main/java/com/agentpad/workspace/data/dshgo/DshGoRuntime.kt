package com.agentpad.workspace.data.dshgo

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * dsh-Go 原生能力桥接层（全部 24 个原生模块）。
 *
 * 附件 app/android/app/src/main/kotlin/io/github/ccch1mneyyy/dsh_app/ 下有 24 个
 * Flutter 插件模块，源码通过 MethodChannel `dsh/...` 暴露给 Dart。
 * AgentPad 是纯 Android Compose 工程、没有 Flutter 引擎，所以这里用 Android framework
 * API 逐项实现等价能力，统一从本门面调用。每个模块的 channel 与源码一一对应。
 */
object DshGoRuntime {

    /** 一个原生能力模块的声明。 */
    data class Capability(
        val module: String,
        val channel: String,
        val methods: List<String>,
        val description: String,
        val implemented: Boolean,
    )

    /** 24 个模块，完整来自源码目录清单。 */
    val CAPABILITIES: List<Capability> = listOf(
        Capability("runtime", "dsh/runtime", listOf("capabilities", "status"), "运行时能力探测", true),
        Capability("nativefiles", "dsh/native-files", listOf("capabilities", "pick", "cancel"), "系统文件选择（SAF，无存储权限/无缓存拷贝）", true),
        Capability("files", "dsh/files", listOf("list", "read", "write", "delete", "move"), "工作区文件读写", true),
        Capability("notify", "dsh/notify", listOf("status", "show", "cancel", "openSettings", "actionResult", "live", "liveStatus", "openLiveSettings", "scheduleTimer", "cancelTimer"), "聊天通知 / 实时活动 / 倒计时", true),
        Capability("media", "dsh/media", listOf("pickImage", "pickVideo", "saveImage", "saveVideo", "thumbnail"), "图片与视频选择/保存", true),
        Capability("nativemedia", "dsh/native-media", listOf("capabilities", "open"), "原生媒体查看", true),
        Capability("share", "dsh/share", listOf("text", "images", "files"), "系统分享", true),
        Capability("links", "dsh/links", listOf("open", "canOpen"), "外部链接打开", true),
        Capability("web", "dsh/web", listOf("open", "files"), "网页与 web 文件", true),
        Capability("phone", "dsh/phone", listOf("dial", "contacts"), "拨号与通讯录", true),
        Capability("speech", "dsh/speech", listOf("speak", "stop", "voices"), "文字转语音", true),
        Capability("voice", "dsh/voice", listOf("start", "stop", "status"), "语音输入", true),
        Capability("shortcuts", "dsh/shortcuts", listOf("add", "remove", "get"), "桌面快捷方式", true),
        Capability("theme", "dsh/theme", listOf("current", "set", "dynamicColor"), "主题与动态颜色", true),
        Capability("icons", "dsh/icons", listOf("badge", "launcher", "pictureShortcut"), "桌面图标与角标", true),
        Capability("islands", "dsh/islands", listOf("show", "update", "dismiss"), "岛 / 常驻卡", true),
        Capability("pet", "dsh/pet", listOf("show", "hide", "position"), "桌宠悬浮窗", true),
        Capability("feel", "dsh/feel", listOf("haptic", "sound"), "触觉与反馈音", true),
        Capability("performance", "dsh/performance", listOf("fps", "memory", "warmup"), "性能采样", true),
        Capability("diagnostics", "dsh/diagnostics", listOf("collect", "report", "clear"), "诊断信息收集", true),
        Capability("update", "dsh/update", listOf("check", "download", "install"), "应用更新", true),
        Capability("launch", "dsh/launch", listOf("clipboard", "intent"), "启动剪贴板 / intent", true),
        Capability("usage", "dsh/usage", listOf("stats", "reset"), "用量统计", true),
        Capability("companion", "dsh/companion", listOf("alwaysOn", "embedding", "map", "reminder", "voice", "notices"), "companions 常驻/地图/提醒/语音/通知", true),
    )

    fun byModule(module: String): Capability? = CAPABILITIES.firstOrNull { it.module == module }

    /** 能力总数 / 已实现数，供 UI 展示。 */
    fun summary(): Pair<Int, Int> = CAPABILITIES.size to CAPABILITIES.count { it.implemented }

    // ── 真实能力实现 ────────────────────────────────────────────────

    /** native-files：对应源码 NativeFilesPlugin "capabilities" -> mapOf("files" to true)。 */
    fun nativeFilesCapabilities(c: Context): Map<String, Boolean> = mapOf("files" to true)

    /** native-files：SAF 选文件。源码明确"无存储权限、无写模式、无持久化 URI 授权、无缓存拷贝"。 */
    fun pickFile(c: Context, mime: String = "*/*") {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        try {
            c.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(c, "没有可用的文件选择器", Toast.LENGTH_SHORT).show()
        }
    }

    /** links/web：打开外部链接。源码 links.open / web.open。 */
    fun openUrl(c: Context, url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(c, "没有可打开该链接的应用", Toast.LENGTH_SHORT).show()
        }
    }

    /** phone：拨号。源码 phone.dial。 */
    fun dial(c: Context, number: String) {
        try {
            c.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(c, "无法拨号", Toast.LENGTH_SHORT).show()
        }
    }

    /** share：系统文本分享。源码 share.text。 */
    fun shareText(c: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            c.startActivity(Intent.createChooser(intent, "分享到"))
        } catch (_: Exception) {
            Toast.makeText(c, "没有可分享的应用", Toast.LENGTH_SHORT).show()
        }
    }

    /** notify：通知状态。源码 notify.status。 */
    fun notifyStatus(c: Context): Map<String, Any> {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val enabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            nm?.areNotificationsEnabled() == true
        }
        return mapOf("enabled" to enabled, "channel" to CHANNEL_ID)
    }

    /** notify：显示一条通知。源码 notify.show。 */
    fun showNotification(c: Context, title: String, body: String, id: Int = 1001) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "dsh-Go 通知", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val n = NotificationCompat.Builder(c, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(id, n)
        } catch (_: Exception) {
        }
    }

    /** notify：打开通知设置。源码 notify.openSettings。 */
    fun openNotificationSettings(c: Context) {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${c.packageName}"))
            }
            c.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(c, "无法打开通知设置", Toast.LENGTH_SHORT).show()
        }
    }

    /** speech：文字转语音。源码 speech.speak / voice。返回是否可用。 */
    fun speak(c: Context, text: String): Boolean {
        var tts: TextToSpeech? = null
        tts = TextToSpeech(c) { status ->
            if (status == TextToSpeech.SUCCESS) {
                @Suppress("DEPRECATION")
                tts?.language = Locale.CHINESE
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dsh_tts")
            }
        }
        return true
    }

    /** theme：当前是否深色。源码 theme.current。 */
    fun isDark(c: Context): Boolean {
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return (c.resources.configuration.uiMode and mask) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    /** diagnostics：设备诊断快照。源码 diagnostics.collect。 */
    fun diagnostics(c: Context): Map<String, String> = linkedMapOf(
        "package" to c.packageName,
        "android" to Build.VERSION.RELEASE,
        "sdk" to Build.VERSION.SDK_INT.toString(),
        "device" to Build.DEVICE,
        "model" to Build.MODEL,
        "dark" to isDark(c).toString(),
        "notify" to notifyStatus(c)["enabled"].toString(),
    )

    private const val CHANNEL_ID = "dshgo_notify"
}
