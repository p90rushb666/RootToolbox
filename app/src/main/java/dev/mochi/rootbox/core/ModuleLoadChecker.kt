package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf
import java.util.Locale

/** 两类会接管 KeyMint / Keystore 的模块家族。 */
enum class ModuleFamily { TRICKY_STORE, OH_MY_KEYMINT }

/**
 * 具体模块分支。品牌名只用于显示，不参与本地化（这些是项目名）；
 * 未知/无模块时通过 [displayName] 返回本地化的通用称呼。
 */
enum class ModuleVariant(val moduleId: String, val family: ModuleFamily, val brand: String) {
    TRICKY_STORE("tricky_store", ModuleFamily.TRICKY_STORE, "Tricky Store"),
    ALWAYS_STRONG("tricky_store", ModuleFamily.TRICKY_STORE, "AlwaysStrong"),
    TRICKY_STORE_OSS("tricky_store", ModuleFamily.TRICKY_STORE, "TrickyStoreOSS"),
    TEESIMULATOR_RS("tricky_store", ModuleFamily.TRICKY_STORE, "TEESimulator-RS"),
    TEESIMULATOR("teesimulator", ModuleFamily.TRICKY_STORE, "TEESimulator"),
    OH_MY_KEYMINT("oh_my_keymint", ModuleFamily.OH_MY_KEYMINT, "Oh My Keymint"),
    CUSTOM_MY_KEYMINT("oh_my_keymint", ModuleFamily.OH_MY_KEYMINT, "CustomMyKeymint"),
    UNKNOWN("", ModuleFamily.TRICKY_STORE, "");

    fun displayName(): String = if (this == UNKNOWN) T("密钥模块") else brand
}

/** 一个实际扫描到的模块目录（`tricky_store`、`teesimulator`、`oh_my_keymint`）。 */
data class KeyModuleRecord(
    val id: String,
    val variant: ModuleVariant,
    val name: String? = null,
    val version: String? = null,
    val versionCode: String? = null,
    val description: String? = null,
    val activeDirExists: Boolean = false,
    val activePropFound: Boolean = false,
    val updateDirExists: Boolean = false,
    val updatePropFound: Boolean = false,
    val disabled: Boolean = false,
    val pendingRemove: Boolean = false,
    val updateFlag: Boolean = false,
) {
    /** 当前目录存在（即使缺 module.prop），或更新目录里已有可用的 module.prop。 */
    val installed: Boolean get() = activeDirExists || activePropFound || updatePropFound
    val hasProp: Boolean get() = activePropFound || updatePropFound
    /** 只有目录/标记、没有可用 module.prop：常见于安装中断或卸载残留。 */
    val incomplete: Boolean get() = installed && !hasProp
    /** 真正会被 KernelSU 视为启用且未被标记移除/更新覆盖的模块。 */
    val enabled: Boolean get() = installed && hasProp && !disabled && !pendingRemove
    val pendingUpdate: Boolean get() = updatePropFound || updateFlag
    val displayName: String get() = name?.trim()?.takeIf { it.isNotEmpty() } ?: variant.displayName()
}

/**
 * 一次模块运行检测的结果。
 *
 * 判定目标是「现在谁在接管密钥服务」：
 * - Tricky Store 家族：官方版 `TrickyStore`；TrickyStoreOSS 的 `./daemon`；AlwaysStrong /
 *   TEESimulator-RS 的 `TEESimulator`；JingMatrix TEESimulator 的 `app_process --nice-name=teesim`
 *   及 `teesimulator` 模块目录。进程名不是品牌名的可靠映射，因此只按「家族」归并运行状态。
 * - Oh My Keymint 家族：官方版与 CustomMyKeymint 共用 `oh_my_keymint` 模块 id；以
 *   `/data/adb/omk/keymint-daemon.pid` 的存活进程、或 comm=keymint 且可执行文件落在
 *   `oh_my_keymint` / `/data/adb/omk` 为准，不能把 `daemon-injector` 当作 keymint 正在工作。
 *
 * 两个家族同时运行即 [conflict]；同时启用、多个 TS 模块同时启用或目录不完整等问题的处理
 * 建议放进 [detail]，并用 [tsModules] / [omkModules] 暴露原始证据供界面进一步展示。
 */
