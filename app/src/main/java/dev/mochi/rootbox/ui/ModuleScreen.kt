package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListStatusChip
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun ModuleScreen(
    state: AppState,
    viewModel: AppViewModel,
    onOpenTargets: () -> Unit,
    onOpenBackups: () -> Unit,
    navigationIcon: @Composable () -> Unit,
    showToast: (String) -> Unit,
) {
    val context = LocalContext.current

    fun copyValue(value: String, label: String) {
        if (value.isBlank()) {
            showToast(T("没有可复制的内容"))
            return
        }
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("RootToolbox", value))
        showToast(label)
    }

    LaunchedEffect(Unit) {
        // 进入页面时先给一次静态结论；写完 keybox 后安装卡片也会主动刷新。
        if (state.moduleLoad == null && !state.moduleLoadChecking) viewModel.checkModuleLoad()
    }

    val module = state.scan?.module
    val omk = state.scan?.omk
    val meta = state.currentMeta
    val candidates = state.scan?.candidates.orEmpty()
    val load = state.moduleLoad
    val backupCount = state.backups?.entries?.size

    val tsInstalled = load?.tsInstalled ?: (module?.installed == true)
    val omkInstalled = load?.omkInstalled ?: (omk != null)
    MochiLazyCompactTitleScaffold(
        // 只装 OMK 的用户不该看到「Tricky Store」，两者都装时也要一眼看清是谁在接管。
        title = when {
            tsInstalled && omkInstalled -> "TS + OMK"
            tsInstalled -> "Tricky Store"
            omkInstalled -> "Oh My Keymint"
            else -> T("密钥模块")
        },
        subtitle = T("模块与当前 keybox"),
        navigationIcon = navigationIcon,
    ) {
        mochiListSection(
            key = "module",
            header = T("模块"),
            footer = T("Tricky Store 与 Oh My Keymint 只能同时运行一个；改动模块或 keybox 后通常需要重启设备。"),
        ) {
            row(key = "status") {
                val scheme = MochiTheme.colorScheme
                val checking = state.moduleLoadChecking && load == null
                val chip = when {
                    checking -> T("检测中")
                    load == null -> T("未检测")
                    else -> load.headline
                }
                MochiListRow(
                    title = T("运行状态"),
                    subtitle = when {
                        checking -> T("正在检测运行中的密钥服务…")
                        load == null -> T("点击下方「重新检测」")
                        else -> load.detail
                    },
                    value = when {
                        checking -> T("检测中")
                        load == null -> "—"
                        load.tsRunning && load.omkRunning -> "TS + OMK"
                        load.tsRunning -> "Tricky Store"
                        load.omkRunning -> "Oh My Keymint"
                        load.headline == T("未安装") -> T("未安装")
                        load.headline == T("已禁用") -> T("已禁用")
                        load.headline == T("状态未知") -> "—"
                        else -> T("未运行")
                    },
                    destructive = load?.conflict == true,
                    status = {
                        MochiListStatusChip(
                            text = chip,
                            containerColor = when {
                                checking || load == null -> scheme.surfaceVariant
                                load.conflict -> scheme.errorContainer
                                load.tsRunning || load.omkRunning -> scheme.primaryContainer
                                load.headline == T("未运行") || load.headline == T("已禁用") -> scheme.tertiaryContainer
                                else -> scheme.surfaceVariant
                            },
                            contentColor = when {
                                checking || load == null -> scheme.onSurfaceVariant
                                load.conflict -> scheme.onErrorContainer
                                load.tsRunning || load.omkRunning -> scheme.onPrimaryContainer
                                load.headline == T("未运行") || load.headline == T("已禁用") -> scheme.onTertiaryContainer
                                else -> scheme.onSurfaceVariant
                            },
                        )
                    },
                )
            }
            if (load?.conflict == true) {
                row(key = "conflict") {
                    MochiListRow(
                        title = T("检测到运行冲突"),
                        subtitle = T("Tricky Store 与 Oh My Keymint 同时在运行。两者都会改写 KeyMint，请停用或卸载其中一个模块后重启设备。"),
                        destructive = true,
                        leading = { MochiLucideIcon("circle-exclamation-point") },
                    )
                }
            }
            if (load?.pendingReboot == true) {
                row(key = "pending-reboot") {
                    MochiListRow(
                        title = T("有未生效的模块更新"),
                        subtitle = tf("%s 存在待重启生效的文件，重启后才会加载。", load.pendingModules.joinToString(T("、"))),
                        value = T("待重启"),
                        leading = { MochiLucideIcon("rotate-cw") },
                    )
                }
            }
            row(key = "ts") {
                val installed = load?.tsInstalled ?: (module?.installed == true)
                val enabled = load?.tsEnabled ?: true
                val running = load?.tsRunning == true
                val version = load?.tsVersion ?: module?.version
                MochiListRow(
                    title = "Tricky Store",
                    subtitle = when {
                        !installed -> if (load?.tsResidualConfig == true) {
                            T("模块未安装，仅残留配置目录")
                        } else {
                            T("未检测到模块目录")
                        }
                        !enabled -> T("存在 disable / remove 标记")
                        else -> version?.let { "v$it" } ?: module?.moduleName ?: T("已安装")
                    },
                    value = when {
                        running -> T("运行中")
                        !installed -> T("未安装")
                        !enabled -> T("已禁用")
                        else -> T("未运行")
                    },
                    destructive = running && load?.conflict == true,
                )
            }
            row(key = "rescan") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val busy = state.scanning || state.moduleLoadChecking
                    MochiButton(
                        onClick = { viewModel.rescan() },
                        style = MochiButtonStyle.Tonal,
                        enabled = !busy,
                    ) {
                        if (busy) {
                            MochiActivityIndicator(size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (busy) T("检测中…") else T("重新检测"))
                    }
                }
            }
        }

        mochiListSection(
            key = "backups",
            header = T("备份"),
            footer = T("替换 keybox 时留下的 .bak 文件，可预览、恢复或清理。"),
        ) {
            row(key = "entry") {
                MochiListRow(
                    title = T("备份中心"),
                    subtitle = when {
                        state.root?.granted != true -> T("需要 Root 权限才能读取 /data/adb")
                        state.backupsLoading -> T("正在扫描…")
                        backupCount == null -> T("点击查看")
                        backupCount == 0 -> T("没有备份文件")
                        else -> tf("共 %s 个备份", backupCount)
                    },
                    value = T("点击进入"),
                    chevron = true,
                    leading = { MochiLucideIcon("archive") },
                    onClick = onOpenBackups,
                )
            }
        }

        mochiListSection(
            key = "target",
            header = T("替换目标"),
            footer = T("所有下载都会写入这个路径，替换前自动备份。"),
        ) {
            row(key = "path") {
                MochiListRow(
                    title = "keybox.xml",
                    subtitle = state.targetPath ?: T("尚未确定"),
                    value = T("更改"),
                    chevron = true,
                    onClick = onOpenTargets,
                )
            }
            row(key = "candidates") {
                MochiListRow(
                    title = T("候选路径"),
                    subtitle = if (candidates.isEmpty()) T("未发现现有文件") else candidates.first().path,
                    value = tf("%s 个", candidates.size),
                )
            }
        }

        mochiListSection(
            key = "current",
            header = T("当前密钥"),
            footer = if (meta?.valid == false) T("当前文件结构不完整，建议换一个有效密钥。") else null,
        ) {
            if (meta == null) {
                row(key = "none") {
                    MochiListRow(
                        title = T("尚未读取"),
                        subtitle = state.currentError ?: T("获得 Root 权限后会自动读取"),
                        destructive = state.currentError != null,
                    )
                }
            } else {
                row(key = "device") {
                    MochiListRow(
                        title = "DeviceID",
                        subtitle = meta.deviceId ?: T("未声明"),
                        trailing = {
                            MochiIconButton(
                                onClick = { copyValue(meta.deviceId.orEmpty(), T("已复制 DeviceID")) },
                                style = MochiButtonStyle.Tonal,
                                size = MochiButtonDefaults.IconSizeSmall,
                            ) { MochiLucideIcon("copy", contentDescription = T("复制 DeviceID")) }
                        },
                    )
                }
                row(key = "source") {
                    val brand = meta.rkpBrand
                    if (brand != null) {
                        val accent = Color(brand.color)
                        MochiListRow(
                            title = T("设备来源"),
                            subtitle = meta.rkpManufacturer,
                            status = {
                                StatusPill(
                                    text = brand.name,
                                    containerColor = accent.copy(alpha = 0.16f),
                                    contentColor = accent,
                                    compact = true,
                                )
                            },
                        )
                    } else {
                        MochiListRow(
                            title = T("设备来源"),
                            subtitle = meta.rkpManufacturer ?: T("非 RKP 或证书扩展无厂商字段"),
                            value = T("未知"),
                        )
                    }
                }
                row(key = "certs") {
                    MochiListRow(
                        title = T("证书"),
                        subtitle = meta.algorithm?.uppercase(),
                        value = tf("%s 张", meta.certificateCount),
                    )
                }
                row(key = "expiry") {
                    MochiListRow(T("最早到期"), value = meta.expiryText())
                }
                row(key = "size") {
                    MochiListRow(T("文件大小"), value = formatBytes(meta.size.toLong()))
                }
                row(key = "sha") {
                    // MochiListRow 的副标题是单行省略，64 位哈希会被截断，这里单独用可换行的等宽文本。
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("SHA-256", style = MochiTheme.textStyles.bodyLarge)
                            Spacer(Modifier.weight(1f))
                            MochiIconButton(
                                onClick = { copyValue(meta.sha256, T("已复制 SHA-256")) },
                                style = MochiButtonStyle.Tonal,
                                size = MochiButtonDefaults.IconSizeSmall,
                            ) { MochiLucideIcon("copy", contentDescription = T("复制 SHA-256")) }
                        }
                        Text(
                            meta.sha256,
                            style = MochiTheme.textStyles.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            softWrap = true,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
