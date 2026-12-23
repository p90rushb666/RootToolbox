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
    /** OMK 的 keymint daemon 是否正在运行（决定 keybox 是否真的被它接管）。 */
    val omkRunning: Boolean = false,
    /** 应用推荐写入的目标：通常是「当前真正生效的那个模块」的路径。 */
    val recommendedTarget: String = defaultTarget,
)

/**
 * Locates the keybox.xml the device actually uses.
 *
 * 目前支持两种「密钥模块」：
 * - **Tricky Store**：`/data/adb/tricky_store/keybox.xml`（root:root 600）
 * - **Oh My Keymint (OMK)**：`/data/adb/omk/omkdata/keybox.xml`
 *   其中 `/data/adb/omk/omkdata` 是**目录**符号链接（OMK customize.sh：`ln -s /data/misc/keystore/omk`），
 *   keybox.xml 本身是 `/data/misc/keystore/omk/keybox.xml` 这个普通文件，属主是 **keystore 用户**
 *   （770 目录 / 600 文件）。写入时路径经中间目录链接解析到真实文件，`mv` 不会顶掉链接。
 *   注意两者的属主与目录权限不同，写入时必须区分，否则 OMK 的 daemon 读不到文件。
 */
object TrickyStoreScanner {

    const val TS_TARGET = "/data/adb/tricky_store/keybox.xml"
    const val OMK_TARGET = "/data/adb/omk/omkdata/keybox.xml"

    /** 旧名字保留：默认仍是 Tricky Store 的路径，行为向后兼容。 */
    const val PRIMARY_TARGET = TS_TARGET

    private val moduleDirs = listOf(
        "/data/adb/modules/tricky_store",
        "/data/adb/modules_update/tricky_store",
        "/data/adb/modules/teesimulator",
        "/data/adb/modules/oh_my_keymint",
        "/data/adb/modules_update/oh_my_keymint",
    )

    private val candidatePaths = listOf(
        TS_TARGET,
        OMK_TARGET,
        "/data/adb/modules/tricky_store/keybox.xml",
        "/data/adb/modules_update/tricky_store/keybox.xml",
        "/data/adb/modules/teesimulator/keybox.xml",
        // OMK 模块自带的默认 keybox：post-fs-data 只在目标缺失时才复制它，覆盖不会回滚，
        // 这里仅作为候选展示，方便用户看清「模块自带」和「当前生效」的区别。
        "/data/adb/modules/oh_my_keymint/keybox.xml",
        // 不再把 *.bak 当成候选：它永远会被下面的过滤掉（曾经是个永不显示的死项），
        // 备份文件现在由 BackupStore 统一管理。
    ).distinct()