data class ModuleLoadStatus(
    val tsInstalled: Boolean = false,
    val tsEnabled: Boolean = true,
    val tsRunning: Boolean = false,
    val tsVersion: String? = null,
    /** 模块未安装，但还留着 /data/adb/tricky_store 配置目录（残留）。 */
    val tsResidualConfig: Boolean = false,
    val omkInstalled: Boolean = false,
    val omkEnabled: Boolean = true,
    val omkRunning: Boolean = false,
    val omkVersion: String? = null,
    /** 是否存在真正待生效的模块更新（更新目录里有 module.prop，或模块目录有 update 标记）。 */
    val pendingReboot: Boolean = false,
    val pendingModules: List<String> = emptyList(),
    val conflict: Boolean = false,
    /** 简短结论：运行中 / 运行冲突 / 未运行 / 已禁用 / 未安装 / 安装不完整 / 状态未知 */
    val headline: String,
    /** 一句人话说明，包含问题与处理建议。 */
    val detail: String,
    val checkedAt: Long,
    /** 扫描到的 TS 家族模块（含不完整目录）；按 tricky_store、teesimulator 顺序。 */
    val tsModules: List<KeyModuleRecord> = emptyList(),
    val omkModules: List<KeyModuleRecord> = emptyList(),
    val tsVariant: ModuleVariant = ModuleVariant.UNKNOWN,
    val omkVariant: ModuleVariant = ModuleVariant.UNKNOWN,
    val tsPrimary: KeyModuleRecord? = null,
    val omkPrimary: KeyModuleRecord? = null,
    val tsDirPresent: Boolean = false,
    val omkDirPresent: Boolean = false,
    val tsIncomplete: Boolean = false,
    val omkIncomplete: Boolean = false,
    val tsRunningProcesses: List<String> = emptyList(),
    val omkRunningProcesses: List<String> = emptyList(),
) {
    /** 当前主展示/主进程对应的模块名；没有 module.prop 时退回已识别变体的品牌名。 */
    val tsLabel: String get() = tsPrimary?.displayName ?: tsVariant.displayName()
    val omkLabel: String get() = omkPrimary?.displayName ?: omkVariant.displayName()
    /** 两列小卡片使用的短标签：官方版显示 OMK，CustomMyKeymint 显示 CMK，避免窄列里折行。 */
    val omkShortLabel: String
        get() = when (omkVariant) {
            ModuleVariant.CUSTOM_MY_KEYMINT -> "CMK"
            ModuleVariant.OH_MY_KEYMINT, ModuleVariant.UNKNOWN -> "OMK"
            else -> omkLabel
        }
    val bothEnabled: Boolean get() = tsInstalled && omkInstalled && tsEnabled && omkEnabled
    val tsMultipleInstalled: Boolean get() = tsModules.count { it.installed } > 1
    val tsMultipleEnabled: Boolean get() = tsModules.count { it.enabled } > 1
    val tsRunningWhileDisabled: Boolean get() = tsRunning && !tsEnabled
    val omkRunningWhileDisabled: Boolean get() = omkRunning && !omkEnabled
}

/** 把 module.prop 的 `version`（如 `1.4.6 (299-8154d0f-release)`）拆成展示用短版本与构建号。 */
internal fun splitModuleVersion(raw: String?): Pair<String?, String?> {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null to null
    val idx = text.indexOf(' ')
    val core = if (idx > 0) text.substring(0, idx) else text
    val rest = if (idx > 0) text.substring(idx + 1).trim() else ""
    val short = if (core.startsWith("v", ignoreCase = true)) core else "v$core"
    val build = rest.removeSurrounding("(", ")").trim().ifEmpty { null }
    return short to build
}

