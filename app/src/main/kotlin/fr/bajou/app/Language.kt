package fr.bajou.app

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import java.util.Locale

/** The languages of Bajou. The one of the phone counts until the person picks another. */
enum class Language(val tag: String?, @StringRes val label: Int) {
    Phone(null, R.string.language_phone),
    French("fr", R.string.language_french),
    English("en", R.string.language_english),
}

/** What the person picked. Android keeps it since version 13, and shows it in its own settings too. Before, the app does. */
class LanguageChoice(private val context: Context) {
    private val kept get() = context.getSharedPreferences("language", Context.MODE_PRIVATE)

    var value: Language
        get() {
            val tag = if (Build.VERSION.SDK_INT < 33) kept.getString("tag", null)
            else context.getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language
            return Language.entries.firstOrNull { it.tag == tag } ?: Language.Phone
        }
        /** The screens on display have to be made again. Android does it by itself since version 13. */
        set(language) {
            if (Build.VERSION.SDK_INT >= 33) {
                context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag.orEmpty())
            } else {
                kept.edit().putString("tag", language.tag).apply()
                apply()
            }
        }

    /** To call before anything is shown. */
    fun apply() { if (Build.VERSION.SDK_INT < 33) picked = value.tag?.let(Locale::forLanguageTag) }
}

/** Only before Android 13, which changes the language of the whole app by itself. */
@Volatile private var picked: Locale? = null

/** French stays, any other language the app does not speak becomes English. The country is kept: it decides how dates are written. */
private fun spoken(locale: Locale) = picked ?: if (locale.language in listOf("fr", "en")) locale else Locale.ENGLISH

/** For dates, numbers and sizes, which must match the texts around them. */
fun appLocale(): Locale = spoken(Locale.getDefault())

/** What to change for the texts and for what Android draws, such as a calendar, to be in the same language. Null when they already are. */
fun Context.languageChange(): Configuration? {
    val current = resources.configuration.locales[0]
    return spoken(current).takeIf { it != current }?.let { locale -> Configuration().apply { setLocale(locale) } }
}

/**
 * For texts shown outside of a screen, such as notifications. The choice is asked for each time: once every screen is closed,
 * Android may give the rest of the app the language of the phone again. Numbers and sizes around these texts take their [locale].
 */
fun Context.inAppLanguage(): Context {
    val current = locale
    val tag = LanguageChoice(this).value.tag
    val wanted = if (tag == null || tag == current.language) spoken(current) else Locale.forLanguageTag(tag)
    return if (wanted == current) this else createConfigurationContext(Configuration().apply { setLocale(wanted) })
}

val Context.locale: Locale get() = resources.configuration.locales[0]
