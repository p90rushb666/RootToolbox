package dev.mochi.rootbox.data

import android.content.Context
import androidx.core.content.edit
import dev.mochi.rootbox.core.ModuleFamily

/** 设置里可选的提前提醒天数，与 core/KeyboxExpiryPlanner.ALLOWED_DAYS 保持一致。 */
private val allowedReminderDays = setOf(30, 14, 7, 3, 1)

enum class DarkMode { SYSTEM, LIGHT, DARK }

/** 应用内界面语言：跟随系统（仅 en 用英文，其余回退中文）、简体中文、English。 */
enum class AppLanguage { SYSTEM, ZH, EN }

/** 设置 SharedPreferences 文件名与语言键：SettingsStore 与 I18n 共用同一常量。 */
internal const val SETTINGS_PREFS_NAME = "root_toolbox_settings"
internal const val KEY_APP_LANGUAGE = "app_language"

/** 3.0 外观风格：Mochi（Material 3 取色）或 iOS（iOS 系统语义色），布局与动效保持 Mochi 统一规范。 */
enum class AppearanceStyle { MOCHI, IOS }

/** 从种子色生成整套配色的算法，与 demo 的 Tonal / Expressive / Vibrant / Neutral 对齐。 */
enum class PaletteAlgorithm { TONAL, EXPRESSIVE, VIBRANT, NEUTRAL }

/** 顶栏滚动边缘样式，默认改为渐变模糊（iOS 26 柔和阴影边）。 */
enum class TopBarStyle { GRADIENT_BLUR, FROSTED, SOLID_FADE, TRANSLUCENT_FADE }