private fun normalizeModuleText(raw: String?): String =
    raw.orEmpty().lowercase(Locale.ROOT).replace("-", "").replace("_", "").replace(" ", "")

private fun classifyTsVariant(name: String?, description: String?, moduleId: String): ModuleVariant {
    val n = normalizeModuleText(name)
    val d = normalizeModuleText(description)
    return when {
        n.contains("alwaysstrong") || d.contains("alwaysstrong") -> ModuleVariant.ALWAYS_STRONG
        n.contains("trickystoreoss") -> ModuleVariant.TRICKY_STORE_OSS
        n.contains("teesimulatorrs") -> ModuleVariant.TEESIMULATOR_RS
        n.contains("teesimulator") || n == "teesim" ->
            if (moduleId == "teesimulator") ModuleVariant.TEESIMULATOR else ModuleVariant.TEESIMULATOR_RS
        n.contains("trickystore") ->
            if (n.contains("oss")) ModuleVariant.TRICKY_STORE_OSS else ModuleVariant.TRICKY_STORE
        d.contains("teesimulatorrs") -> ModuleVariant.TEESIMULATOR_RS
        d.contains("trickystoreoss") -> ModuleVariant.TRICKY_STORE_OSS
        d.contains("trickystore") -> ModuleVariant.TRICKY_STORE
        moduleId == "teesimulator" -> ModuleVariant.TEESIMULATOR
        else -> ModuleVariant.TRICKY_STORE
    }
}

private fun classifyOmkVariant(name: String?, description: String?, moduleId: String): ModuleVariant {
    val n = normalizeModuleText(name)
    val d = normalizeModuleText(description)
    return when {
        n.contains("custommykeymint") || n == "cmk" || d.contains("custommykeymint") -> ModuleVariant.CUSTOM_MY_KEYMINT
        n.contains("ohmykeymint") || n == "omk" || d.contains("ohmykeymint") -> ModuleVariant.OH_MY_KEYMINT
        moduleId == "oh_my_keymint" -> ModuleVariant.OH_MY_KEYMINT
        else -> ModuleVariant.UNKNOWN
    }
}

private fun pickTsPrimary(modules: List<KeyModuleRecord>, processes: List<String>): KeyModuleRecord? {
    val installed = modules.filter { it.installed }
    if (installed.isEmpty()) return null
    val pool = installed.filter { it.enabled }.ifEmpty { installed }
    val hasTrickyProcess = processes.any { it.startsWith("TrickyStore") }
    val hasTeeProcess = processes.any { it.startsWith("TEESimulator") || it.startsWith("teesim") }
    return when {
        hasTrickyProcess -> pool.firstOrNull {
            it.variant == ModuleVariant.TRICKY_STORE || it.variant == ModuleVariant.TRICKY_STORE_OSS
        } ?: pool.first()
        hasTeeProcess -> pool.firstOrNull {
            it.variant == ModuleVariant.ALWAYS_STRONG ||
                it.variant == ModuleVariant.TEESIMULATOR_RS ||
                it.variant == ModuleVariant.TEESIMULATOR
        } ?: pool.first()
        else -> pool.first()
    }
}

/**
 * 只读检测：Tricky Store 家族与 Oh My Keymint 家族谁在运行、安装是否完整、是否存在重复启用。
 *
 * 脚本只负责采集事实：三个可能模块 id 的目录/module.prop/标记/属性，以及 /proc 中的进程证据。
 * 品牌归类、安装/启用/运行结论与处理建议都在 [parseStatus] 中完成，便于单测覆盖。
 *
 * 进程识别避免写死单一名字：
 * - comm 前缀 `TrickyStore*`、`TEESimulator*`、`teesim*` 直接归入 TS 家族；
 * - 以 `./daemon` 启动的变体按 exe / cwd 是否落在 tricky_store 或 teesimulator 目录确认；
 * - 仍找不到时再扫 cmdline，兼容 `--nice-name=TrickyStore` 与 `org.matrix.teesim.App`（跳过脚本自身）；
 * - OMK 先按 comm=keymint* 且 exe 在模块目录/`/data/adb/omk` 确认，再看 keymint-daemon.pid，
 *   最后才扫 cmdline；`daemon-injector` 不参与 keymint 运行判定。
 */
