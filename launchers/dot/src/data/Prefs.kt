package dev.mrrosoff.tv.dot.data

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    var lastOpened: String?
        get() = p.getString("last_opened", null)
        set(v) = p.edit().putString("last_opened", v).apply()

    /** The wheel's apps as [Apps] last found them. */
    var appsJson: String?
        get() = p.getString("apps", null)
        set(v) = p.edit().putString("apps", v).apply()

    /** Apps left out of the wheel: config.xml's hidden_apps until the owner changes it on the TV. */
    fun hiddenApps(defaults: Set<String>): Set<String> =
        if (p.contains("hidden_apps")) p.getStringSet("hidden_apps", emptySet()).orEmpty() else defaults

    fun setHiddenApps(v: Set<String>) = p.edit().putStringSet("hidden_apps", HashSet(v)).apply()

    var pixelShift: Boolean
        get() = p.getBoolean("pixel_shift", true)
        set(v) = p.edit().putBoolean("pixel_shift", v).apply()

    /** Home going idle starts the photo slideshow (the screensaver) rather than the big clock. */
    var idlePhotos: Boolean
        get() = p.getBoolean("idle_photos", true)
        set(v) = p.edit().putBoolean("idle_photos", v).apply()

    var inputKey: Boolean
        get() = p.getBoolean("input_key", true)
        set(v) = p.edit().putBoolean("input_key", v).apply()

    var settingsKey: Boolean
        get() = p.getBoolean("settings_key", true)
        set(v) = p.edit().putBoolean("settings_key", v).apply()

    class Location(val latitude: Double, val longitude: Double, val city: String)

    val location: Location?
        get() = if (!p.contains("lat")) null else Location(
            p.getFloat("lat", 0f).toDouble(), p.getFloat("lon", 0f).toDouble(), p.getString("city", "").orEmpty(),
        )
    val locationAt: Long get() = p.getLong("location_at", 0L)

    fun setLocation(l: Location) = p.edit().putFloat("lat", l.latitude.toFloat()).putFloat("lon", l.longitude.toFloat())
        .putString("city", l.city).putLong("location_at", System.currentTimeMillis()).apply()

    /** The last Open-Meteo answer, as received; [Weather] parses it. */
    val weatherJson: String? get() = p.getString("weather", null)
    val weatherAt: Long get() = p.getLong("weather_at", 0L)

    fun setWeather(json: String) = p.edit().putString("weather", json).putLong("weather_at", System.currentTimeMillis()).apply()

    /** A theme to show regardless of the date ("" follows the calendar); see [Occasions.previewIds]. */
    var themePreview: String
        get() = p.getString("theme_preview", "").orEmpty()
        set(v) = p.edit().putString("theme_preview", v).apply()

    fun register(listener: SharedPreferences.OnSharedPreferenceChangeListener) = p.registerOnSharedPreferenceChangeListener(listener)
    fun unregister(listener: SharedPreferences.OnSharedPreferenceChangeListener) = p.unregisterOnSharedPreferenceChangeListener(listener)
}