/** User-tunable options, persisted in SharedPreferences. */
data class AppSettings(
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val monet: Boolean = true,
    /** ARGB seed colour; null keeps the library default (matcha green). */
    val keyColor: Long? = null,
    // ---- 3.0 外观系统（字段都带旧版本默认值，升级后现有设置原样保留） ----
    val appearanceStyle: AppearanceStyle = AppearanceStyle.MOCHI,
    /** Mochi 风格下的 Nothing 配色（中性黑白灰表面 + Nothing 红强调）。 */
    val nothingPalette: Boolean = false,
    val paletteAlgorithm: PaletteAlgorithm = PaletteAlgorithm.TONAL,
    /** 液态玻璃开关：栏、菜单、弹窗、面板使用实时折射/模糊玻璃；默认关，开启后功耗更高。 */
    val liquidGlass: Boolean = false,
    /** 玻璃光学：false = 折射（标准玻璃），true = 毛玻璃（不做折射偏移）。 */
    val frostedGlass: Boolean = false,
    /** Android 10–12L：开启 GLSL 完整折射玻璃（demo 同名调试开关，更耗电）。 */
    val legacyFullLiquidGlass: Boolean = false,
    /** 顶栏滚动边缘样式：默认渐变模糊。 */
    val topBarStyle: TopBarStyle = TopBarStyle.GRADIENT_BLUR,
    /** 标题使用系统衬线体，正文不变。 */
    val serifTitles: Boolean = false,
    val predictiveBack: Boolean = true,
    val autoCheckRoot: Boolean = true,
    /** 每次冷启动时在后台检查 GitHub 最新 Release；发现新版本且开启时自动弹窗。 */
    val autoCheckUpdate: Boolean = true,
    val showArchivedByDefault: Boolean = false,
    /** Last confirmed keybox.xml path; reused on the next launch instead of asking again. */
    val savedTarget: String? = null,
    /** 上次自动判定为「生效」的模块家族；仅用于判断本次家族变化时是否提醒，不参与控制谁生效。 */
    val lastRunningFamily: ModuleFamily? = null,
    /** How many `.bak` files the backup centre keeps when pruning. */
    val keepBackups: Int = 5,
    /** Ask for the device credential (PIN / pattern / biometric) right before writing. */
    val requireCredential: Boolean = false,
    /** 密钥检测页是否展示证书链与认证明细。 */
    val attestationShowDetails: Boolean = true,
    /** 当前设备 keybox 即将到期时发送本地通知（由 AlarmManager 触发，不依赖后台常驻）。 */
    val keyboxExpiryReminder: Boolean = false,
    /** 提前提醒天数（取值为 1 / 3 / 7 / 14 / 30 的子集）；到期当天固定提醒一次。 */
    val keyboxReminderDays: Set<Int> = setOf(7, 3, 1),
    /** 密钥检测超时秒数；个别设备 Keystore 可能卡住。 */
    val attestationTimeoutSec: Int = 10,
    /** 给窗口加 FLAG_SECURE：禁止截屏与录屏，避免 keybox / 证书信息被截走。 */
    val secureScreen: Boolean = false,
    /**
     * 无障碍保活被系统关闭后，是否允许用 Root 自动重新开启。
     * 默认开启（保持原有体验）；关闭后只在用户手动开启，尊重用户的显式关闭操作。
     */
    val autoRestoreAccessibility: Boolean = true,
    /** 首次启动引导是否已经看过 / 跳过。 */
    val onboardingDone: Boolean = false,
    /** 应用内界面语言；默认跟随系统。 */
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    /** 减弱动效：跳过或缩短过渡、弹簧与玻璃开合动画。 */
    val reduceMotion: Boolean = false,
    /** 省电流畅模式：关闭液态玻璃、模糊与多余动效，优先流畅与省电。 */
    val powerSaver: Boolean = false,
    /**
     * 密钥库快速滑动时的逐行运动模糊。默认关闭（全新安装不启用，避免部分旧设备因逐行 GPU 模糊闪退）；
     * 需要时可在「外观与主题 → 材质」里手动打开。
     */
    val scrollBlur: Boolean = false,
    /**
     * 用户是否曾经把「无障碍保活」手动开启过。
     * 只有为 true 时，[autoRestoreAccessibility] 才允许在被系统关闭后自动恢复 ——
     * 「第一次必须由用户手动开启」，从未开启过时不会用 root 静默打开。
     */
    val accessibilityEverEnabled: Boolean = false,
    /** 设备 RKP 自签发生成成功后，是否自动覆盖当前替换目标。 */
    val rkpAutoOverwrite: Boolean = false,
) {
    /** 当前是否使用 Mochi 取色（iOS 与 Nothing 配色为固定色板，壁纸取色 / 种子色算法不生效）。 */
    val isMochiPalette: Boolean
        get() = appearanceStyle == AppearanceStyle.MOCHI && !nothingPalette
}

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        darkMode = safe(DarkMode.SYSTEM) {
            DarkMode.valueOf(prefs.getString(KEY_DARK_MODE, DarkMode.SYSTEM.name) ?: DarkMode.SYSTEM.name)
        },
        monet = safe(true) { prefs.getBoolean(KEY_MONET, true) },
        keyColor = safe(null) { prefs.getLong(KEY_COLOR, 0L).takeIf { it != 0L } },
        appearanceStyle = safe(AppearanceStyle.MOCHI) {
            enumValue(prefs.getString(KEY_APPEARANCE_STYLE, null), AppearanceStyle.MOCHI)
        },
        nothingPalette = safe(false) { prefs.getBoolean(KEY_NOTHING_PALETTE, false) },
        paletteAlgorithm = safe(PaletteAlgorithm.TONAL) {
            enumValue(prefs.getString(KEY_PALETTE_ALGORITHM, null), PaletteAlgorithm.TONAL)
        },
        liquidGlass = safe(false) { prefs.getBoolean(KEY_LIQUID_GLASS, false) },
        frostedGlass = safe(false) { prefs.getBoolean(KEY_FROSTED_GLASS, false) },
        legacyFullLiquidGlass = safe(false) { prefs.getBoolean(KEY_LEGACY_FULL_GLASS, false) },
        topBarStyle = safe(TopBarStyle.GRADIENT_BLUR) {
            enumValue(prefs.getString(KEY_TOP_BAR_STYLE, null), TopBarStyle.GRADIENT_BLUR)
        },
        serifTitles = safe(false) { prefs.getBoolean(KEY_SERIF_TITLES, false) },
        predictiveBack = safe(true) { prefs.getBoolean(KEY_PREDICTIVE, true) },
        autoCheckRoot = safe(true) { prefs.getBoolean(KEY_AUTO_ROOT, true) },
        autoCheckUpdate = safe(true) { prefs.getBoolean(KEY_AUTO_UPDATE, true) },
        showArchivedByDefault = safe(false) { prefs.getBoolean(KEY_ARCHIVED, false) },
        savedTarget = safe(null) { prefs.getString(KEY_TARGET, null)?.takeIf { it.isNotBlank() } },
        lastRunningFamily = safe(null) {
            val name = prefs.getString(KEY_LAST_RUNNING_FAMILY, null)
            ModuleFamily.entries.firstOrNull { it.name == name }
        },
        keepBackups = safe(5) { prefs.getInt(KEY_KEEP_BACKUPS, 5).coerceIn(1, 50) },
        requireCredential = safe(false) { prefs.getBoolean(KEY_REQUIRE_CREDENTIAL, false) },
        attestationShowDetails = safe(true) { prefs.getBoolean(KEY_ATTEST_DETAILS, true) },
        keyboxExpiryReminder = safe(false) { prefs.getBoolean(KEY_EXPIRY_REMINDER, false) },
        keyboxReminderDays = safe(setOf(7, 3, 1)) {
            val raw = prefs.getString(KEY_REMINDER_DAYS, null)
            if (raw == null) {
                setOf(7, 3, 1)
            } else {
                raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in allowedReminderDays }.toSet()
            }
        },
        attestationTimeoutSec = safe(10) { prefs.getInt(KEY_ATTEST_TIMEOUT, 10).coerceIn(5, 30) },
        secureScreen = safe(false) { prefs.getBoolean(KEY_SECURE_SCREEN, false) },
        autoRestoreAccessibility = safe(true) { prefs.getBoolean(KEY_AUTO_ACCESSIBILITY, true) },
        onboardingDone = safe(false) { prefs.getBoolean(KEY_ONBOARDING_DONE, false) },
        appLanguage = safe(AppLanguage.SYSTEM) {
            enumValue(prefs.getString(KEY_APP_LANGUAGE, null), AppLanguage.SYSTEM)
        },
        reduceMotion = safe(false) { prefs.getBoolean(KEY_REDUCE_MOTION, false) },
        powerSaver = safe(false) { prefs.getBoolean(KEY_POWER_SAVER, false) },
        scrollBlur = safe(false) { prefs.getBoolean(KEY_SCROLL_BLUR, false) },
        accessibilityEverEnabled = safe(false) { prefs.getBoolean(KEY_ACCESSIBILITY_EVER, false) },
        rkpAutoOverwrite = safe(false) { prefs.getBoolean(KEY_RKP_AUTO_OVERWRITE, false) },
    )

    /**
     * 逐键安全读取：SharedPreferences 里某个键的类型与预期不符（旧版本写过别的类型等）
     * 会抛 ClassCastException，旧实现只有 darkMode 包了 runCatching，其它键会在启动时直接崩溃。
     * 这里单个键异常退回默认值，不影响其它设置。
     */
    /** 枚举按名字安全解析：旧版本/脏数据写坏时退回默认，不让设置页或启动崩掉。 */
    private inline fun <reified T : Enum<T>> enumValue(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private inline fun <T> safe(default: T, block: () -> T): T =
        try {
            block()
        } catch (_: Exception) {
            default
        }

    fun save(settings: AppSettings) {
        prefs.edit {
            putString(KEY_DARK_MODE, settings.darkMode.name)
            putBoolean(KEY_MONET, settings.monet)
            putLong(KEY_COLOR, settings.keyColor ?: 0L)
            putString(KEY_APPEARANCE_STYLE, settings.appearanceStyle.name)
            putBoolean(KEY_NOTHING_PALETTE, settings.nothingPalette)
            putString(KEY_PALETTE_ALGORITHM, settings.paletteAlgorithm.name)
            putBoolean(KEY_LIQUID_GLASS, settings.liquidGlass)
            putBoolean(KEY_FROSTED_GLASS, settings.frostedGlass)
            putBoolean(KEY_LEGACY_FULL_GLASS, settings.legacyFullLiquidGlass)
            putString(KEY_TOP_BAR_STYLE, settings.topBarStyle.name)
            putBoolean(KEY_SERIF_TITLES, settings.serifTitles)
            putBoolean(KEY_PREDICTIVE, settings.predictiveBack)
            putBoolean(KEY_AUTO_ROOT, settings.autoCheckRoot)
            putBoolean(KEY_AUTO_UPDATE, settings.autoCheckUpdate)
            putBoolean(KEY_ARCHIVED, settings.showArchivedByDefault)
            putString(KEY_TARGET, settings.savedTarget)
            putString(KEY_LAST_RUNNING_FAMILY, settings.lastRunningFamily?.name)
            putInt(KEY_KEEP_BACKUPS, settings.keepBackups)
            putBoolean(KEY_REQUIRE_CREDENTIAL, settings.requireCredential)
            putBoolean(KEY_ATTEST_DETAILS, settings.attestationShowDetails)
            putBoolean(KEY_EXPIRY_REMINDER, settings.keyboxExpiryReminder)
            putString(KEY_REMINDER_DAYS, settings.keyboxReminderDays.sorted().joinToString(","))
            putInt(KEY_ATTEST_TIMEOUT, settings.attestationTimeoutSec)
            putBoolean(KEY_SECURE_SCREEN, settings.secureScreen)
            putBoolean(KEY_AUTO_ACCESSIBILITY, settings.autoRestoreAccessibility)
            putBoolean(KEY_ONBOARDING_DONE, settings.onboardingDone)
            putString(KEY_APP_LANGUAGE, settings.appLanguage.name)
            putBoolean(KEY_REDUCE_MOTION, settings.reduceMotion)
            putBoolean(KEY_POWER_SAVER, settings.powerSaver)
            putBoolean(KEY_SCROLL_BLUR, settings.scrollBlur)
            putBoolean(KEY_ACCESSIBILITY_EVER, settings.accessibilityEverEnabled)
            putBoolean(KEY_RKP_AUTO_OVERWRITE, settings.rkpAutoOverwrite)
        }
    }

    private companion object {
        const val KEY_DARK_MODE = "dark_mode"
        const val KEY_MONET = "monet"
        const val KEY_COLOR = "key_color"
        const val KEY_PREDICTIVE = "predictive_back"
        const val KEY_AUTO_ROOT = "auto_check_root"
        const val KEY_AUTO_UPDATE = "auto_check_update"
        const val KEY_ARCHIVED = "show_archived"
        const val KEY_TARGET = "saved_target"
        const val KEY_LAST_RUNNING_FAMILY = "last_running_family"
        const val KEY_KEEP_BACKUPS = "keep_backups"
        const val KEY_REQUIRE_CREDENTIAL = "require_credential"
        const val KEY_ATTEST_DETAILS = "attestation_show_details"
        const val KEY_EXPIRY_REMINDER = "keybox_expiry_reminder"
        const val KEY_REMINDER_DAYS = "keybox_reminder_days"
        const val KEY_ATTEST_TIMEOUT = "attestation_timeout_sec"
        const val KEY_SECURE_SCREEN = "secure_screen"
        const val KEY_AUTO_ACCESSIBILITY = "auto_restore_accessibility"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val KEY_REDUCE_MOTION = "reduce_motion"
        const val KEY_POWER_SAVER = "power_saver"
        const val KEY_SCROLL_BLUR = "scroll_blur"
        const val KEY_ACCESSIBILITY_EVER = "accessibility_ever_enabled"
        const val KEY_RKP_AUTO_OVERWRITE = "rkp_auto_overwrite"
        const val KEY_APPEARANCE_STYLE = "appearance_style"
        const val KEY_NOTHING_PALETTE = "nothing_palette"
        const val KEY_PALETTE_ALGORITHM = "palette_algorithm"
        const val KEY_LIQUID_GLASS = "liquid_glass"
        const val KEY_FROSTED_GLASS = "frosted_glass"
        const val KEY_LEGACY_FULL_GLASS = "legacy_full_liquid_glass"
        const val KEY_TOP_BAR_STYLE = "top_bar_style"
        const val KEY_SERIF_TITLES = "serif_titles"
    }
}