object ModuleLoadChecker {

    suspend fun check(root: RootInfo?): ModuleLoadStatus {
        val now = System.currentTimeMillis()
        if (root?.granted != true) {
            return ModuleLoadStatus(
                headline = T("状态未知"),
                detail = T("未获得 Root 权限，无法检测模块运行状态。"),
                checkedAt = now,
            )
        }
        return checkGranted(now)
    }

    /** 已知有 Root 权限时的检测入口：供 Scanner 复用，避免同一轮重复跑 Root 检查。 */
    internal suspend fun checkGranted(now: Long = System.currentTimeMillis()): ModuleLoadStatus {
        // 个别旧设备 / 无 pgrep 的环境下脚本会多跑几轮 /proc 扫描，给足 30 秒。
        val result = Shell.su(script(), timeoutMs = 30_000)
        if (!result.ok || result.truncated) {
            DiagLog.warn("module", "读取模块运行状态失败：${result.brief()} truncated=${result.truncated}")
            return ModuleLoadStatus(
                headline = T("状态未知"),
                detail = if (result.truncated) {
                    T("读取模块状态的输出被截断，无法判断。")
                } else {
                    tf("读取模块状态失败：%s", result.brief())
                },
                checkedAt = now,
            )
        }
        return parseStatus(result.out, now)
    }

    /** 纯解析：把脚本输出的 `KEY|value` 行转成状态（便于单元测试，不依赖 Root / Shell）。 */
    internal fun parseStatus(body: String, now: Long = System.currentTimeMillis()): ModuleLoadStatus {
        val lines = body.lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.contains('|') }
            .associate { line ->
                val name = line.substringBefore('|')
                name to line.substringAfter('|').trim()
            }

        fun flag(name: String): Boolean = lines[name] == "1"
        fun text(name: String): String? = lines[name]?.takeIf { it.isNotEmpty() }
        fun processList(name: String): List<String> = text(name)
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()

        val hasModuleBlocks = lines.keys.any {
            it.startsWith("MOD_TS_") || it.startsWith("MOD_TEE_") || it.startsWith("MOD_OMK_")
        }

        fun record(prefix: String, id: String, family: ModuleFamily): KeyModuleRecord {
            val name = text("MOD_${prefix}_NAME")?.trim()?.takeIf { it.isNotEmpty() }
            val description = text("MOD_${prefix}_DESC")?.trim()?.takeIf { it.isNotEmpty() }
            val variant = when (family) {
                ModuleFamily.TRICKY_STORE -> classifyTsVariant(name, description, id)
                ModuleFamily.OH_MY_KEYMINT -> classifyOmkVariant(name, description, id)
            }
            return KeyModuleRecord(
                id = id,
                variant = variant,
                name = name,
                version = text("MOD_${prefix}_VERSION")?.trim()?.takeIf { it.isNotEmpty() },
                versionCode = text("MOD_${prefix}_VERSIONCODE")?.trim()?.takeIf { it.isNotEmpty() },
                description = description,
                activeDirExists = flag("MOD_${prefix}_DIR"),
                activePropFound = flag("MOD_${prefix}_PROP"),
                updateDirExists = flag("MOD_${prefix}_UPDATEDIR"),
                updatePropFound = flag("MOD_${prefix}_UPDATEPROP"),
                disabled = flag("MOD_${prefix}_DISABLED"),
                pendingRemove = flag("MOD_${prefix}_REMOVE"),
                updateFlag = flag("MOD_${prefix}_UPDATE"),
            )
        }

