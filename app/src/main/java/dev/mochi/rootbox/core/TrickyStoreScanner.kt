package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

/** One keybox.xml file that already exists on the device. */
data class KeyboxCandidate(
    val path: String,
    val size: Long,
    val modifiedAt: Long,
    /** Where this path came from, shown to the user when several candidates exist. */
    val origin: String,
)

data class ModuleInfo(
    val installed: Boolean,
    val installDir: String?,
    val moduleName: String?,
    val version: String?,
    val versionCode: String?,
    val description: String?,
)

data class TrickyStoreScan(
    val module: ModuleInfo,
    val candidates: List<KeyboxCandidate>,
    val defaultTarget: String,
    val warnings: List<String>,
    /** Oh My Keymint 的模块信息；null 表示没装。 */
    val omk: ModuleInfo? = null,
    /** Oh My Keymint 家族的 keymint daemon 是否正在运行（决定 keybox 是否真的被它接管）。 */
    val omkRunning: Boolean = false,
    /** 应用推荐写入的目标：通常是「当前真正生效的那个模块」的路径。 */
    val recommendedTarget: String = defaultTarget,
)

/**
 * Locates the currently used keybox.xml and builds the existing [TrickyStoreScan] view model.
 *
 * 这里只找 keybox 候选文件；「模块是否安装 / 启用 / 正在运行」统一用传入的
 * [ModuleLoadStatus]（由 [ModuleLoadChecker] 检测），不再用另一套 pid 文件 / module.prop 逻辑。
 *
 * 支持的所有 keybox 路径仍是：
 * - **Tricky Store 家族**（Tricky Store、AlwaysStrong、TEESimulator-RS、TrickyStoreOSS 等）：
 *   `/data/adb/tricky_store/keybox.xml`（root:root 600）
 * - **Oh My Keymint 家族**（OMK、CustomMyKeymint）：`/data/adb/omk/omkdata/keybox.xml`
 *   其中 `/data/adb/omk/omkdata` 是**目录**符号链接（customize.sh：`ln -s /data/misc/keystore/omk`），
 *   keybox.xml 本身是 `/data/misc/keystore/omk/keybox.xml` 这个普通文件，属主是 **keystore 用户**
 *   （770 目录 / 600 文件）。写入时路径经中间目录链接解析到真实文件，`mv` 不会顶掉链接。
 *   注意两者的属主与目录权限不同，写入时必须区分，否则 OMK 的 daemon 读不到文件。
 */
object TrickyStoreScanner {

    const val TS_TARGET = "/data/adb/tricky_store/keybox.xml"
    const val OMK_TARGET = "/data/adb/omk/omkdata/keybox.xml"

    /** 旧名字保留：默认仍是 Tricky Store 的路径，行为向后兼容。 */
    const val PRIMARY_TARGET = TS_TARGET

    private val candidatePaths = listOf(
        TS_TARGET,
        OMK_TARGET,
        "/data/adb/modules/tricky_store/keybox.xml",
        "/data/adb/modules_update/tricky_store/keybox.xml",
        "/data/adb/modules/teesimulator/keybox.xml",
        // OMK 模块自带的默认 keybox：post-fs-data 只在目标缺失时才复制它，覆盖不会回滚，
        // 这里仅作为候选展示，方便用户看清「模块自带」和「当前生效」的区别。
        "/data/adb/modules/oh_my_keymint/keybox.xml",
        // 不再把 *.bak 当成候选：它永远会被下面的过滤掉，备份文件现在由 BackupStore 统一管理。
    ).distinct()

