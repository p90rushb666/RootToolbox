package dev.mochi.rootbox.i18n

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import dev.mochi.rootbox.data.AppLanguage
import java.util.Locale

/**
 * 轻量双语引擎：
 * - 界面里所有需要双语的文案通过 [T]（静态文本）或 [tf]（带占位符的模板）取当前语言版本；
 * - 中文原文就是 key，英文词条集中在 [I18nEn]；
 * - 语言优先级：应用内选择 > 跟随系统（仅 en 识别为英文，其余语言统一回退中文）。
 *
 * 这样 core / ViewModel / 通知 / 导出报告都能直接取到当前语言，不必层层传 Context，
 * 纯 JVM 单测默认中文也能继续断言原有中文文案。
 */
object I18n {
    enum class Lang { ZH, EN }

    @Volatile
    var language: Lang = Lang.ZH
        private set

    val isEnglish: Boolean get() = language == Lang.EN

    fun isEnglish(lang: Lang): Boolean = lang == Lang.EN

    /** 根据应用内选择与系统语言解析最终语言；无法匹配时回退中文。 */
    fun resolve(pref: AppLanguage, systemLocale: Locale): Lang = when (pref) {
        AppLanguage.ZH -> Lang.ZH
        AppLanguage.EN -> Lang.EN
        AppLanguage.SYSTEM ->
            if (systemLocale.language.equals("en", ignoreCase = true)) Lang.EN else Lang.ZH
    }

    fun setLanguage(pref: AppLanguage, systemLocale: Locale) {
        language = resolve(pref, systemLocale)
    }

    /** 测试用：强制切换当前语言。 */
    fun overrideForTest(lang: Lang) {
        language = lang
    }

    /**
     * 用当前语言包装 Context：让 Android 字符串资源（values / values-en）与 [T]/[tf] 保持一致。
     * 在 Application / Activity 的 attachBaseContext 中调用。
     */
    fun wrap(base: Context): Context {
        val prefs = base.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_APP_LANGUAGE, null)
        val pref = AppLanguage.entries.firstOrNull { it.name == raw } ?: AppLanguage.SYSTEM
        val system = base.resources.configuration.locales[0] ?: Locale.getDefault()
        val lang = resolve(pref, system)
        language = lang
        val target = if (lang == Lang.EN) Locale.ENGLISH else Locale.SIMPLIFIED_CHINESE
        val config = Configuration(base.resources.configuration).apply {
            setLocale(target)
            setLayoutDirection(target)
        }
        return base.createConfigurationContext(config)
    }

    const val SETTINGS_PREFS = "root_toolbox_settings"
    const val KEY_APP_LANGUAGE = "app_language"
}

/** 静态文案翻译：英文缺失时回退中文原文。 */
fun T(zh: String): String = if (I18n.isEnglish) I18nEn.translations[zh] ?: zh else zh

/** 模板文案翻译：key 里使用 %s / %d 等占位符，按当前语言格式化。 */
fun tf(zh: String, vararg args: Any?): String {
    val template = if (I18n.isEnglish) I18nEn.translations[zh] ?: zh else zh
    return try {
        String.format(Locale.ROOT, template, *args)
    } catch (_: Exception) {
        template
    }
}

/** 带复数区分的模板：英文 only 在 count == 1 时用 one，其余用 many。 */
fun tp(count: Int, zh: String, enOne: String, enMany: String, vararg args: Any?): String {
    if (!I18n.isEnglish) {
        return try {
            String.format(Locale.ROOT, zh, *args)
        } catch (_: Exception) {
            zh
        }
    }
    val template = if (count == 1) enOne else enMany
    return try {
        String.format(Locale.ROOT, template, *args)
    } catch (_: Exception) {
        template
    }
}

/** 从任意包装 Context 中找到 Activity 并重建（切换语言后立即生效）。 */
fun Context.recreateForLocale() {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) {
            current.recreate()
            return
        }
        current = current.baseContext
    }
}
