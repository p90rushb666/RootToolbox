package dev.mochi.rootbox.data

import android.content.Context

enum class DarkMode { SYSTEM, LIGHT, DARK }

/** User-tunable options, persisted in SharedPreferences. */
data class AppSettings(
    val darkMode: DarkMode = DarkMode.SYSTEM,
    val monet: Boolean = true,
    /** ARGB seed colour; null keeps the library default (matcha green). */
    val keyColor: Long? = null,
    val predictiveBack: Boolean = true,
    val autoCheckRoot: Boolean = true,
    /** Show the 三绿 badge on keybox rows. */
    val showGreenBadge: Boolean = true,
    val showArchivedByDefault: Boolean = false,
    /** Last confirmed keybox.xml path; reused on the next launch instead of asking again. */
    val savedTarget: String? = null,
    /** How many `.bak` files the backup centre keeps when pruning. */
    val keepBackups: Int = 5,
    /** Ask for the device credential (PIN / pattern / biometric) right before writing. */
    val requireCredential: Boolean = false,
    /** 密钥检测页是否展示证书链与认证明细。 */
    val attestationShowDetails: Boolean = true,
    /** 密钥检测超时秒数；个别设备 Keystore 可能卡住。 */
    val attestationTimeoutSec: Int = 10,
    /** 给窗口加 FLAG_SECURE：禁止截屏与录屏，避免 keybox / 证书信息被截走。 */
    val secureScreen: Boolean = false,
    /**
     * 无障碍保活被系统关闭后，是否允许用 Root 自动重新开启。
     * 默认开启（保持原有体验）；关闭后只在用户手动开启，尊重用户的显式关闭操作。
     */
    val autoRestoreAccessibility: Boolean = true,
)

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("root_toolbox_settings", Context.MODE_PRIVATE)

    fun load(): AppSettings = AppSettings(
        darkMode = runCatching {
            DarkMode.valueOf(prefs.getString(KEY_DARK_MODE, DarkMode.SYSTEM.name) ?: DarkMode.SYSTEM.name)
        }.getOrDefault(DarkMode.SYSTEM),
        monet = prefs.getBoolean(KEY_MONET, true),
        keyColor = prefs.getLong(KEY_COLOR, 0L).takeIf { it != 0L },
        predictiveBack = prefs.getBoolean(KEY_PREDICTIVE, true),
        autoCheckRoot = prefs.getBoolean(KEY_AUTO_ROOT, true),
        showGreenBadge = prefs.getBoolean(KEY_GREEN_BADGE, true),
        showArchivedByDefault = prefs.getBoolean(KEY_ARCHIVED, false),
        savedTarget = prefs.getString(KEY_TARGET, null)?.takeIf { it.isNotBlank() },
        keepBackups = prefs.getInt(KEY_KEEP_BACKUPS, 5).coerceIn(1, 50),
        requireCredential = prefs.getBoolean(KEY_REQUIRE_CREDENTIAL, false),
        attestationShowDetails = prefs.getBoolean(KEY_ATTEST_DETAILS, true),
        attestationTimeoutSec = prefs.getInt(KEY_ATTEST_TIMEOUT, 10).coerceIn(5, 30),
        secureScreen = prefs.getBoolean(KEY_SECURE_SCREEN, false),
        autoRestoreAccessibility = prefs.getBoolean(KEY_AUTO_ACCESSIBILITY, true),
    )

    fun save(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_DARK_MODE, settings.darkMode.name)
            .putBoolean(KEY_MONET, settings.monet)
            .putLong(KEY_COLOR, settings.keyColor ?: 0L)
            .putBoolean(KEY_PREDICTIVE, settings.predictiveBack)
            .putBoolean(KEY_AUTO_ROOT, settings.autoCheckRoot)
            .putBoolean(KEY_GREEN_BADGE, settings.showGreenBadge)
            .putBoolean(KEY_ARCHIVED, settings.showArchivedByDefault)
            .putString(KEY_TARGET, settings.savedTarget)
            .putInt(KEY_KEEP_BACKUPS, settings.keepBackups)
            .putBoolean(KEY_REQUIRE_CREDENTIAL, settings.requireCredential)
            .putBoolean(KEY_ATTEST_DETAILS, settings.attestationShowDetails)
            .putInt(KEY_ATTEST_TIMEOUT, settings.attestationTimeoutSec)
            .putBoolean(KEY_SECURE_SCREEN, settings.secureScreen)
            .putBoolean(KEY_AUTO_ACCESSIBILITY, settings.autoRestoreAccessibility)
            .apply()
    }

    private companion object {
        const val KEY_DARK_MODE = "dark_mode"
        const val KEY_MONET = "monet"
        const val KEY_COLOR = "key_color"
        const val KEY_PREDICTIVE = "predictive_back"
        const val KEY_AUTO_ROOT = "auto_check_root"
        const val KEY_GREEN_BADGE = "show_green_badge"
        const val KEY_ARCHIVED = "show_archived"
        const val KEY_TARGET = "saved_target"
        const val KEY_KEEP_BACKUPS = "keep_backups"
        const val KEY_REQUIRE_CREDENTIAL = "require_credential"
        const val KEY_ATTEST_DETAILS = "attestation_show_details"
        const val KEY_ATTEST_TIMEOUT = "attestation_timeout_sec"
        const val KEY_SECURE_SCREEN = "secure_screen"
        const val KEY_AUTO_ACCESSIBILITY = "auto_restore_accessibility"
    }
}

/** Seed colours offered in settings. Value is ARGB. */
val SeedColors: List<Pair<String, Long>> = listOf(
    "抹茶" to 0xFF4C6B52,
    "海蓝" to 0xFF31628D,
    "靛紫" to 0xFF61558F,
    "陶橙" to 0xFF8A5A32,
    "绯红" to 0xFF8E4A5B,
)
