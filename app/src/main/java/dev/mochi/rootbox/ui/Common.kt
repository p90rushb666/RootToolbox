package dev.mochi.rootbox.ui

import dev.mochi.rootbox.i18n.T
import dev.mochi.rootbox.i18n.tf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

import dev.mochi.rootbox.core.RkpBrand
import dev.mochi.rootbox.data.AppSettings
import dev.mochi.rootbox.data.DarkMode
import dev.mochi.rootbox.data.GreenRating
import dev.mochi.rootbox.data.KeyboxItem
import dev.mochi.rootbox.data.KeyboxStatus
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.ColorSchemeMode
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Maps the stored preference onto the library's theme mode. */
fun AppSettings.colorSchemeMode(): ColorSchemeMode = when (darkMode) {
    DarkMode.SYSTEM -> if (monet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
    DarkMode.LIGHT -> if (monet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
    DarkMode.DARK -> if (monet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
}

private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
private val dateTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.US)

fun formatDate(epochMillis: Long?): String {
    if (epochMillis == null || epochMillis <= 0) return T("未知")
    return synchronized(dateFormat) { dateFormat.format(Date(epochMillis)) }
}

fun formatDateTime(epochMillis: Long?): String {
    if (epochMillis == null || epochMillis <= 0) return T("未知")
    return synchronized(dateTimeFormat) { dateTimeFormat.format(Date(epochMillis)) }
}

fun relativeTime(epochMillis: Long?): String {
    if (epochMillis == null || epochMillis <= 0) return T("未知")
    val diff = System.currentTimeMillis() - epochMillis
    val minutes = diff / 60_000
    return when {
        minutes < 1 -> T("刚刚")
        minutes < 60 -> tf("%s 分钟前", minutes)
        minutes < 60 * 24 -> tf("%s 小时前", minutes / 60)
        minutes < 60 * 24 * 30 -> tf("%s 天前", minutes / (60 * 24))
        else -> formatDate(epochMillis)
    }
}

/**
 * Pull-to-refresh for pages whose content is shorter than the screen: Mochi's own refresh reads the
 * overscroll effect, which never engages when the list cannot scroll. This container takes the drag
 * over in exactly that case; long pages keep using the library behaviour (pass null to the scaffold).
 */
@Composable
fun ShortContentPullRefresh(
    enabled: Boolean,
    refreshing: Boolean,
    onRefresh: suspend () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val triggerPx = with(density) { 88.dp.toPx() }
    val holdPx = with(density) { 52.dp.toPx() }
    val maxPx = with(density) { 180.dp.toPx() }
    val slopPx = with(density) { 10.dp.toPx() }
    val pullState = remember { mutableFloatStateOf(0f) }

    // Paint the page background behind the content: otherwise the translated page uncovers the
    // window's white background and the pull looks like a torn sheet.
    Box(
        modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground()),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                // 用 offset 而不是 graphicsLayer：后者会把整页塞进一个离屏图层，
                // 长列表滚动时每帧都要重录+合成，是诊断/密钥库滑动卡顿的主因。
                .offset { IntOffset(0, pullState.floatValue.roundToInt()) }
                .pointerInput(enabled, refreshing) {
                    if (!enabled || refreshing) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var pulling = false
                        var dySum = 0f
                        var lastY = down.position.y
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (pullState.floatValue >= triggerPx) {
                                    scope.launch {
                                        Animatable(pullState.floatValue).animateTo(
                                            holdPx,
                                            spring(stiffness = Spring.StiffnessMediumLow),
                                        ) { pullState.floatValue = value }
                                        onRefresh()
                                        Animatable(pullState.floatValue).animateTo(
                                            0f,
                                            spring(stiffness = Spring.StiffnessMediumLow),
                                        ) { pullState.floatValue = value }
                                    }
                                } else {
                                    scope.launch {
                                        Animatable(pullState.floatValue).animateTo(0f, spring()) {
                                            pullState.floatValue = value
                                        }
                                    }
                                }
                                break
                            }
                            dySum += change.position.y - lastY
                            lastY = change.position.y
                            if (!pulling) {
                                pulling = change.position.y - down.position.y > slopPx
                            }
                            if (pulling) {
                                pullState.floatValue = (dySum * 0.55f).coerceIn(0f, maxPx)
                                change.consume()
                            }
                        }
                    }
                },
        ) {
            // content 不读 pullState，拖拽时不会因为父级重组而整页重画。
            content()
        }

        // 指示器单独成一个 composable，只有它订阅 pullState；这是首页下拉不再卡顿的关键。
        PullRefreshIndicator(pullState = pullState, refreshing = refreshing, triggerPx = triggerPx)
    }
}

