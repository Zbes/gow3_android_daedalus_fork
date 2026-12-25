package com.gow3.android.data

import android.content.Context
import java.util.Locale

/** The launcher and the game drawer share an explicit UI language. */
internal object LanguageManager {
    const val PREF_NAME = "gow3"
    const val KEY_LANGUAGE = "language"
    const val EN = "en"
    const val KO = "ko"

    fun read(context: Context): String {
        val value = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE, EN)
        return if (value == KO) KO else EN
    }

    fun set(context: Context, value: String) {
        if (value == EN || value == KO) {
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_LANGUAGE, value).apply()
        }
    }

    fun resolve(context: Context): Locale =
        if (read(context) == KO) Locale.KOREAN else Locale.ENGLISH
}
