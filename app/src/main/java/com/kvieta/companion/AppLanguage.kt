package com.kvieta.companion

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/** Turkish is the default until the user chooses another language. */
internal fun turkishContext(base: Context): Context {
    val locale = Locale.forLanguageTag(KvietaPreferences.language(base))
    val configuration = Configuration().apply { fontScale = 0f }
    configuration.setLocales(LocaleList(locale))
    configuration.setLayoutDirection(locale)
    return base.createConfigurationContext(configuration)
}

class KvietaApplication : Application() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(turkishContext(base))
    }
    override fun onCreate() {
        super.onCreate()
        KvietaPreferences.applyLanguage(this, KvietaPreferences.language(this))
        KvietaPreferences.applyTheme(KvietaPreferences.theme(this))
    }
}

abstract class KvietaActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        if (Build.VERSION.SDK_INT < 33) {
            val locale = KvietaPreferences.language(newBase)
            if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != locale)
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(locale))
        }
        super.attachBaseContext(newBase)
    }
}


internal object KvietaPreferences {
    private fun store(context: Context) = context.getSharedPreferences("kvieta-display", Context.MODE_PRIVATE)
    fun language(context: Context) = store(context).getString("language", "tr").takeIf { it == "en" } ?: "tr"
    fun theme(context: Context) = store(context).getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

    fun setTheme(context: Context, mode: Int) {
        store(context).edit().putInt("theme", mode).apply()
        applyTheme(mode)
    }

    fun setLanguage(context: Context, value: String) {
        require(value == "tr" || value == "en")
        store(context).edit().putString("language", value).apply()
        applyLanguage(context, value)
    }

    fun applyTheme(mode: Int) {
        if (AppCompatDelegate.getDefaultNightMode() != mode) AppCompatDelegate.setDefaultNightMode(mode)
    }

    fun applyLanguage(context: Context, language: String) {
        Locale.setDefault(Locale.forLanguageTag(language))
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = context.getSystemService(android.app.LocaleManager::class.java)
            if (manager.applicationLocales.toLanguageTags() != language)
                manager.applicationLocales = LocaleList.forLanguageTags(language)
        } else if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != language) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language))
        }
    }
}
