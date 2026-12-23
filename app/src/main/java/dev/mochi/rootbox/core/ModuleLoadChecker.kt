package dev.mochi.rootbox.core

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

/**
 * 一次模块运行检测的结果。
 *
 * 判定目标是「现在谁在接管密钥服务」：
 * - Tricky Store：官方版进程名为 `TrickyStore`（`app_process --nice-name=TrickyStore`）；
 *   开源版 TrickyStoreOSS 以 `./daemon "$MODDIR"` 启动（进程名 `daemon`，exe/cwd 在模块目录内）。
 * - Oh My Keymint：`/data/adb/omk/keymint-daemon.pid` 指向存活且 cmdline 匹配的守护进程
 *   （包装脚本 `oh_my_keymint/daemon` 或 keymint 二进制本身，路径随版本可能不同）。
 *
 * 两者只能有一个在运行；同时检测到两个即 [conflict]。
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
    /** 简短结论：运行中 / 运行冲突 / 未运行 / 已禁用 / 未安装 / 状态未知 */
    val headline: String,
    /** 一句人话说明。 */
    val detail: String,
    val checkedAt: Long,
)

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

/**
 * 只读检测：Tricky Store 与 Oh My Keymint 谁在运行。
 *
 * 旧实现把「/data/adb/modules_update/<id> 目录存在」当成待重启，管理器留下的空目录或残留
 * 会让状态永远停在「待重启」；写入 OMK keybox 后也固定判待重启。这里改为看真实运行进程，
 * 待重启只作为额外提示（且必须真的有 module.prop / update 标记）。
 *
 * 进程识别避免写死单一名字：
 * - 官版 Tricky Store 的 comm 以 `TrickyStore` 开头即算运行；
 * - TrickyStoreOSS 等以 `./daemon` 启动的变体，按 exe / cwd 是否落在 tricky_store 模块目录确认；
 * - Oh My Keymint 先看 pid 文件里的进程，再兼容 daemon 包装脚本与 keymint 二进制的多种路径；
 * - pgrep 不存在或报错时退回逐个扫描 /proc 下各进程的 cmdline（内置 comm 扫描已覆盖常见情况，兜底才走重路径）。
 */
object ModuleLoadChecker {

    private const val TS_DIR = "/data/adb/modules/tricky_store"
    private const val TS_UPDATE_DIR = "/data/adb/modules_update/tricky_store"
    private const val OMK_DIR = "/data/adb/modules/oh_my_keymint"
    private const val OMK_UPDATE_DIR = "/data/adb/modules_update/oh_my_keymint"