        val rawTsModules = if (hasModuleBlocks) {
            listOf(
                record("TS", "tricky_store", ModuleFamily.TRICKY_STORE),
                record("TEE", "teesimulator", ModuleFamily.TRICKY_STORE),
            )
        } else {
            emptyList()
        }
        val rawOmkModules = if (hasModuleBlocks) {
            listOf(record("OMK", "oh_my_keymint", ModuleFamily.OH_MY_KEYMINT))
        } else {
            emptyList()
        }
        val tsModules = rawTsModules.filter { it.installed }
        val omkModules = rawOmkModules.filter { it.installed }

        val tsProcesses = processList("TS_PROCESSES")
        val omkProcesses = processList("OMK_PROCESSES")
        val tsRunning = flag("TS_RUNNING")
        val omkRunning = flag("OMK_RUNNING")

        val tsInstalled: Boolean
        val tsEnabled: Boolean
        val tsResidualConfig: Boolean
        val omkInstalled: Boolean
        val omkEnabled: Boolean
        val tsIncomplete: Boolean
        val omkIncomplete: Boolean
        val tsDirPresent: Boolean
        val omkDirPresent: Boolean
        if (hasModuleBlocks) {
            tsInstalled = tsModules.isNotEmpty()
            tsEnabled = tsModules.any { it.enabled }
            tsResidualConfig = !tsInstalled && flag("TS_CONFIG")
            omkInstalled = omkModules.isNotEmpty()
            omkEnabled = omkModules.any { it.enabled }
            tsIncomplete = tsModules.any { it.incomplete }
            omkIncomplete = omkModules.any { it.incomplete }
            tsDirPresent = rawTsModules.any { it.activeDirExists || it.updateDirExists }
            omkDirPresent = rawOmkModules.any { it.activeDirExists || it.updateDirExists }
        } else {
            tsInstalled = flag("TS_INSTALLED")
            tsResidualConfig = !tsInstalled && flag("TS_CONFIG")
            tsEnabled = tsInstalled && !flag("TS_DISABLED") && !flag("TS_REMOVE")
            omkInstalled = flag("OMK_INSTALLED")
            omkEnabled = omkInstalled && !flag("OMK_DISABLED") && !flag("OMK_REMOVE")
            tsIncomplete = false
            omkIncomplete = false
            tsDirPresent = tsInstalled
            omkDirPresent = omkInstalled
        }

        val tsPrimary = if (hasModuleBlocks) pickTsPrimary(tsModules, tsProcesses) else null
        val omkPrimary = omkModules.firstOrNull()
        val tsVariant = if (hasModuleBlocks) {
            tsPrimary?.variant ?: when {
                tsProcesses.any { it.startsWith("TrickyStore") } -> ModuleVariant.TRICKY_STORE
                tsProcesses.any { it.startsWith("TEESimulator") || it.startsWith("teesim") } -> ModuleVariant.TEESIMULATOR
                tsInstalled || tsRunning -> ModuleVariant.TRICKY_STORE
                else -> ModuleVariant.UNKNOWN
            }
        } else {
            if (tsInstalled || tsRunning) ModuleVariant.TRICKY_STORE else ModuleVariant.UNKNOWN
        }
        val omkVariant = omkPrimary?.variant ?: when {
            omkInstalled || omkRunning -> ModuleVariant.OH_MY_KEYMINT
            else -> ModuleVariant.UNKNOWN
        }
        val tsLabel = tsVariant.displayName()
        val omkLabel = omkVariant.displayName()

        val pendingModules = buildList {
            if (hasModuleBlocks) {
                tsModules.filter { it.pendingUpdate }.forEach { add(it.displayName) }
                omkModules.filter { it.pendingUpdate }.forEach { add(it.displayName) }
            } else {
                if (flag("TS_UPDATE") || flag("TS_FLAG_UPDATE")) add("Tricky Store")
                if (flag("OMK_UPDATE") || flag("OMK_FLAG_UPDATE")) add("Oh My Keymint")
            }
        }.distinct()
        val pendingReboot = pendingModules.isNotEmpty()
        val conflict = tsRunning && omkRunning
        val tsMultipleEnabled = tsModules.count { it.enabled } > 1
        val tsMultipleInstalled = tsModules.count { it.installed } > 1