    suspend fun scan(load: ModuleLoadStatus): TrickyStoreScan {
        val warnings = mutableListOf<String>()

        val script = buildString {
            for (path in candidatePaths) {
                appendLine("if [ -f \"$path\" ]; then")
                appendLine("  echo \"FILE|$path|\$(stat -c %s \"$path\" 2>/dev/null)|\$(stat -c %Y \"$path\" 2>/dev/null)\"")
                appendLine("fi")
            }
        }

        val result = Shell.su(script)
        if (!result.ok) {
            warnings += tf("读取模块目录失败：%s", result.brief())
            DiagLog.warn("scan", "扫描失败 ${result.brief()}")
        }
        // 输出超过 8MB 被截断时，缺失的文件会被误读成「候选不存在」—— 结果不可信，整体放弃。
        if (result.truncated) {
            DiagLog.error("scan", "扫描输出被截断（超过 8MB），已放弃解析")
            return TrickyStoreScan(
                module = moduleInfo(load, ModuleFamily.TRICKY_STORE, installDir = null),
                candidates = emptyList(),
                defaultTarget = TS_TARGET,
                warnings = warnings + T("扫描输出超过 8MB 上限，结果已放弃。请检查是否有异常大的 module.prop 后重试。"),
                omk = null,
                omkRunning = false,
                recommendedTarget = TS_TARGET,
            )
        }

        val files = result.out.lineSequence()
            .filter { it.startsWith("FILE|") }
            .mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size < 4) return@mapNotNull null
                val path = parts[1]
                val size = parts[2].toLongOrNull() ?: 0L
                val modified = (parts[3].toLongOrNull() ?: 0L) * 1000L
                KeyboxCandidate(path, size, modified, originOf(path))
            }
            .filterNot { it.path.contains(".bak") }
            .toList()

        val module = moduleInfo(load, ModuleFamily.TRICKY_STORE)
        val omk = if (load.omkInstalled) moduleInfo(load, ModuleFamily.OH_MY_KEYMINT) else null

        if (!load.tsInstalled && !load.omkInstalled) {
            warnings += load.detail
        }
        if (load.tsMultipleInstalled || load.tsMultipleEnabled || load.bothEnabled) {
            warnings += load.detail
        }

        // 默认写「当前真正生效」的那个模块：
        // - 只有 OMK 在运行（TS 没在运行）→ 写 OMK；
        // - TS 在运行 → 写 TS（包括两类都在运行的冲突状态，保留旧默认并让 detail 提示先解决冲突）；
        // - 只装了 OMK（没有 TS）→ 写 OMK；
        // - 其余情况保持 TS，行为向后兼容。
        val defaultTarget = when {
            load.omkRunning && !load.tsRunning -> OMK_TARGET
            load.tsRunning -> TS_TARGET
            load.omkInstalled && !load.tsInstalled -> OMK_TARGET
            else -> TS_TARGET
        }

        DiagLog.info(
            "scan", tf("TS=%s OMK=%s OMK运行=%s 目录=%s 候选=%s 默认=%s",
                load.tsInstalled, load.omkInstalled, load.omkRunning,
                module.installDir ?: "-", files.size, defaultTarget),
        )

        return TrickyStoreScan(
            module = module,
            candidates = files,
            defaultTarget = defaultTarget,
            warnings = warnings,
            omk = omk,
            omkRunning = load.omkRunning,
            recommendedTarget = defaultTarget,
        )
    }

    /**
     * 把统一的 [ModuleLoadStatus] 转成界面/体检沿用的 [ModuleInfo]。
     * 名字优先取 module.prop 的 `name`，没有时用已识别变体的品牌名。
     */
    private fun moduleInfo(
        load: ModuleLoadStatus,
        family: ModuleFamily,
        installDir: String? = null,
    ): ModuleInfo {
        return when (family) {
            ModuleFamily.TRICKY_STORE -> {
                val primary = load.tsPrimary
                val id = primary?.id ?: "tricky_store"
                ModuleInfo(
                    installed = load.tsInstalled,
                    installDir = installDir ?: when {
                        primary == null && load.tsInstalled -> "/data/adb/modules/tricky_store"
                        primary?.activeDirExists == true -> "/data/adb/modules/$id"
                        primary?.updateDirExists == true -> "/data/adb/modules_update/$id"
                        else -> null
                    },
                    moduleName = primary?.name?.takeIf { it.isNotBlank() }
                        ?: primary?.variant?.displayName()
                        ?: if (load.tsInstalled) ModuleVariant.TRICKY_STORE.displayName() else null,
                    version = primary?.version ?: load.tsVersion,
                    versionCode = primary?.versionCode,
                    description = primary?.description,
                )
            }
            ModuleFamily.OH_MY_KEYMINT -> {
                val primary = load.omkPrimary
                val id = primary?.id ?: "oh_my_keymint"
                if (!load.omkInstalled) {
                    ModuleInfo(
                        installed = false,
                        installDir = null,
                        moduleName = null,
                        version = null,
                        versionCode = null,
                        description = null,
                    )
                } else {
                    ModuleInfo(
                        installed = true,
                        installDir = installDir ?: when {
                            primary == null -> "/data/adb/modules/oh_my_keymint"
                            primary.activeDirExists -> "/data/adb/modules/$id"
                            primary.updateDirExists -> "/data/adb/modules_update/$id"
                            else -> null
                        },
                        moduleName = primary?.name?.takeIf { it.isNotBlank() }
                            ?: primary?.variant?.displayName()
                            ?: ModuleVariant.OH_MY_KEYMINT.displayName(),
                        version = primary?.version ?: load.omkVersion,
                        versionCode = primary?.versionCode,
                        description = primary?.description,
                    )
                }
            }
        }
    }

    private fun originOf(path: String): String = when {
        path == TS_TARGET -> T("Tricky Store 运行时目录")
        path == OMK_TARGET -> T("Oh My Keymint 运行时目录（keystore 所有）")
        path.startsWith("/data/adb/modules/oh_my_keymint/") -> T("Oh My Keymint 模块内置")
        path.startsWith("/data/adb/modules_update/") -> T("待重启的模块更新目录")
        path.contains("teesimulator") -> T("TEE Simulator 模块")
        path.startsWith("/data/adb/modules/") -> T("模块安装目录")
        else -> T("其他路径")
    }
}
