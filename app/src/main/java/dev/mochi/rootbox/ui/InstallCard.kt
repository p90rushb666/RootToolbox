package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.InstallAttestationUi
import dev.mochi.rootbox.InstallUi
import dev.mochi.rootbox.core.AttestationAdvice
import dev.mochi.rootbox.core.AttestationVerdict
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.theme.MochiTheme

/**
 * 安装 / 备份恢复的进度与结果卡片：写入结果之后紧接自动认证验证
 * （检测中 → 结论 + 原因 + 建议 + 会话内替换前后对比 + 查看检测详情入口）。
 */
@Composable
fun InstallCard(
    install: InstallUi,
    onDismiss: () -> Unit,
    onOpenAttestation: (() -> Unit)? = null,
) {
    val scheme = MochiTheme.colorScheme
    MochiListCard {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Text(install.name, style = MochiTheme.textStyles.bodyLarge)
            Spacer(Modifier.height(4.dp))
            MochiBlurText(text = install.phase, style = MochiTheme.textStyles.bodyMedium)
            Spacer(Modifier.height(12.dp))
            MochiProgressBar(install.fraction)
            val result = install.result
            if (result != null) {
                Spacer(Modifier.height(14.dp))
                MochiBlurText(text = result.title, style = MochiTheme.textStyles.bodyLarge)
                Spacer(Modifier.height(4.dp))
                MochiBlurText(
                    text = result.detail,
                    style = MochiTheme.textStyles.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            install.attestation?.let { att ->
                Spacer(Modifier.height(14.dp))
                PostInstallAttestationBlock(att, onOpenAttestation)
            }
            if (!install.running) {
                Spacer(Modifier.height(14.dp))
                MochiButton(
                    onClick = onDismiss,
                    style = MochiButtonStyle.Tonal,
                ) { Text(T("关闭")) }
            }
        }
    }
}

@Composable
private fun PostInstallAttestationBlock(
    att: InstallAttestationUi,
    onOpenAttestation: (() -> Unit)?,
) {
    val scheme = MochiTheme.colorScheme
    when {
        att.running -> Row(
            Modifier
                .fillMaxWidth()
                .clip(MochiTheme.shapes.large)
                .background(scheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MochiActivityIndicator(size = 18.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    T("正在认证验证"),
                    style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    T("正在生成一次性认证密钥并校验证书链…"),
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        att.after != null -> {
            val after = att.after
            val tone: Pair<Color, Color> = when (after.verdict) {
                AttestationVerdict.VALID -> scheme.primaryContainer to scheme.onPrimaryContainer
                AttestationVerdict.INVALID -> scheme.errorContainer to scheme.onErrorContainer
                else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
            }
            val icon = when (after.verdict) {
                AttestationVerdict.VALID -> "shield-check"
                AttestationVerdict.INVALID -> "circle-exclamation-point"
                else -> "triangle-exclamation-point"
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(MochiTheme.shapes.large)
                    .background(scheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 14.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MochiTheme.shapes.medium)
                        .background(tone.first)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiLucideIcon(icon, tint = tone.second, size = 22.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            tf("认证验证：%s", AttestationAdvice.verdictLabel(after)),
                            style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = tone.second,
                        )
                        val subline = buildString {
                            append(after.grade)
                            if (after.bootTitle.isNotBlank()) append(" · ${after.bootTitle}")
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            subline,
                            style = MochiTheme.textStyles.footnote,
                            color = tone.second.copy(alpha = 0.86f),
                        )
                    }
                }
                after.error?.let { error ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        error,
                        style = MochiTheme.textStyles.footnote,
                        color = if (after.verdict == AttestationVerdict.INVALID) scheme.error else scheme.onSurfaceVariant,
                    )
                }
                if (att.advice.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        T("建议"),
                        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    att.advice.forEach { line ->
                        Row(
                            Modifier.padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("•", style = MochiTheme.textStyles.footnote, color = scheme.onSurfaceVariant)
                            Text(
                                line,
                                style = MochiTheme.textStyles.footnote,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                val diff = AttestationAdvice.diff(att.before, after)
                if (diff.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        T("与替换前对比（仅本次会话）"),
                        style = MochiTheme.textStyles.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    diff.forEach { line ->
                        Text(
                            line,
                            style = MochiTheme.textStyles.footnote,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
                if (onOpenAttestation != null) {
                    Spacer(Modifier.height(12.dp))
                    MochiButton(
                        onClick = onOpenAttestation,
                        style = MochiButtonStyle.Tonal,
                    ) { Text(T("查看检测详情")) }
                }
            }
        }

        else -> Column(
            Modifier
                .fillMaxWidth()
                .clip(MochiTheme.shapes.large)
                .background(scheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Text(
                T("认证验证未完成"),
                style = MochiTheme.textStyles.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = scheme.error,
            )
            att.error?.let { error ->
                Spacer(Modifier.height(4.dp))
                Text(error, style = MochiTheme.textStyles.footnote, color = scheme.onSurfaceVariant)
            }
            if (onOpenAttestation != null) {
                Spacer(Modifier.height(10.dp))
                MochiButton(
                    onClick = onOpenAttestation,
                    style = MochiButtonStyle.Tonal,
                ) { Text(T("打开密钥检测")) }
            }
        }
    }
}
