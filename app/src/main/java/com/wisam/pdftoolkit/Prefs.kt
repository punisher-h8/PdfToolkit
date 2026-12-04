package com.wisam.pdftoolkit

import android.content.Context

/** Simple wrapper over SharedPreferences for user settings. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** 0 = follow system, 1 = light, 2 = dark */
    var mode: Int
        get() = sp.getInt("mode", 0)
        set(v) = sp.edit().putInt("mode", v).apply()

    var palette: String
        get() = sp.getString("palette", Palette.BLUE.name) ?: Palette.BLUE.name
        set(v) = sp.edit().putString("palette", v).apply()

    /** "system", "en" or "ar" */
    var language: String
        get() = sp.getString("language", "system") ?: "system"
        set(v) = sp.edit().putString("language", v).apply()

    /** Names of the tools pinned to the top of the home screen. */
    var favorites: Set<String>
        get() = sp.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("favorites", v).apply()

    /** Ask for fingerprint / face / device lock when the app is opened. */
    var appLock: Boolean
        get() = sp.getBoolean("app_lock", false)
        set(v) = sp.edit().putBoolean("app_lock", v).apply()
}
