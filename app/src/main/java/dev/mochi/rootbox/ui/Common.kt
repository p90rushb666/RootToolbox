package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.content.FileProvider

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import dev.mochi.rootbox.core.Formats
import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.DarkMode
import dev.mochi.rootbox.data.GreenRating
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxStatus
import java.io.File
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.util.Locale

/** Maps the stored preference onto the library's theme mode. */
fun AppSettings.colorSchemeMode(): ColorSchemeMode = when (darkMode) {
    DarkMode.SYSTEM -> if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    DarkMode.LIGHT -> if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
    DarkMode.DARK -> if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
}

fun formatDate(epochMillis: Long?): String {
    if (epochMillis == null || epochMillis <= 0) return T("未知")
    return Formats.date(epochMillis)
}

fun formatDateTime(epochMillis: Long?): String {
    if (epochMillis == null || epochMillis <= 0) return T("未知")
    return Formats.dateTime(epochMillis)
}

fun relativeTime(epochMillis: Long?, neverLabel: String = T("未知")): String {
    if (epochMillis == null || epochMillis <= 0) return neverLabel
    val minutes = ((System.currentTimeMillis() - epochMillis) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1 -> T("刚刚")
        minutes < 60 -> tf("%s 分钟前", minutes)
        minutes < 60 * 24 -> tf("%s 小时前", minutes / 60)
        minutes < 60 * 24 * 30 -> tf("%s 天前", minutes / (60 * 24))
        else -> formatDate(epochMillis)
    }
}

/** 距到期剩余时间的统一文案：≥1 天显示「N 天 HH:mm:ss」，不足一天显示「剩余 HH:mm:ss」。 */
fun countdownText(remainingMs: Long): String {
    if (remainingMs <= 0L) return T("已过期")
    val totalSec = remainingMs / 1000L
    val days = totalSec / 86_400L
    val hours = (totalSec % 86_400L) / 3_600L
    val minutes = (totalSec % 3_600L) / 60L
    val seconds = totalSec % 60L
    val clock = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    return if (days > 0L) tf("%s 天 %s", days, clock) else tf("剩余 %s", clock)
}

/** 用系统浏览器 / 对应 App 打开外部 URL；没有可处理的应用时返回 false。 */
fun openExternalUrl(context: Context, url: String): Boolean = runCatching {
    context.startActivity(
        Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    true
}.getOrDefault(false)

/** 复制纯文本到剪贴板（统一 ClipData 标签，失败不崩溃）。 */
fun copyPlainText(context: Context, text: String): Boolean = runCatching {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText("RootToolbox", text))
    true
}.getOrDefault(false)

/**
 * 把 XML 字节写入私有导出目录，再通过 FileProvider 交给系统分享面板。
 * 文件名由调用方保证安全；目录已在 res/xml/file_paths.xml 注册。
 */
fun shareXmlFile(context: Context, bytes: ByteArray, fileName: String, chooserTitle: String): Boolean = runCatching {
    val dir = File(context.filesDir, "keybox-exports").apply { mkdirs() }
    val file = File(dir, fileName)
    file.writeBytes(bytes)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/xml"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(intent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
    true
}.getOrDefault(false)

/**
 * 状态胶囊。外观和 [ui.feice.mochi.list.MochiListStatusChip] 一致，但**不做同心圆角**——
 * 后者会每帧读取父卡片坐标，长列表里一屏十几个胶囊会让滚动掉帧。
 */
@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    /** 紧凑变体：更小的字号与内边距，用于列表密集的模块标签。 */
    compact: Boolean = false,
) {
    Box(
        modifier
            .background(containerColor, MochiCapsule)
            .padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 1.dp else 3.dp,
            ),
    ) {
        MochiBlurText(
            text = text,
            style = if (compact) {
                MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.SemiBold)
            } else {
                MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold)
            },
            color = contentColor,
            maxLines = 1,
        )
    }
}

/** 首页 / 密钥库的 RKP 设备来源胶囊：英文品牌名 + 固定品牌 Logo 色，不随主题变化。 */
@Composable
fun RkpBrandPill(
    brand: RkpBrand,
    modifier: Modifier = Modifier,
    /** 紧凑变体：放在列表标题行文件名后面时用，字号与内边距更小。 */
    compact: Boolean = false,
    /** 临时替换显示文字（例如刷新中显示占位符）；文字变化时做模糊替换。 */
    label: String? = null,
) {
    val accent = Color(brand.color)
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f))
            .padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 1.dp else 3.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        MochiBlurText(
            text = label ?: brand.name,
            style = if (compact) {
                MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.SemiBold)
            } else {
                MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold)
            },
            color = accent,
            maxLines = 1,
        )
    }
}


/** 三绿评级的简短结论（对比页 / 详情报告共用）。 */
fun greenVerdictText(rating: GreenRating): String = when (rating) {
    GreenRating.THREE_GREEN -> T("能（三绿）")
    GreenRating.NOT_THREE -> T("不能（非三绿）")
    GreenRating.UNVERIFIED -> T("来源未评级")
}

/** 安装预览里的三绿结论：带来源评级缺省说明。 */
fun greenPreviewText(rating: GreenRating, detail: String?): String = when (rating) {
    GreenRating.THREE_GREEN -> T("是（来源评级 3/3）")
    GreenRating.NOT_THREE -> tf("否（%s）", detail ?: T("来源评级不足 3/3"))
    GreenRating.UNVERIFIED -> tf("未验证（%s）", detail ?: T("来源未提供评级"))
}