    suspend fun check(root: RootInfo?): ModuleLoadStatus {
        val now = System.currentTimeMillis()
        if (root?.granted != true) {
            return ModuleLoadStatus(
                headline = T("状态未知"),
                detail = T("未获得 Root 权限，无法检测模块运行状态。"),
                checkedAt = now,
            )
        }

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

        val tsInstalled = flag("TS_INSTALLED")
        val tsResidualConfig = !tsInstalled && flag("TS_CONFIG")
        val tsEnabled = tsInstalled && !flag("TS_DISABLED") && !flag("TS_REMOVE")
        val tsRunning = flag("TS_RUNNING")
        val omkInstalled = flag("OMK_INSTALLED")
        val omkEnabled = omkInstalled && !flag("OMK_DISABLED") && !flag("OMK_REMOVE")
        val omkRunning = flag("OMK_RUNNING")

        val pendingModules = buildList {
            if (flag("TS_UPDATE") || flag("TS_FLAG_UPDATE")) add("Tricky Store")
            if (flag("OMK_UPDATE") || flag("OMK_FLAG_UPDATE")) add("Oh My Keymint")
        }
        val pendingReboot = pendingModules.isNotEmpty()
        val conflict = tsRunning && omkRunning

        val headline: String
        val detail: String
        when {
            conflict -> {
                headline = T("运行冲突")
                detail = T("Tricky Store 与 Oh My Keymint 同时在运行，请只保留一个并重启。")
            }
            tsRunning -> {
                headline = T("运行中")
                detail = T("Tricky Store 正在接管密钥服务。")
            }
            omkRunning -> {
                headline = T("运行中")
                detail = T("Oh My Keymint 正在接管密钥服务。")
            }
            !tsInstalled && !omkInstalled -> {
                headline = T("未安装")
                detail = T("未发现 Tricky Store 或 Oh My Keymint 模块。")
            }
            !tsEnabled && (!omkInstalled || !omkEnabled) -> {
                headline = T("已禁用")
                detail = T("已安装的模块被标记为禁用或待卸载，不会生效。")
            }
            else -> {
                headline = T("未运行")
                detail = T("已安装模块，但未检测到运行中的密钥服务；可尝试重启设备。")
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
            tsVersion = text("TS_VERSION"),
            tsResidualConfig = tsResidualConfig,
            omkInstalled = omkInstalled,
            omkEnabled = omkEnabled,
            omkRunning = omkRunning,
            omkVersion = text("OMK_VERSION"),
            pendingReboot = pendingReboot,
            pendingModules = pendingModules,
            conflict = conflict,
            headline = headline,
            detail = detail,
            checkedAt = now,
        )
    }

    private fun script(): String = """
        S=/data/adb/modules/tricky_store
        U=/data/adb/modules_update/tricky_store
        if [ -d "§S" ] || [ -f "§U/module.prop" ]; then echo "TS_INSTALLED|1"; else echo "TS_INSTALLED|0"; fi
        if [ -d /data/adb/tricky_store ]; then echo "TS_CONFIG|1"; else echo "TS_CONFIG|0"; fi
        if [ -f "§S/disable" ]; then echo "TS_DISABLED|1"; else echo "TS_DISABLED|0"; fi
        if [ -f "§S/remove" ]; then echo "TS_REMOVE|1"; else echo "TS_REMOVE|0"; fi
        if [ -f "§U/module.prop" ]; then echo "TS_UPDATE|1"; else echo "TS_UPDATE|0"; fi
        if [ -f "§S/update" ]; then echo "TS_FLAG_UPDATE|1"; else echo "TS_FLAG_UPDATE|0"; fi
        TS_R=0
        for f in /proc/[0-9]*/comm; do
          IFS= read -r c < "§f" 2>/dev/null
          case "§c" in TrickyStore*) TS_R=1; break;; esac
        done
        if [ "§TS_R" = 0 ]; then
          for f in /proc/[0-9]*/comm; do
            IFS= read -r c < "§f" 2>/dev/null
            [ "§c" = "daemon" ] || continue
            p=§{f#/proc/}; p=§{p%/comm}
            exe=§(readlink "/proc/§p/exe" 2>/dev/null)
            case "§exe" in "§S/"*) TS_R=1; break;; esac
            cwd=§(readlink "/proc/§p/cwd" 2>/dev/null)
            if [ "§cwd" = "§S" ]; then TS_R=1; break; fi
          done
        fi
        if [ "§TS_R" = 0 ]; then
          if command -v pgrep >/dev/null 2>&1; then
            for p in §(pgrep -f 'nice-name=TrickyStore' 2>/dev/null); do
              [ "§p" = "§§" ] && continue
              c=§(tr '\0' ' ' < "/proc/§p/cmdline" 2>/dev/null)
              case "§c" in *CHECK_END*) continue;; *nice-name=TrickyStore*) TS_R=1; break;; esac
            done
            if [ "§TS_R" = 0 ]; then
              for p in §(pgrep -f 'daemon .*tricky_store' 2>/dev/null); do
                [ "§p" = "§§" ] && continue
                c=§(tr '\0' ' ' < "/proc/§p/cmdline" 2>/dev/null)
                case "§c" in *CHECK_END*) continue;; *daemon*tricky_store*) TS_R=1; break;; esac
              done
            fi
          else
            for f in /proc/[0-9]*/cmdline; do
              c=§(tr '\0' ' ' < "§f" 2>/dev/null)
              case "§c" in *CHECK_END*) continue;; *nice-name=TrickyStore*|*tricky_store/daemon*) TS_R=1; break;; esac
            done
          fi
        fi
        echo "TS_RUNNING|§TS_R"
        VER=""
        V="§S/module.prop"
        if [ ! -f "§V" ]; then V="§U/module.prop"; fi
        if [ -f "§V" ]; then
          while IFS='=' read -r k v; do
            if [ "§k" = "version" ]; then VER="§v"; break; fi
          done < "§V"
        fi
        echo "TS_VERSION|§VER"
        O=/data/adb/modules/oh_my_keymint
        W=/data/adb/modules_update/oh_my_keymint
        if [ -d "§O" ] || [ -f "§W/module.prop" ]; then echo "OMK_INSTALLED|1"; else echo "OMK_INSTALLED|0"; fi
        if [ -f "§O/disable" ]; then echo "OMK_DISABLED|1"; else echo "OMK_DISABLED|0"; fi
        if [ -f "§O/remove" ]; then echo "OMK_REMOVE|1"; else echo "OMK_REMOVE|0"; fi
        if [ -f "§W/module.prop" ]; then echo "OMK_UPDATE|1"; else echo "OMK_UPDATE|0"; fi
        if [ -f "§O/update" ]; then echo "OMK_FLAG_UPDATE|1"; else echo "OMK_FLAG_UPDATE|0"; fi
        OMK_R=0
        if [ -f /data/adb/omk/keymint-daemon.pid ]; then
          p=§(cat /data/adb/omk/keymint-daemon.pid 2>/dev/null)
          case "§p" in ''|*[!0-9]*) p="";; esac
          if [ -n "§p" ] && kill -0 "§p" 2>/dev/null; then
            c=§(tr '\0' ' ' < "/proc/§p/cmdline" 2>/dev/null)
            case "§c" in
              *CHECK_END*) ;;
              *oh_my_keymint/daemon*|*oh_my_keymint/keymint*|*omk/keymint*) OMK_R=1;;
            esac
          fi
        fi
        if [ "§OMK_R" = 0 ]; then
          for f in /proc/[0-9]*/comm; do
            IFS= read -r c < "§f" 2>/dev/null
            [ "§c" = "keymint" ] || continue
            p=§{f#/proc/}; p=§{p%/comm}
            exe=§(readlink "/proc/§p/exe" 2>/dev/null)
            case "§exe" in *oh_my_keymint/*|*/omk/*) OMK_R=1; break;; esac
          done
        fi
        if [ "§OMK_R" = 0 ]; then
          if command -v pgrep >/dev/null 2>&1; then
            for p in §(pgrep -f 'oh_my_keymint/daemon' 2>/dev/null); do
              [ "§p" = "§§" ] && continue
              c=§(tr '\0' ' ' < "/proc/§p/cmdline" 2>/dev/null)
              case "§c" in *CHECK_END*) continue;; *oh_my_keymint/daemon*) OMK_R=1; break;; esac
            done
            if [ "§OMK_R" = 0 ]; then
              for p in §(pgrep -f 'omk/keymint' 2>/dev/null); do
                [ "§p" = "§§" ] && continue
                c=§(tr '\0' ' ' < "/proc/§p/cmdline" 2>/dev/null)
                case "§c" in *CHECK_END*) continue;; *omk/keymint*) OMK_R=1; break;; esac
              done
            fi
          else
            for f in /proc/[0-9]*/cmdline; do
              c=§(tr '\0' ' ' < "§f" 2>/dev/null)
              case "§c" in *CHECK_END*) continue;; *oh_my_keymint/daemon*|*oh_my_keymint/keymint*|*omk/keymint*) OMK_R=1; break;; esac
            done
          fi
        fi
        echo "OMK_RUNNING|§OMK_R"
        VER=""
        V="§O/module.prop"
        if [ ! -f "§V" ]; then V="§W/module.prop"; fi
        if [ -f "§V" ]; then
          while IFS='=' read -r k v; do
            if [ "§k" = "version" ]; then VER="§v"; break; fi
          done < "§V"
        fi
        echo "OMK_VERSION|§VER"
        echo "CHECK_END|1"
    """.trimIndent().replace('§', '\u0024')
}
