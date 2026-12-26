package pl.ekim.fm1_flasher

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList

object AppLanguage {
    private val tags = listOf("", "pl", "en", "zh-Hans", "ja")

    private fun selected(context: Context): String =
        context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()

    fun wrap(context: Context): Context {
        val selected = selected(context)
        val locales = if (selected.isNotBlank()) LocaleList.forLanguageTags(selected)
            else context.getSystemService(LocaleManager::class.java).systemLocales
        val config = Configuration(context.resources.configuration).apply { setLocales(locales) }
        return context.createConfigurationContext(config)
    }

    fun choose(activity: Activity, tag: String) {
        require(tag in tags)
        activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
    }
}

fun Context.s(id: Int, vararg arguments: Any): String = getString(id, *arguments)
fun Context.resolve(text: AppText): String = when (text) {
    is AppText.Plain -> text.value
    is AppText.Joined -> text.parts.joinToString(text.separator) { resolve(it) }
    is AppText.Resource -> getString(androidResourceIds.getValue(text.key), *text.arguments.map { if (it is AppText) resolve(it) else it }.toTypedArray())
}