        val headline: String
        val detail: String
        when {
            conflict -> {
                headline = T("运行冲突")
                detail = tf("%s 与 %s 同时在运行，请只保留一个并重启。", tsLabel, omkLabel)
            }
            tsRunning -> {
                headline = T("运行中")
                val process = tsProcesses.firstOrNull() ?: tsLabel
                detail = when {
                    !tsEnabled -> tf("检测到 %s 进程，但未检测到已启用的 %s 模块；请重启设备清理残留进程。", process, tsLabel)
                    tsMultipleEnabled -> tf("检测到 %s 个 TS 类模块同时启用；请只保留一个并重启设备。", tsModules.count { it.enabled })
                    omkEnabled -> tf("%s 正在接管密钥服务；%s 也已启用，建议只保留一个并重启。", tsLabel, omkLabel)
                    tsMultipleInstalled -> tf("检测到多个 TS 类模块（如 %s），建议只保留一个并重启设备。", tsLabel)
                    else -> tf("%s 正在接管密钥服务。", tsLabel)
                }
            }
            omkRunning -> {
                headline = T("运行中")
                val process = omkProcesses.firstOrNull() ?: omkLabel
                detail = when {
                    !omkEnabled -> tf("检测到 %s 进程，但未检测到已启用的 %s 模块；请重启设备清理残留进程。", process, omkLabel)
                    tsEnabled -> tf("%s 正在接管密钥服务；%s 也已启用，建议只保留一个并重启。", omkLabel, tsLabel)
                    else -> tf("%s 正在接管密钥服务。", omkLabel)
                }
            }
            !tsInstalled && !omkInstalled -> {
                headline = T("未安装")
                detail = T("未发现受支持的密钥模块（Tricky Store / TEESimulator / Oh My Keymint 系列）。")
            }
            (tsIncomplete || omkIncomplete) && !tsEnabled && !omkEnabled -> {
                headline = T("安装不完整")
                detail = T("检测到模块目录但缺少有效的 module.prop，无法确认模块已安装；请重新安装或清理残留目录。")
            }
            !tsEnabled && (!omkInstalled || !omkEnabled) -> {
                headline = T("已禁用")
                detail = T("已安装的模块被标记为禁用或待卸载，不会生效。")
            }
            else -> {
                headline = T("未运行")
                detail = when {
                    tsEnabled && omkEnabled ->
                        tf("检测到 %s 与 %s 同时启用，但未检测到运行中的密钥服务；建议只保留一个并重启设备。", tsLabel, omkLabel)
                    tsMultipleEnabled -> tf("检测到 %s 个 TS 类模块同时启用；请只保留一个并重启设备。", tsModules.count { it.enabled })
                    tsEnabled -> tf("已启用 %s，但未检测到运行中的密钥服务；可尝试重启设备。", tsLabel)
                    omkEnabled -> tf("已启用 %s，但未检测到正在运行的 keymint daemon；可尝试重启设备并确认模块已启用。", omkLabel)
                    tsIncomplete || omkIncomplete ->
                        T("检测到模块目录但缺少有效的 module.prop，且未检测到运行中的密钥服务；请重新安装或清理残留目录。")
                    else -> T("已安装模块，但未检测到运行中的密钥服务；可尝试重启设备。")
                }
            }
        }

        DiagLog.info(
            "module",
            tf("TS(安装=%s 启用=%s 运行=%s) OMK(安装=%s 启用=%s 运行=%s) 冲突=%s 待重启=%s", tsInstalled, tsEnabled, tsRunning, omkInstalled, omkEnabled, omkRunning, conflict, pendingReboot),
        )

