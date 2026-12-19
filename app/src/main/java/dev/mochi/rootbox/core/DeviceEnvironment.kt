package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dev.mochi.rootbox.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class EnvField(
    val label: String,
    val value: String,
    val detail: String? = null,
)

data class EnvGroup(
    val title: String,
    val fields: List<EnvField>,
)

/** 设备环境信息页的数据：系统 / 安全 / 环境与模块 / 应用，全部来自只读查询。 */
data class DeviceEnvironment(
    val groups: List<EnvGroup>,
    val collectedAt: Long = System.currentTimeMillis(),
) {
    /** 脱敏文本摘要：不含 keybox 私钥、证书原文、完整指纹，可直接贴进反馈。 */
    fun toText(): String = groups.joinToString("\n\n") { group ->
        buildString {
            appendLine(tf("【%s】", group.title))
            group.fields.forEach { field ->
                append(tf("%s：%s", field.label, field.value))
                field.detail?.takeIf { it.isNotBlank() }?.let { append(tf("（%s）", it)) }
                appendLine()
            }
        }.trim()
    }
}

object DeviceEnvironmentCollector {

    suspend fun collect(
        context: Context,
        root: RootInfo?,
        scan: TrickyStoreScan?,
        targetPath: String?,
        meta: KeyboxMeta?,
        backupCount: Int?,
    ): DeviceEnvironment = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val boot = readBootProps()
        val pageSize = context.resources.configuration.screenWidthDp
        val system = listOf(
            EnvField(T("设备"), "${Build.MANUFACTURER} ${Build.MODEL}".trim()),
            EnvField("Android", tf("%s（API %s）", Build.VERSION.RELEASE, Build.VERSION.SDK_INT)),
            EnvField(T("安全补丁"), Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() } ?: T("未知")),
            EnvField(T("构建编号"), Build.DISPLAY?.takeIf { it.isNotBlank() } ?: T("未知")),
            EnvField("SoC", socText()),
            EnvField(T("支持 ABI"), Build.SUPPORTED_ABIS.joinToString(", ")),
            EnvField(T("内核"), System.getProperty("os.version") ?: T("未知")),
            EnvField(T("构建指纹"), Build.FINGERPRINT ?: T("未知")),
            EnvField(T("屏幕宽度"), "${pageSize}dp"),
        )

        val security = listOf(
            EnvField("SELinux", root?.selinux ?: readGetenforce()),
            EnvField(
                T("引导加载程序"),
                bootloaderText(boot.deviceState, boot.flashLocked, boot.verifiedBootState),
                boot.rawDetail(),
            ),
            EnvField("GMS", gmsVersion(pm)),
        )

        val ts = scan?.module
        val omk = scan?.omk
        val expiry = meta?.earliestExpiry
        val moduleFields = buildList {
            add(
                EnvField(
                    T("Root 授权"),
                    when {
                        root == null -> T("未检测")
                        root.granted -> T("已授权")
                        else -> T("未授权")
                    },
                    root?.message,
                ),
            )
            add(EnvField(T("Root 管理方式"), root?.manager ?: T("未知"), root?.managerDetail?.replace('\n', ' ')))
            add(
                EnvField(
                    "Tricky Store",
                    if (ts?.installed == true) tf("已安装%s", ts.version?.let { " $it" } ?: "") else T("未安装"),
                ),
            )
            add(
                EnvField(
                    "Oh My Keymint",
                    when {
                        omk == null -> T("未安装")
                        scan?.omkRunning == true -> tf("已安装%s · 运行中", omk.version?.let { " $it" } ?: "")
                        else -> tf("已安装%s · 未运行", omk.version?.let { " $it" } ?: "")
                    },
                ),
            )
            add(EnvField(T("当前 keybox 路径"), targetPath ?: T("尚未确定")))
            add(
                EnvField(
                    T("当前 keybox"),
                    when {
                        meta == null -> T("未读取")
                        expiry == null -> T("已读取，未找到到期时间")
                        expiry <= System.currentTimeMillis() -> tf("已过期（%s）", KeyboxExpiryPlanner.formatDate(expiry))
                        else -> tf("有效 · 到期 %s", KeyboxExpiryPlanner.formatDate(expiry))
                    },
                    meta?.rkpBrand?.let { tf("设备来源：%s", it.name) },
                ),
            )
            add(EnvField(T("keybox 备份"), backupCount?.let { tf("%s 个", it) } ?: T("未扫描")))
        }

        val app = listOf(
            EnvField(T("应用版本"), tf("%s（%s）", BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)),
            EnvField(T("包名"), BuildConfig.APPLICATION_ID),
        )

        DeviceEnvironment(
            groups = listOf(
                EnvGroup(T("系统"), system),
                EnvGroup(T("安全"), security),
                EnvGroup(T("Root 与密钥模块"), moduleFields),
                EnvGroup(T("应用"), app),
            ),
        )
    }

    private data class BootProps(
        val deviceState: String? = null,
        val flashLocked: String? = null,
        val verifiedBootState: String? = null,
    ) {
        fun rawDetail(): String? {
            val parts = buildList {
                verifiedBootState?.let { add("verifiedbootstate=$it") }
                flashLocked?.let { add("flash.locked=$it") }
                deviceState?.let { add("vbmeta.device_state=$it") }
            }
            return parts.joinToString(" · ").ifBlank { null }
        }
    }

    private suspend fun readBootProps(): BootProps {
        val result = runCatching {
            Shell.exec(
                arrayOf(
                    "sh", "-c",
                    "echo D=$(getprop ro.boot.vbmeta.device_state); " +
                        "echo L=$(getprop ro.boot.flash.locked); " +
                        "echo V=$(getprop ro.boot.verifiedbootstate)",
                ),
                2_500,
            )
        }.getOrNull() ?: return BootProps()
        if (!result.ok) return BootProps()
        val map = result.out.lineSequence().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
        }.toMap()
        return BootProps(
            deviceState = map["D"]?.takeIf { it.isNotBlank() },
            flashLocked = map["L"]?.takeIf { it.isNotBlank() },
            verifiedBootState = map["V"]?.takeIf { it.isNotBlank() },
        )
    }

    private suspend fun readGetenforce(): String = runCatching {
        val r = Shell.exec(arrayOf("getenforce"), 2_000)
        if (r.ok) r.out.trim().takeIf { it.isNotBlank() } ?: T("未知") else T("未知")
    }.getOrDefault(T("未知"))

    private fun bootloaderText(deviceState: String?, flashLocked: String?, verifiedBootState: String?): String {
        val locked = when {
            deviceState.equals("locked", ignoreCase = true) -> true
            deviceState.equals("unlocked", ignoreCase = true) -> false
            flashLocked == "1" -> true
            flashLocked == "0" -> false
            else -> null
        }
        return when {
            locked == true -> T("已锁定")
            locked == false -> T("已解锁")
            verifiedBootState != null -> when (verifiedBootState) {
                "green" -> T("已验证（绿色）")
                "orange" -> T("未验证（橙色）")
                "yellow" -> T("自定义密钥（黄色）")
                "red" -> T("校验失败（红色）")
                else -> verifiedBootState
            }
            else -> T("未知")
        }
    }

    private fun socText(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim().ifBlank { Build.HARDWARE ?: T("未知") }
        } else {
            Build.HARDWARE ?: T("未知")
        }

    private fun gmsVersion(pm: PackageManager): String {
        val names = listOf("com.google.android.gms", "com.google.android.gsf")
        val found = names.mapNotNull { pkg ->
            runCatching {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, 0)
                pkg.substringAfterLast('.') to (info.versionName ?: T("已安装"))
            }.getOrNull()
        }
        return when {
            found.isEmpty() -> T("未安装")
            else -> found.joinToString(" · ") { (name, version) -> "$name $version" }
        }
    }
}
