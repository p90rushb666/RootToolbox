package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.ModuleLoadStatus
import dev.mochi.rootbox.core.ModuleInfo
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.MochiBlurTransitions
import ui.feice.mochi.effect.content.MochiBlurVisibility
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private val ModuleGreen = Color(0xFF239A68)
private val ModuleAmber = Color(0xFFCE912B)
private val ModuleRed = Color(0xFFD65050)

/**
 * 模块页：顶部一张状态卡（谁在接管 + TS / OMK 两个模块小卡片 + 重新检测），
 * 下方只保留当前 keybox 的关键信息与管理入口。
 */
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
        copyPlainText(context, value)
        showToast(label)
    }

    LaunchedEffect(Unit) {
        // 进入页面时先给一次静态结论；写完 keybox 后安装卡片也会主动刷新。
        if (state.moduleLoad == null && !state.moduleLoadChecking) viewModel.checkModuleLoad()
    }

    val module = state.scan?.module
    val omk = state.scan?.omk
    val meta = state.currentMeta
    val load = state.moduleLoad
    val backupCount = state.backups?.entries?.size

    val tsInstalled = load?.tsInstalled ?: (module?.installed == true)
    val omkInstalled = load?.omkInstalled ?: (omk != null)
    val busy = state.scanning || state.moduleLoadChecking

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
        item(key = "hero") {
            ModuleHeroCard(
                load = load,
                module = module,
                omk = omk,
                busy = busy,
                onRescan = { viewModel.rescan() },
            )
        }

        mochiListSection(
            key = "current",
            header = T("当前 keybox"),
            footer = if (meta?.valid == false) T("当前文件结构不完整，建议换一个有效密钥。") else null,
        ) {
            if (meta == null) {
                row(key = "none") {
                    MochiListRow(
                        title = if (state.keyboxLoading || state.scanning) T("正在读取…") else T("未读取到当前 keybox"),
                        subtitle = state.currentError ?: T("获得 Root 权限后会自动读取"),
                        destructive = state.currentError != null,
                        leading = { MochiLucideIcon("info") },
                    )
                }
            } else {
                row(key = "expiry") {
                    val expiry = meta.earliestExpiry
                    val now by produceState(System.currentTimeMillis(), expiry) {
                        if (expiry == null) return@produceState
                        while (true) {
                            delay(1_000)
                            value = System.currentTimeMillis()
                        }
                    }
                    val remaining = expiry?.let { it - now } ?: 0L
                    val expired = expiry != null && remaining <= 0L
                    MochiListRow(
                        title = T("最早到期"),
                        subtitle = when {
                            expiry == null -> T("证书未声明到期时间")
                            expired -> tf("已于 %s 过期", formatDate(expiry))
                            else -> countdownText(remaining)
                        },
                        value = expiry?.let { formatDate(it) } ?: "—",
                        destructive = expired,
                    )
                }
                row(key = "source") {
                    val brand = meta.rkpBrand
                    if (brand != null) {
                        MochiListRow(
                            title = T("设备来源"),
                            subtitle = meta.rkpManufacturer,
                            status = { RkpBrandPill(brand = brand) },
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
                row(key = "sha") {
                    // 64 位哈希单行会被截断，这里单独用可换行的等宽文本。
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

        mochiListSection(key = "manage", header = T("管理")) {
            row(key = "backups") {
                MochiListRow(
                    title = T("备份中心"),
                    subtitle = when {
                        state.root?.granted != true -> T("需要 Root 权限才能读取 /data/adb")
                        state.backupsLoading -> T("正在扫描…")
                        backupCount == null -> T("点击查看")
                        backupCount == 0 -> T("没有备份文件")
                        else -> tf("共 %s 个备份", backupCount)
                    },
                    chevron = true,
                    leading = { MochiLucideIcon("archive") },
                    onClick = onOpenBackups,
                )
            }
            row(key = "target") {
                MochiListRow(
                    title = T("替换目标"),
                    subtitle = when (state.targetPath) {
                        dev.mochi.rootbox.core.TrickyStoreScanner.TS_TARGET -> "Tricky Store"
                        dev.mochi.rootbox.core.TrickyStoreScanner.OMK_TARGET -> "Oh My Keymint"
                        else -> state.targetPath ?: T("尚未确定")
                    },
                    value = T("更改"),
                    chevron = true,
                    onClick = onOpenTargets,
                )
            }
        }
    }
}

@Composable
private fun ModuleHeroCard(
    load: ModuleLoadStatus?,
    module: ModuleInfo?,
    omk: ModuleInfo?,
    busy: Boolean,
    onRescan: () -> Unit,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val checking = busy && load == null
    val tsRunning = load?.tsRunning == true
    val omkRunning = load?.omkRunning == true
    val conflict = load?.conflict == true
    val installedAny = load?.tsInstalled == true || load?.omkInstalled == true
    val accent = when {
        conflict -> ModuleRed
        tsRunning || omkRunning -> ModuleGreen
        load == null -> scheme.outline
        installedAny -> ModuleAmber
        else -> scheme.outline
    }
    val title = when {
        checking -> T("正在检测…")
        load == null -> T("尚未检测")
        conflict -> T("运行冲突")
        tsRunning -> tf("%s 运行中", "Tricky Store")
        omkRunning -> tf("%s 运行中", "Oh My Keymint")
        !load.tsInstalled && !load.omkInstalled -> T("未安装密钥模块")
        load.headline == T("已禁用") -> T("模块已禁用")
        else -> T("未检测到运行中的密钥服务")
    }
    val subtitle = when {
        checking -> T("正在检测运行中的密钥服务…")
        load == null -> T("点击下方「重新检测」开始")
        else -> load.detail
    }

    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    MochiBlurVisibility(
        visible = appeared,
        modifier = Modifier.fillMaxWidth(),
        transition = MochiBlurTransitions.Appear,
    ) {
    MochiListCard {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(MochiTheme.shapes.medium)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (busy) {
                        MochiActivityIndicator(size = 22.dp)
                    } else {
                        MochiLucideIcon(
                            if (conflict) "circle-exclamation-point" else "shield-check",
                            tint = accent,
                            size = 24.dp,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    MochiBlurText(
                        text = title,
                        style = textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(Modifier.height(2.dp))
                    MochiBlurText(
                        text = subtitle,
                        style = textStyles.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                if (busy) {
                    StatusPill(
                        text = T("检测中"),
                        containerColor = scheme.surfaceVariant,
                        contentColor = scheme.onSurfaceVariant,
                    )
                } else if (load != null) {
                    StatusPill(
                        text = load.headline,
                        containerColor = accent.copy(alpha = 0.16f),
                        contentColor = accent,
                    )
                }
            }

            if (conflict) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MochiTheme.shapes.medium)
                        .background(scheme.errorContainer)
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MochiLucideIcon(
                        "triangle-exclamation-point",
                        tint = scheme.onErrorContainer,
                        size = 16.dp,
                    )
                    Text(
                        T("Tricky Store 与 Oh My Keymint 同时在运行，请只保留一个并重启设备。"),
                        style = textStyles.footnote,
                        color = scheme.onErrorContainer,
                    )
                }
            }
            if (load?.pendingReboot == true) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MochiLucideIcon("rotate-cw", tint = scheme.onSurfaceVariant, size = 14.dp)
                    Text(
                        tf("待重启生效：%s", load.pendingModules.joinToString(T("、"))),
                        style = textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ModuleTile(
                    modifier = Modifier.weight(1f),
                    name = "Tricky Store",
                    version = load?.tsVersion ?: module?.version,
                    installed = load?.tsInstalled ?: (module?.installed == true),
                    enabled = load?.tsEnabled ?: true,
                    running = tsRunning,
                    residual = load?.tsResidualConfig == true,
                    conflict = conflict,
                )
                ModuleTile(
                    modifier = Modifier.weight(1f),
                    name = "Oh My Keymint",
                    version = load?.omkVersion ?: omk?.version,
                    installed = load?.omkInstalled ?: (omk != null),
                    enabled = load?.omkEnabled ?: true,
                    running = omkRunning,
                    residual = false,
                    conflict = conflict,
                )
            }

            Spacer(Modifier.height(14.dp))
            MochiButton(
                onClick = onRescan,
                style = MochiButtonStyle.Tonal,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    MochiActivityIndicator(size = 16.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy) T("检测中…") else T("重新检测"))
            }
        }
    }
    }
}

@Composable
private fun ModuleTile(
    name: String,
    version: String?,
    installed: Boolean,
    enabled: Boolean,
    running: Boolean,
    residual: Boolean,
    conflict: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val dot = when {
        running && conflict -> ModuleRed
        running -> ModuleGreen
        installed && enabled -> ModuleAmber
        else -> scheme.outline
    }
    val stateText = when {
        running -> T("运行中")
        !installed -> if (residual) T("仅残留配置") else T("未安装")
        !enabled -> T("已禁用")
        else -> T("已安装")
    }
    Column(
        modifier
            .clip(MochiTheme.shapes.large)
            .background(scheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dot),
            )
            Text(
                name,
                style = textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        MochiBlurText(
            text = stateText,
            style = textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
            color = dot,
        )
        Text(
            version?.let { "v$it" } ?: "—",
            style = textStyles.footnote,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}
