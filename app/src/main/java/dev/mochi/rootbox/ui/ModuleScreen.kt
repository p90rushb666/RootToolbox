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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.AppState
import dev.mochi.rootbox.AppViewModel
import dev.mochi.rootbox.core.ModuleLoadStatus
import dev.mochi.rootbox.core.splitModuleVersion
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
import ui.feice.mochi.list.MochiListDefaults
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

    LaunchedEffect(state.rootChecking) {
        // 进入页面时先给一次静态结论；Root 权限还在检测时先等它出结果，避免拿着 null 去查模块。
        if (!state.rootChecking && state.moduleLoad == null && !state.moduleLoadChecking) viewModel.checkModuleLoad()
    }

    val module = state.scan?.module
    val omk = state.scan?.omk
    val meta = state.currentMeta
    val load = state.moduleLoad
    val backupCount = state.backups?.entries?.size

    val tsInstalled = load?.tsInstalled ?: (module?.installed == true)
    val omkInstalled = load?.omkInstalled ?: (omk != null)
    val tsName = load?.tsLabel ?: "Tricky Store"
    val omkName = load?.omkLabel ?: "Oh My Keymint"
    val busy = state.scanning || state.moduleLoadChecking || state.rootChecking

    MochiLazyCompactTitleScaffold(
        // 只装 OMK 的用户不该看到「Tricky Store」，两者都装时也要一眼看清是谁在接管。
        title = when {
            tsInstalled && omkInstalled -> "TS + OMK"
            tsInstalled -> tsName
            omkInstalled -> omkName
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
                            .padding(
                                horizontal = MochiListDefaults.RowPadding,
                                vertical = MochiListDefaults.RowVerticalPadding,
                            ),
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
                    onClick = onOpenBackups,
                )
            }
            row(key = "target") {
                MochiListRow(
                    title = T("替换目标"),
                    subtitle = when (state.targetPath) {
                        dev.mochi.rootbox.core.TrickyStoreScanner.TS_TARGET -> tsName
                        dev.mochi.rootbox.core.TrickyStoreScanner.OMK_TARGET -> omkName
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

private enum class ModuleEvidenceKind { OK, WARN, BAD, NEUTRAL }

private data class ModuleEvidenceLine(val kind: ModuleEvidenceKind, val text: String)

private fun tsEvidence(load: ModuleLoadStatus): List<ModuleEvidenceLine> {
    if (load.headline == T("状态未知")) {
        return listOf(ModuleEvidenceLine(ModuleEvidenceKind.NEUTRAL, T("未获得 Root 权限，无法读取模块与进程状态")))
    }
    val rows = buildList {
        if (!load.tsInstalled) {
            add(ModuleEvidenceLine(ModuleEvidenceKind.WARN, if (load.tsResidualConfig) T("仅残留配置，模块未安装") else T("未找到模块目录")))
        } else {
            add(
                ModuleEvidenceLine(
                    if (load.tsIncomplete || load.tsMultipleInstalled) ModuleEvidenceKind.WARN else ModuleEvidenceKind.OK,
                    when {
                        load.tsIncomplete -> T("目录存在，但缺少有效的 module.prop")
                        load.tsMultipleInstalled -> tf("检测到 %s 个 TS 类模块", load.tsModules.count { it.installed })
                        else -> T("模块目录与 module.prop 存在")
                    },
                ),
            )
            if (!load.tsEnabled) {
                add(ModuleEvidenceLine(ModuleEvidenceKind.WARN, T("已禁用或待卸载")))
            } else if (load.tsMultipleEnabled) {
                add(ModuleEvidenceLine(ModuleEvidenceKind.WARN, tf("%s 个 TS 类模块同时启用", load.tsModules.count { it.enabled })))
            } else {
                add(ModuleEvidenceLine(ModuleEvidenceKind.OK, T("模块已启用")))
            }
        }
        if (load.tsRunning) {
            add(
                ModuleEvidenceLine(
                    if (load.conflict || !load.tsEnabled) ModuleEvidenceKind.BAD else ModuleEvidenceKind.OK,
                    when {
                        !load.tsEnabled -> T("仍检测到残留运行进程")
                        load.tsRunningProcesses.isNotEmpty() -> tf("检测到运行中的 %s 进程", load.tsRunningProcesses.joinToString(T("、")))
                        else -> T("检测到运行中的相关进程")
                    },
                ),
            )
        } else {
            add(ModuleEvidenceLine(ModuleEvidenceKind.NEUTRAL, T("未检测到运行中的相关进程")))
        }
        val pending = load.tsModules.filter { it.pendingUpdate }.map { it.displayName }
        if (pending.isNotEmpty()) {
            add(ModuleEvidenceLine(ModuleEvidenceKind.WARN, tf("待重启生效：%s", pending.joinToString(T("、")))))
        }
    }
    return rows
}

private fun omkEvidence(load: ModuleLoadStatus): List<ModuleEvidenceLine> {
    if (load.headline == T("状态未知")) {
        return listOf(ModuleEvidenceLine(ModuleEvidenceKind.NEUTRAL, T("未获得 Root 权限，无法读取模块与进程状态")))
    }
    val rows = buildList {
        if (!load.omkInstalled) {
            add(
                ModuleEvidenceLine(
                    if (load.omkDirPresent || load.omkRunning) ModuleEvidenceKind.WARN else ModuleEvidenceKind.NEUTRAL,
                    if (load.omkDirPresent) T("仅残留配置，模块未安装") else T("未找到模块目录"),
                ),
            )
        } else {
            add(
                ModuleEvidenceLine(
                    if (load.omkIncomplete) ModuleEvidenceKind.WARN else ModuleEvidenceKind.OK,
                    if (load.omkIncomplete) T("目录存在，但缺少有效的 module.prop") else T("模块目录与 module.prop 存在"),
                ),
            )
            add(
                ModuleEvidenceLine(
                    if (load.omkEnabled) ModuleEvidenceKind.OK else ModuleEvidenceKind.WARN,
                    if (load.omkEnabled) T("模块已启用") else T("已禁用或待卸载"),
                ),
            )
        }
        if (load.omkRunning) {
            add(
                ModuleEvidenceLine(
                    if (load.conflict || !load.omkEnabled) ModuleEvidenceKind.BAD else ModuleEvidenceKind.OK,
                    when {
                        !load.omkEnabled -> T("仍检测到残留运行进程")
                        load.omkRunningProcesses.isNotEmpty() -> tf("检测到运行中的 %s 进程", load.omkRunningProcesses.joinToString(T("、")))
                        else -> T("检测到运行中的相关进程")
                    },
                ),
            )
        } else {
            add(ModuleEvidenceLine(ModuleEvidenceKind.NEUTRAL, T("未检测到运行中的相关进程")))
        }
        val pending = load.omkModules.filter { it.pendingUpdate }.map { it.displayName }
        if (pending.isNotEmpty()) {
            add(ModuleEvidenceLine(ModuleEvidenceKind.WARN, tf("待重启生效：%s", pending.joinToString(T("、")))))
        }
    }
    return rows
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
    val unknown = load != null && load.headline == T("状态未知")
    val tsInstalled = load?.tsInstalled ?: (module?.installed == true)
    val omkInstalled = load?.omkInstalled ?: (omk != null)
    val tsName = load?.tsLabel?.takeIf { load.tsInstalled || load.tsRunning || load.tsVariant != dev.mochi.rootbox.core.ModuleVariant.UNKNOWN } ?: "Tricky Store"
    val omkName = if (load != null && (load.omkInstalled || load.omkRunning || load.omkVariant != dev.mochi.rootbox.core.ModuleVariant.UNKNOWN)) {
        load.omkShortLabel
    } else {
        "OMK"
    }
    val installedAny = tsInstalled || omkInstalled
    val activeRunning = load != null && ((load.tsRunning && load.tsEnabled) || (load.omkRunning && load.omkEnabled))
    val disabled = load != null && (load.tsRunningWhileDisabled || load.omkRunningWhileDisabled || load.headline == T("已禁用"))
    val accent = when {
        load == null || unknown -> scheme.outline
        load.conflict -> ModuleRed
        activeRunning -> ModuleGreen
        installedAny || disabled -> ModuleAmber
        else -> scheme.outline
    }
    val title = when {
        checking -> T("正在检测…")
        load == null -> T("尚未检测")
        load.conflict -> T("运行冲突")
        load.tsRunning -> if (load.tsEnabled) tf("%s 运行中", tsName) else T("模块已禁用")
        load.omkRunning -> if (load.omkEnabled) tf("%s 运行中", omkName) else T("模块已禁用")
        unknown -> T("状态未知")
        !load.tsInstalled && !load.omkInstalled -> T("未安装密钥模块")
        load.headline == T("安装不完整") -> T("模块安装不完整")
        disabled -> T("模块已禁用")
        else -> T("未检测到运行中的密钥服务")
    }
    val subtitle = when {
        checking -> T("正在检测运行中的密钥服务…")
        load == null -> T("点击下方「重新检测」开始")
        else -> load.detail
    }
    val heroIcon = when {
        load == null -> "shield-check"
        load.conflict -> "circle-exclamation-point"
        activeRunning -> "shield-check"
        installedAny || disabled -> "triangle-exclamation-point"
        else -> "info"
    }

    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    MochiBlurVisibility(
        visible = appeared,
        modifier = Modifier.fillMaxWidth(),
        transition = MochiBlurTransitions.Appear,
    ) {
        MochiListCard {
            Column(Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(MochiTheme.shapes.large)
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (busy) {
                                MochiActivityIndicator(size = 22.dp)
                            } else {
                                MochiLucideIcon(heroIcon, tint = accent, size = 24.dp)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MochiBlurText(
                                    text = title,
                                    style = textStyles.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.weight(1f),
                                )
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
                            Spacer(Modifier.height(2.dp))
                            MochiBlurText(
                                text = subtitle,
                                style = textStyles.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                        }
                    }

                    if (load != null) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ModuleFamilyTile(
                                kicker = "TS",
                                name = tsName,
                                state = when {
                                    unknown -> T("状态未知")
                                    load.tsRunning && !load.tsEnabled -> T("已禁用")
                                    load.tsRunning -> T("运行中")
                                    !load.tsInstalled -> if (load.tsResidualConfig) T("仅残留配置") else T("未安装")
                                    load.tsIncomplete && !load.tsEnabled -> T("安装不完整")
                                    !load.tsEnabled -> T("已禁用")
                                    else -> T("已启用")
                                },
                                tone = when {
                                    unknown -> scheme.outline
                                    load.tsRunning && !load.tsEnabled -> ModuleAmber
                                    load.tsRunning && load.conflict -> ModuleRed
                                    load.tsRunning -> ModuleGreen
                                    !load.tsInstalled && load.tsResidualConfig -> ModuleAmber
                                    !load.tsInstalled -> scheme.outline
                                    load.tsIncomplete && !load.tsEnabled -> ModuleAmber
                                    !load.tsEnabled -> ModuleAmber
                                    else -> ModuleAmber
                                },
                                versionRaw = load.tsVersion ?: module?.version,
                                evidence = tsEvidence(load),
                                modifier = Modifier.weight(1f),
                            )
                            ModuleFamilyTile(
                                kicker = "OMK",
                                name = omkName,
                                state = when {
                                    unknown -> T("状态未知")
                                    load.omkRunning && !load.omkEnabled -> T("已禁用")
                                    load.omkRunning -> T("运行中")
                                    !load.omkInstalled -> if (load.omkDirPresent) T("仅残留配置") else T("未安装")
                                    load.omkIncomplete && !load.omkEnabled -> T("安装不完整")
                                    !load.omkEnabled -> T("已禁用")
                                    else -> T("已启用")
                                },
                                tone = when {
                                    unknown -> scheme.outline
                                    load.omkRunning && !load.omkEnabled -> ModuleAmber
                                    load.omkRunning && load.conflict -> ModuleRed
                                    load.omkRunning -> ModuleGreen
                                    !load.omkInstalled && load.omkDirPresent -> ModuleAmber
                                    !load.omkInstalled -> scheme.outline
                                    load.omkIncomplete && !load.omkEnabled -> ModuleAmber
                                    !load.omkEnabled -> ModuleAmber
                                    else -> ModuleAmber
                                },
                                versionRaw = load.omkVersion ?: omk?.version,
                                evidence = omkEvidence(load),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (load.pendingReboot) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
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
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                ) {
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
}

@Composable
private fun ModuleFamilyTile(
    kicker: String,
    name: String,
    state: String,
    tone: Color,
    versionRaw: String?,
    evidence: List<ModuleEvidenceLine>,
    modifier: Modifier = Modifier,
) {
    val scheme = MochiTheme.colorScheme
    val textStyles = MochiTheme.textStyles
    val (shortVersion, buildVersion) = splitModuleVersion(versionRaw)
    val background = when (tone) {
        ModuleGreen -> ModuleGreen.copy(alpha = 0.10f)
        ModuleAmber -> ModuleAmber.copy(alpha = 0.10f)
        ModuleRed -> scheme.errorContainer.copy(alpha = 0.55f)
        else -> scheme.surfaceVariant.copy(alpha = 0.42f)
    }
    Column(
        modifier
            .clip(MochiTheme.shapes.large)
            .background(background)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                kicker,
                style = textStyles.footnote.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                state,
                style = textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = tone,
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            name,
            style = textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (shortVersion != null) {
            Text(
                shortVersion,
                style = textStyles.footnote.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 1.dp),
            )
            if (buildVersion != null) {
                Text(
                    buildVersion,
                    style = textStyles.footnote.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        evidence.forEach { line ->
            val icon = when (line.kind) {
                ModuleEvidenceKind.OK -> "check"
                ModuleEvidenceKind.WARN, ModuleEvidenceKind.BAD -> "triangle-exclamation-point"
                ModuleEvidenceKind.NEUTRAL -> "minus"
            }
            val color = when (line.kind) {
                ModuleEvidenceKind.OK -> ModuleGreen
                ModuleEvidenceKind.WARN -> ModuleAmber
                ModuleEvidenceKind.BAD -> ModuleRed
                ModuleEvidenceKind.NEUTRAL -> scheme.onSurfaceVariant
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                    MochiLucideIcon(icon, tint = color, size = 12.dp)
                }
                Text(
                    line.text,
                    style = textStyles.footnote,
                    color = if (line.kind == ModuleEvidenceKind.NEUTRAL) scheme.onSurfaceVariant else scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