        return ModuleLoadStatus(
            tsInstalled = tsInstalled,
            tsEnabled = tsEnabled,
            tsRunning = tsRunning,
            tsVersion = if (hasModuleBlocks) tsPrimary?.version else text("TS_VERSION"),
            tsResidualConfig = tsResidualConfig,
            omkInstalled = omkInstalled,
            omkEnabled = omkEnabled,
            omkRunning = omkRunning,
            omkVersion = if (hasModuleBlocks) omkPrimary?.version else text("OMK_VERSION"),
            pendingReboot = pendingReboot,
            pendingModules = pendingModules,
            conflict = conflict,
            headline = headline,
            detail = detail,
            checkedAt = now,
            tsModules = tsModules,
            omkModules = omkModules,
            tsVariant = tsVariant,
            omkVariant = omkVariant,
            tsPrimary = tsPrimary,
            omkPrimary = omkPrimary,
            tsDirPresent = tsDirPresent,
            omkDirPresent = omkDirPresent,
            tsIncomplete = tsIncomplete,
            omkIncomplete = omkIncomplete,
            tsRunningProcesses = tsProcesses,
            omkRunningProcesses = omkProcesses,
        )
    }

    internal fun script(): String = """
        TS1=/data/adb/modules/tricky_store
        TS2=/data/adb/modules/teesimulator
        OMK1=/data/adb/modules/oh_my_keymint
        if [ -d /data/adb/tricky_store ]; then echo "TS_CONFIG|1"; else echo "TS_CONFIG|0"; fi
        for spec in "TS:tricky_store" "TEE:teesimulator" "OMK:oh_my_keymint"; do
          P=§{spec%%:*}
          ID=§{spec#*:}
          D=/data/adb/modules/§ID
          U=/data/adb/modules_update/§ID
          A=""
          B=""
          if [ -d "§D" ]; then echo "MOD_§{P}_DIR|1"; else echo "MOD_§{P}_DIR|0"; fi
          if [ -d "§U" ]; then echo "MOD_§{P}_UPDATEDIR|1"; else echo "MOD_§{P}_UPDATEDIR|0"; fi
          if [ -f "§D/module.prop" ]; then A="§D/module.prop"; echo "MOD_§{P}_PROP|1"; else echo "MOD_§{P}_PROP|0"; fi
          if [ -f "§U/module.prop" ]; then B="§U/module.prop"; echo "MOD_§{P}_UPDATEPROP|1"; else echo "MOD_§{P}_UPDATEPROP|0"; fi
          if [ -f "§D/disable" ]; then echo "MOD_§{P}_DISABLED|1"; else echo "MOD_§{P}_DISABLED|0"; fi
          if [ -f "§D/remove" ]; then echo "MOD_§{P}_REMOVE|1"; else echo "MOD_§{P}_REMOVE|0"; fi
          if [ -f "§D/update" ]; then echo "MOD_§{P}_UPDATE|1"; else echo "MOD_§{P}_UPDATE|0"; fi
          V="§A"
          if [ -z "§V" ]; then V="§B"; fi
          for key in name version versionCode description; do
            VAL=""
            if [ -n "§V" ]; then
              while IFS='=' read -r k v; do
                if [ "§k" = "§key" ]; then VAL="§v"; break; fi
              done < "§V"
            fi
            case "§key" in
              name) echo "MOD_§{P}_NAME|§VAL";;
              version) echo "MOD_§{P}_VERSION|§VAL";;
              versionCode) echo "MOD_§{P}_VERSIONCODE|§VAL";;
              description) echo "MOD_§{P}_DESC|§VAL";;
            esac
          done
        done
        TS_R=0
        TS_NAMES=""
        add_ts() {
          TS_R=1
          case ",§TS_NAMES," in
            *",§1,"*) ;;
            *) if [ -z "§TS_NAMES" ]; then TS_NAMES="§1"; else TS_NAMES="§TS_NAMES,§1"; fi;;
          esac
        }
        for f in /proc/[0-9]*/comm; do
          IFS= read -r c 2>/dev/null < "§f" || continue
          case "§c" in
            TrickyStore*|TEESimulator*|teesim*) add_ts "§c";;
            daemon)
              p=§{f#/proc/}; p=§{p%/comm}
              exe=§(readlink "/proc/§p/exe" 2>/dev/null)
              case "§exe" in "§TS1/"*|"§TS2/"*) add_ts "§c";; esac
              cwd=§(readlink "/proc/§p/cwd" 2>/dev/null)
              if [ "§cwd" = "§TS1" ] || [ "§cwd" = "§TS2" ]; then add_ts "§c"; fi;;
          esac
        done
        if [ "§TS_R" = 0 ]; then
          for f in §(printf '%s\n' 'nice-name=TrickyStore' 'org\.matrix\.teesim\.App' | grep -a -l -f - /proc/[0-9]*/cmdline 2>/dev/null); do
            c=§(tr '\0' ' ' < "§f" 2>/dev/null)
            case "§c" in
              *CHECK_END*) continue;;
              *nice-name=TrickyStore*) add_ts "TrickyStore"; break;;
              *org.matrix.teesim.App*) add_ts "teesim"; break;;
            esac
          done
        fi
        echo "TS_RUNNING|§TS_R"
        echo "TS_PROCESSES|§TS_NAMES"
        OMK_R=0
        OMK_NAMES=""
        add_omk() {
          OMK_R=1
          case ",§OMK_NAMES," in
            *",§1,"*) ;;
            *) if [ -z "§OMK_NAMES" ]; then OMK_NAMES="§1"; else OMK_NAMES="§OMK_NAMES,§1"; fi;;
          esac
        }
        for f in /proc/[0-9]*/comm; do
          IFS= read -r c 2>/dev/null < "§f" || continue
          case "§c" in
            keymint*) ;;
            *) continue;;
          esac
          p=§{f#/proc/}; p=§{p%/comm}
          exe=§(readlink "/proc/§p/exe" 2>/dev/null)
          case "§exe" in
            "§OMK1/"*|/data/adb/omk/*) add_omk "§c";;
          esac
        done
        if [ "§OMK_R" = 0 ] && [ -f /data/adb/omk/keymint-daemon.pid ]; then
          p=§(cat /data/adb/omk/keymint-daemon.pid 2>/dev/null)
          case "§p" in ''|*[!0-9]*) p="";; esac
          if [ -n "§p" ] && kill -0 "§p" 2>/dev/null; then
            cmd=§(tr '\0' ' ' 2>/dev/null < "/proc/§p/cmdline")
            exe=§(readlink "/proc/§p/exe" 2>/dev/null)
            case "§cmd" in
              *CHECK_END*) ;;
              *"§OMK1/daemon "*|*"§OMK1/keymint "*|*"/omk/keymint "*) add_omk "keymint";;
            esac
            case "§exe" in
              "§OMK1/"*|/data/adb/omk/*) add_omk "keymint";;
            esac
          fi
        fi
        if [ "§OMK_R" = 0 ]; then
          for f in §(printf '%s\n' 'keymint' 'oh_my_keymint' '/data/adb/omk/' | grep -a -l -f - /proc/[0-9]*/cmdline 2>/dev/null); do
            c=§(tr '\0' ' ' < "§f" 2>/dev/null)
            case "§c" in
              *CHECK_END*) continue;;
              *"§OMK1/daemon "*|*"§OMK1/"*"/keymint "*|*"/omk/keymint "*) add_omk "keymint"; break;;
            esac
          done
        fi
        echo "OMK_RUNNING|§OMK_R"
        echo "OMK_PROCESSES|§OMK_NAMES"
        echo "CHECK_END|1"
    """.trimIndent().replace('§', '\u0024')
}