@Composable
private fun BoxScope.PullRefreshIndicator(
    pullState: androidx.compose.runtime.MutableFloatState,
    refreshing: Boolean,
    triggerPx: Float,
) {
    val pull = pullState.floatValue
    if (pull <= 1f) return
    val density = LocalDensity.current
    Box(
        Modifier
            .align(Alignment.TopCenter)
            // Keep the spinner below the status bar / camera cutout: it belongs to the gap
            // that opens between the system bar and the pulled-down page.
            .statusBarsPadding()
            .offset(y = with(density) { (pull / 2f).toDp() } - 12.dp),
    ) {
        // iOS 风格的辐条：下拉时按进度一根根显出，刷新时自己转。
        MochiActivityIndicator(
            size = 24.dp,
            reveal = if (refreshing) null else ({ (pull / triggerPx).coerceIn(0f, 1f) }),
        )
    }
}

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
        Text(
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
        Text(
            text = brand.name,
            style = if (compact) {
                MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.SemiBold)
            } else {
                MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.SemiBold)
            },
            color = accent,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
fun GreenChip(rating: GreenRating) {
    val scheme = MochiTheme.colorScheme
    when (rating) {
        GreenRating.THREE_GREEN -> StatusPill(T("三绿"), scheme.primaryContainer, scheme.onPrimaryContainer)
        GreenRating.NOT_THREE -> StatusPill(T("非三绿"), scheme.secondaryContainer, scheme.onSecondaryContainer)
        GreenRating.UNVERIFIED -> StatusPill(T("三绿未验证"), scheme.surfaceVariant, scheme.onSurfaceVariant)
    }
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
    return when {
        bytes < 1024 -> "${bytes}B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
    }
}

/**
 * 到期时间轴：渐变剩余条 + 秒级倒计时。
 *
 * 以 30 天为满格；剩余不足 14 天转橙、不足 7 天转红，过期后整条变错误色并显示「已过期」。
 * 不用 MochiLinearGauge：它会强制显示 value 的整数（例如「24」），对倒计时没有意义。
 */
@Composable
fun ExpiryGauge(expiresAt: Long, nowMs: Long, modifier: Modifier = Modifier) {
    val remaining = expiresAt - nowMs
    val expired = remaining <= 0
    val days = (remaining / 86_400_000L).coerceAtLeast(0)
    val hours = ((remaining % 86_400_000L) / 3_600_000L).coerceAtLeast(0)
    val minutes = ((remaining % 3_600_000L) / 60_000L).coerceAtLeast(0)
    val seconds = ((remaining % 60_000L) / 1_000L).coerceAtLeast(0)
    val fraction = (remaining.toFloat() / (30f * 86_400_000f)).coerceIn(0f, 1f)
    val scheme = MochiTheme.colorScheme
    // 「即将到期」用主题的 tertiary 色，不再硬编码 0xFFE8A33D（浅色/深色主题下都协调）。
    val color = when {
        expired -> scheme.error
        remaining < 7L * 86_400_000L -> scheme.error
        remaining < 14L * 86_400_000L -> scheme.tertiary
        else -> scheme.primary
    }
    val shape = MochiTheme.shapes.full
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(shape)
                .background(scheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(color.copy(alpha = 0.55f), color),
                        ),
                    ),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (expired) T("已过期") else tf("剩余 %sd %%02d:%%02d:%%02d", days).format(hours, minutes, seconds),
            style = MochiTheme.textStyles.footnote,
            color = color,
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
