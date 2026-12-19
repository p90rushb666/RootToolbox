package dev.mochi.rootbox

import android.app.Application
import android.content.Context
import android.util.Log
import dev.mochi.rootbox.core.CrashStore
import dev.mochi.rootbox.core.DexoptRunner
import dev.mochi.rootbox.core.DiagLog
import dev.mochi.rootbox.data.KeyboxRepository
import dev.mochi.rootbox.i18n.I18n
import kotlinx.coroutines.runBlocking
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucide

class RootToolboxApplication : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(I18n.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                DiagLog.error("crash", "未捕获异常", throwable)
                CrashStore.write(
                    this,
                    DiagLog.dump("崩溃报告 ${BuildConfig.VERSION_NAME}") + "\n\n" + Log.getStackTraceString(throwable),
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
        warmUpIcons()
        // 密钥库 RKP 设备来源缓存：进程启动时载入，避免每次刷新重查几十个条目的厂商字段。
        KeyboxRepository.initBrandCache(this)
        // 上次 dex2oat 改过 dalvik.vm.dex2oat-threads 后进程被杀（finally 没跑到）时，补还原。
        DexoptRunner.recoverPendingThreadsRestore(this)
    }

    /**
     * 图标库是压缩索引，第一次取图标要解压并解析，落在首帧上就是肉眼可见的顿一下。
     * 在进程启动时用后台线程先把首页/底栏用到的图标解析好，首帧直接命中缓存。
     */
    private fun warmUpIcons() {
        val context = applicationContext
        Thread({
            runCatching { runBlocking { MochiLucide.preload(context) } }
            val names = listOf(
                "house", "key", "settings", "shield-check", "box",
                "file-text", "rotate-cw", "info", "circle-exclamation-point",
                "code-xml", "copy", "chevron-right",
            )
            names.forEach { name ->
                runCatching { MochiLucide.vector(context, name, MochiIconStyle.Outline) }
                runCatching { MochiLucide.vector(context, name, MochiIconStyle.Filled) }
            }
        }, "icon-warmup").start()
    }
}
