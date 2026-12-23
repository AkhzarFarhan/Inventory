package com.shopledger.pos.ui.i18n

import android.content.res.Resources
import androidx.core.os.ConfigurationCompat
import android.content.Context
import android.content.res.Configuration
import java.util.Locale

enum class AppLanguage(val tag: String, val locale: Locale) {
    // Region-qualified so number formatting keeps Indian (lakh/crore) grouping.
    ENGLISH("en", Locale.forLanguageTag("en-IN")),
    HINDI("hi", Locale.forLanguageTag("hi-IN"));

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: ENGLISH
    }
}

object AppLanguageStore {
    private const val PREFS = "shopledger_ui_prefs"
    private const val KEY = "app_language"

    /** The chosen language; until one is chosen, Hindi on a phone that is set to Hindi, otherwise English. */
    fun get(context: Context): AppLanguage {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        // System resources, because [wrap] changes the default locale of this process.
        return AppLanguage.fromTag(saved ?: ConfigurationCompat.getLocales(Resources.getSystem().configuration)[0]?.language)
    }

    fun set(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, language.tag).apply()
    }

    /** Returns a context whose resources use the saved app language. */
    fun wrap(base: Context): Context {
        val locale = get(base).locale
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }

    /** For non-Activity code (services, notifications) that resolves strings from the application context. */
    fun localizedContext(appContext: Context): Context = wrap(appContext)
}
