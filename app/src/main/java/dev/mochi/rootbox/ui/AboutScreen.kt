package dev.mochi.rootbox.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.mochi.rootbox.BuildConfig
import dev.mochi.rootbox.R
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme

@Composable
fun AboutScreen(navigationIcon: @Composable () -> Unit) {
    val context = LocalContext.current
    // 直接放原始 PNG（drawable/logo.png，白底原图，不做抠图），不再通过 PackageManager 读系统应用图标：
    // 关于页展示大幅原画更有视觉张力；白底按圆角徽章裁切并加一点投影，深色主题下也是完整的徽章卡片。
    fun open(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    MochiLazyCompactTitleScaffold(
        title = "关于",
        navigationIcon = navigationIcon,
    ) {
        item(key = "hero") {
            MochiListCard {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo),
                        contentDescription = "Root 工具箱 logo",
                        modifier = Modifier
                            .size(232.dp)
                            .shadow(10.dp, MochiTheme.shapes.extraLarge)
                            .clip(MochiTheme.shapes.extraLarge),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Root 工具箱", style = MochiTheme.textStyles.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Tricky Store keybox 管理，版本 v${BuildConfig.VERSION_NAME}",
                        style = MochiTheme.textStyles.bodyMedium,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        mochiListSection(key = "about", header = "关于") {
            row(key = "author") {
                MochiListRow("作者", value = "Zyn")
            }
            row(key = "version") {
                MochiListRow("版本", value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            }
            row(key = "package") {
                MochiListRow("包名", value = BuildConfig.APPLICATION_ID)
            }
            row(key = "project") {
                MochiListRow(
                    title = "项目地址",
                    subtitle = "https://github.com/p90rushb666/RootToolbox",
                    value = "打开",
                    chevron = true,
                    leading = { MochiLucideIcon("code-xml") },
                    onClick = { open("https://github.com/p90rushb666/RootToolbox") },
                )
            }
        }

        mochiListSection(
            key = "thanks",
            header = "鸣谢",
            footer = "界面与主题由 mochi-compose 提供；密钥检测参考 KeyAttestation。",
        ) {
            row(key = "keyattestation") {
                MochiListRow(
                    title = "KeyAttestation",
                    subtitle = "密钥认证的参考实现",
                    leading = { MochiLucideIcon("shield-check") },
                    chevron = true,
                    onClick = { open("https://github.com/vvb2060/KeyAttestation") },
                )
            }
            row(key = "mochi") {
                MochiListRow(
                    title = "mochi-compose",
                    subtitle = "iOS 风格的 Compose 主题与组件库",
                    leading = { MochiLucideIcon("palette") },
                    chevron = true,
                    onClick = { open("https://github.com/feice11/mochi-compose") },
                )
            }
        }

    }
}
