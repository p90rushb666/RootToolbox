package dev.mochi.rootbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

private data class OnboardPage(
    val icon: String,
    val title: String,
    val body: String,
)

private val pages = listOf(
    OnboardPage(
        icon = "key",
        title = "欢迎使用 Root 工具箱",
        body = "Tricky Store / OMK keybox 替换、检测与管理，一个应用完成。",
    ),
    OnboardPage(
        icon = "activity",
        title = "先看清运行环境",
        body = "首页自动检测 Root、密钥模块与当前 keybox；未授权时会说明原因。遇到问题可到「一键体检」查看健康灯与处理建议。",
    ),
    OnboardPage(
        icon = "shield-check",
        title = "安全替换 keybox",
        body = "密钥库聚合在线索引，支持收藏、筛选与对比。替换前先校验并自动备份，失败自动回滚；替换后自动做一次认证验证。",
    ),
    OnboardPage(
        icon = "palette",
        title = "外观与到期提醒",
        body = "设置里可切换 Mochi / iOS 风格、配色与液态玻璃，也能开启减弱动效或省电流畅模式。打开到期提醒后，keybox 临期会通过本地通知提醒。",
    ),
)

/** 首次启动的轻量引导，可随时跳过；完成后写入设置不再出现。 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    var page by rememberSaveable { mutableIntStateOf(0) }
    val current = pages[page.coerceIn(0, pages.lastIndex)]
    val last = page >= pages.lastIndex

    BackHandler(enabled = page > 0) { page -= 1 }

    Box(
        Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                MochiButton(
                    onClick = onDone,
                    style = MochiButtonStyle.Tonal,
                ) { Text("跳过") }
            }
            Spacer(Modifier.weight(0.7f))
            Box(
                Modifier
                    .size(108.dp)
                    .clip(CircleShape)
                    .background(scheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                MochiLucideIcon(
                    current.icon,
                    tint = scheme.onPrimaryContainer,
                    size = 48.dp,
                    contentDescription = null,
                )
            }
            Spacer(Modifier.height(28.dp))
            Text(
                current.title,
                style = MochiTheme.textStyles.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                color = scheme.onBackground,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                current.body,
                style = MochiTheme.textStyles.bodyLarge.copy(textAlign = TextAlign.Center),
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.indices.forEach { index ->
                    Box(
                        Modifier
                            .size(if (index == page) 10.dp else 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (index == page) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.28f),
                            ),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            MochiButton(
                onClick = {
                    if (last) onDone() else page += 1
                },
                style = MochiButtonStyle.Filled,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (last) "开始使用" else "下一步") }
        }
    }
}
