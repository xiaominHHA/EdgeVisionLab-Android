package pro.edgevision.lab.ui.i18n

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import java.util.Locale

enum class AppLanguage(val tag: String) {
    EN("en"),
    ZH_CN("zh-CN");

    fun toggled(): AppLanguage = if (this == ZH_CN) EN else ZH_CN

    fun toLocale(): Locale = when (this) {
        EN -> Locale.ENGLISH
        ZH_CN -> Locale.SIMPLIFIED_CHINESE
    }
}

object AppLanguageStore {
    private const val PREFS_NAME = "edgevision_ui_prefs"
    private const val KEY_LANGUAGE = "app_language"

    fun load(context: Context): AppLanguage {
        val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, null)
        return when (saved) {
            AppLanguage.ZH_CN.tag -> AppLanguage.ZH_CN
            AppLanguage.EN.tag -> AppLanguage.EN
            else -> systemDefault(context)
        }
    }

    fun save(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_LANGUAGE, language.tag) }
    }

    private fun systemDefault(context: Context): AppLanguage {
        val locales = context.resources.configuration.locales
        val primary = if (!locales.isEmpty) locales[0] else Locale.getDefault()
        return if (primary.language.equals("zh", ignoreCase = true)) {
            AppLanguage.ZH_CN
        } else {
            AppLanguage.EN
        }
    }
}

@Composable
fun ProvideAppLanguage(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val (localizedContext, localizedConfig) = remember(baseContext, baseConfig, language) {
        val config = Configuration(baseConfig).apply {
            val locale = language.toLocale()
            setLocale(locale)
            setLocales(LocaleList(locale))
        }
        baseContext.createConfigurationContext(config) to config
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfig,
        content = content,
    )
}
