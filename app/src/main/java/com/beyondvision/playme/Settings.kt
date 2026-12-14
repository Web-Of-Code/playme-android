package com.beyondvision.playme

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** App theme, as on Windows: follow the system, Light, Dark, or PlayME (the logo's black and red). */
enum class AppTheme { System, Light, Dark, PlayME }

/** App language. [System] follows the device language when it is Spanish or French, else English. */
enum class AppLanguage(val code: String?) { System(null), English("en"), Spanish("es"), French("fr") }

/**
 * The user's settings, saved in SharedPreferences and held in Compose state so the UI follows changes.
 * Defaults match the Windows app: the PlayME theme, the system language, a flat EQ.
 */
object Settings {
    private const val THEME = "theme"
    private const val LANGUAGE = "language"
    private const val EQ = "eq"

    private var prefs: SharedPreferences? = null

    var theme by mutableStateOf(AppTheme.PlayME)
        private set
    var language by mutableStateOf(AppLanguage.System)
        private set
    var eq by mutableStateOf(EqPreset.Flat)
        private set

    /** Loads the saved settings. Safe to call more than once (activity and service both call it). */
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs = p
        theme = enumOr(p.getString(THEME, null), AppTheme.PlayME)
        language = enumOr(p.getString(LANGUAGE, null), AppLanguage.System)
        eq = enumOr(p.getString(EQ, null), EqPreset.Flat)
        EqState.preset = eq
    }

    fun chooseTheme(value: AppTheme) {
        theme = value
        prefs?.edit()?.putString(THEME, value.name)?.apply()
    }

    fun chooseLanguage(value: AppLanguage) {
        language = value
        prefs?.edit()?.putString(LANGUAGE, value.name)?.commit() // committed now: the activity restarts next
    }

    fun chooseEq(value: EqPreset) {
        eq = value
        EqState.preset = value
        prefs?.edit()?.putString(EQ, value.name)?.apply()
    }

    /** [base] with the chosen language applied; unchanged for System. */
    fun localized(base: Context): Context {
        val p = base.applicationContext?.getSharedPreferences("settings", Context.MODE_PRIVATE)
            ?: base.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val code = enumOr(p.getString(LANGUAGE, null), AppLanguage.System).code
        if (code == null) {
            // Back to the device language, also for number and date formats.
            Locale.setDefault(android.content.res.Resources.getSystem().configuration.locales[0])
            return base
        }
        val locale = Locale.forLanguageTag(code)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback
}