    suspend fun scan(): TrickyStoreScan {
        val warnings = mutableListOf<String>()

        val script = buildString {
            appendLine("for d in ${moduleDirs.joinToString(" ")}; do")
            appendLine("  if [ -d \"\$d\" ]; then echo \"DIR|\$d\"; fi")
            appendLine("done")
            appendLine("for f in ${candidatePaths.joinToString(" ")}; do")
            appendLine("  if [ -f \"\$f\" ]; then")
            appendLine("    echo \"FILE|\$f|\$(stat -c %s \"\$f\" 2>/dev/null)|\$(stat -c %Y \"\$f\" 2>/dev/null)\"")
            appendLine("  fi")
            appendLine("done")
            appendLine("echo MDPROP_START")
            appendLine("cat /data/adb/modules/tricky_store/module.prop 2>/dev/null || cat /data/adb/modules_update/tricky_store/module.prop 2>/dev/null")
            appendLine("echo MDPROP_END")
            appendLine("echo OMKPROP_START")
            appendLine("cat /data/adb/modules/oh_my_keymint/module.prop 2>/dev/null || cat /data/adb/modules_update/oh_my_keymint/module.prop 2>/dev/null")
            appendLine("echo OMKPROP_END")
            // OMK 的 keybox 由 keymint daemon 在启动时加载，只有 daemon 在跑才说明它接管了密钥服务。
            // pid 文件里可能是 daemon 包装脚本（oh_my_keymint/daemon）或 keymint 二进制本身，按 cmdline 核对。
            appendLine("echo OMKSTATE_START")
            appendLine("if [ -f /data/adb/omk/keymint-daemon.pid ]; then")
            appendLine("  p=\$(cat /data/adb/omk/keymint-daemon.pid 2>/dev/null)")
            appendLine("  if [ -n \"\$p\" ] && kill -0 \"\$p\" 2>/dev/null; then")
            appendLine("    c=\$(tr '\\0' ' ' < \"/proc/\$p/cmdline\" 2>/dev/null)")
            appendLine("    case \"\$c\" in *oh_my_keymint/daemon*|*oh_my_keymint/keymint*|*omk/keymint*) echo RUNNING;; *) echo STALE;; esac")
            appendLine("  else echo STALE; fi")
            appendLine("else echo ABSENT; fi")
            appendLine("echo OMKSTATE_END")
        }

        val result = Shell.su(script)
        if (!result.ok) {
            warnings += tf("读取模块目录失败：%s", result.brief())
            DiagLog.warn("scan", "扫描失败 ${result.brief()}")
        }
        // 输出超过 8MB 被截断时，缺失的行会被误读成「模块 / 候选不存在」—— 结果不可信，整体放弃。
        if (result.truncated) {
            DiagLog.error("scan", "扫描输出被截断（超过 8MB），已放弃解析")
            return TrickyStoreScan(
                module = ModuleInfo(
                    installed = false,
                    installDir = null,
                    moduleName = null,
                    version = null,
                    versionCode = null,
                    description = null,
                ),
                candidates = emptyList(),
                defaultTarget = TS_TARGET,
                warnings = warnings + T("扫描输出超过 8MB 上限，结果已放弃。请检查是否有异常大的 module.prop 后重试。"),
                omk = null,
                omkRunning = false,
                recommendedTarget = TS_TARGET,
            )
        }

        val body = result.out
        val dirs = body.lineSequence().filter { it.startsWith("DIR|") }.map { it.removePrefix("DIR|") }.toList()

        val files = body.lineSequence()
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

        // 「k=v 逐行」的 prop 解析，Tricky Store / Oh My Keymint 共用。
        fun parseProps(text: String): Map<String, String> = text.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
            .toMap()

        val props = parseProps(body.substringAfter("MDPROP_START", "").substringBefore("MDPROP_END", ""))
        val omkProps = parseProps(body.substringAfter("OMKPROP_START", "").substringBefore("OMKPROP_END", ""))
        val omkState = body.substringAfter("OMKSTATE_START", "").substringBefore("OMKSTATE_END", "").trim()
        val omkRunning = omkState == "RUNNING"

        val moduleDir = dirs.firstOrNull { it.endsWith("tricky_store") || it.endsWith("teesimulator") }
        val omkDir = dirs.firstOrNull { it.endsWith("oh_my_keymint") }

        // 候选路径里同时有 TS 与 OMK 的 keybox：只装 OMK 时 files 也不为空，
        // 不能拿 files.isNotEmpty() 当成「TS 已安装」。模块卸载后 /data/adb/tricky_store 配置目录
        // 可能残留（keybox.xml/target.txt 还在），只能以模块目录/prop 判断是否真的装了模块。
        val installed = moduleDir != null || props.isNotEmpty()
        val omkInstalled = omkDir != null || omkProps.isNotEmpty() || files.any { isOmkPath(it.path) }

        val module = ModuleInfo(
            installed = installed,
            installDir = moduleDir,
            moduleName = props["name"],
            version = props["version"],
            versionCode = props["versionCode"],
            description = props["description"],
        )

        val omk = if (omkInstalled) {
            ModuleInfo(
                installed = true,
                installDir = omkDir,
                moduleName = omkProps["name"],
                version = omkProps["version"],
                versionCode = omkProps["versionCode"],
                description = omkProps["description"],
            )
        } else {
            null
        }

        if (!installed && !omkInstalled) {
            warnings += T("未发现 Tricky Store / Oh My Keymint 模块或 keybox.xml")
        }
        if (installed && omkInstalled) {
            warnings += if (omkRunning) {
                T("同时检测到 Tricky Store 与 Oh My Keymint，Oh My Keymint 正在接管密钥服务，默认写入它")
            } else {
                T("同时检测到 Tricky Store 与 Oh My Keymint，Oh My Keymint 的 daemon 未运行，默认写入 Tricky Store")
            }
        }

        // 默认写「当前真正生效」的那个模块：
        // - OMK 的 keymint daemon 在跑 → 它接管了密钥服务，写它的 keybox；
        // - 只装了 OMK（没有 TS）→ 写 OMK；
        // - 其余情况保持 Tricky Store，行为向后兼容。
        val defaultTarget = when {
            omkInstalled && omkRunning -> OMK_TARGET
            omkInstalled && !installed -> OMK_TARGET
            else -> TS_TARGET
        }

        DiagLog.info(
            "scan",
            tf("TS=%s OMK=%s OMK运行=%s 目录=%s 候选=%s 默认=%s", installed, omkInstalled, omkRunning, moduleDir ?: "-", files.size, defaultTarget),
        )

        return TrickyStoreScan(
            module = module,
            candidates = files,
            defaultTarget = defaultTarget,
            warnings = warnings,
            omk = omk,
            omkRunning = omkRunning,
            recommendedTarget = defaultTarget,
        )
    }

    /** 这个候选路径属于 Oh My Keymint（OMK 运行时目录 / OMK 模块自带 keybox）。 */
    private fun isOmkPath(path: String): Boolean =
        path.startsWith("/data/adb/omk/") || path.startsWith("/data/adb/modules/oh_my_keymint/")

    /** 这个候选路径属于 Tricky Store 系（含 teesimulator 这类衍生模块）。 */
    private fun isTsPath(path: String): Boolean =
        path.startsWith("/data/adb/tricky_store/") ||
            path.startsWith("/data/adb/modules/tricky_store/") ||
            path.startsWith("/data/adb/modules_update/tricky_store/") ||
            path.startsWith("/data/adb/modules/teesimulator/")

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