@Composable
fun StatusChip(item: KeyboxItem) {
    val scheme = MochiTheme.colorScheme
    when (item.status) {
        KeyboxStatus.USABLE -> StatusPill(item.displayStatusLabel(), scheme.primaryContainer, scheme.onPrimaryContainer)
        KeyboxStatus.EXPIRED -> StatusPill(item.displayStatusLabel(), scheme.errorContainer, scheme.onErrorContainer)
        KeyboxStatus.REVOKED -> StatusPill(item.displayStatusLabel(), scheme.error, scheme.onError)
        KeyboxStatus.UNKNOWN -> StatusPill(item.displayStatusLabel(), scheme.surfaceVariant, scheme.onSurfaceVariant)
    }
}

fun shortPath(path: String, max: Int = 38): String =
    if (path.length <= max) path else "…" + path.takeLast(max - 1)

fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes <= 0) return "—"
    return Formats.byteCount(bytes)
}

/**
 * 到期时间轴：渐变剩余条 + 秒级倒计时。
 *
 * 以 30 天为满格；剩余不足 14 天转橙、不足 7 天转红，过期后整条变错误色并显示「已过期」。
 * 不用 MochiLinearGauge：它会强制显示 value 的整数（例如「24」），对倒计时没有意义。
 */
/** 固定状态色（与首页 Hero 卡同一套）：充足绿 / 临期黄 / 紧急红，不受主题配色影响。 */
internal val StateGreen = Color(0xFF239A68)
internal val StateAmber = Color(0xFFCE912B)
internal val StateRed = Color(0xFFD65050)

/**
 * 密钥库列表底部的到期倒计时长条：与首页 Hero 卡时间条同一套视觉（圆角底轨 + 渐变填充 + 白芯游标），
 * 剩余时间充足绿色、临期黄色、紧急（不足 7 天或已过期）红色，颜色固定不随主题变化。
 */
@Composable
fun ExpiryGauge(expiresAt: Long, nowMs: Long, modifier: Modifier = Modifier) {
    val remaining = expiresAt - nowMs
    val expired = remaining <= 0
    val fraction = (remaining.toFloat() / (30f * 86_400_000f)).coerceIn(0f, 1f)
    val scheme = MochiTheme.colorScheme
    val cardColor = MochiListDefaults.colors().container
    val accent = when {
        expired || remaining < 7L * 86_400_000L -> StateRed
        remaining < 14L * 86_400_000L -> StateAmber
        else -> StateGreen
    }
    // 渐变画刷与几何量缓存到 drawWithCache：滚动时每帧只重放绘制，不再每帧 new 一个渐变 shader；
    // 读的是 rememberUpdatedState 的 State，数值每秒变化时缓存会跟着失效。
    val fractionState = rememberUpdatedState(fraction)
    val accentState = rememberUpdatedState(accent)
    val expiredState = rememberUpdatedState(expired)
    val trackState = rememberUpdatedState(scheme.surfaceVariant)
    val knobState = rememberUpdatedState(cardColor)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Box(
            Modifier
                .weight(1f)
                .height(13.dp)
                .drawWithCache {
                    val p = fractionState.value.coerceIn(0f, 1f)
                    val ac = accentState.value
                    val exp = expiredState.value
                    val track = trackState.value
                    val knob = knobState.value
                    val cy = size.height / 2f
                    val trackH = 6.dp.toPx()
                    val radius = CornerRadius(trackH / 2f, trackH / 2f)
                    val full = size.width
                    val w = (full * p).coerceAtLeast(trackH)
                    val kx = (full * p).coerceIn(0f, full)
                    val kr = 6.dp.toPx()
                    val strokeW = 3.2.dp.toPx()
                    val brush = if (!exp && p > 0.002f) {
                        Brush.horizontalGradient(
                            colors = listOf(ac.copy(alpha = 0.5f), ac),
                            startX = 0f,
                            endX = full,
                        )
                    } else {
                        null
                    }
                    onDrawBehind {
                        drawRoundRect(
                            color = track,
                            topLeft = Offset(0f, cy - trackH / 2f),
                            size = Size(full, trackH),
                            cornerRadius = radius,
                        )
                        if (brush != null) {
                            drawRoundRect(
                                brush = brush,
                                topLeft = Offset(0f, cy - trackH / 2f),
                                size = Size(w, trackH),
                                cornerRadius = radius,
                            )
                            // 白色内芯 + 状态色描边游标，与 Hero 时间条一致
                            drawCircle(color = knob, radius = kr, center = Offset(kx, cy))
                            drawCircle(
                                color = ac,
                                radius = kr,
                                center = Offset(kx, cy),
                                style = Stroke(width = strokeW),
                            )
                        }
                    }
                },
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = countdownText(remaining),
            // 等宽数字 + 不换行：秒数变化时文字宽度不变，左边长条不会被挤得每秒钟抖动一下。
            style = MochiTheme.textStyles.footnote.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = accent,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** 顶栏刷新按钮的统一内容：加载中显示进度环，否则显示刷新图标。 */
@Composable
fun BarRefreshGlyph(loading: Boolean, contentDescription: String) {
    if (loading) {
        MochiActivityIndicator(size = 18.dp)
    } else {
        MochiLucideIcon("rotate-cw", contentDescription = contentDescription)
    }
}

/** 密钥收藏星标按钮：未收藏为灰色描边星，收藏后为实心金色星。 */
@Composable
fun KeyboxStarButton(
    selected: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val tint = if (selected) Color(0xFFF5A623) else MochiTheme.colorScheme.outline
    Box(
        modifier = modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = contentDescription, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        MochiLucideIcon(
            "star",
            style = if (selected) MochiIconStyle.Filled else MochiIconStyle.Outline,
            tint = tint,
            contentDescription = contentDescription ?: if (selected) T("取消收藏") else T("收藏"),
        )
    }
}
