package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.os.Build

data class RootInfo(
    val granted: Boolean,
    val uid: String?,
    val suPath: String?,
    val manager: String,
    val managerDetail: String?,
    val selinux: String?,
    val androidVersion: String,
    val deviceModel: String,
    val message: String?,
)

object RootChecker {

    suspend fun detect(): RootInfo {
        val android = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        val suPath = Shell.exec(arrayOf("sh", "-c", "command -v su"), 3_000)
            .let { if (it.ok) it.out.trim().lineSequence().firstOrNull().orEmpty() else "" }
            .ifBlank { null }

        val idResult = try {
            // Without a su binary the call fails instantly; when it exists the user may need time to
            // tap "allow" in the root manager, so keep the longer timeout only for that case.
            // 把 id、Root 管理器目录和 SELinux 合并进同一次 su 调用：
            // 旧实现串行跑了两次 su，刷新首页时白白多等一轮进程启动和 IPC。
            Shell.su(
                """
                id
                for d in /data/adb/magisk /data/adb/ksu /data/adb/ap /data/adb/apd /data/adb/ksud; do
                  [ -e "${'$'}d" ] && echo "DIR:${'$'}d"
                done
                echo "SELINUX:${'$'}(getenforce 2>/dev/null)"
                """.trimIndent(),
                timeoutMs = if (suPath == null) 6_000 else 25_000,
            )
        } catch (t: Throwable) {
            ShellResult(-2, "", t.message ?: T("su 调用失败"))
        }

        val granted = idResult.ok && idResult.out.contains("uid=0")
        val uid = Regex("uid=(\\d+)\\(([^)]*)\\)").find(idResult.out)?.value

        if (!granted) {
            DiagLog.warn("root", "Root 未授权: ${idResult.brief()}")
            val missingSu = suPath == null && (
                idResult.err.contains("No such file", ignoreCase = true) ||
                    idResult.err.contains("error=2") ||
                    idResult.code == -2
                )
            val reason = when {
                idResult.timedOut -> T("授权超时，请在 Root 管理器中允许后重新检测")
                missingSu -> T("未找到 su，设备可能未 Root 或尚未授权")
                suPath == null -> T("未找到 su 命令，设备可能未 Root。")
                else -> tf("su 被拒绝（退出码 %s），请在 Root 管理器中允许", idResult.code)
            }
            return RootInfo(
                granted = false,
                uid = uid,
                suPath = suPath,
                manager = T("未知"),
                managerDetail = null,
                selinux = null,
                androidVersion = android,
                deviceModel = model,
                message = reason,
            )
        }

        val dirs = idResult.out.lineSequence().filter { it.startsWith("DIR:") }.map { it.removePrefix("DIR:") }.toList()
        val selinux = idResult.out.lineSequence().firstOrNull { it.startsWith("SELINUX:") }
            ?.removePrefix("SELINUX:")?.trim()?.ifBlank { null }

        // 精确匹配 probe 里列的固定目录：旧实现用 contains("/ap") 这类子串匹配，
        // 命中范围取决于字符串长得像不像，而不是目录是否真的存在。
        val isMagisk = dirs.any { it == "/data/adb/magisk" }
        val isKernelSu = dirs.any { it == "/data/adb/ksu" || it == "/data/adb/ksud" }
        val isApatch = dirs.any { it == "/data/adb/ap" || it == "/data/adb/apd" }
        val manager = when {
            isMagisk -> "Magisk"
            isKernelSu -> "KernelSU"
            isApatch -> "APatch"
            else -> T("其他 / 未知")
        }
        val detail = dirs.joinToString("\n").ifBlank { null }

        DiagLog.info("root", "Root 已授权 uid=$uid manager=$manager selinux=$selinux")
        return RootInfo(
            granted = true,
            uid = uid,
            // suPath 为 null 时保持 null（界面显示「未找到」）：不再回填一个假的 /system/bin/su。
            suPath = suPath,
            manager = manager,
            managerDetail = detail,
            selinux = selinux,
            androidVersion = android,
            deviceModel = model,
            message = null,
        )
    }
}
