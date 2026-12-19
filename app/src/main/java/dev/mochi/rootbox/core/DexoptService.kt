package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import dev.mochi.rootbox.MainActivity
import dev.mochi.rootbox.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * dex2oat 的前台服务：编译期间持有前台通知，降低被系统回收的概率。
 * 只使用标准通知样式；**不写**厂商「岛」extras（miui.focus.param / com.oplus.* 曾导致
 * 小米 SystemUI 反复崩溃，详见 [buildNotification] 内注释）。
 */
class DexoptService : Service() {

    companion object {
        private const val CHANNEL_ID = "dexopt"
        private const val NOTIFICATION_ID = 0x2E01

        /**
         * 启动前台服务；返回失败原因（例如后台启动限制抛出的
         * ForegroundServiceStartNotAllowedException）。旧实现用 runCatching{} 吞掉异常，
         * 调用方无从知道通知服务根本没起来。
         */
        fun start(context: Context): Result<Unit> = runCatching {
            val intent = Intent(context, DexoptService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private var sawRunning = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(DexoptRuntime(message = T("准备编译…"))))
        collector = scope.launch {
            DexoptRunner.state.collect { runtime ->
                if (runtime.running) sawRunning = true
                val manager = getSystemService(NotificationManager::class.java)
                runCatching { manager.notify(NOTIFICATION_ID, buildNotification(runtime)) }
                if (sawRunning && !runtime.running) {
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 复用同一个 service（上一次 stopSelf 还没完全销毁）时 onCreate 不会重跑，
        // 但通知已经在 stopForeground 里被移除——这里重新持有前台通知并重置状态，
        // 否则第二次 / 继续编译时会「无法创建通知」。
        sawRunning = false
        startForeground(NOTIFICATION_ID, buildNotification(DexoptRuntime(message = T("准备编译…"))))
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        collector?.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                T("dex2oat 编译"),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = T("显示 dex2oat 编译进度")
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(runtime: DexoptRuntime): Notification {
        // FLAG_ACTIVITY_SINGLE_TOP：每次点通知都新建一个 Activity + ViewModel 会重跑启动流程，
        // 已有实例时应该复用（onNewIntent）。
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (runtime.running) T("dex2oat 编译中") else T("dex2oat 已结束")
        val text = when {
            runtime.running && runtime.currentLabel != null ->
                "${runtime.currentLabel} · ${runtime.done + runtime.failed}/${runtime.total}"
            runtime.message != null -> runtime.message
            else -> T("准备中")
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_dexopt)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(runtime.running)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        if (runtime.total > 0) {
            builder.setProgress(runtime.total, runtime.done + runtime.failed, false)
            builder.setSubText("${runtime.done + runtime.failed}/${runtime.total}")
        } else {
            builder.setProgress(0, 0, runtime.running)
        }

        // 注意：这里刻意不写厂商「岛」extras（miui.focus.param / com.oplus.*）。
        // 之前按社区字段写入后，小米 SystemUI 解析通知 extras 时引用到未注册的
        // 图片/动作资源，导致系统界面反复崩溃。纯标准通知即可安全显示进度。
        return builder.build()
    }
}

/** 仅用于提升进程优先级的无障碍服务，不做任何界面操作。 */
class KeepAliveService : android.accessibilityservice.AccessibilityService() {
    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}

/** 全限定类名：`dev.mochi.rootbox.core.KeepAliveService`。 */
private const val KEEP_ALIVE_CLASS = "dev.mochi.rootbox.core.KeepAliveService"

/** 系统 Settings.Secure 写入的标准短形式：`<pkg>/.core.KeepAliveService`。 */
fun keepAliveShortComponent(packageName: String): String = "$packageName/.core.KeepAliveService"

/**
 * 判断无障碍服务列表里的一项是否指向本应用的 [KeepAliveService]。
 *
 * 系统写入的是短形式（`pkg/.core.KeepAliveService`），旧代码拿长形式
 * （`pkg/dev.mochi.rootbox.core.KeepAliveService`）做 == 比较 —— 永远不相等，
 * 于是页面显示「未开启」，自动恢复还会把重复的一条追加进去。这里两种形式都认。
 */
fun isKeepAliveComponent(entry: String, packageName: String): Boolean {
    val trimmed = entry.trim()
    val slash = trimmed.indexOf('/')
    if (slash <= 0) return false
    if (trimmed.substring(0, slash) != packageName) return false
    val cls = trimmed.substring(slash + 1)
    return cls == KEEP_ALIVE_CLASS || cls == ".core.KeepAliveService" || cls == "core.KeepAliveService"
}
